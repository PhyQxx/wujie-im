package com.wujie.im.service.growth;

import com.wujie.im.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.wujie.im.service.growth.GrowthSettings.*;

@Service
@RequiredArgsConstructor
public class SignupReferrals {
    private record Code(long id, long owner, String key, boolean active) {}
    private record Referral(long inviter, String state, LocalDateTime firstChat) {}
    private record Identity(long id, String channel, byte[] fingerprint) {}

    private static final String ADMIN_STATE = """
            CASE WHEN i.status='PENDING' AND i.first_valid_ai_at IS NOT NULL AND first_verification.id IS NOT NULL
                THEN 'PROCESSING' ELSE i.status END
            """.strip();

    private static final String REGISTRATION_ROWS = """
            SELECT u.id AS user_id,u.username,u.deleted,up.nickname,
                   COALESCE(r.method,'LEGACY_UNKNOWN') AS method,COALESCE(r.source,'LEGACY_UNKNOWN') AS source,
                   r.registered_at,i.inviter_user_id,iu.username AS inviter_username,%s AS status,
                   i.first_valid_ai_at,i.reward_week,i.rewarded_at,i.reward_amount,i.reward_ledger_id,i.reason,
                   COALESCE(v.channel,first_verification.channel) AS verified_channel,
                   COALESCE(v.verified_at,first_verification.verified_at) AS verified_at
            FROM user u LEFT JOIN user_registration r ON r.user_id=u.id
            LEFT JOIN signup_referral i ON i.invitee_user_id=u.id LEFT JOIN user iu ON iu.id=i.inviter_user_id
            LEFT JOIN user_profile up ON up.id=(SELECT MIN(p.id) FROM user_profile p WHERE p.user_id=u.id)
            LEFT JOIN signup_verified_identity v ON v.id=i.verified_identity_id
            LEFT JOIN signup_verified_identity first_verification ON first_verification.id=(
                SELECT vi.id FROM signup_verified_identity vi WHERE vi.user_id=u.id ORDER BY vi.verified_at,vi.id LIMIT 1)
            """.formatted(ADMIN_STATE);

    private final GrowthDb db;
    private final GrowthSettings settings;
    private final CreditLedger ledger;
    private final RewardPolicyService policies;
    private final SecureRandom random = new SecureRandom();

    public boolean enabled() { return settings.enabled(); }

    public Map<String, Object> preview(String key) {
        if (!enabled() || !validKey(key)) return Map.of("status", "INVALID");
        String name = db.one("""
                SELECT COALESCE(NULLIF(p.nickname,''),u.username) FROM signup_invite_code c
                JOIN user u ON u.id=c.active_owner_id LEFT JOIN user_profile p ON p.user_id=u.id
                WHERE c.code=? AND u.status=1 AND u.deleted=0 AND u.role<>'ROBOT' ORDER BY p.id LIMIT 1
                """, (rs, row) -> rs.getString(1), key);
        return name == null ? Map.of("status", "INVALID") : Map.of("status", "VALID", "inviterNickname", name);
    }

    public void validate(String key) {
        if (!"VALID".equals(preview(key).get("status"))) throw invalid();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void register(long user, String method, String inviteKey) {
        if (!enabled()) {
            if (inviteKey != null) throw invalid();
            return;
        }
        Code code = inviteKey == null ? null : lockCode(inviteKey);
        if (code != null && code.owner() == user) throw invalid();
        var now = settings.now();
        var policy = policies.registration(now);
        db.jdbc.update("INSERT INTO user_registration(user_id,method,source,registered_at,registration_policy_id) VALUES (?,?,?,?,?)",
                user, method, code == null ? "DIRECT" : "INVITE", now, policy.id());
        if (code != null) db.jdbc.update("""
                INSERT INTO signup_referral(invitee_user_id,inviter_user_id,invite_code_id,registered_at) VALUES (?,?,?,?)
                """, user, code.owner(), code.id(), now);
        int grant = policy.amount("signupCredit");
        if (grant > 0) ledger.change(user, CreditLedger.Type.SIGNUP_GRANT, Long.toString(user), grant, policy.id(), null, null);
    }

    @Transactional
    public Map<String, Object> rotate(long user, String requestId) {
        db.requireActive(user, true);
        requestId = GrowthDb.requestId(requestId);
        Code existing = db.one("""
                SELECT id,owner_user_id,code,active_owner_id FROM signup_invite_code
                WHERE owner_user_id=? AND rotation_request_id=?
                """, this::code, user, requestId);
        if (existing != null) return Map.of("shareUrl", settings.shareUrl(existing.key()), "active", existing.active());
        var now = settings.now();
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        String key = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        db.jdbc.update("UPDATE signup_invite_code SET active_owner_id=NULL,revoked_at=? WHERE active_owner_id=?", now, user);
        db.jdbc.update("""
                INSERT INTO signup_invite_code(owner_user_id,code,active_owner_id,rotation_request_id,created_at) VALUES (?,?,?,?,?)
                """, user, key, user, requestId, now);
        return Map.of("shareUrl", settings.shareUrl(key), "active", true);
    }

    private Code lockCode(String key) {
        if (!validKey(key)) throw invalid();
        Code current = db.one("SELECT id,owner_user_id,code,active_owner_id FROM signup_invite_code WHERE code=?",
                this::code, key);
        if (current == null || !current.active() || !db.active(current.owner(), true)) throw invalid();
        Code locked = db.one("SELECT id,owner_user_id,code,active_owner_id FROM signup_invite_code WHERE id=? FOR UPDATE",
                this::code, current.id());
        if (locked == null || !locked.active()) throw invalid();
        return locked;
    }

    private static boolean validKey(String key) { return key != null && key.matches("[A-Za-z0-9_-]{22}"); }
    private static BusinessException invalid() { return new BusinessException(409, "邀请链接已失效，可选择普通注册", "INVITE_INVALID"); }

    private Code code(ResultSet rs, int row) throws SQLException {
        return new Code(rs.getLong("id"), rs.getLong("owner_user_id"), rs.getString("code"), rs.getObject("active_owner_id") != null);
    }

    public Map<String, Object> overview(long user, List<String> channels) {
        Code current = db.one("SELECT id,owner_user_id,code,active_owner_id FROM signup_invite_code WHERE active_owner_id=?", this::code, user);
        var week = week(settings.today());
        var policy = policies.forDay(RewardPolicyService.Scope.WEEKLY, week);
        Map<String, Object> result = db.one("""
                SELECT COUNT(*) AS registeredCount,
                       COALESCE(SUM(status IN ('PENDING','PROCESSING','IDENTITY_ALREADY_USED')),0) AS pendingCount,
                       COALESCE(SUM(status IN ('REWARDED','WEEKLY_CAP_REACHED')),0) AS activatedCount,
                       COALESCE(SUM(status='REWARDED'),0) AS rewardedCount,
                       COALESCE(SUM(reward_amount),0) AS totalInviteCredit
                FROM signup_referral WHERE inviter_user_id=?
                """, (rs, row) -> {
            Map<String, Object> counts = new LinkedHashMap<>();
            for (String name : List.of("registeredCount", "pendingCount", "activatedCount", "rewardedCount")) counts.put(name, rs.getLong(name));
            counts.put("totalInviteCredit", rs.getString("totalInviteCredit"));
            return counts;
        }, user);
        result.put("shareUrl", current == null ? null : settings.shareUrl(current.key()));
        result.put("weekStart", week);
        result.put("weekRewardedCount", db.number("SELECT awarded_count FROM signup_inviter_week WHERE inviter_user_id=? AND week_start=?", user, week));
        result.put("weekRewardLimit", policy.amount("inviteMaxUsers"));
        result.put("activation", activation(user, channels));
        return result;
    }

    public Map<String, Object> activation(long user, List<String> channels) {
        return db.one("""
                SELECT status,first_valid_ai_at,EXISTS(SELECT 1 FROM signup_verified_identity v WHERE v.user_id=r.invitee_user_id) AS verified
                FROM signup_referral r WHERE invitee_user_id=?
                """, (rs, row) -> {
            boolean first = rs.getObject("first_valid_ai_at") != null;
            boolean verified = rs.getBoolean("verified");
            String state = rs.getString("status");
            if (first && verified && "PENDING".equals(state)) state = "PROCESSING";
            return Map.of("status", state, "firstAiCompleted", first, "verificationCompleted", verified,
                    "availableVerificationChannels", channels);
        }, user);
    }

    @Transactional
    public void settle(long invitee) {
        Referral referral = db.one("SELECT inviter_user_id,status,first_valid_ai_at FROM signup_referral WHERE invitee_user_id=? FOR UPDATE",
                (rs, row) -> new Referral(rs.getLong(1), rs.getString(2), rs.getObject(3, LocalDateTime.class)), invitee);
        if (referral == null || referral.firstChat() == null ||
                List.of("REWARDED", "WEEKLY_CAP_REACHED", "INELIGIBLE").contains(referral.state())) return;
        var identities = db.jdbc.query("""
                SELECT id,channel,target_fingerprint FROM signup_verified_identity WHERE user_id=? ORDER BY verified_at,id
                """, (rs, row) -> new Identity(rs.getLong(1), rs.getString(2), rs.getBytes(3)), invitee);
        if (identities.isEmpty()) return;
        long inviter = referral.inviter();
        if (!db.active(inviter, false) || !db.active(invitee, false)) {
            updateState(invitee, "INELIGIBLE", "ACCOUNT_UNAVAILABLE");
            return;
        }
        LocalDate week = week(day(referral.firstChat()));
        var policy = policies.forDay(RewardPolicyService.Scope.WEEKLY, week);
        db.jdbc.update("""
                INSERT INTO signup_inviter_week(inviter_user_id,week_start,awarded_count,policy_id) VALUES (?,?,0,?)
                ON DUPLICATE KEY UPDATE inviter_user_id=inviter_user_id
                """, inviter, week, policy.id());
        long used = db.number("SELECT awarded_count FROM signup_inviter_week WHERE inviter_user_id=? AND week_start=? FOR UPDATE", inviter, week);
        if (used >= policy.amount("inviteMaxUsers")) {
            db.jdbc.update("""
                    UPDATE signup_referral SET status='WEEKLY_CAP_REACHED',reason='WEEKLY_CAP_REACHED',reward_week=?,reward_policy_id=?
                    WHERE invitee_user_id=?
                    """, week, policy.id(), invitee);
            return;
        }
        var now = settings.now();
        Identity selected = null;
        for (var identity : identities) {
            if (db.jdbc.update("""
                    INSERT IGNORE INTO signup_referral_identity_use(channel,target_fingerprint,invitee_user_id,rewarded_at)
                    VALUES (?,?,?,?)
                    """, identity.channel(), identity.fingerprint(), invitee, now) == 1) {
                selected = identity;
                break;
            }
        }
        if (selected == null) {
            updateState(invitee, "IDENTITY_ALREADY_USED", "IDENTITY_ALREADY_USED");
            return;
        }
        int amount = policy.amount("inviteCredit");
        var entry = ledger.change(inviter, CreditLedger.Type.INVITE_GRANT, Long.toString(invitee), amount, policy.id(), null, null);
        db.jdbc.update("UPDATE signup_inviter_week SET awarded_count=awarded_count+1 WHERE inviter_user_id=? AND week_start=?", inviter, week);
        db.jdbc.update("""
                UPDATE signup_referral SET status='REWARDED',reason=NULL,verified_identity_id=?,reward_week=?,
                    reward_policy_id=?,reward_amount=?,reward_ledger_id=?,rewarded_at=? WHERE invitee_user_id=?
                """, selected.id(), week, policy.id(), amount, Long.parseLong(entry.ledgerId()), now, invitee);
    }

    private void updateState(long invitee, String status, String reason) {
        db.jdbc.update("UPDATE signup_referral SET status=?,reason=? WHERE invitee_user_id=?", status, reason, invitee);
    }

    public Map<String, Object> adminDetail(long user) {
        var result = db.one(REGISTRATION_ROWS + " WHERE u.id=?", this::registration, user);
        if (result == null) throw BusinessException.notFound("账号不存在");
        return result;
    }

    public Map<String, Object> adminList(Long userId, Long inviter, String method, String source, String state, String keyword,
                                         LocalDateTime from, LocalDateTime until, Long cursor, Integer limit) {
        var sql = new StringBuilder(REGISTRATION_ROWS + " WHERE u.id<? AND COALESCE(u.role,'')<>'ROBOT'");
        var args = new ArrayList<Object>(List.of(cursor == null ? Long.MAX_VALUE : cursor));
        filter(sql, args, "u.id", userId);
        filter(sql, args, "i.inviter_user_id", inviter);
        filter(sql, args, "COALESCE(r.method,'LEGACY_UNKNOWN')", method);
        filter(sql, args, "COALESCE(r.source,'LEGACY_UNKNOWN')", source);
        filter(sql, args, "(" + ADMIN_STATE + ")", state);
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (LOCATE(?,u.username)>0 OR LOCATE(?,up.nickname)>0 OR LOCATE(?,iu.username)>0)");
            args.addAll(List.of(keyword, keyword, keyword));
        }
        if (from != null) { sql.append(" AND r.registered_at>=?"); args.add(from); }
        if (until != null) { sql.append(" AND r.registered_at<?"); args.add(until); }
        int size = Math.min(100, Math.max(1, limit == null ? 30 : limit));
        sql.append(" ORDER BY u.id DESC LIMIT ?");
        args.add(size + 1);
        var result = db.jdbc.query(sql.toString(), this::registration, args.toArray());
        var page = new LinkedHashMap<String, Object>();
        page.put("items", result.subList(0, Math.min(size, result.size())));
        page.put("nextCursor", result.size() > size ? result.get(size - 1).get("userId") : null);
        return page;
    }

    private void filter(StringBuilder sql, List<Object> args, String field, Object value) {
        if (value == null || "".equals(value)) return;
        sql.append(" AND ").append(field).append("=?");
        args.add(value);
    }

    private Map<String, Object> registration(ResultSet rs, int row) throws SQLException {
        var result = new LinkedHashMap<String, Object>();
        for (String field : List.of("user_id", "username", "nickname", "method", "source", "inviter_user_id", "inviter_username",
                "status", "reward_week", "reward_amount", "reward_ledger_id", "verified_channel", "reason")) {
            StringBuilder key = new StringBuilder();
            for (String part : field.split("_")) key.append(key.isEmpty() ? part : Character.toUpperCase(part.charAt(0)) + part.substring(1));
            result.put(key.toString(), rs.getString(field));
        }
        for (var field : Map.of("registered_at", "registeredAt", "first_valid_ai_at", "firstValidAiAt",
                "verified_at", "verifiedAt", "rewarded_at", "rewardedAt").entrySet()) {
            result.put(field.getValue(), timestamp(rs.getObject(field.getKey(), LocalDateTime.class)));
        }
        result.put("deleted", rs.getBoolean("deleted"));
        return result;
    }
}
