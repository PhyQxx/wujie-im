package com.wujie.im.service;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ChannelRobotTriggerTest {
    @Test
    void robotRespondsByResponseMode() {
        assertTrue(RobotMessageHandler.shouldRespond("IMMEDIATE", false));
        assertTrue(RobotMessageHandler.shouldRespond(null, false));
        assertTrue(RobotMessageHandler.shouldRespond("MENTION", true));
        assertFalse(RobotMessageHandler.shouldRespond("MENTION", false));
        assertFalse(RobotMessageHandler.shouldRespond("DELAYED", true));
    }

    @Test
    void joinSystemMessageNamesTheJoiner() {
        assertEquals("alice 加入了频道", ChannelService.joinSystemMessage(42L, "alice"));
        assertEquals("用户42 加入了频道", ChannelService.joinSystemMessage(42L, null));
    }
}
