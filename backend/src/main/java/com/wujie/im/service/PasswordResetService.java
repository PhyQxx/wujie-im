package com.wujie.im.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.wujie.im.entity.User;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.mapper.UserMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

@Slf4j
@Service
public class PasswordResetService {
    private static final Duration CODE_TTL = Duration.ofMinutes(10);
    private static final Duration SEND_COOLDOWN = Duration.ofMinutes(1);
    private static final Pattern EMAIL = Pattern.compile("[^\\s@,;<>]+@[^\\s@,;<>]+\\.[^\\s@,;<>]+");
    private static final Pattern CODE = Pattern.compile("[0-9]{6}");
    private static final DefaultRedisScript<Long> VERIFY_CODE = new DefaultRedisScript<>("""
            local challenge = redis.call('GET', KEYS[1])
            if not challenge then return 0 end
            if string.sub(challenge, 2) == ARGV[1] then
                redis.call('DEL', KEYS[1])
                return 1
            end
            local remaining = tonumber(string.sub(challenge, 1, 1)) - 1
            if remaining == 0 then
                redis.call('DEL', KEYS[1])
            else
                redis.call('SET', KEYS[1], remaining .. string.sub(challenge, 2), 'KEEPTTL')
            end
            return 0
            """, Long.class);

    private final UserMapper users;
    private final StringRedisTemplate redis;
    private final SmtpSettingsService smtp;
    private final String secret;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private final SecureRandom random = new SecureRandom();

    public PasswordResetService(UserMapper users, StringRedisTemplate redis, SmtpSettingsService smtp,
                                @Value("${jwt.secret}") String secret) {
        this.users = users;
        this.redis = redis;
        this.smtp = smtp;
        this.secret = secret;
    }

    public void sendCode(String username, String email) {
        String address = validateIdentity(username, email);
        if (secret.isBlank()) {
            throw new BusinessException(503, "邮箱验证码服务未配置");
        }
        SmtpSettingsService.Delivery delivery = smtp.delivery();
        User user = findAccount(username.strip(), address);
        if (user == null) return;

        String cooldownKey = "password-reset:send:" + digest(address.toLowerCase(Locale.ROOT));
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(cooldownKey, "1", SEND_COOLDOWN))) return;

        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(delivery.from());
        message.setTo(user.getEmail().strip());
        message.setSubject("無界密码重置验证码");
        message.setText("你的密码重置验证码为：" + code + "，10 分钟内有效，仅可使用一次。\n如果这不是你的操作，可以忽略此邮件。");
        try {
            delivery.sender().send(message);
        } catch (MailException e) {
            log.warn("Password reset email delivery failed: {}", e.getClass().getSimpleName());
            throw new BusinessException(503, "验证码邮件发送失败，请稍后重试");
        }
        // The value starts with the number of remaining verification attempts.
        redis.opsForValue().set(codeKey(user), "5" + challengeDigest(user, code), CODE_TTL);
    }

    public void resetPassword(String username, String email, String code, String newPassword) {
        String address = validateIdentity(username, email);
        if (code == null || !CODE.matcher(code).matches()) {
            throw BusinessException.badRequest("请输入 6 位数字验证码");
        }
        requireNewPassword(newPassword);
        User user = findAccount(username.strip(), address);
        if (user == null || secret.isBlank() || !Long.valueOf(1).equals(redis.execute(
                VERIFY_CODE, List.of(codeKey(user)), challengeDigest(user, code)))) {
            throw invalidCode();
        }

        int updated = users.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, user.getId())
                .eq(User::getEmail, user.getEmail())
                .eq(User::getPassword, user.getPassword())
                .eq(User::getStatus, 1)
                .isNull(User::getSsoId)
                .set(User::getPassword, encoder.encode(newPassword)));
        if (updated != 1) throw invalidCode();
    }

    private User findAccount(String username, String email) {
        List<User> matches = users.selectList(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, username)
                .eq(User::getEmail, email)
                .last("LIMIT 2"));
        if (matches.size() != 1) return null;

        User user = matches.get(0);
        return Integer.valueOf(1).equals(user.getStatus()) && user.getSsoId() == null
                && user.getPassword() != null && !user.requiresChannelSignupCompletion() && !"ROBOT".equals(user.getRole())
                && username.equalsIgnoreCase(user.getUsername()) && email.equalsIgnoreCase(user.getEmail().strip())
                ? user : null;
    }

    private String validateIdentity(String username, String email) {
        if (username == null || username.isBlank() || username.strip().length() > 512) {
            throw BusinessException.badRequest("请输入有效用户名");
        }
        return requireEmail(email);
    }

    static String requireEmail(String email) {
        String address = email == null ? "" : email.strip();
        if (address.length() > 254 || !EMAIL.matcher(address).matches()) {
            throw BusinessException.badRequest("请输入有效邮箱");
        }
        return address;
    }

    static void requireNewPassword(String password) {
        if (password == null || password.length() < 6
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw BusinessException.badRequest("新密码至少 6 个字符，最多 72 字节");
        }
    }

    private String codeKey(User user) {
        return "password-reset:code:" + user.getId();
    }

    private String challengeDigest(User user, String code) {
        return digest(user.getId() + "\n" + user.getEmail() + "\n" + user.getPassword() + "\n" + code);
    }

    private String digest(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(("password-reset\n" + value).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Unable to hash password reset code", e);
        }
    }

    private BusinessException invalidCode() {
        return BusinessException.badRequest("验证码无效、已过期或账号信息不匹配");
    }
}
