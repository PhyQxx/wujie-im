package com.wujie.im.service.sticker;

import com.wujie.im.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Component
@RequiredArgsConstructor
public class StickerStore {
    final JdbcTemplate db;

    @Value("${wujie.stickers.enabled:false}") boolean enabled;
    @Value("${wujie.stickers.submissions:true}") boolean submissions;
    @Value("${wujie.stickers.publishing:true}") boolean publishing;
    @Value("${wujie.stickers.sending:true}") boolean sending;

    public record Item(long id, Long versionId, Long ownerId, long assetId, int position, String label,
                       boolean removed, boolean blocked) {}
    public record Pack(long id, Long ownerId, String source, String visibility, Long currentVersionId,
                       int featuredRank, long revision, LocalDateTime publishedAt) {}
    public record Version(long id, long packId, int number, String title, String description, String category,
                          String author, String rightsKind, String license, boolean rights, Long proofAssetId,
                          int coverPosition, String state, String note, LocalDateTime submittedAt) {}

    boolean enabled() { return enabled; }
    boolean isAdmin(long user) {
        return Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM `user` WHERE id=? AND deleted=0 AND status=1 AND role='ADMIN')
                """, Boolean.class, user));
    }
    List<String> permissions(long user) {
        return db.queryForList("""
                SELECT p.permission FROM sticker_permission p JOIN `user` u ON u.id=p.user_id
                WHERE p.user_id=? AND u.deleted=0 AND u.status=1 ORDER BY p.permission
                """, String.class, user);
    }
    void requireEnabled() {
        if (!enabled) throw new BusinessException(503, "表情功能暂未开启");
    }
    void requireSubmissions() {
        requireEnabled();
        if (!submissions) throw new BusinessException(503, "表情创作暂未开放");
    }
    void requirePublishing() {
        if (!publishing) throw new BusinessException(503, "表情发布暂未开放");
    }
    public void requireSending() {
        requireEnabled();
        if (!sending) throw new BusinessException(503, "贴纸发送暂未开放");
    }

    long insert(String sql, Object... params) {
        var key = new GeneratedKeyHolder();
        db.update(connection -> {
            var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < params.length; i++) statement.setObject(i + 1, params[i]);
            return statement;
        }, key);
        return Objects.requireNonNull(key.getKey()).longValue();
    }

    static Pack packRow(ResultSet row, int index) throws SQLException {
        return new Pack(row.getLong("id"), row.getObject("owner_id", Long.class), row.getString("source"),
                row.getString("visibility"), row.getObject("current_version_id", Long.class),
                row.getInt("featured_rank"), row.getLong("revision"), row.getObject("published_at", LocalDateTime.class));
    }
    static Version versionRow(ResultSet row, int index) throws SQLException {
        return new Version(row.getLong("id"), row.getLong("pack_id"), row.getInt("version_no"), row.getString("title"),
                row.getString("description"), row.getString("category"), row.getString("author"), row.getString("rights_kind"),
                row.getString("license_text"), row.getBoolean("rights_accepted"), row.getObject("proof_asset_id", Long.class),
                row.getInt("cover_position"), row.getString("review_state"), row.getString("decision_note"),
                row.getObject("submitted_at", LocalDateTime.class));
    }
    static Item itemRow(ResultSet row, int index) throws SQLException {
        return new Item(row.getLong("id"), row.getObject("version_id", Long.class), row.getObject("owner_id", Long.class),
                row.getLong("asset_id"), row.getInt("position"), row.getString("label"), row.getBoolean("removed"),
                row.getBoolean("blocked"));
    }
    Pack pack(long id, boolean lock) {
        return first(db.query("SELECT * FROM sticker_pack WHERE id=?" + (lock ? " FOR UPDATE" : ""), StickerStore::packRow, id),
                "表情套装不存在");
    }
    Version version(long id) {
        return first(db.query("SELECT * FROM sticker_pack_version WHERE id=?", StickerStore::versionRow, id), "套装版本不存在");
    }
    Version latest(long pack) {
        return first(db.query("SELECT * FROM sticker_pack_version WHERE pack_id=? ORDER BY version_no DESC LIMIT 1",
                StickerStore::versionRow, pack), "套装版本不存在");
    }
    List<Item> items(long version) {
        return db.query("""
                SELECT i.*, a.blocked FROM sticker_item i JOIN sticker_asset a ON a.id=i.asset_id
                WHERE i.version_id=? ORDER BY i.position
                """, StickerStore::itemRow, version);
    }
    Item item(long id, boolean lock) {
        return first(db.query("""
                SELECT i.*, a.blocked FROM sticker_item i JOIN sticker_asset a ON a.id=i.asset_id WHERE i.id=?
                """ + (lock ? " FOR UPDATE" : ""), StickerStore::itemRow, id), "贴纸不存在");
    }
    boolean installed(long user, long pack) {
        return Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM user_sticker_pack WHERE user_id=? AND pack_id=?)",
                Boolean.class, user, pack));
    }
    boolean installedForWrite(long user, long pack) {
        return !db.queryForList("SELECT pack_id FROM user_sticker_pack WHERE user_id=? AND pack_id=? FOR UPDATE",
                Long.class, user, pack).isEmpty();
    }
    boolean canRead(Pack pack, long user) {
        return "LIVE".equals(pack.visibility()) || "UNLISTED".equals(pack.visibility()) && installed(user, pack.id());
    }
    long lockLibrary(long user) {
        db.update("INSERT INTO sticker_library(user_id) VALUES (?) ON DUPLICATE KEY UPDATE revision=revision", user);
        return Objects.requireNonNull(db.queryForObject("SELECT revision FROM sticker_library WHERE user_id=? FOR UPDATE", Long.class, user));
    }
    void touchLibrary(long user) {
        db.update("UPDATE sticker_library SET revision=revision+1 WHERE user_id=?", user);
    }
    void audit(Long actor, Long pack, Long version, String action, String previous, String next, String note, String requestKey) {
        db.update("""
                INSERT INTO sticker_audit_event(actor_id,pack_id,version_id,action,previous_state,next_state,note,request_key)
                VALUES (?,?,?,?,?,?,?,?)
                """, actor, pack, version, action, previous, next, note, requestKey);
    }
    void checkRevision(Pack pack, long revision) {
        if (pack.revision() != revision) throw new BusinessException(409, "套装状态已更新，请刷新后重试");
    }
    void touch(long pack) {
        db.update("UPDATE sticker_pack SET revision=revision+1 WHERE id=?", pack);
    }
    static String text(String value, int min, int max, String field) {
        String result = value == null ? "" : value.strip();
        int length = result.codePointCount(0, result.length());
        if (length < min || length > max) throw BusinessException.badRequest(field + "需为 " + min + "–" + max + " 字");
        return result;
    }
    static <T> T first(List<T> rows, String error) {
        if (rows.isEmpty()) throw new BusinessException(404, error);
        return rows.get(0);
    }
}
