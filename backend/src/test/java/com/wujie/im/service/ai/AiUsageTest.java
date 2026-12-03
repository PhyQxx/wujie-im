package com.wujie.im.service.ai;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.redisson.api.*;
import org.redisson.misc.CompletableFutureWrapper;
import com.wujie.im.exception.BusinessException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
class AiUsageTest {
 @Test void rejectsExceededQuotaAndRollsBackReservation() {
  var service=new AiUsageService();var redis=mock(RedissonClient.class);var counter=mock(RAtomicLong.class);
  ReflectionTestUtils.setField(service,"redis",redis);ReflectionTestUtils.setField(service,"defaultLimit",2L);
  when(redis.getAtomicLong(anyString())).thenReturn(counter);
  when(redis.getBucket(anyString())).thenReturn(mock(RBucket.class));
  when(counter.incrementAndGet()).thenReturn(3L);
  assertEquals(429,assertThrows(BusinessException.class,()->service.reserve(1L)).getCode());
  verify(counter).decrementAndGet();
 }

 @Test void attributesCompletionMetricsToTheReservationDay() {
  var redis = mock(RedissonClient.class);
  var service = serviceWithRedis(redis);
  var successCounter = mock(RAtomicLong.class);
  var tokenCounter = mock(RAtomicLong.class);
  var timeCounter = mock(RAtomicLong.class);
  var yesterday = LocalDate.now(ZoneId.of("Asia/Shanghai")).minusDays(1);
  var prefix = "im:ai:usage:" + yesterday + ":7:";
  when(redis.getAtomicLong(prefix + "success")).thenReturn(successCounter);
  when(redis.getAtomicLong(prefix + "tokens")).thenReturn(tokenCounter);
  when(redis.getAtomicLong(prefix + "millis")).thenReturn(timeCounter);

  service.finish(7L, yesterday, true, 45, 1200);

  verify(successCounter).addAndGet(1);
  verify(tokenCounter).addAndGet(45);
  verify(timeCounter).addAndGet(1200);
  for (var counter : List.of(successCounter, tokenCounter, timeCounter)) {
   verify(counter).expire(Duration.ofDays(90));
  }
 }

 @Test void reportsTotalsByUserOrDateAndFiltersByUser() {
  var redis = mock(RedissonClient.class);
  var service = serviceWithRedis(redis);
  var today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
  var yesterday = today.minusDays(1);
  var excluded = yesterday.minusDays(1);
  var todayFirst = "im:ai:usage:" + today + ":7:";
  var yesterdayFirst = "im:ai:usage:" + yesterday + ":7:";
  var todaySecond = "im:ai:usage:" + today + ":9:";
  var values = Map.of(todayFirst + "requests", 2L, todayFirst + "success", 1L, todayFirst + "failures", 1L,
          todayFirst + "tokens", 42L, todayFirst + "millis", 1200L,
          yesterdayFirst + "requests", 1L, yesterdayFirst + "success", 1L, yesterdayFirst + "tokens", 20L,
          todaySecond + "requests", 4L, todaySecond + "success", 4L);
  var keys = mock(RKeys.class);
  when(redis.getKeys()).thenReturn(keys);
  when(keys.getKeysByPattern("im:ai:usage:*:*:requests")).thenReturn(
          List.of(todayFirst + "requests", todayFirst + "requests", yesterdayFirst + "requests",
                  todaySecond + "requests", "im:ai:usage:" + excluded + ":7:requests"));
  var buckets = mock(RBuckets.class);
  when(redis.getBuckets()).thenReturn(buckets);
  when(buckets.get("im:ai:limit:7", "im:ai:limit:9")).thenReturn(Map.of("im:ai:limit:7", 0L));
  var batch = mock(RBatch.class);
  when(redis.createBatch()).thenReturn(batch);
  when(batch.getAtomicLong(anyString())).thenAnswer(invocation -> {
   var counter = mock(RAtomicLongAsync.class);
   when(counter.getAsync()).thenReturn(new CompletableFutureWrapper<>(values.getOrDefault(invocation.getArgument(0), 0L)));
   return counter;
  });

  assertEquals(List.of(
          Map.of("userId", 7L, "limit", 0L, "requests", 3L, "success", 2L, "failures", 1L, "tokens", 62L, "millis", 1200L),
          Map.of("userId", 9L, "limit", 200L, "requests", 4L, "success", 4L, "failures", 0L, "tokens", 0L, "millis", 0L)),
          service.report(yesterday, today, null, "user"));
  assertEquals(List.of(
          Map.of("date", today.toString(), "requests", 6L, "success", 5L, "failures", 1L, "tokens", 42L, "millis", 1200L),
          Map.of("date", yesterday.toString(), "requests", 1L, "success", 1L, "failures", 0L, "tokens", 20L, "millis", 0L)),
          service.report(yesterday, today, null, "day"));
  assertEquals(List.of(today.toString(), yesterday.toString()),
          service.report(yesterday, today, 7L, "day").stream().map(row -> row.get("date")).toList());
  assertTrue(service.report(yesterday, today, 11L, "day").isEmpty());
  verify(redis, times(2)).getKeys();
 }

 @Test void rejectsDatesOutsideTheRecordingWindow() {
  var redis = mock(RedissonClient.class);
  var service = serviceWithRedis(redis);
  var today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
  assertEquals(400, assertThrows(BusinessException.class, () -> service.report(today.minusDays(90), today, null, "user")).getCode());
  assertEquals(400, assertThrows(BusinessException.class, () -> service.report(today, today.plusDays(1), null, "user")).getCode());
  assertEquals(400, assertThrows(BusinessException.class, () -> service.report(today, today.minusDays(1), null, "day")).getCode());
  verifyNoInteractions(redis);
 }

 private AiUsageService serviceWithRedis(RedissonClient redis) {
  var service = new AiUsageService();
  ReflectionTestUtils.setField(service, "redis", redis);
  ReflectionTestUtils.setField(service, "defaultLimit", 200L);
  return service;
 }
}
