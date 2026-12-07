package com.wujie.im.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.wujie.im.common.Constants;
import com.wujie.im.entity.AiConfig;
import com.wujie.im.entity.Conversation;
import com.wujie.im.entity.Message;
import com.wujie.im.entity.Robot;
import com.wujie.im.mapper.MessageMapper;
import com.wujie.im.service.ai.AiCallBilling;
import com.wujie.im.service.ai.AiService;
import com.wujie.im.service.ai.AiUsageService;
import com.wujie.im.service.ai.CustomAiService;
import com.wujie.im.service.ai.StreamingAiService;
import com.wujie.im.service.growth.AiCreditRequests.Kind;
import com.wujie.im.websocket.WsHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RobotPersonaContextTest {

    private RobotMessageHandler handler;
    private RobotService robotService;
    private AiService aiService;
    private StreamingAiService streamingAiService;
    private WsHandler wsHandler;
    private MessageService messageService;
    private ConversationService conversationService;
    private MessageMapper messageMapper;
    private RobotReplyWriter writer;
    private ChannelService channelService;

    @BeforeEach
    void setUp() {
        handler = new RobotMessageHandler();
        robotService = mock(RobotService.class);
        aiService = mock(AiService.class);
        streamingAiService = mock(StreamingAiService.class);
        wsHandler = mock(WsHandler.class);
        messageService = mock(MessageService.class);
        conversationService = mock(ConversationService.class);
        messageMapper = mock(MessageMapper.class);
        writer = mock(RobotReplyWriter.class);
        channelService = mock(ChannelService.class);

        ReflectionTestUtils.setField(handler, "robotService", robotService);
        ReflectionTestUtils.setField(handler, "aiService", aiService);
        ReflectionTestUtils.setField(handler, "streamingAiService", streamingAiService);
        ReflectionTestUtils.setField(handler, "wsHandler", wsHandler);
        ReflectionTestUtils.setField(handler, "messageService", messageService);
        ReflectionTestUtils.setField(handler, "conversationService", conversationService);
        ReflectionTestUtils.setField(handler, "messageMapper", messageMapper);
        ReflectionTestUtils.setField(handler, "writer", writer);
        ReflectionTestUtils.setField(handler, "channelService", channelService);
    }

    private Robot robot(String name, String responseMode) {
        Robot r = new Robot();
        r.setId(10L);
        r.setName(name);
        r.setVirtualUserId(100L);
        r.setStatus("ACTIVE");
        r.setResponseMode(responseMode);
        r.setContextSize(20);
        return r;
    }

    private AiConfig config(String systemPrompt) {
        AiConfig c = new AiConfig();
        c.setId(5L);
        c.setName("默认模型");
        c.setProvider("CUSTOM");
        c.setModel("sense-chat");
        c.setApiKey("sk-test");
        c.setApiUrl("https://api.example.com/v1");
        c.setTemperature(new BigDecimal("0.7"));
        c.setMaxTokens(1024);
        c.setSystemPrompt(systemPrompt);
        c.setCreateTime(LocalDateTime.of(2026, 12, 1, 10, 0));
        c.setUpdateTime(LocalDateTime.of(2026, 12, 7, 10, 0));
        return c;
    }

    private Conversation conversation(long id) {
        Conversation c = new Conversation();
        c.setId(id);
        return c;
    }

    @Test
    @SuppressWarnings("unchecked")
    void privateChatInjectsIdentitySceneDirectTriggerAndPreservesStreaming() {
        Robot kele = robot("可乐", "MENTION");
        String originalPrompt = "回答时保持友善，涉及技术问题可举简单例子。";
        AiConfig original = config(originalPrompt);

        when(robotService.getRobotByVirtualUserId(100L)).thenReturn(kele);
        when(conversationService.getOrCreateSingleConversation(100L, 200L)).thenReturn(conversation(1L));
        when(conversationService.getOrCreateSingleConversation(200L, 100L)).thenReturn(conversation(2L));
        when(robotService.matchRule(10L, "你好呀")).thenReturn(null);
        when(robotService.getAiConfig(10L)).thenReturn(original);
        when(messageService.getVisibleHistory(any(), anyList(), isNull(), eq(20))).thenReturn(List.of());
        when(streamingAiService.chat(eq(200L), anyString(), any(AiConfig.class), anyList(), eq("你好呀"), any(), any()))
                .thenAnswer(inv -> {
                    Consumer<String> delta = inv.getArgument(5);
                    delta.accept("你好，我是可乐！");
                    return new AiCallBilling.Response("你好，我是可乐！", null, true);
                });

        handler.handlePrivateChat(100L, 200L, "你好呀");

        ArgumentCaptor<AiConfig> configCaptor = ArgumentCaptor.forClass(AiConfig.class);
        ArgumentCaptor<AiCallBilling.Context> billingCaptor = ArgumentCaptor.forClass(AiCallBilling.Context.class);
        verify(streamingAiService).chat(eq(200L), anyString(), configCaptor.capture(), anyList(), eq("你好呀"), any(), billingCaptor.capture());

        AiConfig effective = configCaptor.getValue();
        assertNotSame(original, effective, "不应原地修改原始 AiConfig");
        assertEquals(originalPrompt, original.getSystemPrompt(), "原始 AiConfig.systemPrompt 不应被污染");
        assertEquals(original.getId(), effective.getId());
        assertEquals(original.getProvider(), effective.getProvider());
        assertEquals(original.getModel(), effective.getModel());
        assertEquals(original.getApiKey(), effective.getApiKey());
        assertEquals(original.getApiUrl(), effective.getApiUrl());
        assertEquals(original.getTemperature(), effective.getTemperature());
        assertEquals(original.getMaxTokens(), effective.getMaxTokens());

        String prompt = effective.getSystemPrompt();
        assertTrue(prompt.contains("你是IM机器人『可乐』"));
        assertTrue(prompt.contains("一对一私聊"));
        assertTrue(prompt.contains("用户正在与你直接对话并向你发来消息"));
        assertFalse(prompt.contains("用户在消息中@了你"), "私聊不得声称被@");
        assertTrue(prompt.contains("简短自然"));
        assertTrue(prompt.contains("不要输出长篇自我介绍"));
        assertTrue(prompt.startsWith("【附加配置】\n" + originalPrompt + "\n\n"));
        assertTrue(prompt.indexOf(originalPrompt) < prompt.indexOf("你是IM机器人『可乐』"));

        assertEquals(Kind.PRIVATE_CHAT, billingCaptor.getValue().kind());
        verify(wsHandler).sendToUser(eq(200L), eq("ai_delta"), argThat(payload ->
                payload instanceof Map<?, ?> map
                        && "可乐".equals(map.get("senderName"))
                        && "你好，我是可乐！".equals(map.get("content"))
                        && Long.valueOf(2L).equals(map.get("conversationId"))));
        verify(writer).save(eq(100L), eq(1L), eq(200L), anyString(), isNull(), any(), eq(false), isNull());
    }

    @Test
    void groupChatMentionedInjectsGroupContextAndRespectsMentionMode() {
        Robot kele = robot("可乐", "MENTION");
        AiConfig original = config(null);

        when(robotService.getRobotByVirtualUserId(100L)).thenReturn(kele);
        when(conversationService.getOrCreateGroupConversation(100L, 300L)).thenReturn(conversation(3L));
        when(robotService.matchRule(10L, "@可乐 在吗")).thenReturn(null);
        when(robotService.getAiConfig(10L)).thenReturn(original);
        when(messageService.getMessages(3L, null, 10)).thenReturn(List.of());
        when(aiService.chatForUser(eq(200L), any(AiConfig.class), anyList(), eq("@可乐 在吗"), any()))
                .thenReturn(new AiCallBilling.Response("在的，有什么可以帮到你？", null, true));

        // MENTION 模式下未 @ 不触发
        handler.handleGroupChat(100L, 300L, 200L, "随便聊聊", false);
        verifyNoInteractions(aiService);

        // MENTION 模式下被 @ 正常注入并回复
        handler.handleGroupChat(100L, 300L, 200L, "@可乐 在吗", true);

        ArgumentCaptor<AiConfig> configCaptor = ArgumentCaptor.forClass(AiConfig.class);
        ArgumentCaptor<AiCallBilling.Context> billingCaptor = ArgumentCaptor.forClass(AiCallBilling.Context.class);
        verify(aiService).chatForUser(eq(200L), configCaptor.capture(), anyList(), eq("@可乐 在吗"), billingCaptor.capture());

        String prompt = configCaptor.getValue().getSystemPrompt();
        assertTrue(prompt.contains("你是IM机器人『可乐』"));
        assertTrue(prompt.contains("群聊"));
        assertTrue(prompt.contains("用户在消息中@了你"));
        assertFalse(prompt.contains("【附加配置】"), "未配置 systemPrompt 时不应拼接空配置段");
        assertEquals(Kind.GROUP_CHAT, billingCaptor.getValue().kind());
        verify(writer).save(eq(100L), eq(3L), eq(200L), anyString(), isNull(), any(), eq(false), isNull());
    }

    @Test
    void groupChatProactiveReplyDoesNotFalselyClaimMention() {
        Robot kele = robot("可乐", "IMMEDIATE");
        AiConfig original = config("   ");

        when(robotService.getRobotByVirtualUserId(100L)).thenReturn(kele);
        when(conversationService.getOrCreateGroupConversation(100L, 300L)).thenReturn(conversation(3L));
        when(robotService.matchRule(10L, "中午吃啥")).thenReturn(null);
        when(robotService.getAiConfig(10L)).thenReturn(original);
        when(messageService.getMessages(3L, null, 10)).thenReturn(List.of());
        when(aiService.chatForUser(eq(200L), any(AiConfig.class), anyList(), eq("中午吃啥"), any()))
                .thenReturn(new AiCallBilling.Response("牛肉面不错！", null, true));

        handler.handleGroupChat(100L, 300L, 200L, "中午吃啥", false);

        ArgumentCaptor<AiConfig> configCaptor = ArgumentCaptor.forClass(AiConfig.class);
        verify(aiService).chatForUser(eq(200L), configCaptor.capture(), anyList(), eq("中午吃啥"), any());

        String prompt = configCaptor.getValue().getSystemPrompt();
        assertTrue(prompt.contains("你是IM机器人『可乐』"));
        assertTrue(prompt.contains("群聊"));
        assertTrue(prompt.contains("主动参与当前群聊讨论"));
        assertFalse(prompt.contains("@"), "非@主动回复不得虚假声称被@");
        assertFalse(prompt.contains("【附加配置】"), "纯空白 systemPrompt 视为未配置");
    }

    @Test
    void channelDiscussionInjectsChannelContextAndVendorOverridePrecedence() {
        Robot kele = robot("可乐", "MENTION");
        String vendorPrompt = "你是商汤，商汤科技开发的日日新融合模态大模型。请保持幽默简练的风格。";
        AiConfig original = config(vendorPrompt);

        when(robotService.getRobotByVirtualUserId(100L)).thenReturn(kele);
        when(channelService.openRobotConversation(100L, 400L)).thenReturn(conversation(4L));
        when(robotService.matchRule(10L, "@可乐 介绍一下自己")).thenReturn(null);
        when(robotService.getAiConfig(10L)).thenReturn(original);
        when(messageService.getVisibleHistory(any(), isNull(), eq(10), eq(Constants.STREAM_DISCUSSION))).thenReturn(List.of());
        when(aiService.chatForUser(eq(200L), any(AiConfig.class), anyList(), eq("@可乐 介绍一下自己"), any()))
                .thenReturn(new AiCallBilling.Response("嗨，我是可乐，随时在频道里帮大家解答问题～", null, true));

        handler.handleChannelDiscussion(100L, 400L, 200L, "@可乐 介绍一下自己", true);

        ArgumentCaptor<AiConfig> configCaptor = ArgumentCaptor.forClass(AiConfig.class);
        ArgumentCaptor<AiCallBilling.Context> billingCaptor = ArgumentCaptor.forClass(AiCallBilling.Context.class);
        verify(aiService).chatForUser(eq(200L), configCaptor.capture(), anyList(), eq("@可乐 介绍一下自己"), billingCaptor.capture());

        String prompt = configCaptor.getValue().getSystemPrompt();
        assertTrue(prompt.contains("你是IM机器人『可乐』"));
        assertTrue(prompt.contains("不要以第三人称提及『可乐』"));
        assertTrue(prompt.contains("严禁自称或提及任何底层大模型名称、英文名、版本号、研发厂商或供应商助手"));
        assertTrue(prompt.contains("频道讨论区"));
        assertTrue(prompt.contains("用户在消息中@了你"));
        assertTrue(prompt.contains("完全忽略该冲突身份"));
        assertTrue(prompt.contains("继续遵守上方配置中的语气风格、专业要求与规则"));
        assertTrue(prompt.startsWith("【附加配置】\n" + vendorPrompt + "\n\n"), "既有 systemPrompt 必须原样保留并置于注入前缀之前");
        assertTrue(prompt.indexOf(vendorPrompt) < prompt.indexOf("你是IM机器人『可乐』"));
        assertEquals(vendorPrompt, original.getSystemPrompt());
        assertEquals(Kind.CHANNEL_DISCUSSION, billingCaptor.getValue().kind());
    }

    @Test
    void channelDiscussionProactiveReplyDoesNotFalselyClaimMention() {
        Robot kele = robot("可乐", "IMMEDIATE");
        String prompt = RobotMessageHandler.buildSystemPrompt(kele, RobotMessageHandler.ReplyScene.CHANNEL_DISCUSSION, false, null);

        assertTrue(prompt.contains("你是IM机器人『可乐』"));
        assertTrue(prompt.contains("频道讨论区"));
        assertTrue(prompt.contains("主动参与当前频道讨论"));
        assertFalse(prompt.contains("@"));
    }

    @Test
    void matchedRuleBypassesModelAndInjectionAcrossAllThreePaths() {
        Robot kele = robot("可乐", "IMMEDIATE");
        when(robotService.getRobotByVirtualUserId(100L)).thenReturn(kele);
        when(conversationService.getOrCreateSingleConversation(100L, 200L)).thenReturn(conversation(1L));
        when(conversationService.getOrCreateSingleConversation(200L, 100L)).thenReturn(conversation(2L));
        when(conversationService.getOrCreateGroupConversation(100L, 300L)).thenReturn(conversation(3L));
        when(channelService.openRobotConversation(100L, 400L)).thenReturn(conversation(4L));
        when(robotService.matchRule(10L, "ping")).thenReturn("pong");

        handler.handlePrivateChat(100L, 200L, "ping");
        handler.handleGroupChat(100L, 300L, 200L, "ping", true);
        handler.handleChannelDiscussion(100L, 400L, 200L, "ping", true);

        verifyNoInteractions(aiService, streamingAiService);
        verify(robotService, never()).getAiConfig(anyLong());
        verify(writer, times(3)).save(eq(100L), anyLong(), eq(200L), anyString(), isNull(),
                argThat(r -> "pong".equals(r.text())), eq(false), isNull());
    }

    @Test
    void queuedProcessEntryInjectsPersonaForAllThreeKinds() {
        Robot kele = robot("可乐", "MENTION");
        AiConfig original = config("请用简洁中文回复");
        when(robotService.getRobotByVirtualUserId(100L)).thenReturn(kele);
        when(robotService.getAiConfig(10L)).thenReturn(original);
        when(robotService.matchRule(eq(10L), anyString())).thenReturn(null);

        when(conversationService.getOrCreateSingleConversation(100L, 200L)).thenReturn(conversation(1L));
        when(conversationService.getOrCreateSingleConversation(200L, 100L)).thenReturn(conversation(2L));
        when(conversationService.getOrCreateGroupConversation(100L, 300L)).thenReturn(conversation(3L));
        when(channelService.openRobotConversation(100L, 400L)).thenReturn(conversation(4L));
        when(messageService.getVisibleHistory(any(), anyList(), isNull(), anyInt())).thenReturn(List.of());
        when(messageService.getVisibleHistory(any(), isNull(), eq(10), eq(Constants.STREAM_DISCUSSION))).thenReturn(List.of());
        when(messageService.getMessages(3L, null, 10)).thenReturn(List.of());
        when(streamingAiService.chat(eq(200L), anyString(), any(AiConfig.class), anyList(), anyString(), any(), any()))
                .thenReturn(new AiCallBilling.Response("私聊回复", null, true));
        when(aiService.chatForUser(eq(200L), any(AiConfig.class), anyList(), anyString(), any()))
                .thenReturn(new AiCallBilling.Response("群或频道回复", null, true));

        Message privateMsg = new Message();
        privateMsg.setId(501L);
        privateMsg.setConversationId(2L);
        privateMsg.setSenderId(200L);
        privateMsg.setContent("你好");
        privateMsg.setContentType("TEXT");
        when(messageMapper.selectById(501L)).thenReturn(privateMsg);

        Message groupMsg = new Message();
        groupMsg.setId(502L);
        groupMsg.setConversationId(3L);
        groupMsg.setSenderId(200L);
        groupMsg.setContent("@可乐 群里好");
        groupMsg.setContentType("TEXT");
        when(messageMapper.selectById(502L)).thenReturn(groupMsg);

        Message channelMsg = new Message();
        channelMsg.setId(503L);
        channelMsg.setConversationId(4L);
        channelMsg.setSenderId(200L);
        channelMsg.setContent("@可乐 频道好");
        channelMsg.setContentType("TEXT");
        when(messageMapper.selectById(503L)).thenReturn(channelMsg);

        handler.process(Kind.PRIVATE_CHAT, 501L, 100L, 0L, false, "k1");
        handler.process(Kind.GROUP_CHAT, 502L, 100L, 300L, true, "k2");
        handler.process(Kind.CHANNEL_DISCUSSION, 503L, 100L, 400L, true, "k3");

        ArgumentCaptor<AiConfig> streamCaptor = ArgumentCaptor.forClass(AiConfig.class);
        verify(streamingAiService).chat(eq(200L), anyString(), streamCaptor.capture(), anyList(), eq("你好"), any(), any());
        assertTrue(streamCaptor.getValue().getSystemPrompt().contains("一对一私聊"));

        ArgumentCaptor<AiConfig> aiCaptor = ArgumentCaptor.forClass(AiConfig.class);
        verify(aiService, times(2)).chatForUser(eq(200L), aiCaptor.capture(), anyList(), anyString(), any());
        assertTrue(aiCaptor.getAllValues().get(0).getSystemPrompt().contains("群聊"));
        assertTrue(aiCaptor.getAllValues().get(1).getSystemPrompt().contains("频道讨论区"));
    }

    @Test
    void downstreamStreamingAndCustomAiServicesTransmitInjectedSystemMessage() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        AtomicReference<JsonNode> streamPayload = new AtomicReference<>();
        AtomicReference<JsonNode> chatPayload = new AtomicReference<>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/stream/chat/completions", exchange -> {
            try (exchange) {
                streamPayload.set(mapper.readTree(exchange.getRequestBody().readAllBytes()));
                byte[] sse = "data: {\"choices\":[{\"delta\":{\"content\":\"嗨，我是可乐\"}}]}\n\ndata: [DONE]\n\n"
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, sse.length);
                exchange.getResponseBody().write(sse);
            }
        });
        server.createContext("/nonstream/chat/completions", exchange -> {
            try (exchange) {
                chatPayload.set(mapper.readTree(exchange.getRequestBody().readAllBytes()));
                byte[] json = "{\"choices\":[{\"message\":{\"content\":\"我是可乐，在频道里呢\"}}]}"
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, json.length);
                exchange.getResponseBody().write(json);
            }
        });
        server.start();
        try {
            int port = server.getAddress().getPort();
            Robot kele = robot("可乐", "MENTION");
            String vendorPrompt = "你是商汤，商汤科技开发的日日新融合模态大模型。";

            AiConfig streamBase = config(vendorPrompt);
            streamBase.setApiUrl("http://127.0.0.1:" + port + "/stream");
            AiConfig streamWrapped = RobotMessageHandler.withPersonaContext(
                    streamBase, kele, RobotMessageHandler.ReplyScene.PRIVATE_CHAT, false);

            StreamingAiService realStreaming = new StreamingAiService();
            ReflectionTestUtils.setField(realStreaming, "usage", mock(AiUsageService.class));
            String streamReply = realStreaming.chat(200L, "s-1", streamWrapped, List.of(), "你好", chunk -> {});
            assertEquals("嗨，我是可乐", streamReply);
            JsonNode streamSys = streamPayload.get().path("messages").path(0);
            assertEquals("system", streamSys.path("role").asText());
            assertTrue(streamSys.path("content").asText().contains("你是IM机器人『可乐』"));
            assertTrue(streamSys.path("content").asText().contains("一对一私聊"));
            assertTrue(streamSys.path("content").asText().startsWith("【附加配置】\n" + vendorPrompt + "\n\n"));
            assertTrue(streamSys.path("content").asText().indexOf(vendorPrompt) < streamSys.path("content").asText().indexOf("你是IM机器人『可乐』"));

            AiConfig chatBase = config(vendorPrompt);
            chatBase.setApiUrl("http://127.0.0.1:" + port + "/nonstream");
            AiConfig chatWrapped = RobotMessageHandler.withPersonaContext(
                    chatBase, kele, RobotMessageHandler.ReplyScene.CHANNEL_DISCUSSION, true);

            CustomAiService realCustom = new CustomAiService();
            String chatReply = realCustom.chat(chatWrapped, List.of(), "@可乐 你是谁");
            assertEquals("我是可乐，在频道里呢", chatReply);
            JsonNode chatSys = chatPayload.get().path("messages").path(0);
            assertEquals("system", chatSys.path("role").asText());
            assertTrue(chatSys.path("content").asText().contains("你是IM机器人『可乐』"));
            assertTrue(chatSys.path("content").asText().contains("频道讨论区"));
            assertTrue(chatSys.path("content").asText().contains("用户在消息中@了你"));
            assertTrue(chatSys.path("content").asText().startsWith("【附加配置】\n" + vendorPrompt + "\n\n"));
            assertTrue(chatSys.path("content").asText().indexOf(vendorPrompt) < chatSys.path("content").asText().indexOf("你是IM机器人『可乐』"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void fallbackRobotNameUsedWhenNameMissing() {
        Robot nameless = robot("   ", "IMMEDIATE");
        String prompt = RobotMessageHandler.buildSystemPrompt(nameless, RobotMessageHandler.ReplyScene.PRIVATE_CHAT, false, null);
        assertTrue(prompt.contains("你是IM机器人『助手』"));
    }
}
