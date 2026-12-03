package com.wujie.im.service.sticker;

import com.wujie.im.exception.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Semaphore;

import static com.wujie.im.service.sticker.StickerStore.first;

@Service
public class StickerMedia {
    private static final Set<String> FORMATS = Set.of("png", "jpeg", "webp");
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private final StickerStore store;
    private final long quota;
    private final Semaphore decoders = new Semaphore(4);

    public StickerMedia(StickerStore store, @Value("${wujie.stickers.quota-bytes:209715200}") long quota) {
        this.store = store;
        this.quota = quota;
    }

    public record Asset(long id, Long owner, boolean blocked) {}
    private record Images(byte[] full, byte[] thumbnail) {}

    @Transactional
    public long upload(long account, MultipartFile file) throws IOException {
        store.requireSubmissions();
        if (file.isEmpty() || file.getSize() > MAX_BYTES) throw BusinessException.badRequest("图片需为 2 MiB 以内");
        if (!decoders.tryAcquire()) throw new BusinessException(429, "图片处理繁忙，请稍后重试");
        Images images;
        try { images = normalize(file.getBytes()); }
        finally { decoders.release(); }
        store.lockLibrary(account);
        Long used = store.db.queryForObject("SELECT COALESCE(SUM(size_bytes),0) FROM sticker_asset WHERE owner_id=?",
                Long.class, account);
        if (used != null && used + images.full().length + images.thumbnail().length > quota) {
            throw BusinessException.badRequest("贴纸存储额度已满");
        }
        return persist(account, images);
    }

    long importImage(byte[] input) throws IOException {
        if (input.length > MAX_BYTES) throw new IOException("Bundled sticker exceeds byte limit");
        return persist(null, normalize(input));
    }

    private long persist(Long owner, Images images) {
        long asset = store.insert("INSERT INTO sticker_asset(owner_id,sha256,size_bytes) VALUES (?,?,?)",
                owner, digest(images.full()), images.full().length + images.thumbnail().length);
        store.db.update("INSERT INTO sticker_asset_payload(asset_id,image,thumbnail) VALUES (?,?,?)",
                asset, images.full(), images.thumbnail());
        return asset;
    }

    Asset asset(long id, boolean lock) {
        return first(store.db.query("SELECT id,owner_id,blocked FROM sticker_asset WHERE id=?" + (lock ? " FOR UPDATE" : ""),
                (row, i) -> new Asset(row.getLong(1), row.getObject(2, Long.class), row.getBoolean(3)), id), "素材不存在");
    }

    Asset requireOwned(long user, long id, boolean lock) {
        Asset asset = asset(id, lock);
        if (asset.blocked() || !Long.valueOf(user).equals(asset.owner())) throw BusinessException.forbidden("素材不可使用");
        return asset;
    }

    public byte[] ownedImage(long user, long asset, boolean thumbnail) {
        store.requireEnabled();
        requireOwned(user, asset, false);
        return image(asset, thumbnail);
    }

    byte[] image(long asset, boolean thumbnail) {
        return first(store.db.query(("""
                SELECT %s FROM sticker_asset_payload p JOIN sticker_asset a ON a.id=p.asset_id
                WHERE p.asset_id=? AND a.blocked=FALSE
                """).formatted(thumbnail ? "p.thumbnail" : "p.image"), (row, i) -> row.getBytes(1), asset), "该贴纸暂不可显示");
    }

    byte[] reviewImage(long asset, boolean thumbnail) {
        return first(store.db.query("SELECT " + (thumbnail ? "thumbnail" : "image") + " FROM sticker_asset_payload WHERE asset_id=?",
                (row, i) -> row.getBytes(1), asset), "素材不存在");
    }

    @Transactional
    public int cleanOrphans() {
        store.db.update("""
                DELETE FROM sticker_item i WHERE i.removed_at < NOW(6) - INTERVAL 30 DAY
                AND NOT EXISTS(SELECT 1 FROM message_sticker m WHERE m.item_id=i.id)
                AND NOT EXISTS(SELECT 1 FROM sticker_report r WHERE r.item_id=i.id)
                ORDER BY i.id LIMIT 100
                """);
        return store.db.update("""
                DELETE FROM sticker_asset a WHERE a.id IN (
                  SELECT id FROM (SELECT a2.id FROM sticker_asset a2 WHERE a2.created_at < NOW(6) - INTERVAL 1 DAY
                    AND NOT EXISTS(SELECT 1 FROM sticker_item i WHERE i.asset_id=a2.id)
                    AND NOT EXISTS(SELECT 1 FROM sticker_pack_version v WHERE v.proof_asset_id=a2.id)
                    ORDER BY a2.id LIMIT 100) old_assets)
                AND NOT EXISTS(SELECT 1 FROM sticker_item i WHERE i.asset_id=a.id)
                AND NOT EXISTS(SELECT 1 FROM sticker_pack_version v WHERE v.proof_asset_id=a.id)
                """);
    }

    private static Images normalize(byte[] data) {
        validateStatic(data);
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(data))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw BusinessException.badRequest("仅支持 PNG、JPEG 或静态 WebP");
            var reader = readers.next();
            try {
                if (!FORMATS.contains(reader.getFormatName().toLowerCase(Locale.ROOT))) {
                    throw BusinessException.badRequest("仅支持 PNG、JPEG 或静态 WebP");
                }
                reader.setInput(input, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width < 128 || height < 128 || width > 4096 || height > 4096) {
                    throw BusinessException.badRequest("图片两边需为 128–4096 px");
                }
                var source = reader.read(0);
                return new Images(png(source, 512), png(source, 96));
            } finally { reader.dispose(); }
        } catch (IOException | IllegalArgumentException e) {
            throw BusinessException.badRequest("无法解码图片");
        }
    }

    private static void validateStatic(byte[] data) {
        if (data.length < 16) throw BusinessException.badRequest("图片内容不完整");
        if (data[0] == (byte) 0x89 && chunk(data, 1, "PNG")) {
            var bytes = ByteBuffer.wrap(data);
            for (int pos = 8; pos + 12 <= data.length;) {
                int size = bytes.getInt(pos);
                if (size < 0 || size > data.length - pos - 12) throw BusinessException.badRequest("图片内容不完整");
                if (chunk(data, pos + 4, "acTL")) throw BusinessException.badRequest("仅支持静态图片");
                pos += size + 12;
            }
        }
        if (chunk(data, 0, "RIFF") && chunk(data, 8, "WEBP")) {
            var bytes = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
            for (int pos = 12; pos + 8 <= data.length;) {
                int size = bytes.getInt(pos + 4);
                if (size < 0 || size > data.length - pos - 8) throw BusinessException.badRequest("图片内容不完整");
                if (chunk(data, pos, "ANIM") || chunk(data, pos, "ANMF")
                        || chunk(data, pos, "VP8X") && size > 0 && (data[pos + 8] & 2) != 0) {
                    throw BusinessException.badRequest("仅支持静态图片");
                }
                pos += 8 + size + (size & 1);
            }
        }
    }

    private static boolean chunk(byte[] data, int offset, String name) {
        if (offset + name.length() > data.length) return false;
        return name.equals(new String(data, offset, name.length(), StandardCharsets.US_ASCII));
    }

    private static byte[] png(BufferedImage source, int side) throws IOException {
        double scale = (double) side / Math.max(source.getWidth(), source.getHeight());
        int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(source.getHeight() * scale));
        var target = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.drawImage(source, (side - width) / 2, (side - height) / 2, width, height, null);
        } finally { graphics.dispose(); }
        var out = new ByteArrayOutputStream();
        ImageIO.write(target, "png", out);
        return out.toByteArray();
    }

    static String digest(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException error) { throw new IllegalStateException(error); }
    }
}
