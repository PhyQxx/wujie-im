package com.wujie.im.service.growth;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class GrowthOutbox {
    public record Job(long id, String type, JsonNode payload, String token, int attempts) {}
    private final GrowthDb db;
    private final GrowthSettings settings;
    private final ObjectMapper json;

    public void add(String type, String key, Map<String, ?> payload) {
        db.jdbc.update("""
                INSERT INTO growth_outbox(event_type,event_key,payload_json,state,available_at,created_at)
                VALUES (?,?,?,'READY',?,?) ON DUPLICATE KEY UPDATE id=id
                """, type, key, encode(payload), settings.now(), settings.now());
    }

    @Transactional
    public Job lease() {
        var now = settings.now();
        String token = UUID.randomUUID().toString();
        Job job = db.one("""
                SELECT id,event_type,payload_json,attempts FROM growth_outbox
                WHERE (state='READY' AND available_at<=?) OR (state='LEASED' AND lease_until<=?)
                ORDER BY id LIMIT 1 FOR UPDATE SKIP LOCKED
                """, (rs, row) -> new Job(rs.getLong(1), rs.getString(2), decode(rs.getString(3)), token, rs.getInt(4) + 1), now, now);
        if (job != null) db.jdbc.update("""
                UPDATE growth_outbox SET state='LEASED',attempts=?,lease_until=?,lease_token=? WHERE id=?
                """, job.attempts(), now.plusMinutes(5), token, job.id());
        return job;
    }

    public void done(Job job) {
        db.jdbc.update("UPDATE growth_outbox SET state='DONE',lease_token=NULL,lease_until=NULL WHERE id=? AND lease_token=?",
                job.id(), job.token());
    }

    public void fail(Job job, String code) {
        db.jdbc.update("""
                UPDATE growth_outbox SET state=?,available_at=?,last_error_code=?,lease_token=NULL,lease_until=NULL
                WHERE id=? AND lease_token=?
                """, job.attempts() >= 8 ? "FAILED" : "READY", settings.now().plusSeconds(1L << Math.min(job.attempts(), 8)),
                code, job.id(), job.token());
    }

    public boolean retry(long id) {
        return db.jdbc.update("""
                UPDATE growth_outbox SET state='READY',attempts=0,available_at=?,last_error_code=NULL WHERE id=? AND state='FAILED'
                """, settings.now(), id) == 1;
    }

    public java.util.List<Map<String, Object>> failed() {
        return db.jdbc.query("""
                SELECT id,event_type,attempts,last_error_code FROM growth_outbox WHERE state='FAILED' ORDER BY id DESC LIMIT 50
                """, (rs, row) -> Map.of("id", rs.getString(1), "eventType", rs.getString(2), "attempts", rs.getInt(3),
                "lastError", rs.getString(4)));
    }

    private String encode(Map<String, ?> value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException e) { throw new IllegalArgumentException(e); }
    }

    private JsonNode decode(String value) {
        try { return json.readTree(value); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }
}
