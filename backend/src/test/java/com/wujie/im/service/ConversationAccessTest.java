package com.wujie.im.service;

import com.wujie.im.entity.Conversation;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.mapper.ConversationMapper;
import com.wujie.im.mapper.GroupMemberMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ConversationAccessTest {
    private ConversationService service;
    private ConversationMapper conversations;
    private GroupMemberMapper members;
    @BeforeEach void setup() {
        service = new ConversationService();
        conversations = mock(ConversationMapper.class);
        members = mock(GroupMemberMapper.class);
        ReflectionTestUtils.setField(service, "conversationMapper", conversations);
        ReflectionTestUtils.setField(service, "groupMemberMapper", members);
    }
    private Conversation conversation(String type) {
        Conversation c = new Conversation();
        c.setUserId(1L); c.setType(type); c.setTypeId(3L);
        when(conversations.selectById(10L)).thenReturn(c);
        return c;
    }
    @Test void rejectsAnotherUsersConversation() {
        conversation("SINGLE");
        assertEquals(403, assertThrows(BusinessException.class, () -> service.requireAccess(2L, 10L)).getCode());
    }
    @Test void allowsOwnersSingleConversation() {
        assertSame(conversation("SINGLE"), service.requireAccess(1L, 10L));
    }
    @Test void rejectsMissingConversation() {
        assertThrows(BusinessException.class, () -> service.requireAccess(1L, 10L));
    }
    @Test void rejectsFormerGroupMember() {
        conversation("GROUP");
        when(members.selectCount(any())).thenReturn(0L);
        assertThrows(BusinessException.class, () -> service.requireAccess(1L, 10L));
    }
    @Test void allowsCurrentGroupMember() {
        Conversation c = conversation("GROUP");
        when(members.selectCount(any())).thenReturn(1L);
        assertSame(c, service.requireAccess(1L, 10L));
    }
}
