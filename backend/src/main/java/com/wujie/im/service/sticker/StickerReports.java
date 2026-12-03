package com.wujie.im.service.sticker;

import com.wujie.im.entity.Message;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static com.wujie.im.service.sticker.StickerStore.*;

@Service
@RequiredArgsConstructor
public class StickerReports {
    private final StickerStore store;
    private final StickerMedia media;
    private final StickerModeration moderation;
    private final StickerMessages messages;
    private final NotificationService notifications;

    public record Report(long id, long reporterId, String targetKind, long targetId, Long packId, Long assetId,
                         Long itemId, String reason, String detail, String status, String resolution, LocalDateTime createdAt) {}

    @Transactional
    public void reportPack(long user, long pack, String reason, String detail) {
        store.requireEnabled();
        if (!store.canRead(store.pack(pack, false), user)) throw BusinessException.forbidden("套装不可查看");
        report(user, "PACK", pack, pack, null, null, reason, detail);
    }

    @Transactional
    public void reportMessage(long user, Message message, int ordinal, String reason, String detail) {
        if (Objects.equals(message.getRecall(), 1)) throw BusinessException.forbidden("消息已撤回");
        var ref = messages.reference(message.getId(), ordinal);
        report(user, "MESSAGE", message.getId(), ref.pack(), ref.asset(), ref.item(), reason, detail);
    }

    private void report(long user, String kind, long target, Long pack, Long asset, Long item, String reason, String detail) {
        if (reason == null || !Set.of("COPYRIGHT", "CONTENT", "OTHER").contains(reason)) throw BusinessException.badRequest("举报原因无效");
        detail = text(detail, 0, 200, "补充说明");
        store.lockLibrary(user);
        if (!store.db.queryForList("SELECT id FROM sticker_report WHERE reporter_id=? AND target_kind=? AND target_id=?",
                Long.class, user, kind, target).isEmpty()) return;
        Long daily = store.db.queryForObject("SELECT COUNT(*) FROM sticker_report WHERE reporter_id=? AND created_at>NOW(6)-INTERVAL 1 DAY",
                Long.class, user);
        if (daily != null && daily >= 20) throw new BusinessException(429, "今日举报次数已达上限");
        store.db.update("""
                INSERT INTO sticker_report(reporter_id,target_kind,target_id,pack_id,asset_id,item_id,reason,detail)
                VALUES (?,?,?,?,?,?,?,?)
                """, user, kind, target, pack, asset, item, reason, detail);
    }

    public List<Report> list(long actor, boolean closed, long before) {
        moderation.require(actor, StickerModeration.MODERATE);
        return store.db.query("SELECT * FROM sticker_report WHERE status=? AND id<? ORDER BY id DESC LIMIT 30",
                StickerReports::reportRow, closed ? "CLOSED" : "OPEN", before);
    }

    public byte[] evidence(long actor, long report) {
        moderation.require(actor, StickerModeration.MODERATE);
        Report row = row(report, false);
        if (row.assetId() == null) throw new BusinessException(404, "该举报没有单张素材");
        return media.reviewImage(row.assetId(), false);
    }

    @Transactional
    public void resolve(long actor, long id, String note) {
        moderation.require(actor, StickerModeration.MODERATE);
        note = text(note, 1, 200, "举报处理结论");
        Report report = row(id, true);
        if ("CLOSED".equals(report.status())) return;
        store.db.update("UPDATE sticker_report SET status='CLOSED', resolution=? WHERE id=?", note, id);
        store.audit(actor, report.packId(), null, "RESOLVE_REPORT", "OPEN", "CLOSED", "举报 #" + id + " · " + note, null);
        notifications.sendNotification(report.reporterId(), "STICKER_REPORT", "贴纸举报已处理", note, null);
    }

    @Transactional
    public void setAssetBlocked(long actor, long asset, boolean blocked, String note) {
        moderation.require(actor, StickerModeration.MODERATE);
        note = text(note, 1, 200, "处理说明");
        var row = media.asset(asset, true);
        if (row.blocked() == blocked) return;
        if (!blocked) {
            Long by = store.db.queryForObject("SELECT blocked_by FROM sticker_asset WHERE id=?", Long.class, asset);
            if (Objects.equals(by, actor)) throw BusinessException.forbidden("请由另一位内容管理员复核");
        }
        store.db.update("UPDATE sticker_asset SET blocked=?,blocked_by=? WHERE id=?", blocked, blocked ? actor : null, asset);
        var related = store.db.queryForList("""
                SELECT DISTINCT v.pack_id FROM sticker_item i JOIN sticker_pack_version v ON v.id=i.version_id WHERE i.asset_id=?
                """, Long.class, asset);
        String action = blocked ? "BLOCK_ASSET" : "RESTORE_ASSET";
        if (related.isEmpty()) store.audit(actor, null, null, action, null, null, "素材 #" + asset + " · " + note, null);
        else for (long pack : related) store.audit(actor, pack, null, action, null, null, "素材 #" + asset + " · " + note, null);
    }

    private Report row(long id, boolean lock) {
        return first(store.db.query("SELECT * FROM sticker_report WHERE id=?" + (lock ? " FOR UPDATE" : ""),
                StickerReports::reportRow, id), "举报不存在");
    }
    private static Report reportRow(java.sql.ResultSet r, int i) throws java.sql.SQLException {
        return new Report(r.getLong("id"), r.getLong("reporter_id"), r.getString("target_kind"), r.getLong("target_id"),
                r.getObject("pack_id", Long.class), r.getObject("asset_id", Long.class),r.getObject("item_id", Long.class),
                r.getString("reason"), r.getString("detail"), r.getString("status"), r.getString("resolution"),
                r.getObject("created_at", LocalDateTime.class));
    }
}
