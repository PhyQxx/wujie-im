package com.wujie.im.service.growth;

import com.wujie.im.service.RobotMessageHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

@Slf4j
@Component
class GrowthJobs {
    private final GrowthSettings settings;
    private final GrowthOutbox outbox;
    private final SignupReferrals referrals;
    private final RobotMessageHandler robots;
    private final AiCreditRequests ai;
    private final ExecutorService workers = Executors.newFixedThreadPool(4);
    private final Semaphore available = new Semaphore(4);

    GrowthJobs(GrowthSettings settings, GrowthOutbox outbox, SignupReferrals referrals, RobotMessageHandler robots,
               AiCreditRequests ai) {
        this.settings = settings;
        this.outbox = outbox;
        this.referrals = referrals;
        this.robots = robots;
        this.ai = ai;
    }

    @PreDestroy
    void shutdown() { workers.shutdown(); }

    @Scheduled(fixedDelay = 250)
    void consume() {
        if (!settings.enabled() || !available.tryAcquire()) return;
        try {
            workers.execute(() -> {
                try { process(outbox.lease()); }
                finally { available.release(); }
            });
        } catch (RuntimeException e) {
            available.release();
            log.warn("Unable to schedule growth worker", e);
        }
    }

    private void process(GrowthOutbox.Job job) {
        if (job == null) return;
        try {
            var p = job.payload();
            switch (job.type()) {
                case "VALID_AI_CHAT_COMPLETED", "INVITE_IDENTITY_VERIFIED" -> referrals.settle(p.path("userId").asLong());
                case "AI_MESSAGE_REQUESTED" -> robots.process(AiCreditRequests.Kind.valueOf(p.path("kind").asText()),
                        p.path("source").asLong(), p.path("robot").asLong(), p.path("group").asLong(),
                        p.path("mentioned").asBoolean(), p.path("requestKey").asText());
                default -> throw new IllegalArgumentException("Unsupported growth event");
            }
            outbox.done(job);
        } catch (RuntimeException e) {
            outbox.fail(job, e.getClass().getSimpleName());
            log.warn("Growth event {} {} failed (attempt {}): {}", job.id(), job.type(), job.attempts(), e.getClass().getSimpleName());
        }
    }

    @Scheduled(fixedDelay = 60000)
    void recover() {
        if (!settings.enabled()) return;
        ai.recover();
        ai.staleReservations().forEach(ai::refund);
    }
}
