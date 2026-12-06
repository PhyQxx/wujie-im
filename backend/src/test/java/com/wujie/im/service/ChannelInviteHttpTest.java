package com.wujie.im.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wujie.im.mapper.ChannelInviteMapper;
import com.wujie.im.mapper.ChannelMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest(properties = {
        "spring.flyway.enabled=true", "spring.data.redis.host=127.0.0.1", "spring.data.redis.database=11",
        "spring.datasource.username=root", "wujie.growth.enabled=true", "wujie.stickers.seed=false"
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@EnabledIfEnvironmentVariable(named = "WUJIE_INVITE_TEST_MYSQL_URL",
        matches = "jdbc:mysql://127\\.0\\.0\\.1:\\d+/wujie_invite_test(?:\\?.*)?")
@EnabledIfEnvironmentVariable(named = "WUJIE_INVITE_TEST_REDIS_PORT", matches = "[1-9]\\d{3,4}")
class ChannelInviteHttpTest {
    private static final Instant START = Instant.parse("2026-12-06T08:00:00Z");
    private static final String INVALID = "邀请链接无效";
    private static final String PASSWORD = "IntegrationOnly!123";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate db;
    @Autowired private InviteClock clock;
    private String clientIp;

    @DynamicPropertySource
    static void isolatedServices(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> System.getenv("WUJIE_INVITE_TEST_MYSQL_URL"));
        properties.add("spring.datasource.password", () -> System.getenv("WUJIE_TEST_MYSQL_PASSWORD"));
        properties.add("spring.data.redis.port", () -> System.getenv("WUJIE_INVITE_TEST_REDIS_PORT"));
        String jwtSecret = UUID.randomUUID() + "-" + UUID.randomUUID();
        properties.add("jwt.secret", () -> jwtSecret);
    }

    @BeforeEach
    void resetClock() {
        clock.current = START;
        UUID client = UUID.randomUUID();
        clientIp = "2001:db8::" + client.toString().substring(0, 4) + ":" + client.toString().substring(4, 8);
    }

    @Test
    void defaultsAndPrimaryStayUsableAfterEightDays() throws Exception {
        JsonNode owner = account();
        JsonNode channel = channel(owner);
        String invites = invitations(channel);
        String originalPrimary = channel.path("inviteCode").asText();
        JsonNode manual = ok(post(invites), owner, Map.of());
        String primary = ok(post("/api/channel/" + channel.path("id").asText() + "/invite/regenerate"), owner, Map.of()).asText();
        invalid(get(preview(originalPrimary)), null, null);

        clock.current = START.plus(8, ChronoUnit.DAYS);
        JsonNode rows = ok(get(invites), owner, null);
        for (String code : new String[]{primary, manual.path("code").asText()}) {
            JsonNode row = invite(rows, code);
            assertTrue(row.path("expiresAt").isNull());
            assertTrue(row.path("maxUses").isNull());
            ok(get(preview(code)), null, null);
            ok(post(join(code)), account(), Map.of());
        }
    }

    @Test
    void validatesFutureExpiryAndPreservesTheMemberWhenAnOriginalRequestExpires() throws Exception {
        JsonNode owner = account();
        JsonNode newcomer = account();
        JsonNode channel = channel(owner);
        String invites = invitations(channel);
        int links = ok(get(invites), owner, null).size();
        for (String time : new String[]{"2026-12-06T08:00:00Z", "2026-12-06T15:59:00+08:00"}) {
            result(post(invites), owner, Map.of("expiresAt", time), 400, "到期时间必须晚于当前时间");
        }
        result(post(invites), owner, Map.of("expiresAt", "2026-12-06T16:01:00"), 400, "到期时间须为带时区的 ISO 8601 时间");
        result(post(invites), owner, Map.of("expiresAt", "2026-12-07T08:00:00Z", "validDays", 1), 400, "到期时间和有效天数只能设置一项");
        assertEquals(links, ok(get(invites), owner, null).size());
        JsonNode both = ok(post(invites), owner, Map.of("expiresAt", "2026-12-07T08:00:00Z", "maxUses", 2));
        assertEquals(START.plus(1, ChronoUnit.DAYS), Instant.parse(both.path("expiresAt").asText()));
        assertEquals(2, both.path("maxUses").asInt());
        JsonNode oldClient = ok(post(invites), owner, Map.of("validDays", 7));
        assertEquals(START.plus(7, ChronoUnit.DAYS), Instant.parse(oldClient.path("expiresAt").asText()));

        Instant expires = START.plusSeconds(120);
        JsonNode row = ok(post(invites), owner, Map.of("expiresAt", "2026-12-06T16:02:00+08:00"));
        assertEquals(expires, Instant.parse(row.path("expiresAt").asText()));
        assertTrue(row.path("maxUses").isNull());
        String code = row.path("code").asText();
        String key = signupKey();
        clock.current = expires.minus(1, ChronoUnit.MICROS);
        ok(get(preview(code)), null, null);
        int usersBefore = users();
        JsonNode member = signup(code, key);
        assertEquals(member.path("userId"), signup(code, key).path("userId"));
        assertEquals(usersBefore + 1, users());
        assertInvite(invites, owner, code, "ACTIVE", 1);

        clock.current = expires;
        invalid(get(preview(code)), null, null);
        invalid(post(join(code)), newcomer, Map.of());
        invalid(post("/api/auth/channel-signup"), null, signupBody(code, signupKey()));
        invalid(post("/api/auth/channel-signup"), null, signupBody(code, key));
        assertEquals(usersBefore + 1, users());
        assertEquals(1, memberships(channel, member));
        assertEquals(0, memberships(channel, newcomer));
        assertInvite(invites, owner, code, "EXPIRED", 1);

        // 已实际到期的原请求在频道暂停时仍反馈链接失效。
        db.update("UPDATE channel SET moderation_state='SUSPENDED' WHERE id=?", channel.path("id").asLong());
        invalid(post("/api/auth/channel-signup"), null, signupBody(code, key));
    }

    @Test
    void countOnlyExhaustionRejectsNewRequestsAndRevocationRejectsTheOriginalRequest() throws Exception {
        JsonNode owner = account();
        JsonNode channel = channel(owner);
        String invites = invitations(channel);
        result(post(invites), owner, Map.of("maxUses", 0), 400, "入频次数上限必须为正整数");
        JsonNode once = ok(post(invites), owner, Map.of("maxUses", 1));
        assertTrue(once.path("expiresAt").isNull());
        String onceCode = once.path("code").asText();
        String otherCode = channel.path("inviteCode").asText();
        String key = signupKey();
        int usersBefore = users();
        JsonNode member = signup(onceCode, key);
        invalid(get(preview(onceCode)), null, null);
        invalid(post("/api/auth/channel-signup"), null, signupBody(onceCode, signupKey()));
        assertEquals(member.path("userId"), signup(onceCode, key).path("userId"));
        ok(post(join(onceCode)), member, Map.of());
        assertEquals(usersBefore + 1, users());
        assertInvite(invites, owner, onceCode, "EXHAUSTED", 1);

        ok(delete(invites + "/" + once.path("id").asText()), owner, null);
        invalid(post("/api/auth/channel-signup"), null, signupBody(onceCode, key));
        assertEquals(usersBefore + 1, users());
        assertEquals(1, memberships(channel, member));
        assertInvite(invites, owner, onceCode, "REVOKED", 1);
        ok(get(preview(otherCode)), null, null);
    }

    @Test
    void preservesStoredPermanentAndTimedInvitesAndLetsAnExistingGuestCompleteItsAccount() throws Exception {
        JsonNode owner = account();
        JsonNode channel = channel(owner);
        JsonNode newcomer = account();
        long channelId = channel.path("id").asLong();
        String permanent = signupKey();
        String timed = signupKey();
        String countOnly = signupKey();
        LocalDateTime storedExpiry = LocalDateTime.ofInstant(START.plus(1, ChronoUnit.DAYS), ZoneOffset.UTC);
        db.update("INSERT INTO channel_invite(channel_id, code, note) VALUES (?, ?, '原有永久邀请')", channelId, permanent);
        db.update("INSERT INTO channel_invite(channel_id, code, expires_at) VALUES (?, ?, ?)", channelId, timed, storedExpiry);
        db.update("INSERT INTO channel_invite(channel_id, code, max_uses) VALUES (?, ?, 1)", channelId, countOnly);
        ok(get(preview(timed)), null, null);
        String pendingKey = signupKey();
        JsonNode pending = signup(timed, pendingKey);

        clock.current = START.plus(8, ChronoUnit.DAYS);
        invalid(get(preview(timed)), null, null);
        invalid(post("/api/auth/channel-signup"), null, signupBody(timed, pendingKey));
        ok(get(preview(permanent)), null, null);
        ok(post(join(permanent)), newcomer, Map.of());
        assertEquals(1, memberships(channel, newcomer));
        ok(get(preview(countOnly)), null, null);
        signup(countOnly, signupKey());
        invalid(post("/api/auth/channel-signup"), null, signupBody(countOnly, signupKey()));
        assertInvite(invitations(channel), owner, countOnly, "EXHAUSTED", 1);
        assertEquals(storedExpiry, db.queryForObject("SELECT expires_at FROM channel_invite WHERE code=?", LocalDateTime.class, timed));
        assertNull(db.queryForObject("SELECT expires_at FROM channel_invite WHERE code=?", LocalDateTime.class, permanent));

        String email = UUID.randomUUID() + "@example.invalid";
        ok(put("/api/user/account-setup"), pending, Map.of("email", email, "password", PASSWORD));
        JsonNode signedIn = ok(post("/api/auth/login"), null, Map.of("username", email, "password", PASSWORD));
        assertEquals(pending.path("userId"), signedIn.path("userId"));
        assertEquals(1, memberships(channel, signedIn));
        assertInvite(invitations(channel), owner, timed, "EXPIRED", 1);
    }

    private JsonNode account() throws Exception {
        return ok(post("/api/auth/register"), null, Map.of("username", "invite_" + UUID.randomUUID(), "password", PASSWORD));
    }

    private JsonNode channel(JsonNode owner) throws Exception {
        return ok(post("/api/channel"), owner, Map.of("name", "邀请有效期测试", "type", "PRIVATE"));
    }

    private String invitations(JsonNode channel) {
        return "/api/channel/" + channel.path("id").asText() + "/invites";
    }

    private String preview(String code) { return "/api/channel/invite/" + code + "/preview"; }

    private String join(String code) { return "/api/channel/join/invite/" + code; }

    private String signupKey() { return (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", ""); }

    private Map<String, String> signupBody(String code, String key) { return Map.of("code", code, "signupKey", key); }

    private JsonNode signup(String code, String key) throws Exception {
        return ok(post("/api/auth/channel-signup"), null, signupBody(code, key));
    }

    private int users() { return db.queryForObject("SELECT COUNT(*) FROM user", Integer.class); }

    private int memberships(JsonNode channel, JsonNode member) {
        return db.queryForObject("SELECT COUNT(*) FROM channel_member WHERE channel_id=? AND user_id=? AND deleted=0",
                Integer.class, channel.path("id").asLong(), member.path("userId").asLong());
    }

    private void assertInvite(String url, JsonNode owner, String code, String status, int used) throws Exception {
        JsonNode row = invite(ok(get(url), owner, null), code);
        assertEquals(status, row.path("status").asText());
        assertEquals(used, row.path("usedCount").asInt());
    }

    private JsonNode invite(JsonNode rows, String code) {
        for (JsonNode row : rows) {
            if (code.equals(row.path("code").asText())) return row;
        }
        throw new AssertionError("Invitation missing from management list");
    }

    private JsonNode ok(MockHttpServletRequestBuilder http, JsonNode session, Object body) throws Exception {
        return result(http, session, body, 200, null);
    }

    private void invalid(MockHttpServletRequestBuilder http, JsonNode session, Object body) throws Exception {
        result(http, session, body, 404, INVALID);
    }

    private JsonNode result(MockHttpServletRequestBuilder http, JsonNode session, Object body, int code, String message) throws Exception {
        http.with(request -> { request.setRemoteAddr(clientIp); return request; });
        if (session != null) http.header("Authorization", "Bearer " + session.path("accessToken").asText());
        if (body != null) http.contentType("application/json").content(json.writeValueAsBytes(body));
        var response = mvc.perform(http).andReturn().getResponse();
        assertEquals(200, response.getStatus());
        JsonNode result = json.readTree(response.getContentAsByteArray());
        assertEquals(code, result.path("code").asInt(), result.path("msg").asText());
        if (message != null) assertEquals(message, result.path("msg").asText());
        return result.path("data");
    }

    @TestConfiguration
    static class ControlledInvites {
        @Bean InviteClock inviteClock() { return new InviteClock(); }

        @Bean @Primary
        ChannelInviteService channelInviteServiceWithClock(ChannelInviteMapper invites, ChannelMapper channels, InviteClock clock) {
            return new ChannelInviteService(invites, channels, clock);
        }
    }

    static class InviteClock extends Clock {
        private Instant current = START;

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(current, zone); }
        @Override public Instant instant() { return current; }
    }
}
