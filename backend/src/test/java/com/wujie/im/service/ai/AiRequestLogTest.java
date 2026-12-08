package com.wujie.im.service.ai;

import com.wujie.im.entity.AiConfig;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.service.growth.AiCreditRequests.Kind;
import com.wujie.im.service.growth.AiCreditRequests.State;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class AiRequestLogTest {

    private static AiConfig config() {
        var config = new AiConfig();
        config.setId(7L);
        config.setProvider("GLM");
        config.setModel("glm-4");
        config.setSystemPrompt("你是可乐");
        return config;
    }

    @Test void truncatesToExactlyFourThousandCharacters() {
        String exact = "字".repeat(AiRequestLogService.MAX_TEXT);
        assertEquals(exact, AiRequestLogService.truncate(exact));
        assertEquals(AiRequestLogService.MAX_TEXT, AiRequestLogService.truncate(exact + "多").length());
        assertNull(AiRequestLogService.truncate(null));
        assertEquals("短文本", AiRequestLogService.truncate("短文本"));
    }

    @Test void truncationKeepsSurrogatePairsIntact() {
        String emoji = "😀";
        String text = "a".repeat(AiRequestLogService.MAX_TEXT - 1) + emoji;
        String truncated = AiRequestLogService.truncate(text);
        assertEquals(AiRequestLogService.MAX_TEXT - 1, truncated.length());
        assertFalse(Character.isHighSurrogate(truncated.charAt(truncated.length() - 1)));
    }

    @Test void runtimeLogReplyIsSingleLineAndTruncated() {
        assertEquals("—", AiRequestLogService.logReply(null));
        assertEquals("—", AiRequestLogService.logReply("   "));
        assertEquals("你好呀", AiRequestLogService.logReply("你好呀"));
        assertEquals("第一行\\n第二行", AiRequestLogService.logReply("第一行\n第二行"));
        assertFalse(AiRequestLogService.logReply("a\r\nb\nc").contains("\n"));

        String long200 = "字".repeat(AiRequestLogService.LOG_REPLY_MAX);
        assertEquals(long200, AiRequestLogService.logReply(long200));
        String truncated = AiRequestLogService.logReply(long200 + "多");
        assertTrue(truncated.startsWith(long200));
        assertTrue(truncated.endsWith("…(共" + (AiRequestLogService.LOG_REPLY_MAX + 1) + "字)"));
    }

    @Test void recordsEveryFieldInInsertOrder() {
        var db = mock(JdbcTemplate.class);
        var service = new AiRequestLogService(db);
        String longReply = "回".repeat(AiRequestLogService.MAX_TEXT + 10);
        service.record(new AiRequestLogService.Entry(42L, "GROUP_CHAT", "robot:group:source", 99L, 7L, "GLM", "glm-4",
                "FAILED", "模型未返回内容", 1200L, 34L, 5, "系统提示词", "用户输入", longReply));

        var sql = ArgumentCaptor.forClass(String.class);
        var args = ArgumentCaptor.forClass(Object[].class);
        verify(db).update(sql.capture(), args.capture());
        assertTrue(sql.getValue().startsWith("INSERT INTO ai_request_log"));
        Object[] values = args.getValue();
        assertEquals(16, values.length);
        assertEquals(42L, values[1]);
        assertEquals("GROUP_CHAT", values[2]);
        assertEquals("robot:group:source", values[3]);
        assertEquals(99L, values[4]);
        assertEquals(7L, values[5]);
        assertEquals("GLM", values[6]);
        assertEquals("glm-4", values[7]);
        assertEquals("FAILED", values[8]);
        assertEquals("模型未返回内容", values[9]);
        assertEquals(1200L, values[10]);
        assertEquals(34L, values[11]);
        assertEquals(5, values[12]);
        assertEquals("系统提示词", values[13]);
        assertEquals("用户输入", values[14]);
        assertEquals(AiRequestLogService.MAX_TEXT, ((String) values[15]).length());
    }

    @Test void databaseFailureNeverEscapes() {
        var db = mock(JdbcTemplate.class);
        when(db.update(anyString(), any(Object[].class))).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("db down"));
        var service = new AiRequestLogService(db);
        assertDoesNotThrow(() -> service.record(new AiRequestLogService.Entry(1L, "PRIVATE_CHAT", "1", null, null,
                "GLM", "glm-4", "COMPLETED", null, 10L, 3L, 0, null, "你好", "你好呀")));
    }

    @Test void rejectsInvalidFilters() {
        var service = new AiRequestLogService(mock(JdbcTemplate.class));
        assertEquals(400, assertThrows(BusinessException.class,
                () -> service.list(1, 20, "UNKNOWN_KIND", null, null, null, null, null)).getCode());
        assertEquals(400, assertThrows(BusinessException.class,
                () -> service.list(1, 20, null, null, "RUNNING", null, null, null)).getCode());
        assertEquals(400, assertThrows(BusinessException.class,
                () -> service.list(1, 20, null, null, null, null, "2026-12-08", "2026-12-01")).getCode());
        assertEquals(400, assertThrows(BusinessException.class,
                () -> service.list(1, 20, null, null, null, null, "12-08", null)).getCode());
        assertEquals(400, assertThrows(BusinessException.class,
                () -> service.list(1, 20, null, null, null, 0L, null, null)).getCode());
    }

    @Test void billingRecordsCompletedCall() {
        var usage = mock(AiUsageService.class);
        var logs = mock(AiRequestLogService.class);
        var billing = new AiCallBilling(null, usage, logs);
        var context = AiCallBilling.Context.forClient(Kind.PRIVATE_CHAT, null, null, "1");
        var call = billing.start(42L, context, "你好", AiCallBilling.RequestSpec.of(config(), List.of("user:早", "assistant:早")));
        call.finish(State.COMPLETED, "你好呀", 12L);

        var entry = ArgumentCaptor.forClass(AiRequestLogService.Entry.class);
        verify(logs).record(entry.capture());
        assertEquals(42L, entry.getValue().userId());
        assertEquals("PRIVATE_CHAT", entry.getValue().kind());
        assertEquals("1", entry.getValue().inputScope());
        assertEquals(7L, entry.getValue().configId());
        assertEquals("GLM", entry.getValue().provider());
        assertEquals("glm-4", entry.getValue().model());
        assertEquals("你是可乐", entry.getValue().systemPrompt());
        assertEquals(2, entry.getValue().historySize());
        assertEquals("你好", entry.getValue().input());
        assertEquals("你好呀", entry.getValue().reply());
        assertEquals("COMPLETED", entry.getValue().status());
        assertEquals(12L, entry.getValue().tokens());
        assertNull(entry.getValue().error());
        assertTrue(entry.getValue().durationMs() >= 0);
    }

    @Test void billingCarriesFailureReason() {
        var logs = mock(AiRequestLogService.class);
        var billing = new AiCallBilling(null, mock(AiUsageService.class), logs);
        var context = AiCallBilling.Context.forClient(Kind.SUMMARY, null, null, "group:1");
        var call = billing.start(42L, context, "输入", AiCallBilling.RequestSpec.of(config(), List.of()));
        call.finish(State.TIMED_OUT, null, 0L, "模型连接失败或超时");

        var entry = ArgumentCaptor.forClass(AiRequestLogService.Entry.class);
        verify(logs).record(entry.capture());
        assertEquals("TIMED_OUT", entry.getValue().status());
        assertEquals("模型连接失败或超时", entry.getValue().error());
        assertNull(entry.getValue().reply());
    }

    @Test void stoppedCallIsRecordedAsStopped() {
        var logs = mock(AiRequestLogService.class);
        var billing = new AiCallBilling(null, mock(AiUsageService.class), logs);
        var call = billing.start(1L, AiCallBilling.Context.forClient(Kind.PRIVATE_CHAT, null, null, "1"), "问",
                AiCallBilling.RequestSpec.of(config(), List.of()));
        call.finish(State.STOPPED, "答（已停止生成）", 0L);

        var entry = ArgumentCaptor.forClass(AiRequestLogService.Entry.class);
        verify(logs).record(entry.capture());
        assertEquals("STOPPED", entry.getValue().status());
    }

    @Test void missingLogServiceKeepsStreamingFallbackUsable() {
        var billing = new AiCallBilling(null, mock(AiUsageService.class), null);
        var call = billing.start(1L, AiCallBilling.Context.forClient(Kind.PRIVATE_CHAT, null, null, "1"), "问",
                AiCallBilling.RequestSpec.EMPTY);
        assertDoesNotThrow(() -> call.finish(State.COMPLETED, "答", 1L));
        assertDoesNotThrow(() -> call.finish(State.FAILED, null, 0L, "boom"));
    }

    @Test void logServiceFailureDoesNotBreakCall() {
        var logs = mock(AiRequestLogService.class);
        doThrow(new IllegalStateException("boom")).when(logs).record(any());
        var billing = new AiCallBilling(null, mock(AiUsageService.class), logs);
        var call = billing.start(1L, AiCallBilling.Context.forClient(Kind.PRIVATE_CHAT, null, null, "1"), "问",
                AiCallBilling.RequestSpec.EMPTY);
        assertDoesNotThrow(() -> call.finish(State.COMPLETED, "答", 1L));
    }

    @Test void requestSpecFallsBackWhenConfigMissing() {
        var spec = AiCallBilling.RequestSpec.of(null, null);
        assertNull(spec.configId());
        assertEquals(0, spec.historySize());
    }
}
