package com.wujie.im.service.growth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wujie.im.exception.BusinessException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class GrowthTransactionsTest {
    @Configuration
    @EnableTransactionManagement
    @Import({GrowthDb.class, RewardPolicyService.class, CreditLedger.class, RewardTasks.class, GrowthOutbox.class,
            SignupReferrals.class, AiCreditRequests.class})
    static class Config {}

    @Test
    void coordinatesRegistrationInvitationAndBalanceAcrossConcurrentWrites() throws Exception {
        String url = System.getenv("WUJIE_GROWTH_TEST_MYSQL_URL");
        assumeTrue(url != null && url.startsWith("jdbc:mysql://127.0.0.1:") && url.contains("/wujie_growth_test"),
                "Disposable MySQL URL required");
        var data = new DriverManagerDataSource(url, "root", System.getenv().getOrDefault("WUJIE_TEST_MYSQL_PASSWORD", ""));
        Flyway.configure().dataSource(data).load().migrate();
        try (var context = new AnnotationConfigApplicationContext()) {
            var settings = new GrowthSettings(true, "https://im.example");
            setTime(settings, "2030-01-05T15:00:00Z");
            context.registerBean(GrowthSettings.class, () -> settings);
            context.registerBean(JdbcTemplate.class, () -> new JdbcTemplate(data));
            context.registerBean(PlatformTransactionManager.class, () -> new DataSourceTransactionManager(data));
            context.registerBean(ObjectMapper.class, () -> new ObjectMapper());
            context.register(Config.class);
            context.refresh();

            var db = context.getBean(GrowthDb.class);
            var ledger = context.getBean(CreditLedger.class);
            var referrals = context.getBean(SignupReferrals.class);
            var rewards = context.getBean(RewardTasks.class);
            var credits = context.getBean(AiCreditRequests.class);
            var policies = context.getBean(RewardPolicyService.class);
            var tx = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            String run = UUID.randomUUID().toString();
            long inviter = user(db);
            long invitee = user(db);
            long another = user(db);
            long duplicate = user(db);
            long legacy = user(db);

            tx.executeWithoutResult(status -> referrals.register(inviter, "LOCAL", null));
            assertEquals(200, ledger.balance(inviter));
            assertEquals(0, ledger.balance(legacy));
            String code = ((String) referrals.rotate(inviter, run).get("shareUrl")).split("=")[1];
            assertEquals("VALID", referrals.preview(code).get("status"));
            tx.executeWithoutResult(status -> referrals.register(invitee, "PNKX_SSO", code));
            tx.executeWithoutResult(status -> referrals.register(another, "LOCAL", code));
            tx.executeWithoutResult(status -> referrals.register(duplicate, "LOCAL", code));
            referrals.rotate(inviter, UUID.randomUUID().toString());
            assertEquals("INVALID", referrals.preview(code).get("status"));
            assertThrows(BusinessException.class, () -> tx.executeWithoutResult(status -> referrals.register(legacy, "LOCAL", code)));
            assertEquals("LEGACY_UNKNOWN", referrals.adminDetail(legacy).get("source"));

            var originalDay = settings.today();
            concurrent(() -> rewards.checkin(invitee, originalDay), () -> rewards.checkin(invitee, originalDay));
            assertEquals(220, ledger.balance(invitee));
            long first = invitee * 10;
            tx.executeWithoutResult(status -> {
                rewards.validChat(first, invitee, first + 1, first + 2);
                rewards.validChat(first, invitee, first + 1, first + 2);
            });
            concurrent(() -> rewards.claim(invitee, RewardTasks.Key.DAILY_AI_CHAT, originalDay),
                    () -> rewards.claim(invitee, RewardTasks.Key.DAILY_AI_CHAT, originalDay));
            assertEquals(240, ledger.balance(invitee));

            var weeklyPolicy = policies.forDay(RewardPolicyService.Scope.WEEKLY, originalDay);
            LocalDate originalWeek = GrowthSettings.week(originalDay);
            db.jdbc.update("INSERT INTO signup_inviter_week(inviter_user_id,week_start,awarded_count,policy_id) VALUES (?,?,9,?)",
                    inviter, originalWeek, weeklyPolicy.id());
            long second = another * 10;
            tx.executeWithoutResult(status -> rewards.validChat(second, another, second + 1, second + 2));
            setTime(settings, "2030-01-07T00:00:00Z");
            verify(db, invitee, invitee);
            verify(db, another, another);
            concurrent(() -> { referrals.settle(invitee); return null; }, () -> { referrals.settle(another); return null; });
            assertEquals(250, ledger.balance(inviter));
            assertEquals(10, db.number("SELECT awarded_count FROM signup_inviter_week WHERE inviter_user_id=? AND week_start=?", inviter, originalWeek));
            assertEquals(1, db.number("SELECT COUNT(*) FROM signup_referral WHERE inviter_user_id=? AND status='WEEKLY_CAP_REACHED'", inviter));
            long awardedIdentity = "REWARDED".equals(referrals.adminDetail(invitee).get("status")) ? invitee : another;
            verify(db, duplicate, awardedIdentity);
            long third = duplicate * 10;
            tx.executeWithoutResult(status -> rewards.validChat(third, duplicate, third + 1, third + 2));
            referrals.settle(duplicate);
            assertEquals("IDENTITY_ALREADY_USED", referrals.adminDetail(duplicate).get("status"));

            ledger.adjust(inviter, legacy, "seed", 1, "验证并发预扣");
            concurrent(() -> reserve(credits, legacy, "first"), () -> reserve(credits, legacy, "second"));
            assertEquals(0, ledger.balance(legacy));
            assertEquals(1, db.number("SELECT COUNT(*) FROM ai_credit_request WHERE user_id=?", legacy));
            var entry = db.one("SELECT id FROM ai_credit_request WHERE user_id=?", (rs, row) -> rs.getLong(1), legacy);
            var reserved = new AiCreditRequests.Request(entry, legacy, AiCreditRequests.State.RESERVED, false, null);
            credits.refund(reserved);
            credits.refund(reserved);
            assertEquals(1, ledger.balance(legacy));

            var expected = policies.forDay(RewardPolicyService.Scope.DAILY, settings.today().plusDays(1));
            var changed = policies.save(inviter, RewardPolicyService.Scope.DAILY, expected.versionId(),
                    Map.of("checkinCredit", 30, "aiChatTarget", 2, "aiChatCredit", 25), "测试次日生效");
            assertEquals(20, policies.forDay(RewardPolicyService.Scope.DAILY, settings.today()).amount("checkinCredit"));
            assertEquals(changed.versionId(), policies.forDay(RewardPolicyService.Scope.DAILY, settings.today().plusDays(1)).versionId());
            assertThrows(BusinessException.class, () -> policies.save(inviter, RewardPolicyService.Scope.DAILY, expected.versionId(),
                    Map.of("checkinCredit", 20, "aiChatTarget", 1, "aiChatCredit", 20), "过期版本"));

            var monday = settings.today();
            rewards.checkin(another, monday);
            setTime(settings, "2030-01-08T00:00:00Z");
            rewards.checkin(another, settings.today());
            assertThrows(BusinessException.class, () -> rewards.claim(another, RewardTasks.Key.WEEKLY_CHECKIN, monday));
            setTime(settings, "2030-01-09T00:00:00Z");
            rewards.checkin(another, settings.today());
            long beforeWeeklyGrant = ledger.balance(another);
            concurrent(() -> rewards.claim(another, RewardTasks.Key.WEEKLY_CHECKIN, monday),
                    () -> rewards.claim(another, RewardTasks.Key.WEEKLY_CHECKIN, monday));
            assertEquals(beforeWeeklyGrant + 100, ledger.balance(another));
        }
    }

    private Object reserve(AiCreditRequests requests, long user, String key) {
        try { return requests.reserve(user, AiCreditRequests.Kind.CONFIG_TEST, key, "input", null); }
        catch (BusinessException e) {
            assertEquals("AI_CREDIT_INSUFFICIENT", e.getReason());
            return null;
        }
    }

    private long user(GrowthDb db) {
        return db.insert("INSERT INTO user(username,role,status,deleted) VALUES (?,'USER',1,0)", UUID.randomUUID().toString());
    }

    private void verify(GrowthDb db, long user, long identity) {
        byte[] fingerprint = java.nio.ByteBuffer.allocate(32).putLong(identity).array();
        db.jdbc.update("""
                INSERT INTO signup_verified_identity(user_id,channel,target_fingerprint,masked_target,verified_at)
                VALUES (?,'EMAIL',?,'t***@example.org',UTC_TIMESTAMP(6))
                """, user, fingerprint);
    }

    private void concurrent(Callable<?> first, Callable<?> second) throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        try {
            var a = executor.submit(first);
            var b = executor.submit(second);
            a.get(10, TimeUnit.SECONDS);
            b.get(10, TimeUnit.SECONDS);
        } finally { executor.shutdownNow(); }
    }

    private void setTime(GrowthSettings settings, String value) {
        settings.useClock(Clock.fixed(Instant.parse(value), ZoneOffset.UTC));
    }
}
