package com.wujie.im.service;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import com.wujie.im.entity.*;
import com.wujie.im.mapper.*;
import com.wujie.im.exception.BusinessException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class RobotAccessTest {
 @Test void ownerAndAdminCanManageButOtherUsersCannot() {
  RobotService service = new RobotService();
  RobotMapper robots = mock(RobotMapper.class);
  UserMapper users = mock(UserMapper.class);
  ReflectionTestUtils.setField(service,"robotMapper",robots);
  ReflectionTestUtils.setField(service,"userMapper",users);
  Robot robot = new Robot(); robot.setOwnerId(1L);
  when(robots.selectById(10L)).thenReturn(robot);
  User user = new User(); user.setRole("USER");
  when(users.selectById(1L)).thenReturn(user);
  when(users.selectById(2L)).thenReturn(user);
  assertSame(robot,service.requireOwnerOrAdmin(1L,10L));
  assertThrows(BusinessException.class,()->service.requireOwnerOrAdmin(2L,10L));
  User admin = new User(); admin.setRole("ADMIN");
  when(users.selectById(3L)).thenReturn(admin);
  assertSame(robot,service.requireOwnerOrAdmin(3L,10L));
 }
}
