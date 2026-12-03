package com.wujie.im.service.sticker;

import com.wujie.im.entity.Message;
import com.wujie.im.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import static com.wujie.im.service.sticker.StickerStore.first;

@Service
@RequiredArgsConstructor
public class StickerMessages {
    private final StickerStore store;
    private final StickerMedia media;

    public record Reference(long item, Long pack, Long version, long asset, String label) {
        public String description() { return "[贴纸] " + label; }
    }

    public Reference prepare(long user, Long id) {
        store.requireSending();
        if (id == null || id <= 0) throw BusinessException.badRequest("请选择贴纸");
        store.lockLibrary(user);
        var item = store.item(id, false);
        Long packId = null;
        if (item.versionId() == null) {
            if (!Objects.equals(item.ownerId(), user)) throw BusinessException.forbidden("仅本人可发送自用贴纸");
        } else {
            packId = store.version(item.versionId()).packId();
            var pack = store.pack(packId, true);
            if (!Set.of("LIVE", "UNLISTED").contains(pack.visibility()) || !Objects.equals(pack.currentVersionId(), item.versionId())
                    || !store.installedForWrite(user, packId)) throw BusinessException.forbidden("请先添加当前可用的表情套装");
        }
        var locked = store.item(id, true);
        if (locked.removed() || locked.blocked()) throw BusinessException.forbidden("该贴纸已不可发送");
        return new Reference(id, packId, item.versionId(), item.assetId(), item.label());
    }

    public void attach(long user, long message, int ordinal, Reference ref) {
        store.db.update("""
                INSERT INTO message_sticker(message_id,ordinal,item_id,pack_id,version_id,asset_id,label) VALUES (?,?,?,?,?,?,?)
                """, message, ordinal, ref.item(), ref.pack(), ref.version(), ref.asset(), ref.label());
        store.db.update("""
                INSERT INTO user_sticker_recent(user_id,item_id,used_at) VALUES (?,?,NOW(6))
                ON DUPLICATE KEY UPDATE used_at=NOW(6)
                """, user, ref.item());
        store.db.update("""
                DELETE FROM user_sticker_recent WHERE user_id=? AND item_id IN (
                  SELECT item_id FROM (SELECT item_id FROM user_sticker_recent WHERE user_id=?
                    ORDER BY used_at DESC,item_id DESC LIMIT 40,100000) excess)
                """, user, user);
    }

    public Reference reference(long message, int ordinal) {
        return first(store.db.query("""
                SELECT item_id,pack_id,version_id,asset_id,label FROM message_sticker WHERE message_id=? AND ordinal=?
                """, (r,i) -> new Reference(r.getLong(1),r.getObject(2,Long.class),r.getObject(3,Long.class),r.getLong(4),r.getString(5)),
                message, ordinal), "贴纸消息不存在");
    }

    @Transactional(readOnly = true)
    public byte[] historyImage(Message message, int ordinal) {
        if (Objects.equals(message.getRecall(), 1)) throw BusinessException.forbidden("消息已撤回");
        var ref = reference(message.getId(), ordinal);
        if (ref.pack() != null && "BLOCKED".equals(store.pack(ref.pack(), false).visibility())) {
            throw new BusinessException(404, "该贴纸暂不可显示");
        }
        return media.image(ref.asset(), false);
    }

    public Reference prepareForward(long user, Message visibleMessage) {
        var source = reference(visibleMessage.getId(), 0);
        if (source.pack() == null) throw BusinessException.forbidden("个人贴纸不可转发");
        return prepare(user, source.item());
    }
}
