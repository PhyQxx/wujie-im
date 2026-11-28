package com.wujie.im.controller;
import com.wujie.im.entity.AiConfig;
import com.wujie.im.mapper.AiConfigMapper;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
class AiKeyTest {
 @Test void blankUpdatePreservesStoredKey() {
  var controller = new AdminController();var mapper = mock(AiConfigMapper.class);
  ReflectionTestUtils.setField(controller,"aiConfigMapper",mapper);
  var stored = new AiConfig(); stored.setApiKey("secret");when(mapper.selectById(1L)).thenReturn(stored);
  var update = new AiConfig(); update.setId(1L);update.setApiKey("");
  controller.saveAiConfig(update);
  assertEquals("secret",update.getApiKey());verify(mapper).updateById(update);
 }
 @Test void listingDoesNotExposeKeys() {
  var controller = new AdminController();var mapper = mock(AiConfigMapper.class);
  ReflectionTestUtils.setField(controller,"aiConfigMapper",mapper);
  var stored = new AiConfig(); stored.setApiKey("secret");when(mapper.selectList(any())).thenReturn(java.util.List.of(stored));
  assertNull(controller.listAiConfigs().getData().get(0).getApiKey());
 }
}
