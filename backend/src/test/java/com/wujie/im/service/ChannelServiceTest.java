package com.wujie.im.service;

import org.junit.jupiter.api.Test;
import com.wujie.im.common.Constants;
import com.wujie.im.entity.ChannelMember;
import com.wujie.im.exception.BusinessException;
import static org.junit.jupiter.api.Assertions.*;

class ChannelServiceTest {
    @Test
    void decideJoinActionMatrix() {
        assertEquals("ALREADY", ChannelService.decideJoinAction("PUBLIC", 0, true, false));
        assertEquals("JOIN", ChannelService.decideJoinAction("PUBLIC", 0, false, false));
        assertEquals("REQUEST", ChannelService.decideJoinAction("PUBLIC", 1, false, false));
        assertEquals("ALREADY", ChannelService.decideJoinAction("PUBLIC", 1, true, false));
        assertEquals("PRIVATE_LOCKED", ChannelService.decideJoinAction("PRIVATE", 0, false, false));
        assertEquals("PENDING", ChannelService.decideJoinAction("PUBLIC", 1, false, true));
    }

    @Test
    void broadcastRequiresAdminRole() {
        assertTrue(ChannelService.canBroadcast(member(Constants.ROLE_OWNER)));
        assertTrue(ChannelService.canBroadcast(member(Constants.ROLE_ADMIN)));
        assertFalse(ChannelService.canBroadcast(member(Constants.ROLE_MEMBER)));
        assertFalse(ChannelService.canBroadcast(null));
    }

    @Test
    void adminsCannotModerateHigherRoles() {
        assertThrows(BusinessException.class, () -> ChannelService.requireHigherRole(member("ADMIN"), member("OWNER")));
        assertThrows(BusinessException.class, () -> ChannelService.requireHigherRole(member("ADMIN"), member("ADMIN")));
        assertDoesNotThrow(() -> ChannelService.requireHigherRole(member("ADMIN"), member("MEMBER")));
        assertThrows(BusinessException.class, () -> ChannelService.requireHigherRole(member("OWNER"), member("OWNER")));
        assertDoesNotThrow(() -> ChannelService.requireHigherRole(member("OWNER"), member("MEMBER")));
    }

    private ChannelMember member(String role) {
        var m = new ChannelMember();
        m.setRole(role);
        return m;
    }
}
