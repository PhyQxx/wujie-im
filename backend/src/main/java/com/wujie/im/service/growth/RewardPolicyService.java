package com.wujie.im.service.growth;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wujie.im.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.wujie.im.service.growth.GrowthSettings.*;

@Service
@RequiredArgsConstructor
public class RewardPolicyService {
    public enum Scope { REGISTRATION, DAILY, WEEKLY }

    private record Range(int min, int max) {}
    private static final Range CREDIT = new Range(1, 100000);
    private static final Map<Scope, Map<String, Range>> FIELDS = Map.of(
            Scope.REGISTRATION, Map.of("signupCredit", new Range(0, 100000)),
            Scope.DAILY, Map.of("checkinCredit", CREDIT, "aiChatTarget", new Range(1, 100), "aiChatCredit", CREDIT),
            Scope.WEEKLY, Map.of("weeklyCredit", CREDIT, "checkinDaysTarget", new Range(1, 7),
                    "inviteCredit", CREDIT, "inviteMaxUsers", new Range(0, 1000)));

    private static final String COLUMNS = "p.id,p.values_json,p.effective_at,p.reason,p.operator_id";
    private final GrowthDb db;
    private final GrowthSettings settings;
    private final ObjectMapper json;

    public record Policy(String versionId, Map<String, Integer> values, String effectiveAt, String reason, String operatorId) {
        public long id() { return Long.parseLong(versionId); }
        public int amount(String key) { return values.get(key); }
    }

    public Policy registration(LocalDateTime at) {
        return db.one("SELECT " + COLUMNS + " FROM reward_policy_version p WHERE scope='REGISTRATION' "
                + "AND effective_at<=? ORDER BY effective_at DESC,id DESC LIMIT 1", this::read, at);
    }

    public Policy forDay(Scope scope, LocalDate date) {
        return db.one("SELECT " + COLUMNS + " FROM reward_policy_schedule s JOIN reward_policy_version p ON p.id=s.version_id"
                + " WHERE s.scope=? AND s.effective_date<=? ORDER BY s.effective_date DESC LIMIT 1", this::read, scope.name(), date);
    }

    public Policy byId(long id) {
        return db.one("SELECT " + COLUMNS + " FROM reward_policy_version p WHERE id=?", this::read, id);
    }

    private Policy read(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        try {
            return new Policy(rs.getString("id"), json.readValue(rs.getString("values_json"), new TypeReference<>() {}),
                    timestamp(rs.getObject("effective_at", LocalDateTime.class)), rs.getString("reason"), rs.getString("operator_id"));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("无法读取奖励配置", e);
        }
    }

    public Map<String, Object> view(Long before) {
        var result = new LinkedHashMap<String, Object>();
        for (Scope scope : Scope.values()) {
            var now = settings.now();
            var current = scope == Scope.REGISTRATION ? registration(now) : forDay(scope, day(now));
            var pending = scope == Scope.REGISTRATION ? current : forDay(scope, next(scope, day(now)));
            result.put(scope.name(), Map.of("current", current, "scheduled", pending));
        }
        var history = db.jdbc.query("SELECT p.scope," + COLUMNS + " FROM reward_policy_version p "
                        + "WHERE id<? ORDER BY id DESC LIMIT 31",
                (rs, row) -> Map.of("scope", rs.getString("scope"), "policy", read(rs, row)),
                before == null ? Long.MAX_VALUE : before);
        int count = Math.min(history.size(), 30);
        result.put("history", history.subList(0, count));
        if (history.size() > count) result.put("nextCursor", ((Policy) history.get(count - 1).get("policy")).versionId());
        return result;
    }

    @Transactional
    public Policy save(long operator, Scope scope, String expectedVersion, Map<String, Integer> values, String reason) {
        settings.requireEnabled();
        db.requireActive(operator, true);
        reason = GrowthDb.reason(reason);
        validate(scope, values);
        // The immutable seed row acts as a lock even when a new schedule row has yet to be created.
        db.number("SELECT id FROM reward_policy_version WHERE id=? FOR UPDATE", scope.ordinal() + 1);
        var now = settings.now();
        LocalDate scheduledDate = next(scope, day(now));
        Policy prior = scope == Scope.REGISTRATION ? registration(now) : forDay(scope, scheduledDate);
        if (!prior.versionId().equals(expectedVersion)) {
            throw new BusinessException(409, "奖励配置已更新，请刷新后重试", "POLICY_VERSION_CONFLICT");
        }
        long id = db.insert("""
                INSERT INTO reward_policy_version(scope,values_json,effective_at,operator_id,reason,created_at)
                VALUES (?,?,?,?,?,?)
                """, scope.name(), encode(values), scope == Scope.REGISTRATION ? now : utcStart(scheduledDate), operator, reason, now);
        if (scope != Scope.REGISTRATION) {
            db.jdbc.update("""
                    INSERT INTO reward_policy_schedule(scope,effective_date,version_id) VALUES (?,?,?)
                    ON DUPLICATE KEY UPDATE version_id=?
                    """, scope.name(), scheduledDate, id, id);
        }
        return byId(id);
    }

    private static LocalDate next(Scope scope, LocalDate today) {
        return scope == Scope.WEEKLY ? week(today).plusWeeks(1) : today.plusDays(1);
    }

    private static void validate(Scope scope, Map<String, Integer> values) {
        var fields = FIELDS.get(scope);
        if (values == null || !values.keySet().equals(fields.keySet())) throw BusinessException.badRequest("奖励配置字段不完整");
        fields.forEach((key, range) -> {
            Integer value = values.get(key);
            if (value == null || value < range.min() || value > range.max()) {
                throw BusinessException.badRequest(key + " 超出允许范围");
            }
        });
    }

    private String encode(Map<String, Integer> values) {
        try { return json.writeValueAsString(values); }
        catch (JsonProcessingException e) { throw new IllegalArgumentException(e); }
    }
}
