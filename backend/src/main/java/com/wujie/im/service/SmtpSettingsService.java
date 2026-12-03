package com.wujie.im.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wujie.im.exception.BusinessException;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;

@Slf4j
@Service
public class SmtpSettingsService {
    private static final String KEY = "im:system:smtp:v1";
    private static final int NONCE_BYTES = 12;
    private static final String SMTP_TIMEOUT_MILLIS = "5000";
    private static final Pattern HOST = Pattern.compile("[a-zA-Z0-9.:-]{1,253}");
    private static final DefaultRedisScript<Long> SAVE_SETTINGS = new DefaultRedisScript<>("""
            if (redis.call('GET', KEYS[1]) or '') ~= ARGV[1] then return 0 end
            redis.call('SET', KEYS[1], ARGV[2])
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final String secret;
    private final SecureRandom random = new SecureRandom();

    public SmtpSettingsService(StringRedisTemplate redis, ObjectMapper json,
                               @Value("${jwt.secret}") String secret) {
        this.redis = redis;
        this.json = json;
        this.secret = secret;
    }

    public enum Security { STARTTLS, SSL, NONE }
    public enum Source { ADMIN, UNCONFIGURED }

    public record Settings(String host, Integer port, Security security, boolean auth,
                           String username, String password, String from) {}

    public record View(String host, int port, Security security, boolean auth, String username,
                       String from, boolean passwordConfigured, Source source) {}

    public record Delivery(JavaMailSenderImpl sender, String from) {}

    public View get() {
        return view(readSettings(redis.opsForValue().get(KEY)));
    }

    public View save(Settings input) {
        String stored = redis.opsForValue().get(KEY);
        Settings settings = resolve(input, readSettings(stored));
        if (!Long.valueOf(1).equals(redis.execute(SAVE_SETTINGS, List.of(KEY),
                stored == null ? "" : stored, encrypt(settings)))) {
            throw new BusinessException(409, "SMTP 配置已更新，请刷新后重试");
        }
        return view(settings);
    }

    public View clear() {
        redis.delete(KEY);
        return view(null);
    }

    public void testConnection(Settings input) {
        Settings settings = resolve(input, readSettings(redis.opsForValue().get(KEY)));
        try {
            sender(settings).testConnection();
        } catch (AuthenticationFailedException e) {
            throw BusinessException.badRequest("SMTP 认证失败，请检查用户名和密码或授权码");
        } catch (MessagingException e) {
            log.warn("SMTP connection test failed: {}", e.getClass().getSimpleName());
            throw BusinessException.badRequest("无法连接 SMTP 服务器，请检查地址、端口和加密方式");
        }
    }

    public Delivery delivery() {
        Settings current = readSettings(redis.opsForValue().get(KEY));
        if (current == null) throw new BusinessException(503, "邮箱验证码服务未配置");
        return new Delivery(sender(current), current.from());
    }

    private Settings readSettings(String stored) {
        return stored == null ? null : decrypt(stored);
    }

    private Settings resolve(Settings input, Settings current) {
        String host = clean(input.host());
        String username = clean(input.username());
        String from = clean(input.from());
        if (!HOST.matcher(host).matches() || input.port() == null || input.port() < 1 || input.port() > 65535) {
            throw BusinessException.badRequest("请输入有效的 SMTP 服务器地址和端口");
        }
        if (input.security() == null) throw BusinessException.badRequest("请选择 SMTP 加密方式");
        if (!validAddress(from)) throw BusinessException.badRequest("请输入有效的发件邮箱");
        String password = input.password();
        if (input.auth()) {
            if (input.security() == Security.NONE) throw BusinessException.badRequest("SMTP 认证需要启用 TLS");
            if (username.isBlank() || username.length() > 320 || password != null && password.length() > 1024) {
                throw BusinessException.badRequest("请输入有效的 SMTP 用户名和密码或授权码");
            }
            if (password == null || password.isEmpty()) {
                // Keep a stored credential only for the same SMTP endpoint and account.
                if (current == null || !current.auth() || !current.host().equalsIgnoreCase(host) || !input.port().equals(current.port())
                        || input.security() != current.security() || !username.equals(current.username()) || !hasPassword(current)) {
                    throw BusinessException.badRequest("请输入 SMTP 密码或授权码");
                }
                password = current.password();
            }
        } else {
            username = "";
            password = null;
        }
        return new Settings(host, input.port(), input.security(), input.auth(), username, password, from);
    }

    private JavaMailSenderImpl sender(Settings settings) {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(settings.host());
        sender.setPort(settings.port());
        sender.setDefaultEncoding(StandardCharsets.UTF_8.name());
        if (settings.auth()) {
            sender.setUsername(settings.username());
            sender.setPassword(settings.password());
        }
        Properties properties = new Properties();
        properties.setProperty("mail.smtp.connectiontimeout", SMTP_TIMEOUT_MILLIS);
        properties.setProperty("mail.smtp.timeout", SMTP_TIMEOUT_MILLIS);
        properties.setProperty("mail.smtp.writetimeout", SMTP_TIMEOUT_MILLIS);
        properties.setProperty("mail.smtp.auth", Boolean.toString(settings.auth()));
        String starttls = Boolean.toString(settings.security() == Security.STARTTLS);
        properties.setProperty("mail.smtp.starttls.enable", starttls);
        properties.setProperty("mail.smtp.starttls.required", starttls);
        properties.setProperty("mail.smtp.ssl.enable", Boolean.toString(settings.security() == Security.SSL));
        properties.setProperty("mail.smtp.ssl.checkserveridentity", "true");
        sender.setJavaMailProperties(properties);
        return sender;
    }

    private View view(Settings settings) {
        if (settings == null) return new View("", 587, Security.STARTTLS, true, "", "", false, Source.UNCONFIGURED);
        return new View(settings.host(), settings.port(), settings.security(), settings.auth(), settings.username(),
                settings.from(), hasPassword(settings), Source.ADMIN);
    }

    private static boolean hasPassword(Settings settings) {
        return settings.password() != null && !settings.password().isEmpty();
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }

    private static boolean validAddress(String value) {
        if (value.length() > 254 || value.chars().anyMatch(Character::isISOControl)) return false;
        try {
            InternetAddress address = new InternetAddress(value, true);
            address.validate();
            return value.equals(address.getAddress());
        } catch (AddressException e) {
            return false;
        }
    }

    private String encrypt(Settings settings) {
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        try {
            byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, nonce).doFinal(json.writeValueAsBytes(settings));
            return Base64.getEncoder().encodeToString(ByteBuffer.allocate(nonce.length + encrypted.length)
                    .put(nonce).put(encrypted).array());
        } catch (GeneralSecurityException | JsonProcessingException e) {
            throw new BusinessException(503, "无法保存 SMTP 配置，请检查服务端配置");
        }
    }

    private Settings decrypt(String stored) {
        try {
            ByteBuffer data = ByteBuffer.wrap(Base64.getDecoder().decode(stored));
            byte[] nonce = new byte[NONCE_BYTES];
            data.get(nonce);
            byte[] encrypted = new byte[data.remaining()];
            data.get(encrypted);
            return json.readValue(cipher(Cipher.DECRYPT_MODE, nonce).doFinal(encrypted), Settings.class);
        } catch (GeneralSecurityException | java.io.IOException | IllegalArgumentException | java.nio.BufferUnderflowException e) {
            throw new BusinessException(503, "无法读取 SMTP 配置，请检查服务端密钥或在管理后台重新配置");
        }
    }

    private Cipher cipher(int mode, byte[] nonce) throws GeneralSecurityException {
        if (secret.isBlank()) throw new GeneralSecurityException("Missing encryption secret");
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] key = mac.doFinal(KEY.getBytes(StandardCharsets.UTF_8));
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        return cipher;
    }
}
