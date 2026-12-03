package com.wujie.im.service.ai;

import com.wujie.im.exception.BusinessException;
import org.redisson.api.RFuture;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class AiUsageService {
    private static final ZoneId USAGE_ZONE = ZoneId.of("Asia/Shanghai");
    private static final int RETENTION_DAYS = 90;
    private static final Duration RETENTION = Duration.ofDays(RETENTION_DAYS);
    private static final String USAGE_PREFIX = "im:ai:usage:";
    private static final String REQUEST_SUFFIX = ":requests";
    private static final List<String> METRICS = List.of("requests", "success", "failures", "tokens", "millis");
    private static final int READ_BATCH_SIZE = 128;

    @Autowired
    private RedissonClient redis;
    @Value("${wujie.ai.daily-request-limit:200}")
    private long defaultLimit;

    private record UsageKey(LocalDate date, long userId) {
        String prefix() {
            return USAGE_PREFIX + date + ":" + userId + ":";
        }
    }

    private record ReportBucket(LocalDate date, Long userId) {}

    private static String limitKey(long userId) {
        return "im:ai:limit:" + userId;
    }

    public long limit(long userId) {
        return resolveLimit(redis.getBucket(limitKey(userId)).get());
    }

    private long resolveLimit(Object value) {
        return value instanceof Number number ? number.longValue() : defaultLimit;
    }

    public void setLimit(long userId, long limit) {
        if (limit < 0 || limit > 100000) throw BusinessException.badRequest("额度应为 0 到 100000");
        redis.getBucket(limitKey(userId)).set(limit);
    }

    public LocalDate reserve(long userId) {
        LocalDate date = LocalDate.now(USAGE_ZONE);
        var counter = redis.getAtomicLong(new UsageKey(date, userId).prefix() + "requests");
        long count = counter.incrementAndGet();
        counter.expire(RETENTION);
        if (count > limit(userId)) {
            counter.decrementAndGet();
            throw new BusinessException(429, "今日 AI 调用额度已用完");
        }
        return date;
    }

    public LocalDate recordRequest(long userId) {
        LocalDate date = LocalDate.now(USAGE_ZONE);
        add(new UsageKey(date, userId).prefix() + "requests", 1);
        return date;
    }

    public void finish(long userId, LocalDate date, boolean success, long tokens, long millis) {
        String prefix = new UsageKey(date, userId).prefix();
        add(prefix + (success ? "success" : "failures"), 1);
        add(prefix + "tokens", tokens);
        add(prefix + "millis", millis);
    }

    private void add(String key, long value) {
        var counter = redis.getAtomicLong(key);
        counter.addAndGet(value);
        counter.expire(RETENTION);
    }

    public List<Map<String, Object>> report(LocalDate from, LocalDate to, Long userId, String groupBy) {
        LocalDate today = LocalDate.now(USAGE_ZONE);
        LocalDate start = from != null ? from : to != null ? to : today;
        LocalDate end = to != null ? to : start;
        if (start.isAfter(end) || end.isAfter(today) || start.isBefore(today.minusDays(RETENTION_DAYS - 1))) {
            throw BusinessException.badRequest("请选择最近 90 天内的有效日期范围");
        }
        if (userId != null && userId <= 0) throw BusinessException.badRequest("用户 ID 无效");
        if (!"user".equals(groupBy) && !"day".equals(groupBy)) {
            throw BusinessException.badRequest("统计维度必须为 user 或 day");
        }

        boolean groupByDay = "day".equals(groupBy);
        List<UsageKey> keys = findUsageKeys(start, end, userId);
        Map<ReportBucket, long[]> totals = new HashMap<>();
        for (int offset = 0; offset < keys.size(); offset += READ_BATCH_SIZE) {
            collectTotals(keys.subList(offset, Math.min(offset + READ_BATCH_SIZE, keys.size())), groupByDay, userId, totals);
        }

        var order = groupByDay
                ? Comparator.comparing(ReportBucket::date).reversed()
                : Comparator.comparing(ReportBucket::userId);
        List<ReportBucket> buckets = totals.keySet().stream().sorted(order).toList();
        Map<String, Object> limits = groupByDay || buckets.isEmpty() ? Map.of() : redis.getBuckets().get(
                buckets.stream().map(bucket -> limitKey(bucket.userId())).toArray(String[]::new));
        List<Map<String, Object>> rows = new ArrayList<>(buckets.size());
        for (ReportBucket bucket : buckets) {
            Map<String, Object> row = new LinkedHashMap<>();
            if (bucket.date() != null) row.put("date", bucket.date().toString());
            if (bucket.userId() != null) row.put("userId", bucket.userId());
            if (!groupByDay) row.put("limit", resolveLimit(limits.get(limitKey(bucket.userId()))));
            long[] values = totals.get(bucket);
            for (int i = 0; i < METRICS.size(); i++) row.put(METRICS.get(i), values[i]);
            rows.add(row);
        }
        return rows;
    }

    private List<UsageKey> findUsageKeys(LocalDate from, LocalDate to, Long userId) {
        if (userId != null) {
            return from.datesUntil(to.plusDays(1)).map(date -> new UsageKey(date, userId)).toList();
        }
        String datePattern = from.equals(to) ? from.toString() : "*";
        Set<UsageKey> keys = new LinkedHashSet<>();
        for (String key : redis.getKeys().getKeysByPattern(USAGE_PREFIX + datePattern + ":*" + REQUEST_SUFFIX)) {
            String[] parts = key.substring(USAGE_PREFIX.length(), key.length() - REQUEST_SUFFIX.length()).split(":");
            LocalDate date = LocalDate.parse(parts[0]);
            if (!date.isBefore(from) && !date.isAfter(to)) {
                keys.add(new UsageKey(date, Long.parseLong(parts[1])));
            }
        }
        return new ArrayList<>(keys);
    }

    private void collectTotals(List<UsageKey> keys, boolean groupByDay, Long userId, Map<ReportBucket, long[]> totals) {
        var batch = redis.createBatch();
        List<List<RFuture<Long>>> pending = new ArrayList<>(keys.size());
        for (UsageKey key : keys) {
            String prefix = key.prefix();
            pending.add(METRICS.stream().map(metric -> batch.getAtomicLong(prefix + metric).getAsync()).toList());
        }
        batch.execute();
        for (int index = 0; index < keys.size(); index++) {
            List<RFuture<Long>> counts = pending.get(index);
            if (counts.get(0).join() == 0) continue;
            UsageKey key = keys.get(index);
            ReportBucket bucket = groupByDay
                    ? new ReportBucket(key.date(), userId)
                    : new ReportBucket(null, key.userId());
            long[] total = totals.computeIfAbsent(bucket, ignored -> new long[METRICS.size()]);
            for (int i = 0; i < counts.size(); i++) total[i] += counts.get(i).join();
        }
    }
}
