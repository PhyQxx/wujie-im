package com.wujie.im.service.growth;

import com.wujie.im.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static com.wujie.im.service.growth.CreditLedger.Type.*;
import static com.wujie.im.service.growth.GrowthSettings.*;

@Service
@RequiredArgsConstructor
public class RewardTasks {
    public enum Key {
        DAILY_AI_CHAT(RewardPolicyService.Scope.DAILY, "aiChatTarget", "aiChatCredit"),
        WEEKLY_CHECKIN(RewardPolicyService.Scope.WEEKLY, "checkinDaysTarget", "weeklyCredit");

        final RewardPolicyService.Scope scope;
        final String target;
        final String credit;

        Key(RewardPolicyService.Scope scope, String target, String credit) {
            this.scope = scope;
            this.target = target;
            this.credit = credit;
        }

        LocalDate start(LocalDate date) { return this == DAILY_AI_CHAT ? date : week(date); }
        LocalDate end(LocalDate start) { return this == DAILY_AI_CHAT ? start.plusDays(1) : start.plusWeeks(1); }
    }

    private record Progress(int progress, long policyId, Long ledgerId) {}
    private record Task(Key key, LocalDate periodStart, String endsAt, int target, int progress, int credit, String state) {}

    private final GrowthDb db;
    private final GrowthSettings settings;
    private final RewardPolicyService policies;
    private final CreditLedger ledger;
    private final GrowthOutbox outbox;

    public Map<String, Object> overview(long user) {
        var now = settings.now();
        LocalDate today = day(now);
        long checkinId = checkinId(user, today);
        return Map.of("balance", Long.toString(ledger.balance(user)), "serverTime", timestamp(now), "timezone", ZONE.getId(),
                "checkin", Map.of("signDate", today, "done", checkinId != 0,
                        "credit", policies.forDay(RewardPolicyService.Scope.DAILY, today).amount("checkinCredit"),
                        "endsAt", timestamp(utcStart(today.plusDays(1)))),
                "tasks", List.of(task(user, Key.DAILY_AI_CHAT, today), task(user, Key.WEEKLY_CHECKIN, week(today))));
    }

    @Transactional
    public Map<String, Object> checkin(long user, LocalDate requested) {
        db.requireActive(user, true);
        long existing = checkinId(user, requested);
        if (existing != 0) return CreditLedger.credited(ledger.byId(existing), ledger.balance(user));
        LocalDateTime now = settings.now();
        LocalDate today = day(now);
        if (!today.equals(requested)) throw new BusinessException(409, "签到日期已切换，请刷新", "CHECKIN_PERIOD_ENDED");
        var policy = policies.forDay(RewardPolicyService.Scope.DAILY, today);
        LocalDate monday = week(today);
        increment(user, Key.WEEKLY_CHECKIN, monday);
        var entry = ledger.change(user, CHECKIN_GRANT, user + ":" + today, policy.amount("checkinCredit"), policy.id(), null, null);
        db.jdbc.update("""
                INSERT INTO reward_checkin(user_id,sign_date,week_start,policy_id,ledger_id,created_at) VALUES (?,?,?,?,?,?)
                """, user, today, monday, policy.id(), Long.parseLong(entry.ledgerId()), now);
        return CreditLedger.credited(entry, ledger.balance(user));
    }

    @Transactional
    public Map<String, Object> claim(long user, Key key, LocalDate start) {
        db.requireActive(user, true);
        var progress = progress(user, key, start, true);
        if (progress != null && progress.ledgerId() != null) {
            return claimed(ledger.byId(progress.ledgerId()), user);
        }
        var now = settings.now();
        if (!key.start(day(now)).equals(start)) throw new BusinessException(409, "任务周期已结束，请刷新", "TASK_PERIOD_ENDED");
        var policy = progress == null ? policies.forDay(key.scope, start) : policies.byId(progress.policyId());
        if (progress == null || progress.progress() < policy.amount(key.target)) {
            throw new BusinessException(409, "任务尚未达标", "TASK_NOT_READY");
        }
        var entry = ledger.change(user, TASK_GRANT, user + ":" + key + ":" + start, policy.amount(key.credit), policy.id(), null, null);
        db.jdbc.update("""
                UPDATE reward_task_progress SET claimed_at=?,ledger_id=? WHERE user_id=? AND task_key=? AND period_start=?
                """, now, Long.parseLong(entry.ledgerId()), user, key.name(), start);
        return claimed(entry, user);
    }

    private Map<String, Object> claimed(CreditLedger.Entry entry, long user) {
        var result = CreditLedger.credited(entry, ledger.balance(user));
        result.put("state", "CLAIMED");
        return result;
    }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void validChat(long requestId, long user, long source, long reply) {
        db.number("SELECT invitee_user_id FROM signup_referral WHERE invitee_user_id=? FOR UPDATE", user);
        LocalDateTime now = settings.now();
        int inserted = db.jdbc.update("""
                INSERT IGNORE INTO reward_valid_ai_chat(ai_request_id,user_id,source_message_id,reply_message_id,completed_at)
                VALUES (?,?,?,?,?)
                """, requestId, user, source, reply, now);
        if (inserted == 0) return;
        increment(user, Key.DAILY_AI_CHAT, day(now));
        int first = db.jdbc.update("""
                UPDATE signup_referral SET first_valid_ai_at=?,first_ai_request_id=?
                WHERE invitee_user_id=? AND first_valid_ai_at IS NULL
                """, now, requestId, user);
        if (first == 1) outbox.add("VALID_AI_CHAT_COMPLETED", Long.toString(requestId), Map.of("userId", user));
    }

    private void increment(long user, Key key, LocalDate start) {
        long policy = policies.forDay(key.scope, start).id();
        db.jdbc.update("""
                INSERT INTO reward_task_progress(user_id,task_key,period_start,policy_id,progress) VALUES (?,?,?,?,1)
                ON DUPLICATE KEY UPDATE progress=progress+1
                """, user, key.name(), start, policy);
    }

    private Task task(long user, Key key, LocalDate start) {
        var progress = progress(user, key, start, false);
        var policy = progress == null ? policies.forDay(key.scope, start) : policies.byId(progress.policyId());
        int target = policy.amount(key.target);
        int count = progress == null ? 0 : progress.progress();
        String state = progress != null && progress.ledgerId() != null ? "CLAIMED" : count >= target ? "CLAIMABLE" : "IN_PROGRESS";
        return new Task(key, start, timestamp(utcStart(key.end(start))), target, Math.min(count, target), policy.amount(key.credit), state);
    }

    private Progress progress(long user, Key key, LocalDate start, boolean lock) {
        return db.one("""
                        SELECT progress,policy_id,ledger_id FROM reward_task_progress
                        WHERE user_id=? AND task_key=? AND period_start=?
                        """ + (lock ? " FOR UPDATE" : ""),
                (rs, row) -> new Progress(rs.getInt(1), rs.getLong(2), rs.getObject(3, Long.class)), user, key.name(), start);
    }

    private long checkinId(long user, LocalDate date) {
        return db.number("SELECT ledger_id FROM reward_checkin WHERE user_id=? AND sign_date=?", user, date);
    }
}
