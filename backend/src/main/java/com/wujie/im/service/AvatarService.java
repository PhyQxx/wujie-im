package com.wujie.im.service;

import com.wujie.im.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Semaphore;

@Service
@RequiredArgsConstructor
public class AvatarService {
    private static final long MAX_BYTES = 5 * 1024 * 1024;
    private static final int MAX_DIMENSION = 4096;
    private static final int AVATAR_SIZE = 512;
    private static final Set<String> FORMATS = Set.of("png", "jpeg", "webp");

    private final JdbcTemplate db;
    private final Semaphore decoders = new Semaphore(4);

    public UUID upload(MultipartFile file) {
        if (file.isEmpty() || file.getSize() > MAX_BYTES) {
            throw BusinessException.badRequest("请选择 5 MB 以内的图片");
        }
        if (!decoders.tryAcquire()) throw new BusinessException(429, "图片处理繁忙，请稍后重试");
        byte[] png;
        try {
            png = normalize(file);
        } finally {
            decoders.release();
        }

        UUID id = UUID.randomUUID();
        db.update("INSERT INTO avatar_image (id, image) VALUES (?, ?)", id.toString(), png);
        return id;
    }

    public byte[] find(String id) {
        return db.query("SELECT image FROM avatar_image WHERE id = ?",
                rows -> rows.next() ? rows.getBytes("image") : null, id);
    }

    private static byte[] normalize(MultipartFile file) {
        try (var source = file.getInputStream(); var input = new MemoryCacheImageInputStream(source)) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw BusinessException.badRequest("头像仅支持 PNG、JPEG 或 WebP");
            var reader = readers.next();
            try {
                if (!FORMATS.contains(reader.getFormatName().toLowerCase(Locale.ROOT))) {
                    throw BusinessException.badRequest("头像仅支持 PNG、JPEG 或 WebP");
                }
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width > MAX_DIMENSION || height > MAX_DIMENSION) {
                    throw BusinessException.badRequest("头像宽高不能超过 4096 像素");
                }
                BufferedImage image = reader.read(0);
                width = image.getWidth();
                height = image.getHeight();
                int side = Math.min(width, height);
                int size = Math.min(side, AVATAR_SIZE);
                int x = (width - side) / 2;
                int y = (height - side) / 2;
                var thumbnail = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
                var graphics = thumbnail.createGraphics();
                try {
                    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    graphics.drawImage(image, 0, 0, size, size, x, y, x + side, y + side, null);
                } finally {
                    graphics.dispose();
                }
                var output = new ByteArrayOutputStream();
                ImageIO.write(thumbnail, "png", output);
                return output.toByteArray();
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException e) {
            throw BusinessException.badRequest("无法解码头像图片");
        }
    }
}
