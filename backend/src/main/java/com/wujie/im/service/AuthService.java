package com.wujie.im.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.wujie.im.common.JwtUtil;
import com.wujie.im.entity.User;
import com.wujie.im.entity.UserProfile;
import com.wujie.im.mapper.UserMapper;
import com.wujie.im.mapper.UserProfileMapper;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.service.growth.SignupReferrals;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

@Service
public class AuthService {
    @Autowired
    private UserMapper userMapper;
    @Autowired
    private UserProfileMapper userProfileMapper;
    @Autowired
    private JwtUtil jwtUtil;
    @Autowired private SignupReferrals referrals;
    @Autowired private ChannelService channels;
    @Autowired private TransactionTemplate transactions;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    @Transactional
    public Map<String, String> register(String username, String password, String phone, String email, String nickname, String userType) {
        return register(username, password, phone, email, nickname, userType, null);
    }

    @Transactional
    public Map<String, String> register(String username, String password, String phone, String email, String nickname,
                                        String userType, String inviteCode) {
        if (username == null || username.isBlank() || username.length() > 512 || password == null || password.isBlank()) {
            throw BusinessException.badRequest("请填写有效的用户名和密码");
        }
        User exist = userMapper.selectOne(
                new LambdaQueryWrapper<User>().eq(User::getUsername, username).and(q -> q.ne(User::getRole, "ROBOT").or().isNull(User::getRole))
        );
        if (exist != null) {
            throw new RuntimeException("用户名已存在");
        }
        User user = new User();
        user.setUsername(username);
        user.setPassword(encoder.encode(password));
        user.setPhone(phone);
        user.setEmail(email);
        user.setStatus(1);
        user.setRole("USER");
        user.setUserType(userType != null ? userType : "PERSONAL");
        user.setUserStatus("OFFLINE");
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException e) {
            throw BusinessException.badRequest("用户名已存在");
        }

        createProfile(user, nickname != null ? nickname : username);
        referrals.register(user.getId(), "LOCAL", inviteCode);

        return issueSession(user);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, String> registerForChannel(String code, String signupKey) {
        if (code == null || code.isBlank() || code.length() > 512) throw ChannelService.invalidInvite();
        if (signupKey == null || !signupKey.matches("[0-9a-f]{64}")) {
            throw BusinessException.badRequest("注册请求无效，请重新打开邀请链接");
        }
        var invite = channels.lockInvite(code);
        Long channelId = invite.getChannelId();
        String key = hashChannelSignupKey(channelId, signupKey);
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getChannelSignupKey, key));
        if (user == null) {
            String suffix = UUID.randomUUID().toString().replace("-", "");
            user = new User();
            user.setUsername("guest-" + suffix);
            user.setChannelSignupKey(key);
            user.setPassword(User.CHANNEL_SIGNUP_PENDING_PASSWORD);
            user.setStatus(1);
            user.setRole("USER");
            user.setUserType("PERSONAL");
            user.setUserStatus("OFFLINE");
            userMapper.insert(user);
            createProfile(user, "访客 " + suffix.substring(0, 8));
            referrals.register(user.getId(), "LOCAL", null);
        } else if (!user.requiresChannelSignupCompletion() || !Integer.valueOf(1).equals(user.getStatus())) {
            throw BusinessException.forbidden("请使用已有账号登录");
        }
        channels.joinInvited(invite, user.getId());
        Map<String, String> session = issueSession(user);
        session.put("channelId", channelId.toString());
        return session;
    }

    private String hashChannelSignupKey(Long channelId, String key) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest((channelId + ":" + key).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void createProfile(User user, String nickname) {
        UserProfile profile = new UserProfile();
        profile.setUserId(user.getId());
        profile.setNickname(nickname);
        userProfileMapper.insert(profile);
    }

    public void completeChannelSignup(Long userId, String email, String password) {
        User user = userMapper.selectById(userId);
        if (user == null || !user.requiresChannelSignupCompletion()
                || !Integer.valueOf(1).equals(user.getStatus())) {
            throw BusinessException.forbidden("当前账号无法补全登录信息");
        }
        String address = PasswordResetService.requireEmail(email);
        PasswordResetService.requireNewPassword(password);
        if (password.isBlank()) throw BusinessException.badRequest("请输入有效的新密码");
        if (userMapper.exists(loginAccount().ne(User::getId, userId)
                .and(q -> q.eq(User::getEmail, address).or().eq(User::getUsername, address)))) {
            throw BusinessException.badRequest("该邮箱已被使用");
        }
        int updated = userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .eq(User::getStatus, 1)
                .isNotNull(User::getChannelSignupKey)
                .isNull(user.getPassword() == null, User::getPassword)
                .eq(user.getPassword() != null, User::getPassword, user.getPassword())
                .set(User::getEmail, address)
                .set(User::getPassword, encoder.encode(password)));
        if (updated != 1) throw new BusinessException(409, "账号信息已更新，请刷新后重试");
    }

    /**
     * pnkx 统一登录（OIDC）：按 sso_id 查号，未命中 JIT 建号（user + user_profile），
     * 签发本系统双 token。用户名冲突追加后缀，绝不绑定同名本地账号（防接管）。
     */
    public Map<String, String> loginWithSso(String ssoId, String preferredUsername, String displayName, boolean pnkxAdmin) {
        return loginWithSso(ssoId, preferredUsername, displayName, pnkxAdmin, null);
    }

    public Map<String, String> loginWithSso(String ssoId, String preferredUsername, String displayName,
                                            boolean pnkxAdmin, String inviteCode) {
        if (ssoId == null || ssoId.isBlank() || ssoId.length() > 64) throw BusinessException.badRequest("统一登录身份无效");
        User user = ssoUser(ssoId);
        if (user == null) {
            try {
                user = transactions.execute(status -> createSsoUser(ssoId, preferredUsername, displayName, pnkxAdmin, inviteCode));
            } catch (DuplicateKeyException e) {
                user = ssoUser(ssoId);
                if (user == null) {
                    user = transactions.execute(status -> createSsoUser(ssoId, null, displayName, pnkxAdmin, inviteCode));
                }
            }
        }
        if (!Integer.valueOf(1).equals(user.getStatus())) throw BusinessException.forbidden("账号已被禁用");
        return issueSession(user);
    }

    public void validateInvite(String inviteCode) { referrals.validate(inviteCode); }

    private User ssoUser(String ssoId) {
        return userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getSsoId, ssoId));
    }

    private User createSsoUser(String ssoId, String preferredUsername, String displayName, boolean admin, String inviteCode) {
        User existing = ssoUser(ssoId);
        if (existing != null) return existing;
        String username = preferredUsername == null || preferredUsername.isBlank() || preferredUsername.length() > 400
                ? "pnkx-" + ssoId : preferredUsername;
        if (userMapper.exists(new LambdaQueryWrapper<User>().eq(User::getUsername, username))) {
            username += "_" + java.util.UUID.randomUUID();
        }
        User user = new User();
        user.setUsername(username);
        user.setSsoId(ssoId);
        user.setPassword(encoder.encode(java.util.UUID.randomUUID().toString()));
        user.setStatus(1);
        user.setRole(admin ? "ADMIN" : "USER");
        user.setUserType("PERSONAL");
        user.setUserStatus("OFFLINE");
        userMapper.insert(user);
        createProfile(user, displayName == null || displayName.isBlank() || displayName.length() > 512 ? username : displayName);
        referrals.register(user.getId(), "PNKX_SSO", inviteCode);
        return user;
    }

    public Map<String, String> login(String username, String password) {
        User user = userMapper.selectOne(loginAccount().eq(User::getUsername, username));
        if (user == null) {
            var matches = userMapper.selectList(loginAccount().eq(User::getEmail, username).last("LIMIT 2"));
            if (matches.size() == 1) user = matches.get(0);
        }
        if (user == null || user.requiresChannelSignupCompletion() || user.getPassword() == null
                || password == null || !encoder.matches(password, user.getPassword())) {
            throw new RuntimeException("用户名或密码错误");
        }
        if (user.getStatus() != 1) {
            throw new RuntimeException("账号已被禁用");
        }
        return issueSession(user);
    }

    private LambdaQueryWrapper<User> loginAccount() {
        return new LambdaQueryWrapper<User>().and(q -> q.ne(User::getRole, "ROBOT").or().isNull(User::getRole));
    }

    private Map<String, String> issueSession(User user) {
        Map<String, String> result = new HashMap<>();
        result.put("accessToken", jwtUtil.generateAccessToken(user.getId(), user.getUsername()));
        result.put("refreshToken", jwtUtil.generateRefreshToken(user.getId(), user.getUsername()));
        result.put("userId", String.valueOf(user.getId()));
        result.put("username", user.getUsername());
        result.put("role", user.getRole() != null ? user.getRole() : "USER");
        return result;
    }

    public Map<String, String> refresh(String refreshToken) {
        if (!jwtUtil.validateToken(refreshToken)) {
            throw new RuntimeException("Refresh Token无效");
        }
        Long userId = jwtUtil.getUserId(refreshToken);
        String username = jwtUtil.getUsername(refreshToken);
        String newAccessToken = jwtUtil.generateAccessToken(userId, username);
        String newRefreshToken = jwtUtil.generateRefreshToken(userId, username);
        Map<String, String> result = new HashMap<>();
        result.put("accessToken", newAccessToken);
        result.put("refreshToken", newRefreshToken);
        return result;
    }

    public boolean validateToken(String token) {
        return jwtUtil.validateToken(token);
    }

    public Long getUserIdFromToken(String token) {
        return jwtUtil.getUserId(token);
    }
}
