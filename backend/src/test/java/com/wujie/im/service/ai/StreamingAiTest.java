package com.wujie.im.service.ai;
import com.sun.net.httpserver.HttpServer;
import com.wujie.im.entity.AiConfig;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class StreamingAiTest {
 @Test void consumesRealSseChunksAndKeepsFinalText() throws Exception {
  var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  server.createContext("/chat", exchange -> {
   exchange.getRequestBody().readAllBytes();
   byte[] bytes = ("data: {\"choices\":[{\"delta\":{\"content\":\"你好\"}}]}\n\n"+
    "data: {\"choices\":[{\"delta\":{\"content\":\"世界\"}}]}\n\ndata: [DONE]\n\n").getBytes(StandardCharsets.UTF_8);
   exchange.getResponseHeaders().set("Content-Type","text/event-stream");exchange.sendResponseHeaders(200,bytes.length);
   exchange.getResponseBody().write(bytes);exchange.close();
  });server.start();
  try {
   var config = new AiConfig();config.setProvider("CUSTOM");config.setModel("test");config.setApiKey("test");config.setApiUrl("http://127.0.0.1:"+server.getAddress().getPort()+"/chat");
   var chunks = new ArrayList<String>();
   var service = new StreamingAiService();
   org.springframework.test.util.ReflectionTestUtils.setField(service,"usage",org.mockito.Mockito.mock(AiUsageService.class));
   assertEquals("你好世界",service.chat(1L,"request",config,List.of(),"hello",chunks::add));
   assertEquals(List.of("你好","世界"),chunks);
   String stopped = service.chat(1L,"stop-test",config,List.of(),"hello",chunk -> {
    assertThrows(com.wujie.im.exception.BusinessException.class, () -> service.stop(2L,"stop-test"));
    service.stop(1L,"stop-test");
   });
   assertTrue(stopped.contains("已停止生成"));
  } finally { server.stop(0); }
 }
}
