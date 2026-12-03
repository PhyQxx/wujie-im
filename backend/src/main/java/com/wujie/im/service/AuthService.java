package com.wujie.im.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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
import org.springframework.transaction.annotation.Transactional;
import java.util.HashMap;
import java.util.Map;

@Service
public class AuthService {
    @Autowired
    private UserMapper userMapper;
    @Autowired
    private UserProfileMapper userProfileMapper;
    @Autowired
    private JwtUtil jwtUtil;
    @Autowired private SignupReferrals referrals;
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

        UserProfile profile = new UserProfile();
        profile.setUserId(user.getId());
        profile.setNickname(nickname != null ? nickname : username);
        userProfileMapper.insert(profile);
        referrals.register(user.getId(), "LOCAL", inviteCode);

        return issueSession(user);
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
        UserProfile profile = new UserProfile();
        profile.setUserId(user.getId());
        profile.setNickname(displayName == null || displayName.isBlank() || displayName.length() > 512 ? username : displayName);
        userProfileMapper.insert(profile);
        referrals.register(user.getId(), "PNKX_SSO", inviteCode);
        return user;
    }

    public Map<String, String> login(String username, String password) {
        User user = userMapper.selectOne(
                new LambdaQueryWrapper<User>()
                        .and(q -> q.ne(User::getRole, "ROBOT").or().isNull(User::getRole))
                        .and(q -> q.eq(User::getUsername, username).or().eq(User::getEmail, username))
        );
        if (user == null) {
            throw new RuntimeException("用户名或密码错误");
        }
        if (!encoder.matches(password, user.getPassword())) {
            throw new RuntimeException("用户名或密码错误");
        }
        if (user.getStatus() != 1) {
            throw new RuntimeException("账号已被禁用");
        }
        return issueSession(user);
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
