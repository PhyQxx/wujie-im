package com.wujie.im.service.growth;

import com.wujie.im.exception.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;

@Component
public class GrowthSettings {
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final boolean enabled;
    private final String frontend;
    private Clock clock = Clock.systemUTC();

    public GrowthSettings(@Value("${wujie.growth.enabled:false}") boolean enabled,
                          @Value("${wujie.growth.frontend-uri}") String frontend) {
        this.enabled = enabled;
        this.frontend = frontend.replaceAll("/+$", "");
    }

    void useClock(Clock clock) { this.clock = clock; }
    public boolean enabled() { return enabled; }
    public LocalDateTime now() { return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC); }
    public LocalDate today() { return day(now()); }
    public static LocalDate day(LocalDateTime time) { return time.atOffset(ZoneOffset.UTC).atZoneSameInstant(ZONE).toLocalDate(); }
    public static LocalDate week(LocalDate date) { return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)); }
    public static LocalDateTime utcStart(LocalDate date) {
        return date.atStartOfDay(ZONE).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }
    public static String timestamp(LocalDateTime time) { return time == null ? null : time.toInstant(ZoneOffset.UTC).toString(); }
    public String shareUrl(String code) { return frontend + "/register?invite=" + code; }
    public void requireEnabled() {
        if (!enabled) throw new BusinessException(503, "邀请与 AI 余额暂未启用", "GROWTH_UNAVAILABLE");
    }
}
