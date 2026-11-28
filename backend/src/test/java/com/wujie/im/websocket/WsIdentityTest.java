package com.wujie.im.websocket;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.socket.*;
import com.wujie.im.service.*;
import java.util.HashMap;
import static org.mockito.Mockito.*;
class WsIdentityTest {
 @Test void unauthenticatedWritesAreRejected() throws Exception {
  WsHandler handler = new WsHandler();
  MessageService messages = mock(MessageService.class);
  ReflectionTestUtils.setField(handler,"messageService",messages);
  WebSocketSession session = mock(WebSocketSession.class);
  when(session.getAttributes()).thenReturn(new HashMap<>());
  handler.handleMessage(session,new TextMessage("{\"type\":\"recall_message\",\"userId\":99,\"messageId\":3}"));
  verifyNoInteractions(messages);
  verify(session).sendMessage(any(TextMessage.class));
 }
 @Test void recallUsesSessionIdentity() throws Exception {
  WsHandler handler = new WsHandler();
  MessageService messages = mock(MessageService.class);
  ReflectionTestUtils.setField(handler,"messageService",messages);
  WebSocketSession session = mock(WebSocketSession.class);
  var attributes = new HashMap<String,Object>(); attributes.put("userId",1L);
  when(session.getAttributes()).thenReturn(attributes);
  handler.handleMessage(session,new TextMessage("{\"type\":\"recall_message\",\"userId\":99,\"messageId\":3}"));
  verify(messages).recallMessage(1L,3L);
 }
}
