package com.wujie.im.service.sticker;

import com.wujie.im.exception.BusinessException;
import com.wujie.im.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.IntStream;

import static com.wujie.im.service.sticker.StickerStore.*;

@Service
@RequiredArgsConstructor
public class StickerWorks {
    private static final Set<String> RIGHTS = Set.of("ORIGINAL", "LICENSED", "OPEN_SOURCE");
    private final StickerStore store;
    private final StickerMedia media;
    private final NotificationService notifications;

    public record Work(Pack pack, Version version, List<Item> items) {}
    public record ItemInput(long assetId, String label) {}
    public record Draft(long revision, String title, String description, String category, String author,
                        String rightsKind, String license, boolean rights, Long proofAssetId, int coverPosition,
                        List<ItemInput> items) {}

    @Transactional(readOnly = true)
    public List<Work> works(long user, long before) {
        store.requireEnabled();
        return store.db.query("SELECT * FROM sticker_pack WHERE owner_id=? AND id<? ORDER BY id DESC LIMIT 30", StickerStore::packRow, user, before)
                .stream().map(pack -> new Work(pack, store.latest(pack.id()), List.of())).toList();
    }

    @Transactional(readOnly = true)
    public Work detail(long user, long packId) {
        store.requireEnabled();
        Pack pack = owned(user, packId, false);
        return work(pack, store.latest(packId));
    }

    @Transactional
    public Work create(long user, String source) {
        store.requireEnabled();
        if ("COMMUNITY".equals(source)) store.requireSubmissions();
        return newWork(user, source, null, "", "", "COMMUNITY", "", "ORIGINAL", "", false, null, List.of(), 0);
    }

    Work newWork(Long owner, String source, String seedKey, String title, String description, String category, String author,
                 String rightsKind, String license, boolean rights, Long proof, List<ItemInput> items, int cover) {
        long pack = store.insert("INSERT INTO sticker_pack(owner_id,source,seed_key) VALUES (?,?,?)", owner, source, seedKey);
        long version = store.insert("""
                INSERT INTO sticker_pack_version(pack_id,version_no,title,description,category,author,
                  rights_kind,license_text,rights_accepted,proof_asset_id,cover_position,review_state)
                VALUES (?,1,?,?,?,?,?,?,?,?,?,'DRAFT')
                """, pack, title, description, category, author, rightsKind, license, rights, proof, cover);
        replaceItems(version, items);
        store.audit(owner, pack, version, "CREATE", null, "DRAFT", "", null);
        return work(store.pack(pack, false), store.version(version));
    }

    @Transactional
    public Work save(long user, long id, Draft input) {
        store.requireSubmissions();
        Pack pack = owned(user, id, true);
        store.checkRevision(pack, input.revision());
        Version version = store.latest(id);
        if (!"DRAFT".equals(version.state())) throw new BusinessException(409, "该版本已冻结，请创建修订草稿");
        String title = text(input.title(), 0, 24, "名称");
        String description = text(input.description(), 0, 120, "介绍");
        String author = text(input.author(), 0, 24, "署名");
        String license = text(input.license(), 0, 300, "来源与许可");
        if (input.category() == null || !StickerCatalog.CATEGORIES.contains(input.category()) ||
                input.rightsKind() == null || !RIGHTS.contains(input.rightsKind())) {
            throw BusinessException.badRequest("分类或权利类型无效");
        }
        if (input.items() == null || input.items().size() > 24 ||
                input.coverPosition() < 0 || input.coverPosition() >= Math.max(1, input.items().size())) {
            throw BusinessException.badRequest("贴纸数量或封面位置无效");
        }
        var items = input.items().stream().map(item -> new ItemInput(item.assetId(), text(item.label(), 0, 16, "贴纸名称"))).toList();
        var already = store.items(version.id());
        var originals = already.stream().map(Item::assetId).collect(java.util.stream.Collectors.toSet());
        for (long assetId : items.stream().map(ItemInput::assetId).distinct().sorted().toList()) {
            if (originals.contains(assetId)) media.asset(assetId, true);
            else media.requireOwned(user, assetId, true);
        }
        if (input.proofAssetId() != null) media.requireOwned(user, input.proofAssetId(), true);
        store.db.update("""
                UPDATE sticker_pack_version SET title=?,description=?,category=?,author=?,rights_kind=?,
                    license_text=?,rights_accepted=?,proof_asset_id=?,cover_position=? WHERE id=?
                """, title, description, input.category(), author, input.rightsKind(), license,
                input.rights(), input.proofAssetId(), input.coverPosition(), version.id());
        replaceItems(version.id(), items);
        store.touch(id);
        return work(store.pack(id, false), store.version(version.id()));
    }

    @Transactional
    public Work revise(long user, long id, long revision) {
        store.requireSubmissions();
        var pack = owned(user, id, true);
        store.checkRevision(pack, revision);
        var original = store.latest(id);
        if (!Set.of("CHANGES", "APPROVED").contains(original.state())) throw new BusinessException(409, "当前版本不能修订");
        if ("APPROVED".equals(original.state()) && !Objects.equals(pack.currentVersionId(), original.id())) {
            throw new BusinessException(409, "请等待该版本发布");
        }
        return copyRevision(user, id, original);
    }

    @Transactional
    public Work reviseOfficial(long actor, long id, long revision) {
        store.requireSubmissions();
        if (!store.isAdmin(actor) && !store.permissions(actor).contains(StickerModeration.PUBLISH)) {
            throw BusinessException.forbidden("缺少官方套装维护权限");
        }
        Pack pack = store.pack(id, true);
        if ("COMMUNITY".equals(pack.source())) throw BusinessException.forbidden("社区作品由创作者修订");
        store.checkRevision(pack, revision);
        Version version = store.latest(id);
        if ("DRAFT".equals(version.state()) && Objects.equals(pack.ownerId(), actor)) return work(pack, version);
        if (!"CHANGES".equals(version.state()) && (!"APPROVED".equals(version.state()) ||
                !Objects.equals(pack.currentVersionId(), version.id()))) {
            throw new BusinessException(409, "已有版本在编辑或审核中");
        }
        store.db.update("UPDATE sticker_pack SET owner_id=? WHERE id=?", actor, id);
        return copyRevision(actor, id, version);
    }

    private Work copyRevision(long user, long id, Version original) {
        long next = store.insert("""
                INSERT INTO sticker_pack_version(pack_id,version_no,title,description,category,author,rights_kind,
                  license_text,rights_accepted,proof_asset_id,cover_position,review_state,decision_note)
                SELECT pack_id,version_no+1,title,description,category,author,rights_kind,license_text,rights_accepted,
                  proof_asset_id,cover_position,'DRAFT',decision_note FROM sticker_pack_version WHERE id=?
                """, original.id());
        store.db.update("""
                INSERT INTO sticker_item(version_id,asset_id,position,label)
                SELECT ?,asset_id,position,label FROM sticker_item WHERE version_id=?
                """, next, original.id());
        store.audit(user, id, next, "REVISE", original.state(), "DRAFT", "", null);
        store.touch(id);
        return work(store.pack(id, false), store.version(next));
    }

    @Transactional
    public Work submit(long user, long id, long revision) {
        store.requireSubmissions();
        Pack pack = owned(user, id, true);
        store.checkRevision(pack, revision);
        Version version = store.latest(id);
        if (!"DRAFT".equals(version.state())) throw new BusinessException(409, "该作品已提交或需先修订");
        validateReady(version);
        if ("OPEN_SOURCE".equals(pack.source()) && !"OPEN_SOURCE".equals(version.rightsKind())) {
            throw BusinessException.badRequest("开源套装须使用开源许可声明");
        }
        store.db.update("UPDATE sticker_pack_version SET review_state='PENDING', decision_note='', submitted_at=NOW(6) WHERE id=?", version.id());
        store.audit(user, id, version.id(), "SUBMIT", "DRAFT", "PENDING", "", null);
        store.touch(id);
        notifyOwner(pack, "投稿已收到", version.title() + " 已进入审核队列");
        return work(store.pack(id, false), store.version(version.id()));
    }

    @Transactional
    public Work withdraw(long user, long id, long revision) {
        store.requireEnabled();
        Pack pack = owned(user, id, true);
        store.checkRevision(pack, revision);
        Version version = store.latest(id);
        if (!"PENDING".equals(version.state())) throw new BusinessException(409, "仅待审核作品可撤回");
        store.db.update("UPDATE sticker_pack_version SET review_state='DRAFT' WHERE id=?", version.id());
        store.audit(user, id, version.id(), "WITHDRAW", "PENDING", "DRAFT", "", null);
        store.touch(id);
        return work(store.pack(id, false), store.version(version.id()));
    }

    @Transactional(readOnly = true)
    public byte[] previewAsset(long user, long packId, long asset, boolean thumbnail) {
        Work work = detail(user, packId);
        if (work.items().stream().noneMatch(item -> item.assetId() == asset) && !Objects.equals(work.version().proofAssetId(), asset)) {
            throw BusinessException.forbidden("素材不属于该作品");
        }
        return media.image(asset, thumbnail);
    }

    void validateReady(Version version) {
        text(version.title(), 2, 24, "名称");
        text(version.description(), 1, 120, "介绍");
        text(version.author(), 1, 24, "署名");
        if (!version.rights()) throw BusinessException.badRequest("请确认公开传播权利");
        if (!"ORIGINAL".equals(version.rightsKind())) text(version.license(), 1, 300, "来源与许可");
        if ("LICENSED".equals(version.rightsKind()) && version.proofAssetId() == null) throw BusinessException.badRequest("请上传授权凭证");
        if (version.proofAssetId() != null && media.asset(version.proofAssetId(), true).blocked()) {
            throw BusinessException.badRequest("授权凭证不可用");
        }
        List<Item> items = store.items(version.id());
        var assets = items.stream().map(Item::assetId).distinct().sorted().toList();
        if (items.size() < 8 || items.size() > 24 || version.coverPosition() >= items.size()) {
            throw BusinessException.badRequest("请上传 8–24 张贴纸并选择封面");
        }
        for (long asset : assets) if (media.asset(asset, true).blocked()) throw BusinessException.badRequest("作品含有不可用贴纸");
        for (Item item : items) text(item.label(), 1, 16, "贴纸名称");
    }

    void notifyOwner(Pack pack, String title, String note) {
        if (pack.ownerId() != null) notifications.sendNotification(pack.ownerId(), "STICKER", title, note, pack.id());
    }

    private Pack owned(long user, long packId, boolean lock) {
        Pack pack = store.pack(packId, lock);
        if (!Objects.equals(pack.ownerId(), user)) throw BusinessException.forbidden("只能操作自己的作品");
        if (lock && !"COMMUNITY".equals(pack.source()) && !store.isAdmin(user) && !store.permissions(user).contains(StickerModeration.PUBLISH)) {
            throw BusinessException.forbidden("缺少官方套装维护权限");
        }
        return pack;
    }
    private Work work(Pack pack, Version version) { return new Work(pack, version, store.items(version.id())); }
    private void replaceItems(long version, List<ItemInput> items) {
        store.db.update("DELETE FROM sticker_item WHERE version_id=?", version);
        store.db.batchUpdate("INSERT INTO sticker_item(version_id,asset_id,position,label) VALUES (?,?,?,?)",
                IntStream.range(0, items.size()).mapToObj(i -> new Object[]{version, items.get(i).assetId(), i, items.get(i).label()}).toList());
    }
}
