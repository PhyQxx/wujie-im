package com.wujie.im.service;

import org.junit.jupiter.api.Test;
import com.wujie.im.common.Constants;
import static org.junit.jupiter.api.Assertions.*;

class ChannelStreamTest {
    @Test
    void streamResolution() {
        assertEquals(Constants.STREAM_DISCUSSION, MessageService.resolveStream(Constants.CONV_CHANNEL, null));
        assertEquals(Constants.STREAM_BROADCAST, MessageService.resolveStream(Constants.CONV_CHANNEL, "BROADCAST"));
        assertEquals(Constants.STREAM_DISCUSSION, MessageService.resolveStream(Constants.CONV_CHANNEL, "INVALID"));
        assertEquals(Constants.STREAM_DEFAULT, MessageService.resolveStream("GROUP", null));
        assertEquals(Constants.STREAM_DEFAULT, MessageService.resolveStream("SINGLE", "BROADCAST"));
    }

    @Test
    void broadcastRejectsReply() {
        assertTrue(MessageService.isBroadcastForbiddenReply(Constants.STREAM_BROADCAST, 123L));
        assertFalse(MessageService.isBroadcastForbiddenReply(Constants.STREAM_BROADCAST, null));
        assertFalse(MessageService.isBroadcastForbiddenReply(Constants.STREAM_DISCUSSION, 123L));
    }
}
