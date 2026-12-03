package com.wujie.im.service.growth;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
class GrowthReconciliation {
    private final GrowthSettings settings;
    private final GrowthDb db;

    @Scheduled(cron = "0 15 4 * * *", zone = "Asia/Shanghai")
    void check() {
        if (!settings.enabled()) return;
        long balances = db.number("""
                SELECT COUNT(*) FROM (
                    SELECT user_id,SUM(delta) AS expected FROM ai_credit_ledger GROUP BY user_id
                ) l LEFT JOIN ai_credit_account a ON a.user_id=l.user_id
                WHERE a.user_id IS NULL OR a.balance<>l.expected
                """);
        long orphanBalances = db.number("""
                SELECT COUNT(*) FROM ai_credit_account a WHERE a.balance<>0 AND
                    NOT EXISTS(SELECT 1 FROM ai_credit_ledger l WHERE l.user_id=a.user_id)
                """);
        long weeks = db.number("""
                SELECT COUNT(*) FROM signup_inviter_week w LEFT JOIN (
                    SELECT inviter_user_id,reward_week,COUNT(*) AS total
                    FROM signup_referral WHERE status='REWARDED' GROUP BY inviter_user_id,reward_week
                ) r ON r.inviter_user_id=w.inviter_user_id AND r.reward_week=w.week_start
                WHERE w.awarded_count<>COALESCE(r.total,0)
                """);
        if (balances + orphanBalances + weeks > 0) {
            log.error("Growth reconciliation found {} balance, {} missing ledger and {} inviter-week discrepancies",
                    balances, orphanBalances, weeks);
        }
    }
}
