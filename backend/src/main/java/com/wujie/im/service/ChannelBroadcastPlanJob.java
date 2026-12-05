package com.wujie.im.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class ChannelBroadcastPlanJob {
    private final ChannelBroadcastPlanService plans;

    @Scheduled(initialDelay = 3000, fixedDelay = 3000)
    public void publish() {
        for (long[] plan : plans.due()) {
            try {
                plans.publishDue(plan[0], plan[1]);
            } catch (RuntimeException failure) {
                log.error("频道广播计划 {} 发布失败，将重试", plan[0], failure);
            }
        }
    }
}
