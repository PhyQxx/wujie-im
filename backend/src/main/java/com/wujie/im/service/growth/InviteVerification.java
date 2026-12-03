package com.wujie.im.service.growth;

import com.wujie.im.exception.BusinessException;
import com.wujie.im.service.SmtpSettingsService;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class InviteVerification {
    public enum Channel { EMAIL, SMS }

    private record Challenge(Channel channel, byte[] fingerprint, String masked, byte[] digest,
                             String state, LocalDateTime expires, int attempts) {}

    private static final DefaultRedisScript<Long> RATE = new DefaultRedisScript<>("""
            local hits=redis.call('INCR',KEYS[1])
            if hits==1 then redis.call('EXPIRE',KEYS[1],ARGV[1]) end
            return hits
            """, Long.class);

    private final GrowthDb db;
    private final GrowthSettings settings;
    private final SmtpSettingsService smtp;
    private final SignupReferrals referrals;
    private final GrowthOutbox outbox;
    private final StringRedisTemplate redis;
    private final TransactionTemplate tx;
    private final String secret;
    private final URI smsUrl;
    private final String smsToken;
    private final RestClient http;
    private final SecureRandom random = new SecureRandom();

    public InviteVerification(GrowthDb db, GrowthSettings settings, SmtpSettingsService smtp, SignupReferrals referrals,
                              GrowthOutbox outbox, StringRedisTemplate redis, PlatformTransactionManager transactionManager,
                              @Value("${wujie.growth.verification-key}") String secret,
                              @Value("${wujie.growth.sms-url}") String smsUrl, @Value("${wujie.growth.sms-token}") String smsToken) {
        this.db = db;
        this.settings = settings;
        this.smtp = smtp;
        this.referrals = referrals;
        this.outbox = outbox;
        this.redis = redis;
        this.tx = new TransactionTemplate(transactionManager);
        this.secret = secret;
        this.smsUrl = smsUrl.isBlank() ? null : URI.create(smsUrl);
        if (this.smsUrl != null && (!"https".equalsIgnoreCase(this.smsUrl.getScheme())
                || this.smsUrl.getHost() == null || this.smsUrl.getUserInfo() != null)) {
            throw new IllegalArgumentException("GROWTH_SMS_URL 必须使用 HTTPS");
        }
        this.smsToken = smsToken;
        var requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(5000);
        requestFactory.setReadTimeout(5000);
        this.http = RestClient.builder().requestFactory(requestFactory).build();
    }

    public List<String> channels() {
        var result = new ArrayList<String>();
        try {
            if (!secret.isBlank() && smtp.get().source() == SmtpSettingsService.Source.ADMIN) result.add("EMAIL");
        } catch (BusinessException ignored) {
            // A broken SMTP configuration should not hide the SMS channel or invitation records.
        }
        if (!secret.isBlank() && smsUrl != null && !smsToken.isBlank()) result.add("SMS");
        return result;
    }

    public Map<String, Object> send(long user, Channel channel, String input) {
        if (channel == null || !channels().contains(channel.name())) throw unavailable();
        String target = normalize(channel, input);
        byte[] fingerprint = hmac("identity:" + channel + ":" + target);
        db.requireActive(user, false);
        requireReferral(user);
        limit("user:" + user, 6, 3600);
        limit("target:" + HexFormat.of().formatHex(fingerprint), 6, 3600);
        String id = UUID.randomUUID().toString();
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1000000));
        String mask = channel == Channel.EMAIL ? target.charAt(0) + "***" + target.substring(target.indexOf('@'))
                : "+" + "***" + target.substring(target.length() - 4);
        var now = settings.now();
        tx.executeWithoutResult(status -> {
            db.requireActive(user, true);
            requireReferral(user);
            LocalDateTime latest = db.one("""
                    SELECT created_at FROM signup_verification_challenge WHERE user_id=? AND channel=?
                    ORDER BY created_at DESC,id DESC LIMIT 1
                    """, (rs, row) -> rs.getObject(1, LocalDateTime.class), user, channel.name());
            if (latest != null && latest.plusSeconds(60).isAfter(now)) throw limited();
            db.jdbc.update("""
                    UPDATE signup_verification_challenge SET state='REPLACED'
                    WHERE user_id=? AND channel=? AND state IN ('SENDING','SENT')
                    """, user, channel.name());
            db.jdbc.update("""
                    INSERT INTO signup_verification_challenge
                    (id,user_id,channel,target_fingerprint,masked_target,code_digest,state,created_at,expires_at)
                    VALUES (?,?,?,?,?,?,'SENDING',?,?)
                    """, id, user, channel.name(), fingerprint, mask, hmac("challenge:" + id + ":" + code), now, now.plusMinutes(10));
        });
        try {
            deliver(channel, target, code);
        } catch (RuntimeException e) {
            db.jdbc.update("UPDATE signup_verification_challenge SET state='FAILED' WHERE id=? AND state='SENDING'", id);
            throw unavailable();
        }
        db.jdbc.update("UPDATE signup_verification_challenge SET state='SENT' WHERE id=? AND state='SENDING'", id);
        return Map.of("challengeId", id, "maskedTarget", mask, "expiresAt", GrowthSettings.timestamp(now.plusMinutes(10)),
                "resendAt", GrowthSettings.timestamp(now.plusSeconds(60)));
    }

    public Map<String, Object> confirm(long user, String id, String code) {
        if (id == null || !id.matches("[0-9a-f-]{36}") || code == null || !code.matches("[0-9]{6}") || secret.isBlank()) throw invalid();
        limit("confirm:" + user, 30, 3600);
        BusinessException error = tx.execute(status -> {
            db.requireActive(user, true);
            Challenge c = db.one("""
                    SELECT channel,target_fingerprint,masked_target,code_digest,state,expires_at,attempts
                    FROM signup_verification_challenge WHERE id=? AND user_id=? FOR UPDATE
                    """, (rs, row) -> new Challenge(Channel.valueOf(rs.getString(1)), rs.getBytes(2), rs.getString(3), rs.getBytes(4),
                    rs.getString(5), rs.getObject(6, LocalDateTime.class), rs.getInt(7)), id, user);
            if (c == null) return invalid();
            boolean match = MessageDigest.isEqual(c.digest(), hmac("challenge:" + id + ":" + code));
            if ("VERIFIED".equals(c.state()) && match) return null;
            requireReferral(user);
            if (c.attempts() >= 5) return limited();
            var now = settings.now();
            if (now.compareTo(c.expires()) >= 0) return new BusinessException(400, "验证码已过期", "VERIFICATION_EXPIRED");
            if (!"SENT".equals(c.state())) return invalid();
            if (!match) {
                db.jdbc.update("UPDATE signup_verification_challenge SET attempts=attempts+1 WHERE id=?", id);
                return c.attempts() == 4 ? limited() : invalid();
            }
            db.jdbc.update("UPDATE signup_verification_challenge SET state='VERIFIED',verified_at=? WHERE id=?", now, id);
            db.jdbc.update("""
                    INSERT INTO signup_verified_identity(user_id,channel,target_fingerprint,masked_target,verified_at)
                    VALUES (?,?,?,?,?) ON DUPLICATE KEY UPDATE id=id
                    """, user, c.channel().name(), c.fingerprint(), c.masked(), now);
            outbox.add("INVITE_IDENTITY_VERIFIED", id, Map.of("userId", user));
            return null;
        });
        if (error != null) throw error;
        return referrals.activation(user, channels());
    }

    private void requireReferral(long user) {
        long referral = db.number("""
                SELECT invitee_user_id FROM signup_referral WHERE invitee_user_id=? AND status NOT IN ('REWARDED','WEEKLY_CAP_REACHED','INELIGIBLE')
                """, user);
        if (referral == 0) throw BusinessException.forbidden("当前账号无需验证邀请");
    }

    private void deliver(Channel channel, String target, String code) {
        if (channel == Channel.SMS) {
            http.post().uri(smsUrl).headers(headers -> headers.setBearerAuth(smsToken))
                    .body(Map.of("phone", target, "code", code, "purpose", "INVITE_ACTIVATION")).retrieve().toBodilessEntity();
            return;
        }
        var delivery = smtp.delivery();
        var mail = new SimpleMailMessage();
        mail.setFrom(delivery.from());
        mail.setTo(target);
        mail.setSubject("无界 IM 邀请激活验证码");
        mail.setText("验证码为 " + code + "，10 分钟内有效。请勿转发给他人。");
        delivery.sender().send(mail);
    }

    private String normalize(Channel channel, String input) {
        if (input == null || input.length() > 254 || input.chars().anyMatch(Character::isISOControl)) throw invalid();
        String target = input.strip().toLowerCase(Locale.ROOT);
        if (channel == Channel.SMS) {
            if (!target.matches("\\+[1-9][0-9]{7,14}")) throw BusinessException.badRequest("请输入含国际区号的手机号，例如 +8613800000000");
            return target;
        }
        try {
            var address = new InternetAddress(target, true);
            address.validate();
            if (target.equals(address.getAddress()) && target.contains("@")) return target;
        } catch (AddressException ignored) {}
        throw BusinessException.badRequest("邮箱格式无效");
    }

    private byte[] hmac(String text) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(("wujie:invite:" + text).getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    private void limit(String key, int maximum, int seconds) {
        Long hits = redis.execute(RATE, List.of("im:invite:verification:" + key), Integer.toString(seconds));
        if (hits == null || hits > maximum) throw limited();
    }

    private static BusinessException limited() { return new BusinessException(429, "操作太频繁，请稍后重试", "VERIFICATION_RATE_LIMITED"); }
    private static BusinessException invalid() { return new BusinessException(400, "验证码或验证请求无效", "VERIFICATION_INVALID"); }
    private static BusinessException unavailable() { return new BusinessException(503, "验证渠道暂不可用", "VERIFICATION_CHANNEL_UNAVAILABLE"); }
}
