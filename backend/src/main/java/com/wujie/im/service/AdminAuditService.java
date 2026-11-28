package com.wujie.im.service;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.redisson.api.RedissonClient;
import org.redisson.api.RList;
import java.util.*;
@Service
public class AdminAuditService {
 @Autowired private RedissonClient redis;
 public void record(Long actor, String method, String path, int code) {
  RList<String> records = redis.getList("im:admin:audit");
  records.add(0, cn.hutool.json.JSONUtil.toJsonStr(Map.of("actorId",actor,"method",method,"path",path,"code",code,"time",java.time.LocalDateTime.now().toString())));
  records.trim(0,999);
 }
 public List<Object> list(int page) {
  RList<String> records = redis.getList("im:admin:audit");
  int start = Math.max(0,Math.min(page,19))*50;
  if (start >= records.size()) return List.of();
  return records.range(start,Math.min(start+49,records.size()-1)).stream().map(value -> (Object)cn.hutool.json.JSONUtil.parseObj(value)).toList();
 }
}
