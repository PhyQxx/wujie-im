package com.wujie.im.service;

import com.wujie.im.entity.Conversation;
import com.wujie.im.entity.Message;
import com.wujie.im.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.redisson.api.RMap;
import org.redisson.api.RMapCache;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class PersonalChatStateService {
    private final RedissonClient redis;
    private final ConversationService conversations;
    private final MessageService messages;

    public enum Operation { PREFERENCE, SAVE, DONE, REMOVE }
    public record Change(String id, Operation operation, Long conversationId, Long messageId, boolean todo,
                         Boolean done, Map<String, Object> preferences, boolean initial) {}
    public record SavedEntry(Long conversationId, Long messageId, boolean todo, boolean done, boolean removed,
                             LocalDateTime savedAt) {}
    public record MessagePreview(Long id, String content, LocalDateTime createTime) {}
    public record SavedMessage(String key, Long conversationId, boolean todo, boolean done, MessagePreview message) {}
    public record Snapshot(Map<Long, Map<String, Object>> preferences, List<SavedMessage> saved) {}

    public Snapshot sync(Long userId, List<Change> changes) {
        if (changes == null || changes.size() > 50) throw BusinessException.badRequest("每次最多同步 50 项变更");
        RMap<String, Object> preferences = redis.getMap("im:chat-state:preferences:" + userId);
        RMap<String, SavedEntry> saved = redis.getMap("im:chat-state:saved:" + userId);
        Map<Long, Conversation> accessible = new HashMap<>();
        if (!changes.isEmpty()) applyChanges(userId, changes, preferences, saved, accessible);
        Map<Long, Map<String, Object>> current = new LinkedHashMap<>();
        preferences.readAllMap().forEach((key, value) -> {
            int colon = key.indexOf(':');
            long id = Long.parseLong(key.substring(0, colon));
            if (accessible.computeIfAbsent(id, item -> access(userId, item)) != null) {
                current.computeIfAbsent(id, item -> new HashMap<>()).put(key.substring(colon + 1), value);
            }
        });
        List<SavedMessage> items = new ArrayList<>();
        saved.readAllMap().entrySet().stream()
                .filter(item -> !item.getValue().removed())
                .sorted(Map.Entry.comparingByValue(Comparator.comparing(SavedEntry::savedAt).reversed()))
                .forEach(item -> {
                    SavedEntry entry = item.getValue();
                    Conversation conversation = accessible.computeIfAbsent(entry.conversationId(), id -> access(userId, id));
                    Message message = visibleMessage(conversation, entry.messageId());
                    if (message == null) return;
                    String content = message.getContent();
                    if (content != null && content.length() > 1000) content = content.substring(0, 1000) + "…";
                    items.add(new SavedMessage(item.getKey(), entry.conversationId(), entry.todo(), entry.done(),
                            new MessagePreview(entry.messageId(), content, message.getCreateTime())));
                });
        return new Snapshot(current, items);
    }

    private void applyChanges(Long userId, List<Change> changes, RMap<String, Object> preferences,
                              RMap<String, SavedEntry> saved, Map<Long, Conversation> accessible) {
        var lock = redis.getLock("im:chat-state:lock:" + userId);
        lock.lock();
        try {
            RMapCache<String, Boolean> applied = redis.getMapCache("im:chat-state:applied:" + userId);
            for (Change change : changes) {
                if (change == null || change.operation() == null || change.conversationId() == null ||
                        change.id() == null || change.id().isBlank() || change.id().length() > 100) continue;
                if (applied.containsKey(change.id())) continue;
                Conversation conversation = accessible.computeIfAbsent(change.conversationId(), id -> access(userId, id));
                if (change.operation() == Operation.PREFERENCE) {
                    if (conversation != null) savePreferences(preferences, change);
                } else if (change.messageId() != null) {
                    changeSaved(saved, conversation, change);
                }
                applied.fastPut(change.id(), true, 7, TimeUnit.DAYS);
            }
        } finally {
            lock.unlock();
        }
    }

    private void savePreferences(RMap<String, Object> stored, Change change) {
        if (change.preferences() == null) return;
        change.preferences().forEach((field, value) -> {
            boolean valid = switch (field) {
                case "pinned", "muted" -> value instanceof Boolean;
                case "draft" -> value instanceof String text && text.length() <= 32000;
                default -> false;
            };
            if (!valid) return;
            String key = change.conversationId() + ":" + field;
            if (change.initial()) stored.fastPutIfAbsent(key, value);
            else stored.fastPut(key, value);
        });
    }

    private void changeSaved(RMap<String, SavedEntry> stored, Conversation conversation, Change change) {
        String key = change.conversationId() + ":" + change.messageId() + ":" + change.todo();
        if (change.operation() == Operation.SAVE && visibleMessage(conversation, change.messageId()) == null) return;
        if (change.operation() == Operation.DONE && (!change.todo() || change.done() == null || conversation == null)) return;
        if (change.initial() && change.operation() != Operation.SAVE) return;

        SavedEntry previous = stored.get(key);
        switch (change.operation()) {
            case SAVE -> {
                // Retain removed entries so a second device cannot restore them during legacy import.
                if (previous != null && (change.initial() || !previous.removed())) return;
                stored.fastPut(key, new SavedEntry(change.conversationId(), change.messageId(), change.todo(),
                        change.initial() && change.todo() && Boolean.TRUE.equals(change.done()), false, LocalDateTime.now()));
            }
            case DONE -> {
                if (previous == null || previous.removed() || previous.done() == change.done()) return;
                stored.fastPut(key, new SavedEntry(previous.conversationId(), previous.messageId(), true,
                        change.done(), false, previous.savedAt()));
            }
            case REMOVE -> {
                if (previous == null || previous.removed()) return;
                stored.fastPut(key, new SavedEntry(previous.conversationId(), previous.messageId(), previous.todo(),
                        false, true, previous.savedAt()));
            }
            default -> { }
        }
    }

    private Conversation access(Long userId, Long conversationId) {
        try {
            return conversations.requireAccess(userId, conversationId);
        } catch (BusinessException error) {
            if (error.getCode() != 403) throw error;
            return null;
        }
    }

    private Message visibleMessage(Conversation conversation, Long messageId) {
        if (conversation == null) return null;
        try {
            Message message = messages.requireMessageInConversation(conversation, messageId);
            return Integer.valueOf(1).equals(message.getRecall()) ? null : message;
        } catch (BusinessException error) {
            if (error.getCode() != 403) throw error;
            return null;
        }
    }
}
