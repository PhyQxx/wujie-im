package com.wujie.im.service.growth;

import com.wujie.im.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CreditLedger {
    public enum Type { SIGNUP_GRANT, CHECKIN_GRANT, TASK_GRANT, INVITE_GRANT, AI_RESERVE, AI_REFUND, ADMIN_ADJUST }
    public record Entry(String ledgerId, Type type, String delta, String balanceAfter, String createdAt,
                        String policyId, String actorUserId, String reason) {}
    public record Page(List<Entry> items, String nextCursor) {}

    private final GrowthDb db;
    private final GrowthSettings settings;

    public long balance(long user) {
        return db.number("SELECT balance FROM ai_credit_account WHERE user_id=?", user);
    }

    long lock(long user) {
        db.jdbc.update("""
                INSERT INTO ai_credit_account(user_id,balance,updated_at) VALUES (?,0,?)
                ON DUPLICATE KEY UPDATE user_id=user_id
                """, user, settings.now());
        return db.number("SELECT balance FROM ai_credit_account WHERE user_id=? FOR UPDATE", user);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Entry change(long user, Type type, String key, long delta, Long policy, Long actor, String reason) {
        long current = lock(user);
        Entry prior = db.one("SELECT * FROM ai_credit_ledger WHERE type=? AND biz_key=? AND user_id=?",
                this::entry, type.name(), key, user);
        if (prior != null) {
            if (!prior.delta().equals(Long.toString(delta)) || !java.util.Objects.equals(prior.reason(), reason)) {
                throw new BusinessException(409, "请求编号已用于另一笔操作", "IDEMPOTENCY_CONFLICT");
            }
            return prior;
        }
        long updated;
        try { updated = Math.addExact(current, delta); }
        catch (ArithmeticException e) { throw BusinessException.badRequest("额度超出允许范围"); }
        if (updated < 0) {
            if (type == Type.AI_RESERVE) throw new BusinessException(429, "AI 额度已用完", "AI_CREDIT_INSUFFICIENT");
            throw new BusinessException(409, "调整后余额不能低于零", "CREDIT_BALANCE_CONFLICT");
        }
        var now = settings.now();
        db.jdbc.update("UPDATE ai_credit_account SET balance=?,updated_at=? WHERE user_id=?", updated, now, user);
        long id = db.insert("""
                INSERT INTO ai_credit_ledger(user_id,type,biz_key,delta,balance_after,policy_id,actor_user_id,reason,created_at)
                VALUES (?,?,?,?,?,?,?,?,?)
                """, user, type.name(), key, delta, updated, policy, actor, reason, now);
        return new Entry(Long.toString(id), type, Long.toString(delta), Long.toString(updated), GrowthSettings.timestamp(now),
                policy == null ? null : policy.toString(), actor == null ? null : actor.toString(), reason);
    }

    @Transactional
    public Map<String, Object> adjust(long operator, long user, String requestId, long delta, String reason) {
        settings.requireEnabled();
        db.requireActive(operator, true);
        db.requireActive(user, false);
        if (delta == 0 || delta < -100000 || delta > 100000) throw BusinessException.badRequest("单笔调整范围为正负 100000 次");
        String key = operator + ":" + GrowthDb.requestId(requestId);
        var target = db.one("SELECT user_id FROM ai_credit_ledger WHERE type='ADMIN_ADJUST' AND biz_key=?", (rs, row) -> rs.getLong(1), key);
        if (target != null && target != user) throw new BusinessException(409, "请求编号已用于另一笔操作", "IDEMPOTENCY_CONFLICT");
        var entry = change(user, Type.ADMIN_ADJUST, key, delta, null, operator, GrowthDb.reason(reason));
        return Map.of("ledgerId", entry.ledgerId(), "balance", Long.toString(balance(user)));
    }

    Entry byId(long id) {
        return db.one("SELECT * FROM ai_credit_ledger WHERE id=?", this::entry, id);
    }

    public Page userPage(long user, Type type, Long cursor, Integer limit) {
        Page page = page(user, type, cursor, limit, null, null);
        return new Page(page.items().stream().map(entry -> new Entry(entry.ledgerId(), entry.type(), entry.delta(),
                entry.balanceAfter(), entry.createdAt(), null, null, null)).toList(), page.nextCursor());
    }

    public Page page(long user, Type type, Long cursor, Integer limit, LocalDateTime from, LocalDateTime until) {
        var sql = new StringBuilder("SELECT * FROM ai_credit_ledger WHERE user_id=? AND id<?");
        var args = new ArrayList<Object>(List.of(user, cursor == null ? Long.MAX_VALUE : cursor));
        if (type != null) { sql.append(" AND type=?"); args.add(type.name()); }
        if (from != null) { sql.append(" AND created_at>=?"); args.add(from); }
        if (until != null) { sql.append(" AND created_at<?"); args.add(until); }
        int size = Math.min(100, Math.max(1, limit == null ? 30 : limit));
        sql.append(" ORDER BY id DESC LIMIT ?");
        args.add(size + 1);
        var rows = db.jdbc.query(sql.toString(), this::entry, args.toArray());
        return new Page(rows.subList(0, Math.min(size, rows.size())), rows.size() > size ? rows.get(size - 1).ledgerId() : null);
    }

    static Map<String, Object> credited(Entry entry, long balance) {
        var result = new LinkedHashMap<String, Object>();
        result.put("credited", entry.delta());
        result.put("ledgerId", entry.ledgerId());
        result.put("balance", Long.toString(balance));
        return result;
    }

    private Entry entry(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new Entry(rs.getString("id"), Type.valueOf(rs.getString("type")), rs.getString("delta"), rs.getString("balance_after"),
                GrowthSettings.timestamp(rs.getObject("created_at", LocalDateTime.class)), rs.getString("policy_id"),
                rs.getString("actor_user_id"), rs.getString("reason"));
    }
}
