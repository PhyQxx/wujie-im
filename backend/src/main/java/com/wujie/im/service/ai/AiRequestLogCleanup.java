package com.wujie.im.service.ai;

import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 每日清理超过保留期的 AI 请求日志。 */
@Slf4j
@Component
class AiRequestLogCleanup {
    private final AiRequestLogService logs;

    AiRequestLogCleanup(AiRequestLogService logs) {
        this.logs = logs;
    }

    @Scheduled(cron = "0 40 3 * * *", zone = "Asia/Shanghai")
    void purge() {
        try {
            logs.deleteOlderThan(AiRequestLogService.RETENTION_DAYS);
        } catch (RuntimeException e) {
            log.warn("Failed to purge AI request logs: {}", e.getClass().getSimpleName());
        }
    }
}
