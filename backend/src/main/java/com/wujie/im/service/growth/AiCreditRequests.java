package com.wujie.im.service.growth;

import com.wujie.im.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import static com.wujie.im.service.growth.CreditLedger.Type.*;

@Service
@RequiredArgsConstructor
public class AiCreditRequests {
    public enum Kind { PRIVATE_CHAT, GROUP_CHAT, CHANNEL_DISCUSSION, REGENERATE, SUMMARY, CONFIG_TEST }
    public record Request(long id, long user, State state, boolean created, String reply) {}
    public enum State { RESERVED, DISPATCHING, COMPLETED, STOPPED, FAILED, TIMED_OUT, REFUNDED, DISPATCH_UNKNOWN, DISPATCH_CONFIRMED }
    private record Existing(long id, byte[] input, State state, String reply) {}

    private final GrowthDb db;
    private final GrowthSettings settings;
    private final CreditLedger ledger;

    public boolean enabled() { return settings.enabled(); }

    @Transactional
    public Request reserve(long user, Kind kind, String key, String input, Long source) {
        db.requireActive(user, true);
        byte[] digest = digest(input);
        Existing prior = db.one("""
                SELECT id,input_digest,state,pending_reply FROM ai_credit_request WHERE user_id=? AND kind=? AND request_key=?
                """, (rs, row) -> new Existing(rs.getLong(1), rs.getBytes(2), State.valueOf(rs.getString(3)), rs.getString(4)), user, kind.name(), key);
        if (prior != null) {
            if (!MessageDigest.isEqual(digest, prior.input())) {
                throw new BusinessException(409, "请求编号已用于不同的 AI 请求", "IDEMPOTENCY_CONFLICT");
            }
            return new Request(prior.id(), user, prior.state(), false, prior.reply());
        }
        var now = settings.now();
        long id = db.insert("""
                INSERT INTO ai_credit_request(user_id,kind,request_key,input_digest,source_message_id,state,reserved_at,updated_at)
                VALUES (?,?,?,?,?,'RESERVED',?,?)
                """, user, kind.name(), key, digest, source, now, now);
        ledger.change(user, AI_RESERVE, Long.toString(id), -1, null, null, null);
        return new Request(id, user, State.RESERVED, true, null);
    }

    public boolean dispatch(Request request) {
        var now = settings.now();
        return db.jdbc.update("""
                UPDATE ai_credit_request SET state='DISPATCHING',dispatching_at=?,updated_at=? WHERE id=? AND state='RESERVED'
                """, now, now, request.id()) == 1;
    }

    public void finish(Request request, State state, String reply) {
        var now = settings.now();
        db.jdbc.update("""
                UPDATE ai_credit_request SET state=?,pending_reply=?,finished_at=?,updated_at=? WHERE id=? AND state='DISPATCHING'
                """, state.name(), reply, now, now, request.id());
    }

    @Transactional
    public void refund(Request request) {
        var now = settings.now();
        if (db.jdbc.update("""
                UPDATE ai_credit_request SET state='REFUNDED',finished_at=?,updated_at=? WHERE id=? AND state='RESERVED'
                """, now, now, request.id()) == 1) {
            ledger.change(request.user(), AI_REFUND, Long.toString(request.id()), 1, null, null, null);
        }
    }

    public void linkReply(long requestId, long replyId) {
        db.jdbc.update("UPDATE ai_credit_request SET reply_message_id=?,pending_reply=NULL WHERE id=? AND reply_message_id IS NULL", replyId, requestId);
    }

    public void recover() {
        if (!enabled()) return;
        var now = settings.now();
        db.jdbc.update("""
                UPDATE ai_credit_request SET state='DISPATCH_UNKNOWN',finished_at=?,updated_at=?
                WHERE state='DISPATCHING' AND updated_at<?
                """, now, now, now.minusMinutes(15));
        db.jdbc.update("""
                UPDATE ai_credit_request SET pending_reply=NULL
                WHERE kind IN ('SUMMARY','CONFIG_TEST') AND pending_reply IS NOT NULL AND updated_at<?
                """, now.minusDays(1));
    }

    public java.util.List<java.util.Map<String, String>> unknown() {
        return db.jdbc.query("""
                SELECT id,user_id,kind,dispatching_at FROM ai_credit_request
                WHERE state='DISPATCH_UNKNOWN' ORDER BY updated_at DESC LIMIT 50
                """, (rs, row) -> java.util.Map.of("id", rs.getString(1), "userId", rs.getString(2), "kind", rs.getString(3),
                "dispatchingAt", GrowthSettings.timestamp(rs.getObject(4, java.time.LocalDateTime.class))));
    }

    @Transactional
    public void resolveUnknown(long operator, long requestId, boolean sent, String explanation) {
        db.requireActive(operator, true);
        String reason = GrowthDb.reason(explanation);
        long owner = db.number("SELECT user_id FROM ai_credit_request WHERE id=? AND state='DISPATCH_UNKNOWN' FOR UPDATE", requestId);
        if (owner == 0) throw BusinessException.notFound("请求不存在或已处理");
        var now = settings.now();
        db.jdbc.update("UPDATE ai_credit_request SET state=?,finished_at=?,updated_at=? WHERE id=?",
                sent ? State.DISPATCH_CONFIRMED.name() : State.REFUNDED.name(), now, now, requestId);
        if (!sent) ledger.change(owner, AI_REFUND, Long.toString(requestId), 1, null, operator, reason);
        db.jdbc.update("""
                INSERT INTO ai_credit_review(request_id,operator_id,sent,reason,created_at) VALUES (?,?,?,?,?)
                """, requestId, operator, sent, reason, now);
    }

    public java.util.List<Request> staleReservations() {
        if (!enabled()) return java.util.List.of();
        return db.jdbc.query("""
                SELECT id,user_id FROM ai_credit_request WHERE state='RESERVED' AND updated_at<? ORDER BY updated_at LIMIT 50
                """, (rs, row) -> new Request(rs.getLong(1), rs.getLong(2), State.RESERVED, false, null), settings.now().minusMinutes(2));
    }

    private static byte[] digest(String text) {
        try { return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
