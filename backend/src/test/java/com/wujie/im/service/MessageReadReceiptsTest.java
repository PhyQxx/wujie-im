package com.wujie.im.service;

import com.wujie.im.dto.ReadWatermark;
import com.wujie.im.entity.Conversation;
import com.wujie.im.entity.Message;
import com.wujie.im.entity.MessageRead;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.mapper.ConversationMapper;
import com.wujie.im.mapper.GroupMemberMapper;
import com.wujie.im.mapper.MessageMapper;
import com.wujie.im.mapper.MessageReadMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MessageReadReceiptsTest {
    private MessageService service;
    private ConversationMapper conversations;
    private MessageMapper messages;
    private GroupMemberMapper members;
    private MessageReadMapper messageReads;

    @BeforeEach void setup() {
        service = new MessageService();
        conversations = mock(ConversationMapper.class);
        messages = mock(MessageMapper.class);
        members = mock(GroupMemberMapper.class);
        messageReads = mock(MessageReadMapper.class);
        ConversationService conversationService = new ConversationService();
        ReflectionTestUtils.setField(conversationService, "conversationMapper", conversations);
        ReflectionTestUtils.setField(conversationService, "groupMemberMapper", members);
        ReflectionTestUtils.setField(service, "messageMapper", messages);
        ReflectionTestUtils.setField(service, "messageReadMapper", messageReads);
        ReflectionTestUtils.setField(service, "conversationMapper", conversations);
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

    @Test void pushesReadReceiptToPeerWhenOwnWatermarkAdvances() {
        Conversation conv = conversation("SINGLE");
        com.wujie.im.websocket.WsHandler ws = mock(com.wujie.im.websocket.WsHandler.class);
        ReflectionTestUtils.setField(service, "wsHandler", ws);
        when(conversations.selectOne(any())).thenReturn(conv);
        when(conversations.selectList(any())).thenReturn(List.of(peerRow()));
        when(messageReads.selectOne(any())).thenReturn(null);
        when(messages.countUnread(10L)).thenReturn(0);
        Message mine = message(9L, 1L);
        mine.setConversationId(10L);
        when(messages.selectById(9L)).thenReturn(mine);

        service.markAsRead(1L, 10L, 9L);

        verify(ws).sendToUser(eq(100L), anyString());
        verify(ws, never()).sendToUser(eq(1L), anyString());
    }

    @Test void keepsNotifyingMessageSenderForGroupWatermark() {
        Conversation conv = conversation("GROUP");
        when(members.selectCount(any())).thenReturn(1L);
        com.wujie.im.websocket.WsHandler ws = mock(com.wujie.im.websocket.WsHandler.class);
        ReflectionTestUtils.setField(service, "wsHandler", ws);
        when(conversations.selectOne(any())).thenReturn(conv);
        when(messageReads.selectOne(any())).thenReturn(null);
        when(messages.countUnread(10L)).thenReturn(0);
        Message fromPeer = message(9L, 100L);
        fromPeer.setConversationId(11L);
        Conversation groupSourceRow = new Conversation();
        groupSourceRow.setId(11L); groupSourceRow.setUserId(100L); groupSourceRow.setType("GROUP"); groupSourceRow.setTypeId(100L);
        when(conversations.selectById(11L)).thenReturn(groupSourceRow);
        when(messages.selectById(9L)).thenReturn(fromPeer);

        service.markAsRead(1L, 10L, 9L);

        verify(ws).sendToUser(eq(100L), anyString());
    }

    @Test void derivesReadStatusFromPeerWatermark() {
        conversation("SINGLE");
        Message earlier = message(5L, 1L);
        Message fromPeer = message(7L, 100L);
        Message later = message(9L, 1L);
        when(messages.selectList(any())).thenReturn(new ArrayList<>(List.of(later, fromPeer, earlier)));
        when(conversations.selectList(any())).thenReturn(List.of(peerRow()));
        when(messageReads.selectOne(any())).thenReturn(peerRead(8L));

        List<Message> result = service.getVisibleHistory(conversation("SINGLE"), List.of(10L), null, 50, null);
        assertEquals("READ", statusOf(result, 5L));
        assertEquals("SENT", statusOf(result, 7L));
        assertEquals("SENT", statusOf(result, 9L));
    }

    @Test void keepsSentStatusWithoutPeerWatermark() {
        conversation("SINGLE");
        Message mine = message(5L, 1L);
        when(messages.selectList(any())).thenReturn(new ArrayList<>(List.of(mine)));
        when(conversations.selectList(any())).thenReturn(List.of(peerRow()));
        when(messageReads.selectOne(any())).thenReturn(null);

        List<Message> result = service.getVisibleHistory(conversation("SINGLE"), List.of(10L), null, 50, null);
        assertEquals("SENT", statusOf(result, 5L));
    }

    private Message message(long id, long senderId) {
        Message m = new Message();
        m.setId(id); m.setSenderId(senderId); m.setStatus("SENT"); m.setRecall(0);
        return m;
    }

    private Conversation peerRow() {
        Conversation peer = new Conversation();
        peer.setId(20L); peer.setUserId(100L); peer.setType("SINGLE"); peer.setTypeId(1L);
        return peer;
    }

    private MessageRead peerRead(long lastReadId) {
        MessageRead read = new MessageRead();
        read.setUserId(100L); read.setConversationId(20L); read.setStream("DEFAULT"); read.setLastReadId(lastReadId);
        return read;
    }

    private String statusOf(List<Message> list, long id) {
        return list.stream().filter(m -> m.getId() == id).findFirst().orElseThrow().getStatus();
    }
}
