package com.wujie.im.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.wujie.im.entity.User;
import com.wujie.im.entity.UserProfile;
import com.wujie.im.mapper.UserMapper;
import com.wujie.im.mapper.UserProfileMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import java.util.List;

@Slf4j
@Service
public class UserService {
    @Autowired private com.wujie.im.service.UserPreferenceService preferences;
    @Autowired
    private UserMapper userMapper;
    @Autowired
    private UserProfileMapper userProfileMapper;

    public List<User> listUsers(String keyword, Long excludeId) {
        LambdaQueryWrapper<User> q = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isEmpty()) {
            q.like(User::getUsername, keyword)
                    .or().apply("id IN (SELECT user_id FROM user_profile WHERE nickname LIKE {0})", "%" + keyword + "%")
                    .or().like(User::getPhone, keyword)
                    .or().like(User::getEmail, keyword);
        }
        if (excludeId != null) {
            q.ne(User::getId, excludeId);
        }
        // 允许搜索状态为1的用户，或者角色为ROBOT的用户
        q.and(wrapper -> wrapper.eq(User::getStatus, 1).or().eq(User::getRole, "ROBOT"));
        List<User> users = userMapper.selectList(q);
        users.forEach(u -> {
            u.setPassword(null);
            preferences.maskPresence(u);
            UserProfile profile = userProfileMapper.selectOne(
                    new LambdaQueryWrapper<UserProfile>().eq(UserProfile::getUserId, u.getId())
            );
            if (profile != null) {
                u.setNickname(profile.getNickname());
                u.setAvatar(profile.getAvatar());
            }
        });
        return users;
    }

    public User getUserById(Long id) {
        return getUserById(id, false);
    }

    public User getUserById(Long id, boolean ownAccount) {
        User user = userMapper.selectById(id);
        if (user != null) {
            if (ownAccount) {
                user.setAccountSetupRequired(user.getChannelSignupKey() != null && user.getPassword() == null);
            }
            user.setPassword(null);
            preferences.maskPresence(user);
            // 合并 UserProfile 数据
            UserProfile profile = userProfileMapper.selectOne(
                    new LambdaQueryWrapper<UserProfile>().eq(UserProfile::getUserId, id)
            );
            if (profile != null) {
                user.setNickname(profile.getNickname());
                user.setAvatar(profile.getAvatar());
                user.setSignature(profile.getSignature());
            }
        }
        return user;
    }

    public void updateStatus(Long userId, String status) {
        User user = new User();
        user.setId(userId);
        user.setUserStatus(status);
        userMapper.updateById(user);
    }

    public UserProfile getProfile(Long userId) {
        return userProfileMapper.selectOne(
                new LambdaQueryWrapper<UserProfile>().eq(UserProfile::getUserId, userId)
        );
    }

    public void updateProfile(UserProfile profile) {
        UserProfile existing = userProfileMapper.selectOne(
                new LambdaQueryWrapper<UserProfile>().eq(UserProfile::getUserId, profile.getUserId())
        );
        if (existing != null) {
            profile.setId(existing.getId());
            userProfileMapper.updateById(profile);
        } else {
            userProfileMapper.insert(profile);
        }
    }
}
