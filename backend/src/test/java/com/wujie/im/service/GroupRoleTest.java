package com.wujie.im.service;
import org.junit.jupiter.api.Test;
import com.wujie.im.entity.GroupMember;
import com.wujie.im.exception.BusinessException;
import static org.junit.jupiter.api.Assertions.*;
class GroupRoleTest {
 private GroupMember role(String role) { var member = new GroupMember();member.setRole(role);return member; }
 @Test void adminsCannotModerateOwnersOrOtherAdmins() {
  var service = new GroupService();
  assertThrows(BusinessException.class,()->service.requireHigherRole(role("ADMIN"),role("OWNER")));
  assertThrows(BusinessException.class,()->service.requireHigherRole(role("ADMIN"),role("ADMIN")));
  assertDoesNotThrow(()->service.requireHigherRole(role("ADMIN"),role("MEMBER")));
 }
 @Test void ownersCannotDemoteThemselves() {
  var service = new GroupService();
  assertThrows(BusinessException.class,()->service.requireHigherRole(role("OWNER"),role("OWNER")));
  assertDoesNotThrow(()->service.requireHigherRole(role("OWNER"),role("ADMIN")));
 }
}
