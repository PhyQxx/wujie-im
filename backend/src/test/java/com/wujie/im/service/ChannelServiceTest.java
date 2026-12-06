package com.wujie.im.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import com.wujie.im.common.Constants;
import com.wujie.im.entity.ChannelJoinRequest;
import com.wujie.im.entity.ChannelMember;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.mapper.ChannelJoinRequestMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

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

    @Test
    @SuppressWarnings("unchecked")
    void adminQueueListsOnlyPendingRequests() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), ChannelJoinRequest.class);
        var requests = mock(ChannelJoinRequestMapper.class);
        var service = new ChannelService();
        ReflectionTestUtils.setField(service, "channelJoinRequestMapper", requests);

        service.getJoinRequests(7L);

        var captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(requests).selectList((Wrapper<ChannelJoinRequest>) captor.capture());
        var query = (LambdaQueryWrapper<ChannelJoinRequest>) captor.getValue();
        assertTrue(query.getSqlSegment().contains("status = #{ew.paramNameValuePairs."), query.getSqlSegment());
        assertTrue(query.getParamNameValuePairs().values().contains(Constants.REQUEST_PENDING));
        assertTrue(query.getParamNameValuePairs().values().contains(7L));
    }

    private ChannelMember member(String role) {
        var m = new ChannelMember();
        m.setRole(role);
        return m;
    }
}
