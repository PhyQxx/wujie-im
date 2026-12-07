package com.wujie.im.service;

import com.wujie.im.common.Constants;
import com.wujie.im.dto.ReadCountRow;
import com.wujie.im.entity.Conversation;
import com.wujie.im.entity.Message;
import com.wujie.im.mapper.MessageMapper;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ChannelSystemMessageTest {

    @Test
    void systemContentTypeRecognizesCaseInsensitively() {
        assertTrue(MessageService.isSystemContentType("SYSTEM"));
        assertTrue(MessageService.isSystemContentType("system"));
        assertFalse(MessageService.isSystemContentType("TEXT"));
        assertFalse(MessageService.isSystemContentType(null));
    }

    @Test
    void resolvePushSenderNameOmitsMemberNameForSystemMessages() {
        Message systemMsg = new Message();
        systemMsg.setContentType("SYSTEM");
        AtomicBoolean invoked = new AtomicBoolean(false);

        String resolvedSystem = MessageService.resolvePushSenderName(systemMsg, () -> {
            invoked.set(true);
            return "频道主";
        });
        assertNull(resolvedSystem);
        assertFalse(invoked.get(), "系统消息不应查询或填充成员名称");

        Message textMsg = new Message();
        textMsg.setContentType("TEXT");
        String resolvedText = MessageService.resolvePushSenderName(textMsg, () -> {
            invoked.set(true);
            return "频道主";
        });
        assertEquals("频道主", resolvedText);
        assertTrue(invoked.get());
    }

    @Test
    void visibleBroadcastHistoryOmitsReadCountForSystemMessages() {
        MessageService service = new MessageService();
        MessageMapper messageMapper = mock(MessageMapper.class);
        ReactionService reactionService = mock(ReactionService.class);
        ReflectionTestUtils.setField(service, "messageMapper", messageMapper);
        ReflectionTestUtils.setField(service, "reactionService", reactionService);

        Message sys = new Message();
        sys.setId(10L);
        sys.setContentType(Constants.CONTENT_SYSTEM);
        sys.setContent("alice 加入了频道");
        sys.setStream(Constants.STREAM_BROADCAST);

        Message broadcast = new Message();
        broadcast.setId(11L);
        broadcast.setContentType("TEXT");
        broadcast.setContent("欢迎加入");
        broadcast.setStream(Constants.STREAM_BROADCAST);

        // loadHistory orders DESC then reverses, so return [11, 10]
        when(messageMapper.selectList(any())).thenReturn(new ArrayList<>(List.of(broadcast, sys)));
        when(reactionService.aggregateByMessage(anyList())).thenReturn(Map.of());

        ReadCountRow r10 = new ReadCountRow();
        r10.setMessageId(10L);
        r10.setReadCount(2);
        ReadCountRow r11 = new ReadCountRow();
        r11.setMessageId(11L);
        r11.setReadCount(3);
        when(messageMapper.selectBroadcastReadCounts(eq(77L), eq(10L), eq(11L))).thenReturn(List.of(r10, r11));

        Conversation conv = new Conversation();
        conv.setId(5L);
        conv.setType(Constants.CONV_CHANNEL);
        conv.setTypeId(77L);
        conv.setHistoryClearedThrough(0L);

        List<Message> history = service.getVisibleHistory(conv, List.of(5L), null, 30, Constants.STREAM_BROADCAST);
        assertEquals(2, history.size());
        assertNull(history.get(0).getReadCount(), "系统消息不返回已读人数");
        assertEquals(3, history.get(1).getReadCount(), "普通广播仍返回已读人数");
    }
}
