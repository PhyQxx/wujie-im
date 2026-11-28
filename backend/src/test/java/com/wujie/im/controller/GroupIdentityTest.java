package com.wujie.im.controller;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import com.wujie.im.service.GroupService;
import static org.mockito.Mockito.*;
class GroupIdentityTest {
 @Test void forgedOperatorIsIgnored() {
  var service = mock(GroupService.class);
  var controller = new GroupController();
  ReflectionTestUtils.setField(controller,"groupService",service);
  var request = new MockHttpServletRequest(); request.setAttribute("userId",2L);
  controller.muteGroup(10L,true,1L,request);
  verify(service).muteGroup(10L,true,2L);
 }
 @Test void cannotLeaveOnBehalfOfAnotherUser() {
  var service = mock(GroupService.class);
  var controller = new GroupController();
  ReflectionTestUtils.setField(controller,"groupService",service);
  var request = new MockHttpServletRequest(); request.setAttribute("userId",2L);
  controller.leaveGroup(10L,1L,request);
  verify(service).leaveGroup(10L,2L);
 }
}
