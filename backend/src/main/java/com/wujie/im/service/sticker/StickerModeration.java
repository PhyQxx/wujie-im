package com.wujie.im.service.sticker;

import com.wujie.im.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static com.wujie.im.service.sticker.StickerStore.*;

@Service
@RequiredArgsConstructor
public class StickerModeration {
    public static final String REVIEW = "sticker:review", PUBLISH = "sticker:publish";
    public static final String MODERATE = "sticker:moderate", AUDIT = "sticker:audit";
    public static final Set<String> PERMISSIONS = Set.of(REVIEW, PUBLISH, MODERATE, AUDIT);
    private static final Set<String> VISIBILITIES = Set.of("LIVE", "UNLISTED", "BLOCKED");
    private final StickerStore store;
    private final StickerWorks works;
    private final StickerMedia media;

    public record Access(Set<String> permissions, boolean canGrant, boolean publishing) {}
    public record Command(long revision, Long versionId, String action, String note, String requestKey, Integer rank) {}
    public record Event(long id, Long actorId, Long packId, Long versionId, String action, String previousState,
                        String nextState, String note, LocalDateTime createdAt) {}

    public Access access(long user) {
        if (!store.enabled()) return new Access(Set.of(), false, false);
        boolean admin = store.isAdmin(user);
        return new Access(admin ? PERMISSIONS : Set.copyOf(store.permissions(user)), admin, store.publishing);
    }

    public void require(long user, String... permissions) {
        store.requireEnabled();
        Set<String> held = access(user).permissions();
        for (String permission : permissions) if (held.contains(permission)) return;
        throw BusinessException.forbidden("缺少表情管理权限");
    }

    @Transactional
    public void grant(long actor, long user, String permission, boolean enabled) {
        store.requireEnabled();
        if (!access(actor).canGrant()) throw BusinessException.forbidden("仅管理员可分配权限");
        if (permission == null || !PERMISSIONS.contains(permission)) throw BusinessException.badRequest("未知权限");
        if (store.db.queryForList("SELECT id FROM `user` WHERE id=? AND deleted=0", Long.class, user).isEmpty()) {
            throw BusinessException.badRequest("账号不存在");
        }
        if (enabled) store.db.update("INSERT IGNORE INTO sticker_permission(user_id,permission) VALUES (?,?)", user, permission);
        else store.db.update("DELETE FROM sticker_permission WHERE user_id=? AND permission=?", user, permission);
        store.audit(actor, null, null, enabled ? "GRANT" : "REVOKE", null, null, user + " " + permission, null);
    }

    public List<String> grants(long actor, long user) {
        if (!access(actor).canGrant()) throw BusinessException.forbidden("仅管理员可分配权限");
        return store.db.queryForList("SELECT permission FROM sticker_permission WHERE user_id=? ORDER BY permission", String.class, user);
    }

    @Transactional(readOnly = true)
    public List<StickerWorks.Work> list(long user, String state, String query, long before) {
        require(user, REVIEW, PUBLISH, MODERATE, AUDIT);
        boolean visibility = VISIBILITIES.contains(state);
        if (!visibility && !Set.of("PENDING", "APPROVED", "CHANGES", "DRAFT").contains(state)) {
            throw BusinessException.badRequest("审核状态无效");
        }
        if ("DRAFT".equals(state)) require(user, PUBLISH);
        if ("PENDING".equals(state) || "CHANGES".equals(state)) require(user, REVIEW, AUDIT);
        String term = text(query, 0, 80, "搜索词");
        String pointer = visibility ? "p.current_version_id" :
                "(SELECT x.id FROM sticker_pack_version x WHERE x.pack_id=p.id ORDER BY x.version_no DESC LIMIT 1)";
        String clause = visibility ? "p.visibility=?" : "v.review_state=?";
        var ids = store.db.query("""
                SELECT p.id,v.id AS version_id FROM sticker_pack p JOIN sticker_pack_version v ON v.id=%s
                WHERE %s AND p.id<? AND (LOCATE(?,v.title)>0 OR LOCATE(?,v.author)>0 OR LOCATE(?,p.source)>0 OR LOCATE(?,CASE p.source WHEN 'OPEN_SOURCE' THEN '开源精选'
                  WHEN 'OFFICIAL' THEN '官方自制' ELSE '社区投稿' END)>0)
                %s ORDER BY p.id DESC LIMIT 30
                """.formatted(pointer, clause, "APPROVED".equals(state) ? "AND (p.current_version_id IS NULL OR p.current_version_id<>v.id)" :
                "DRAFT".equals(state) ? "AND p.source<>'COMMUNITY'" : ""),
                (row,i) -> new long[]{row.getLong(1), row.getLong(2)}, state, before, term, term, term, term);
        return ids.stream().map(id -> new StickerWorks.Work(store.pack(id[0], false), store.version(id[1]), List.of())).toList();
    }

    @Transactional(readOnly = true)
    public StickerWorks.Work detail(long user, long pack, long version) {
        require(user, REVIEW, PUBLISH, MODERATE, AUDIT);
        var data = store.pack(pack, false);
        var v = store.version(version);
        if (v.packId() != pack) throw BusinessException.forbidden("版本不属于该套装");
        if ("DRAFT".equals(v.state()) && "COMMUNITY".equals(data.source()) && !Objects.equals(data.ownerId(), user)) {
            throw BusinessException.forbidden("作品尚未提交审核");
        }
        if ("DRAFT".equals(v.state()) && !Objects.equals(data.ownerId(), user)) require(user, PUBLISH);
        return new StickerWorks.Work(data, v, store.items(v.id()));
    }

    @Transactional(readOnly = true)
    public StickerWorks.Work released(long user, long pack) {
        require(user, REVIEW, PUBLISH, MODERATE, AUDIT);
        Long version = store.pack(pack, false).currentVersionId();
        if (version == null) throw new BusinessException(404, "套装暂无已发布版本");
        return detail(user, pack, version);
    }

    public List<Version> versions(long user, long pack) {
        require(user, REVIEW, PUBLISH, MODERATE, AUDIT);
        store.pack(pack, false);
        return store.db.query("SELECT * FROM sticker_pack_version WHERE pack_id=? AND review_state<>'DRAFT' ORDER BY version_no DESC",
                StickerStore::versionRow, pack);
    }

    @Transactional(readOnly = true)
    public byte[] reviewAsset(long user, long pack, long version, long asset, boolean thumbnail) {
        var work = detail(user, pack, version);
        if (!Objects.equals(work.version().proofAssetId(), asset) && work.items().stream().noneMatch(item -> item.assetId() == asset)) {
            throw BusinessException.forbidden("素材不属于该版本");
        }
        return media.reviewImage(asset, thumbnail);
    }

    @Transactional
    public void execute(long actor, long id, Command command) {
        if (command.action() == null) throw BusinessException.badRequest("请选择操作");
        String action = command.action();
        require(actor, switch (action) {
            case "APPROVE", "RETURN" -> REVIEW;
            case "PUBLISH", "UNLIST", "FEATURE" -> PUBLISH;
            case "BLOCK", "RESTORE" -> MODERATE;
            default -> throw BusinessException.badRequest("未知套装操作");
        });
        Pack pack = store.pack(id, true);
        String key = command.requestKey(), note = text(command.note(), 0, 200, "处理说明");
        if ("FEATURE".equals(action)) note = "推荐权重 " + command.rank() + (note.isEmpty() ? "" : " · " + text(note, 0, 185, "处理说明"));
        if (key == null || !key.matches("[a-zA-Z0-9_-]{1,64}")) throw BusinessException.badRequest("操作编号无效");
        var previous = store.db.query("""
                SELECT pack_id,version_id,action,note FROM sticker_audit_event WHERE actor_id=? AND request_key=?
                """, (rs,i) -> new Object[]{rs.getObject(1,Long.class),rs.getObject(2,Long.class),rs.getString(3),rs.getString(4)}, actor, key);
        if (!previous.isEmpty()) {
            Object[] operation = previous.get(0);
            if (Objects.equals(operation[0], id) && Objects.equals(operation[1], command.versionId())
                    && action.equals(operation[2]) && note.equals(operation[3])) return;
            throw new BusinessException(409, "操作编号已使用");
        }
        store.checkRevision(pack, command.revision());
        Version v = command.versionId() == null ? null : store.version(command.versionId());
        if (v != null && v.packId() != id) throw BusinessException.badRequest("该版本不属于此套装");
        if (Set.of("RETURN", "UNLIST", "BLOCK", "RESTORE").contains(action)) text(note, 1, 200, "处理说明");
        String from = pack.visibility(), to = from;
        switch (action) {
            case "APPROVE", "RETURN" -> {
                if (v == null || !"PENDING".equals(v.state())) throw new BusinessException(409, "该版本已经处理");
                if (Objects.equals(pack.ownerId(), actor)) throw BusinessException.forbidden("请由其他审核员处理您的投稿");
                from = v.state();
                to = "APPROVE".equals(action) ? "APPROVED" : "CHANGES";
                if ("APPROVED".equals(to)) works.validateReady(v);
                store.db.update("UPDATE sticker_pack_version SET review_state=?, decision_note=? WHERE id=?", to, note, v.id());
            }
            case "PUBLISH" -> {
                store.requirePublishing();
                if ("BLOCKED".equals(from) || v == null || !"APPROVED".equals(v.state())) {
                    throw new BusinessException(409, "请选择已通过审核且可发布的版本");
                }
                works.validateReady(v);
                to = "LIVE";
                store.db.update("UPDATE sticker_pack SET current_version_id=?,visibility='LIVE',published_at=NOW(6) WHERE id=?", v.id(), id);
            }
            case "UNLIST" -> {
                if (!"LIVE".equals(from)) throw new BusinessException(409, "套装当前未上架");
                to = "UNLISTED";
            }
            case "BLOCK" -> {
                if (!Set.of("LIVE", "UNLISTED").contains(from)) throw new BusinessException(409, "此套装当前不可停用");
                to = "BLOCKED";
            }
            case "RESTORE" -> {
                if (!"BLOCKED".equals(from)) throw new BusinessException(409, "该套装当前未停用");
                requireSecondActor(actor, id, "BLOCK");
                to = "UNLISTED";
            }
            case "FEATURE" -> {
                if (!"LIVE".equals(from) || command.rank() == null || command.rank() < 0 || command.rank() > 999) {
                    throw BusinessException.badRequest("请选择已上架套装，推荐权重需为 0–999");
                }
                store.db.update("UPDATE sticker_pack SET featured_rank=? WHERE id=?", command.rank(), id);
            }
            default -> throw new IllegalStateException("Unsupported sticker command");
        }
        if (Set.of("UNLIST", "BLOCK", "RESTORE").contains(action)) {
            store.db.update("UPDATE sticker_pack SET visibility=? WHERE id=?", to, id);
        }
        store.touch(id);
        store.audit(actor, id, command.versionId(), action, from, to, note, key);
        String label = switch (action) {
            case "APPROVE" -> "审核通过，等待发布";
            case "RETURN" -> "已退回修改";
            case "PUBLISH" -> "已发布到表情商城";
            case "UNLIST" -> "已从商城下架";
            case "BLOCK" -> "已停用";
            case "RESTORE" -> "已解除停用，等待上架";
            default -> null;
        };
        if (label != null) works.notifyOwner(pack, "表情作品" + label,
                (v == null ? store.latest(id).title() : v.title()) + (note.isEmpty() ? "" : " · " + note));
    }

    private void requireSecondActor(long actor, long id, String action) {
        var previous = store.db.queryForList("SELECT actor_id FROM sticker_audit_event WHERE pack_id=? AND action=? ORDER BY id DESC LIMIT 1",
                Long.class, id, action);
        if (!previous.isEmpty() && Objects.equals(actor, previous.get(0))) {
            throw BusinessException.forbidden("请由另一位内容管理员复核");
        }
    }

    public List<Event> audit(long user, Long pack, long before) {
        require(user, AUDIT);
        var params = new ArrayList<Object>();
        params.add(before);
        if (pack != null) params.add(pack);
        return store.db.query("SELECT * FROM sticker_audit_event WHERE id<?" + (pack == null ? "" : " AND pack_id=?") + " ORDER BY id DESC LIMIT 50",
                (row,i) -> new Event(row.getLong("id"), row.getObject("actor_id", Long.class), row.getObject("pack_id", Long.class),
                        row.getObject("version_id", Long.class), row.getString("action"), row.getString("previous_state"),
                        row.getString("next_state"), row.getString("note"), row.getObject("created_at", LocalDateTime.class)), params.toArray());
    }
}
