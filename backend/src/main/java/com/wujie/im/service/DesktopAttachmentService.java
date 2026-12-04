package com.wujie.im.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wujie.im.common.Constants;
import com.wujie.im.entity.Conversation;
import com.wujie.im.entity.Message;
import com.wujie.im.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;

@Slf4j
@Service
public class DesktopAttachmentService {
    private static final Set<String> IMAGE_TYPES = Set.of("image/png", "image/jpeg", "image/gif", "image/webp");
    private static final Pattern LINK = Pattern.compile("https?://[^\\s<>\\[\\]\"，。；、]+", Pattern.CASE_INSENSITIVE);
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final ConversationService conversations;
    private final GroupService groups;
    private final Path storage;
    private final long accountQuotaBytes;
    @Value("${wujie.desktop.enabled:false}") private boolean desktopEnabled;

    public DesktopAttachmentService(JdbcTemplate db, ObjectMapper json, ConversationService conversations,
                                    GroupService groups, @Value("${wujie.desktop.storage}") String storage,
                                    @Value("${wujie.desktop.attachment-quota-bytes:5368709120}") long accountQuotaBytes) {
        this.db = db;
        this.json = json;
        this.conversations = conversations;
        this.groups = groups;
        this.storage = Path.of(storage).toAbsolutePath().normalize();
        this.accountQuotaBytes = accountQuotaBytes;
    }

    public record Upload(String attachmentId, String name, long size, boolean image) {}
    public record Download(FileSystemResource resource, String name, String type, long size) {}
    private record Attachment(long id, long owner, long conversation, String key, String name, String type,
                              long size, boolean attached, boolean unexpired) {}

    @Transactional(rollbackFor = IOException.class)
    public Upload upload(long user, long conversationId, String requestId, boolean image, MultipartFile file) throws IOException {
        Conversation conversation = conversations.requireAccess(user, conversationId);
        if (Constants.CONV_CHANNEL.equals(conversation.getType())) {
            conversations.requireChannelAdmin(conversation, user);
        } else if (!desktopEnabled) {
            throw new BusinessException(503, "桌面功能暂未开启");
        }
        if ("GROUP".equals(conversation.getType()) && groups.isMuted(conversation.getTypeId(), user)) {
            throw BusinessException.forbidden("当前已被禁言");
        }
        if (requestId == null || !requestId.matches("[a-zA-Z0-9_-]{1,64}") || file.isEmpty()
                || file.getSize() > (image ? 10L : 50L) * 1024 * 1024) {
            throw BusinessException.badRequest("附件为空、超出大小限制或请求编号无效");
        }
        db.queryForList("SELECT id FROM `user` WHERE id = ? FOR UPDATE", Long.class, user);
        var previous = db.query("SELECT *, expires_at > UTC_TIMESTAMP(6) AS unexpired FROM attachment WHERE owner_id = ? AND request_id = ?",
                (rs, i) -> mapAttachment(rs), user, requestId);
        if (!previous.isEmpty()) {
            Attachment existing = previous.get(0);
            if (existing.conversation() != conversationId || image != IMAGE_TYPES.contains(existing.type())) {
                throw BusinessException.badRequest("附件请求与原上传不一致");
            }
            if (!existing.unexpired() && !existing.attached()) throw BusinessException.badRequest("附件已过期，请重新添加");
            return uploadView(existing);
        }
        Long used = db.queryForObject("SELECT COALESCE(SUM(size_bytes),0) FROM attachment WHERE owner_id=?", Long.class, user);
        if (used != null && used > accountQuotaBytes - file.getSize()) {
            throw BusinessException.badRequest("附件空间不足");
        }
        String type = "application/octet-stream";
        if (image) {
            try (InputStream input = file.getInputStream()) { type = imageType(input.readNBytes(12)); }
            if (!IMAGE_TYPES.contains(type)) throw BusinessException.badRequest("图片仅支持 PNG、JPEG、GIF 和 WebP");
        }
        String key = UUID.randomUUID().toString();
        String name = normalizeName(file.getOriginalFilename(), "附件");
        Files.createDirectories(storage);
        Path path = storage.resolve(key);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) deleteFile(path);
            }
        });
        try (InputStream input = file.getInputStream()) { Files.copy(input, path); }
        db.update("""
            INSERT INTO attachment(owner_id, conversation_id, request_id, storage_key, filename, media_type, size_bytes, expires_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, UTC_TIMESTAMP(6) + INTERVAL 24 HOUR)
            """, user, conversationId, requestId, key, name, type, file.getSize());
        Attachment result = db.queryForObject("SELECT *, TRUE AS unexpired FROM attachment WHERE storage_key = ?",
                (rs, i) -> mapAttachment(rs), key);
        return uploadView(Objects.requireNonNull(result));
    }

    public void attach(Message message, List<Long> ids) {
        if (ids.isEmpty()) return;
        if (ids.size() > 10 || new HashSet<>(ids).size() != ids.size()) throw BusinessException.badRequest("附件数量或编号无效");
        int ordinal = 0;
        for (Long id : ids) {
            var candidates = db.query("SELECT *, expires_at > UTC_TIMESTAMP(6) AS unexpired FROM attachment WHERE id = ? FOR UPDATE",
                    (rs, i) -> mapAttachment(rs), id);
            if (candidates.isEmpty()) throw BusinessException.badRequest("附件已失效，请重新添加");
            Attachment a = candidates.get(0);
            if (!Objects.equals(message.getSenderId(), a.owner()) || !Objects.equals(message.getConversationId(), a.conversation())
                    || a.attached() || !a.unexpired()) throw BusinessException.forbidden("附件不可发送到该会话");
            db.update("UPDATE attachment SET attached = TRUE WHERE id = ?", id);
            insertAsset(message.getId(), ordinal++, IMAGE_TYPES.contains(a.type()) ? "IMAGE" : "FILE", id, a.name(), a.size(), null);
        }
    }

    public List<ManagedAsset> managed(long messageId) {
        return db.query("SELECT ordinal, attachment_id, kind, name, size_bytes FROM message_asset WHERE message_id = ? AND attachment_id IS NOT NULL ORDER BY ordinal",
                (rs, i) -> new ManagedAsset(rs.getLong(2), rs.getString(3), rs.getString(4), rs.getLong(5)), messageId);
    }

    public record ManagedAsset(long id, String kind, String name, long size) {}

    public void lockForwardedAttachments(List<Long> ids) {
        for (Long id : ids.stream().distinct().sorted().toList()) {
            var found = db.queryForList("SELECT id FROM attachment WHERE id=? AND attached=TRUE FOR UPDATE", Long.class, id);
            if (found.isEmpty()) throw BusinessException.badRequest("转发附件已不可用");
        }
    }

    public Download download(long user, long conversation, long messageId, long attachmentId, MessageService messages) {
        Conversation target = conversations.requireAccess(user, conversation);
        Message message = messages.requireMessageInConversation(target, messageId);
        if (Objects.equals(message.getRecall(), 1)) throw BusinessException.forbidden("消息已撤回");
        var rows = db.query("""
            SELECT a.*, TRUE AS unexpired FROM attachment a JOIN message_asset ma ON ma.attachment_id = a.id
            WHERE ma.message_id = ? AND a.id = ? AND a.attached = TRUE LIMIT 1
            """, (rs, i) -> mapAttachment(rs), messageId, attachmentId);
        if (rows.isEmpty()) throw BusinessException.forbidden("附件不可访问");
        Attachment a = rows.get(0);
        FileSystemResource resource = new FileSystemResource(storage.resolve(a.key()));
        if (!resource.isReadable()) throw BusinessException.badRequest("附件暂不可用");
        return new Download(resource, a.name(), a.type(), a.size());
    }

    public void index(Message message) {
        if (Objects.equals(message.getRecall(), 1)) return;
        String type = message.getContentType();
        String content = Objects.toString(message.getContent(), "");
        JsonNode meta = parse(message.getMeta());
        int ordinal = 100;
        if ("FILE".equals(type) || "IMAGE".equals(type)) {
            if (isHttp(content)) {
                String name = normalizeName(meta.path("filename").asText(), urlName(content));
                insertAsset(message.getId(), ordinal, type, null, name, meta.path("size").asLong(0), content);
            } else if ("IMAGE".equals(type)) {
                indexMixed(message.getId(), content, ordinal);
            }
        } else if ("MIXED".equals(type)) {
            indexMixed(message.getId(), content, ordinal);
        } else if ("TEXT".equals(type) || "AI".equals(type)) {
            indexLinks(message.getId(), content, ordinal);
        }
    }

    private void indexMixed(long messageId, String content, int ordinal) {
        JsonNode blocks = parse(content);
        if (!blocks.isArray()) return;
        for (JsonNode block : blocks) {
            if (ordinal >= 150) break;
            String url = block.path("url").asText();
            if ("image".equals(block.path("type").asText()) && isHttp(url)) {
                insertAsset(messageId, ordinal++, "IMAGE", null, urlName(url), null, url);
            } else if ("text".equals(block.path("type").asText())) {
                ordinal = indexLinks(messageId, block.path("content").asText(), ordinal);
            }
        }
    }

    private int indexLinks(long messageId, String content, int ordinal) {
        var matcher = LINK.matcher(content);
        while (ordinal < 150 && matcher.find()) {
            String url = matcher.group().replaceFirst("[.,);!?]+$", "");
            if (isHttp(url)) insertAsset(messageId, ordinal++, "LINK", null, normalizeName(URI.create(url).getHost(), "链接"), null, url);
        }
        return ordinal;
    }

    private void insertAsset(long messageId, int ordinal, String kind, Long id, String name, Long size, String url) {
        db.update("""
            INSERT INTO message_asset(message_id, ordinal, kind, attachment_id, name, size_bytes, legacy_url)
            VALUES (?, ?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE ordinal = message_asset.ordinal
            """, messageId, ordinal, kind, id, name, size, url);
    }

    @Transactional
    public void backfill() {
        Long last = db.queryForObject("SELECT last_id FROM desktop_backfill WHERE name = 'message_asset' FOR UPDATE", Long.class);
        var rows = db.query("""
            SELECT id, content, content_type, meta, recall FROM message WHERE id > ? AND deleted = 0 ORDER BY id LIMIT 250
            """, (rs, i) -> {
            Message message = new Message();
            message.setId(rs.getLong("id"));
            message.setContent(rs.getString("content"));
            message.setContentType(rs.getString("content_type"));
            message.setMeta(rs.getString("meta"));
            message.setRecall(rs.getInt("recall"));
            return message;
        }, last);
        if (rows.isEmpty()) return;
        rows.forEach(this::index);
        db.update("UPDATE desktop_backfill SET last_id = ? WHERE name = 'message_asset'", rows.get(rows.size() - 1).getId());
    }

    @Transactional
    public void cleanExpired() {
        var rows = db.query("""
            SELECT id, storage_key FROM attachment a WHERE
             (a.attached=FALSE AND a.expires_at<=UTC_TIMESTAMP(6))
             OR (a.attached=TRUE AND a.expires_at<=UTC_TIMESTAMP(6)-INTERVAL 30 DAY AND NOT EXISTS (
                SELECT 1 FROM message_asset ma JOIN message m ON m.id=ma.message_id
                WHERE ma.attachment_id=a.id AND m.deleted=0 AND m.recall=0
             ))
            ORDER BY a.expires_at LIMIT 50 FOR UPDATE SKIP LOCKED
            """, (rs, i) -> Map.entry(rs.getLong(1), rs.getString(2)));
        for (var row : rows) {
            var active = db.queryForList("""
                SELECT ma.message_id FROM message_asset ma JOIN message m ON m.id=ma.message_id
                WHERE ma.attachment_id=? AND m.deleted=0 AND m.recall=0 LIMIT 1 FOR UPDATE
                """, Long.class, row.getKey());
            if (active.isEmpty() && deleteFile(storage.resolve(row.getValue()))) db.update("DELETE FROM attachment WHERE id = ?", row.getKey());
        }
    }

    private boolean deleteFile(Path path) {
        try { Files.deleteIfExists(path); return true; }
        catch (IOException ex) { log.warn("私有附件清理失败"); return false; }
    }

    private static Attachment mapAttachment(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Attachment(rs.getLong("id"), rs.getLong("owner_id"), rs.getLong("conversation_id"),
                rs.getString("storage_key"), rs.getString("filename"), rs.getString("media_type"),
                rs.getLong("size_bytes"), rs.getBoolean("attached"), rs.getBoolean("unexpired"));
    }

    private static Upload uploadView(Attachment a) {
        return new Upload(Long.toString(a.id()), a.name(), a.size(), IMAGE_TYPES.contains(a.type()));
    }

    private JsonNode parse(String value) {
        if (value != null && !value.isBlank()) {
            try { return Optional.ofNullable(json.readTree(value)).orElseGet(json::createObjectNode); }
            catch (IOException ignored) { }
        }
        return json.createObjectNode();
    }

    private static String urlName(String value) {
        String path = URI.create(value).getPath();
        return normalizeName(path == null ? null : path.substring(path.lastIndexOf('/') + 1), "附件");
    }

    private static String normalizeName(String name, String fallback) {
        if (name == null) return fallback;
        name = name.replaceAll("[\\p{Cntrl}/\\\\]", "_").strip();
        return name.isBlank() ? fallback : name.substring(0, Math.min(name.length(), 240));
    }

    static boolean isHttp(String value) {
        if (value.length() > 2048) return false;
        try {
            URI uri = URI.create(value);
            return ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getUserInfo() == null;
        } catch (IllegalArgumentException ignored) { return false; }
    }

    private static String imageType(byte[] bytes) {
        if (bytes.length < 12) return "";
        if (Arrays.equals(Arrays.copyOf(bytes, 8), new byte[] {(byte)137,80,78,71,13,10,26,10})) return "image/png";
        if (bytes[0] == (byte)0xff && bytes[1] == (byte)0xd8 && bytes[2] == (byte)0xff) return "image/jpeg";
        String header = new String(bytes, java.nio.charset.StandardCharsets.US_ASCII);
        if (header.startsWith("GIF89a") || header.startsWith("GIF87a")) return "image/gif";
        if (header.startsWith("RIFF") && header.substring(8).equals("WEBP")) return "image/webp";
        return "";
    }
}
