package com.wujie.im.service.ai;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.redisson.api.RedissonClient;
import com.wujie.im.exception.BusinessException;
import java.time.*;
import java.util.*;
@Service
public class AiUsageService {
 @Autowired private RedissonClient redis;
 @Value("${wujie.ai.daily-request-limit:200}") private long defaultLimit;
 private String day() { return LocalDate.now(ZoneId.of("Asia/Shanghai")).toString(); }
 private String prefix(Long userId) { return "im:ai:usage:"+day()+":"+userId+":"; }
 public long limit(Long userId) { Object value=redis.getBucket("im:ai:limit:"+userId).get();return value instanceof Number n ? n.longValue() : defaultLimit; }
 public void setLimit(Long userId,long limit) { if(limit<0 || limit>100000) throw BusinessException.badRequest("额度应为 0 到 100000");redis.getBucket("im:ai:limit:"+userId).set(limit); }
 public void reserve(Long userId) {
  var counter=redis.getAtomicLong(prefix(userId)+"requests");long count=counter.incrementAndGet();counter.expire(Duration.ofDays(2));
  if(count>limit(userId)) { counter.decrementAndGet();throw new BusinessException(429,"今日 AI 调用额度已用完"); }
 }
 public void finish(Long userId,boolean success,long tokens,long millis) {
  add(userId,success?"success":"failures",1);add(userId,"tokens",tokens);add(userId,"millis",millis);
 }
 private void add(Long userId,String metric,long value) { var counter=redis.getAtomicLong(prefix(userId)+metric);counter.addAndGet(value);counter.expire(Duration.ofDays(2)); }
 public List<Map<String,Object>> today() {
  List<Map<String,Object>> result=new ArrayList<>();String start="im:ai:usage:"+day()+":";
  for(String key:redis.getKeys().getKeysByPattern(start+"*:requests")) {
   if(result.size()>=1000) break;
   Long userId=Long.valueOf(key.substring(start.length(),key.length()-":requests".length()));
   Map<String,Object> row=new LinkedHashMap<>();row.put("userId",userId);row.put("limit",limit(userId));
   for(String metric:List.of("requests","success","failures","tokens","millis")) row.put(metric,redis.getAtomicLong(prefix(userId)+metric).get());
   result.add(row);
  }
  return result;
 }
}
