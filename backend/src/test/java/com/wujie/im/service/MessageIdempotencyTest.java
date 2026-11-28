package com.wujie.im.service;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import com.wujie.im.mapper.*;
import com.wujie.im.entity.*;
import com.wujie.im.exception.BusinessException;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
class MessageIdempotencyTest {
 @Test void duplicateReturnsOriginalWithoutInsertOrPush() {
  var service = new MessageService();var messages = mock(MessageMapper.class);var conversations = mock(ConversationMapper.class);var access = mock(ConversationService.class);
  ReflectionTestUtils.setField(service,"messageMapper",messages);ReflectionTestUtils.setField(service,"conversationMapper",conversations);ReflectionTestUtils.setField(service,"conversationService",access);
  var conv = new Conversation();conv.setType("SINGLE");when(access.requireAccess(1L,2L)).thenReturn(conv);
  var original = new Message();original.setId(3L);
  when(messages.findClientMessage(2L,1L,"unique")).thenReturn(original);
  assertSame(original,service.sendMessage(1L,2L,"hello","TEXT","{\"clientMsgId\":\"unique\"}",null));
  verify(messages,never()).insert(any(Message.class));
 }
 @Test void validatesMessageIdentifiers() {
  assertNull(MessageService.clientMessageId(null));
  assertEquals("abc",MessageService.clientMessageId("{\"clientMsgId\":\"abc\"}"));
  assertThrows(BusinessException.class,()->MessageService.clientMessageId("{\"clientMsgId\":\"\"}"));
 }
}
