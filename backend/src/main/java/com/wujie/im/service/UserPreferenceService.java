package com.wujie.im.service;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.redisson.api.RedissonClient;
import com.wujie.im.entity.User;
import java.util.*;
@Service
public class UserPreferenceService {
 @Autowired private RedissonClient redis;
 private static final Map<String,Boolean> DEFAULTS=Map.of("message",true,"sound",false,"desktop",false,"showOnline",true,"allowPm",true);
 public Map<String,Boolean> get(Long userId) {
  Map<String,Boolean> result=new HashMap<>(DEFAULTS);
  Map<String,Boolean> stored=redis.<String,Boolean>getMap("im:preferences:"+userId).readAllMap();
  stored.forEach((key,value)->{if(DEFAULTS.containsKey(key)&&value!=null)result.put(key,value);});return result;
 }
 public void save(Long userId,Map<String,Boolean> values) {
  Map<String,Boolean> valid=new HashMap<>();values.forEach((key,value)->{if(DEFAULTS.containsKey(key)&&value!=null)valid.put(key,value);});
  redis.<String,Boolean>getMap("im:preferences:"+userId).putAll(valid);
 }
 public void maskPresence(User user){if(user!=null&&!get(user.getId()).get("showOnline"))user.setUserStatus("OFFLINE");}
}
