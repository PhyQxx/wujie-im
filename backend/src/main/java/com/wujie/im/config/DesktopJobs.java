package com.wujie.im.config;

import com.wujie.im.service.DesktopAttachmentService;
import com.wujie.im.service.DesktopWorkflowService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name="wujie.desktop.enabled", havingValue="true")
public class DesktopJobs {
    private final DesktopAttachmentService attachments;
    private final DesktopWorkflowService workflows;

    @Scheduled(initialDelay=1000, fixedDelay=2000)
    public void backfill() { attachments.backfill(); }

    @Scheduled(initialDelay=30000, fixedDelay=60000)
    public void cleanup() { attachments.cleanExpired(); }

    @Scheduled(initialDelay=2000, fixedDelay=10000)
    public void reminders() { workflows.triggerReminders(); }
}
