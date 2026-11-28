package com.wujie.im.service.ai;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.redisson.api.*;
import com.wujie.im.exception.BusinessException;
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
}
