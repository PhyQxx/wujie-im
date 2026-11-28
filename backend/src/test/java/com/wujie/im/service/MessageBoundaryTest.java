package com.wujie.im.service;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import com.wujie.im.mapper.*;
import com.wujie.im.entity.*;
import com.wujie.im.exception.BusinessException;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
class MessageBoundaryTest {
 private Conversation conv(String type,long owner,long target) {
  var c = new Conversation(); c.setType(type);c.setUserId(owner);c.setTypeId(target);return c;
 }
 @Test void permitsPeerHistoryButRejectsUnrelatedPrivateChat() {
  var service = new MessageService();var messages = mock(MessageMapper.class);var conversations = mock(ConversationMapper.class);
  ReflectionTestUtils.setField(service,"messageMapper",messages);ReflectionTestUtils.setField(service,"conversationMapper",conversations);
  var message = new Message();message.setConversationId(5L);when(messages.selectById(9L)).thenReturn(message);
  when(conversations.selectById(5L)).thenReturn(conv("SINGLE",2,1));
  assertSame(message,service.requireMessageInConversation(conv("SINGLE",1,2),9L));
  when(conversations.selectById(5L)).thenReturn(conv("SINGLE",2,3));
  assertThrows(BusinessException.class,()->service.requireMessageInConversation(conv("SINGLE",1,2),9L));
 }
 @Test void permitsSameGroupAcrossMemberConversationsButRejectsOtherGroups() {
  var service = new MessageService();var messages = mock(MessageMapper.class);var conversations = mock(ConversationMapper.class);
  ReflectionTestUtils.setField(service,"messageMapper",messages);ReflectionTestUtils.setField(service,"conversationMapper",conversations);
  var message = new Message();message.setConversationId(5L);when(messages.selectById(9L)).thenReturn(message);
  when(conversations.selectById(5L)).thenReturn(conv("GROUP",2,100));
  assertSame(message,service.requireMessageInConversation(conv("GROUP",1,100),9L));
  assertThrows(BusinessException.class,()->service.requireMessageInConversation(conv("GROUP",1,200),9L));
 }
}
