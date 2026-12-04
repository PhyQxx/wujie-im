package com.wujie.im.service;

import com.wujie.im.dto.ReadWatermark;
import com.wujie.im.entity.Conversation;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.mapper.ConversationMapper;
import com.wujie.im.mapper.GroupMemberMapper;
import com.wujie.im.mapper.MessageMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MessageReadReceiptsTest {
    private MessageService service;
    private ConversationMapper conversations;
    private MessageMapper messages;
    private GroupMemberMapper members;

    @BeforeEach void setup() {
        service = new MessageService();
        conversations = mock(ConversationMapper.class);
        messages = mock(MessageMapper.class);
        members = mock(GroupMemberMapper.class);
        ConversationService conversationService = new ConversationService();
        ReflectionTestUtils.setField(conversationService, "conversationMapper", conversations);
        ReflectionTestUtils.setField(conversationService, "groupMemberMapper", members);
        ReflectionTestUtils.setField(service, "messageMapper", messages);
        ReflectionTestUtils.setField(service, "conversationService", conversationService);
    }

    private Conversation conversation(String type) {
        Conversation c = new Conversation();
        c.setId(10L); c.setUserId(1L); c.setType(type); c.setTypeId(100L);
        when(conversations.selectById(10L)).thenReturn(c);
        return c;
    }

    @Test void rejectsMissingConversation() {
        assertThrows(BusinessException.class, () -> service.getGroupReadWatermarks(1L, 10L));
    }

    @Test void rejectsAnotherUsersConversation() {
        conversation("GROUP");
        assertEquals(403, assertThrows(BusinessException.class,
                () -> service.getGroupReadWatermarks(2L, 10L)).getCode());
    }

    @Test void rejectsFormerGroupMember() {
        conversation("GROUP");
        when(members.selectCount(any())).thenReturn(0L);
        assertThrows(BusinessException.class, () -> service.getGroupReadWatermarks(1L, 10L));
    }

    @Test void rejectsNonGroupConversation() {
        conversation("SINGLE");
        assertEquals(400, assertThrows(BusinessException.class,
                () -> service.getGroupReadWatermarks(1L, 10L)).getCode());
    }

    @Test void returnsMemberWatermarksForCurrentGroupMember() {
        conversation("GROUP");
        when(members.selectCount(any())).thenReturn(1L);
        List<ReadWatermark> rows = List.of(watermark(2L, "Alice", 60L), watermark(3L, "Bob", 10L));
        when(messages.selectGroupReadWatermarks(100L)).thenReturn(rows);
        assertSame(rows, service.getGroupReadWatermarks(1L, 10L));
    }

    private ReadWatermark watermark(long userId, String nickname, long lastReadId) {
        ReadWatermark wm = new ReadWatermark();
        wm.setUserId(userId);
        wm.setNickname(nickname);
        wm.setLastReadId(lastReadId);
        return wm;
    }
}
