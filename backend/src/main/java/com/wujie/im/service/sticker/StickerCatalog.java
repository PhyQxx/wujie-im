package com.wujie.im.service.sticker;

import com.wujie.im.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static com.wujie.im.service.sticker.StickerStore.*;

@Service
@RequiredArgsConstructor
public class StickerCatalog {
    static final Set<String> CATEGORIES = Set.of("ANIMALS", "LIFE", "MOOD", "COMMUNITY");
    private final StickerStore store;
    private final StickerMedia media;

    public record Tile(long id, String label, boolean blocked) {}
    public record PackView(long id, long versionId, int version, String title, String description, String author,
                           String category, String source, String license, String visibility, int featuredRank,
                           LocalDateTime publishedAt, int count, Tile cover, List<Tile> items, boolean installed) {}
    public record Page(List<PackView> packs, String nextCursor) {}
    public record Library(long revision, List<PackView> packs, List<Tile> personal, List<Tile> recent) {}
    public record Ordering(long revision, List<Long> packIds) {}
    private record Release(Pack pack, Version version) {}

    public boolean isEnabled() { return store.enabled(); }
    public boolean openForSubmissions() { return store.enabled() && store.submissions; }
    public boolean sendingEnabled() { return store.enabled() && store.sending; }

    @Transactional(readOnly = true)
    public Page market(long user, String category, String query, String sort, String cursor) {
        store.requireEnabled();
        if (category != null && !CATEGORIES.contains(category)) throw BusinessException.badRequest("商城分类无效");
        if (!Set.of("FEATURED", "LATEST").contains(sort)) throw BusinessException.badRequest("商城排序无效");
        String rank = "FEATURED".equals(sort) ? "p.featured_rank" : "0 + 0";
        var sql = new StringBuilder("""
                SELECT p.*, v.id AS release_id, v.pack_id, v.version_no, v.title, v.description, v.category,
                  v.author, v.rights_kind, v.license_text, v.rights_accepted, v.proof_asset_id,
                  v.cover_position, v.review_state, v.decision_note, v.submitted_at
                FROM sticker_pack p JOIN sticker_pack_version v ON v.id=p.current_version_id
                WHERE p.visibility='LIVE' AND EXISTS(
                    SELECT 1 FROM sticker_item usable JOIN sticker_asset bytes ON bytes.id=usable.asset_id
                    WHERE usable.version_id=v.id AND bytes.blocked=FALSE)
                """);
        var parameters = new ArrayList<Object>();
        if (category != null) {
            sql.append(" AND (v.category=?");
            parameters.add(category);
            if ("COMMUNITY".equals(category)) sql.append(" OR p.source='COMMUNITY'");
            sql.append(")");
        }
        String term = text(query, 0, 80, "搜索词");
        if (!term.isEmpty()) {
            sql.append("""
                    AND (LOCATE(?,v.title)>0 OR LOCATE(?,v.author)>0 OR EXISTS(
                        SELECT 1 FROM sticker_item i JOIN sticker_asset a ON a.id=i.asset_id
                        WHERE i.version_id=v.id AND a.blocked=FALSE AND LOCATE(?,i.label)>0))
                    """);
            parameters.addAll(List.of(term, term, term));
        }
        if (cursor != null) {
            try {
                var value = cursor.split("/", -1);
                if (value.length != 3) throw new IllegalArgumentException();
                parameters.add(Integer.parseInt(value[0]));
                parameters.add(LocalDateTime.parse(value[1]));
                parameters.add(Long.parseLong(value[2]));
                sql.append(" AND (").append(rank).append(",p.published_at,p.id) < (?,?,?)");
            } catch (RuntimeException error) { throw BusinessException.badRequest("分页标识无效"); }
        }
        sql.append(" ORDER BY ").append(rank).append(" DESC,p.published_at DESC,p.id DESC LIMIT 19");
        var rows = store.db.query(sql.toString(), (rs, i) -> new Release(packRow(rs,i),
                new Version(rs.getLong("release_id"),rs.getLong("pack_id"),rs.getInt("version_no"),rs.getString("title"),
                        rs.getString("description"),rs.getString("category"),rs.getString("author"),rs.getString("rights_kind"),
                        rs.getString("license_text"),rs.getBoolean("rights_accepted"),rs.getObject("proof_asset_id",Long.class),
                        rs.getInt("cover_position"),rs.getString("review_state"),rs.getString("decision_note"),
                        rs.getObject("submitted_at",LocalDateTime.class))), parameters.toArray());
        var installs = new HashSet<>(installedIds(user));
        var packs = rows.stream().limit(18).map(row -> view(row.pack(), row.version(), installs.contains(row.pack().id()), false)).toList();
        Pack boundary = rows.size() > 18 ? rows.get(17).pack() : null;
        return new Page(packs, boundary == null ? null : ("FEATURED".equals(sort) ? boundary.featuredRank() : 0)
                + "/" + boundary.publishedAt() + "/" + boundary.id());
    }

    @Transactional(readOnly = true)
    public PackView detail(long user, long id) {
        store.requireEnabled();
        var pack = store.pack(id, false);
        if (!store.canRead(pack, user)) throw new BusinessException(404, "该套装暂不可添加或查看");
        var result = view(pack, store.version(pack.currentVersionId()), store.installed(user, id), true);
        if (result.count() == 0 && !result.installed()) throw new BusinessException(404, "该套装暂不可添加或查看");
        return result;
    }

    PackView view(Pack pack, Version version, boolean installed, boolean withItems) {
        boolean active = !"BLOCKED".equals(pack.visibility());
        var available = active ? store.items(version.id()).stream().filter(item -> !item.blocked()).toList() : List.<Item>of();
        var cover = available.stream().filter(item -> item.position() == version.coverPosition()).findFirst()
                .orElse(available.isEmpty() ? null : available.get(0));
        return new PackView(pack.id(), version.id(), version.number(), version.title(), version.description(), version.author(),
                version.category(), pack.source(), "ORIGINAL".equals(version.rightsKind()) ? "" : version.license(),
                pack.visibility(), pack.featuredRank(), pack.publishedAt(), available.size(), cover == null ? null : tile(cover),
                withItems ? available.stream().map(StickerCatalog::tile).toList() : List.of(), installed);
    }

    @Transactional(readOnly = true)
    public Library library(long user) {
        store.requireEnabled();
        var revision = store.db.queryForList("SELECT revision FROM sticker_library WHERE user_id=?", Long.class, user);
        var packs = installedIds(user).stream().map(id -> {
            Pack pack = store.pack(id, false);
            return view(pack, store.version(pack.currentVersionId()), true, true);
        }).toList();
        var personal = store.db.query("""
                SELECT i.*,a.blocked FROM sticker_item i JOIN sticker_asset a ON a.id=i.asset_id
                WHERE i.owner_id=? AND i.removed=FALSE AND a.blocked=FALSE ORDER BY i.id DESC
                """, StickerStore::itemRow, user);
        var recent = store.db.query("""
                SELECT i.*,a.blocked FROM user_sticker_recent r JOIN sticker_item i ON i.id=r.item_id
                JOIN sticker_asset a ON a.id=i.asset_id
                LEFT JOIN sticker_pack_version v ON v.id=i.version_id LEFT JOIN sticker_pack p ON p.id=v.pack_id
                LEFT JOIN user_sticker_pack u ON u.user_id=r.user_id AND u.pack_id=p.id
                WHERE r.user_id=? AND a.blocked=FALSE AND i.removed=FALSE AND (i.owner_id=r.user_id
                  OR u.pack_id IS NOT NULL AND p.current_version_id=v.id AND p.visibility IN ('LIVE','UNLISTED'))
                ORDER BY r.used_at DESC,r.item_id DESC LIMIT 40
                """, StickerStore::itemRow, user);
        return new Library(revision.isEmpty() ? 0 : revision.get(0), packs,
                personal.stream().map(StickerCatalog::tile).toList(), recent.stream().map(StickerCatalog::tile).toList());
    }

    @Transactional
    public void install(long user, long id) {
        store.requireEnabled();
        store.lockLibrary(user);
        var pack = store.pack(id, true);
        if (store.installedForWrite(user, id)) return;
        if (!"LIVE".equals(pack.visibility()) || !hasAvailableItem(pack.currentVersionId())) {
            throw new BusinessException(404, "该套装已停止添加");
        }
        if (installedIds(user).size() >= 100) throw BusinessException.badRequest("最多添加 100 套表情");
        store.db.update("""
                INSERT INTO user_sticker_pack(user_id,pack_id,position)
                SELECT ?,?,COALESCE(MAX(position)+1,0) FROM user_sticker_pack WHERE user_id=?
                """, user, id, user);
        store.touchLibrary(user);
    }

    @Transactional
    public void removePack(long user, long id) {
        store.requireEnabled();
        store.lockLibrary(user);
        if (store.db.update("DELETE FROM user_sticker_pack WHERE user_id=? AND pack_id=?", user, id) > 0) {
            store.db.update("""
                    DELETE r FROM user_sticker_recent r JOIN sticker_item i ON i.id=r.item_id
                    JOIN sticker_pack_version v ON v.id=i.version_id WHERE r.user_id=? AND v.pack_id=?
                    """, user, id);
            store.touchLibrary(user);
        }
    }

    @Transactional
    public void order(long user, Ordering input) {
        store.requireEnabled();
        long revision = store.lockLibrary(user);
        List<Long> original = installedIds(user), requested = input.packIds();
        if (input.revision() != revision) throw new BusinessException(409, "表情库已更新，请刷新后再排序");
        if (requested == null || requested.size() != original.size() || !new HashSet<>(original).equals(new HashSet<>(requested))) {
            throw BusinessException.badRequest("套装顺序与账号库不一致");
        }
        for (int i = 0; i < requested.size(); i++) {
            store.db.update("UPDATE user_sticker_pack SET position=? WHERE user_id=? AND pack_id=?", i, user, requested.get(i));
        }
        store.touchLibrary(user);
    }

    @Transactional
    public Tile savePersonal(long user, Long existing, long assetId, String label) {
        store.requireSubmissions();
        label = text(label, 1, 16, "贴纸名称");
        store.lockLibrary(user);
        media.requireOwned(user, assetId, true);
        long id;
        if (existing != null) {
            var item = store.item(existing, true);
            if (item.removed() || !Objects.equals(item.ownerId(), user)) throw BusinessException.forbidden("贴纸不可编辑");
            store.db.update("UPDATE sticker_item SET removed=TRUE, removed_at=NOW(6) WHERE id=?", existing);
        } else {
            Long count = store.db.queryForObject("SELECT COUNT(*) FROM sticker_item WHERE owner_id=? AND removed=FALSE", Long.class, user);
            if (count != null && count >= 200) throw BusinessException.badRequest("最多保留 200 张自用贴纸");
        }
        id = store.insert("INSERT INTO sticker_item(owner_id,asset_id,label) VALUES (?,?,?)", user, assetId, label);
        store.touchLibrary(user);
        return new Tile(id, label, false);
    }

    @Transactional
    public void removePersonal(long user, long id) {
        store.requireEnabled();
        store.lockLibrary(user);
        if (store.db.update("UPDATE sticker_item SET removed=TRUE, removed_at=NOW(6) WHERE id=? AND owner_id=? AND removed=FALSE",
                id, user) > 0) {
            store.db.update("DELETE FROM user_sticker_recent WHERE user_id=? AND item_id=?", user, id);
            store.touchLibrary(user);
        }
    }

    @Transactional(readOnly = true)
    public byte[] tileImage(long user, long id, boolean thumbnail) {
        store.requireEnabled();
        var item = store.item(id, false);
        if (item.blocked() || item.removed()) throw new BusinessException(404, "贴纸暂不可查看");
        if (!Objects.equals(item.ownerId(), user)) {
            if (item.versionId() == null) throw BusinessException.forbidden("贴纸不可查看");
            var pack = store.pack(store.version(item.versionId()).packId(), false);
            if (!Objects.equals(pack.currentVersionId(), item.versionId()) || !store.canRead(pack, user)) {
                throw BusinessException.forbidden("贴纸不可查看");
            }
        }
        return media.image(item.assetId(), thumbnail);
    }

    public long personalAsset(long user, long id) {
        store.requireEnabled();
        var item = store.item(id, false);
        if (item.removed() || item.blocked() || !Objects.equals(item.ownerId(), user)) throw BusinessException.forbidden("贴纸不可使用");
        return item.assetId();
    }

    private boolean hasAvailableItem(Long version) {
        if (version == null) return false;
        return !store.db.queryForList("""
                SELECT i.id FROM sticker_item i JOIN sticker_asset a ON a.id=i.asset_id
                WHERE i.version_id=? AND a.blocked=FALSE LIMIT 1 FOR SHARE
                """, Long.class, version).isEmpty();
    }

    List<Long> installedIds(long user) {
        return store.db.queryForList("SELECT pack_id FROM user_sticker_pack WHERE user_id=? ORDER BY position,pack_id", Long.class, user);
    }
    static Tile tile(Item item) { return new Tile(item.id(), item.label(), item.blocked()); }
}
