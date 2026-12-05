package com.wujie.im.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.wujie.im.common.Constants;
import com.wujie.im.dto.ChannelSummary;
import com.wujie.im.entity.*;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.mapper.ChannelAdminActionMapper;
import com.wujie.im.mapper.ChannelJoinRequestMapper;
import com.wujie.im.mapper.ChannelMapper;
import com.wujie.im.mapper.ChannelMemberMapper;
import com.wujie.im.mapper.ConversationMapper;
import com.wujie.im.mapper.MessageMapper;
import com.wujie.im.websocket.WsHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Slf4j
@Service
public class ChannelService {
    @Autowired
    private ChannelMapper channelMapper;
    @Autowired
    private ChannelAdminActionMapper channelAdminActionMapper;
    @Autowired
    private ChannelMemberMapper channelMemberMapper;
    @Autowired
    private ChannelJoinRequestMapper channelJoinRequestMapper;
    @Autowired
    private ConversationMapper conversationMapper;
    @Autowired
    private MessageMapper messageMapper;
    @Autowired
    @Lazy
    private WsHandler wsHandler;
    @Autowired
    private com.wujie.im.mapper.RobotMapper robotMapper;
    @Autowired
    private com.wujie.im.mapper.UserMapper userMapper;
    @Autowired
    @Lazy
    private MessageService messageService;

    static String joinSystemMessage(Long userId, String username) {
        return (username == null || username.isBlank() ? "用户" + userId : username) + " 加入了频道";
    }

    public static boolean canBroadcast(ChannelMember member) {
        return member != null && (Constants.ROLE_OWNER.equals(member.getRole()) || Constants.ROLE_ADMIN.equals(member.getRole()));
    }

    public static String decideJoinAction(String channelType, Integer needAudit, boolean alreadyMember, boolean hasPending) {
        if (alreadyMember) return "ALREADY";
        if (hasPending) return "PENDING";
        if (Constants.GROUP_PRIVATE.equals(channelType)) return "PRIVATE_LOCKED";
        if (needAudit != null && needAudit == 1) return "REQUEST";
        return "JOIN";
    }

    public static void requireHigherRole(ChannelMember operator, ChannelMember target) {
        if (target == null || Constants.ROLE_OWNER.equals(target.getRole()) ||
                (Constants.ROLE_ADMIN.equals(target.getRole()) && !Constants.ROLE_OWNER.equals(operator.getRole()))) {
            throw BusinessException.forbidden("不能操作同级或更高权限成员");
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Channel createChannel(Long ownerId, String name, String description, String avatar, String type, Integer needAudit) {
        if (name == null || name.isBlank()) throw BusinessException.badRequest("频道名称不能为空");
        String finalType = Constants.GROUP_PUBLIC.equals(type) || Constants.GROUP_PRIVATE.equals(type) ? type : Constants.GROUP_PUBLIC;
        Channel channel = new Channel();
        channel.setName(name);
        channel.setDescription(description);
        channel.setAvatar(avatar);
        channel.setType(finalType);
        channel.setNeedAudit(needAudit != null ? needAudit : 0);
        channel.setModerationState("ACTIVE");
        channel.setModerationVersion(0L);
        channel.setOwnerId(ownerId);
        channel.setInviteCode(generateInviteCode());
        channelMapper.insert(channel);

        ChannelMember member = new ChannelMember();
        member.setChannelId(channel.getId());
        member.setUserId(ownerId);
        member.setRole(Constants.ROLE_OWNER);
        channelMemberMapper.insert(member);

        getOrCreateChannelConversationLocked(ownerId, channel.getId());
        return channel;
    }

    private String generateInviteCode() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    public Conversation getChannelConversation(Long userId, Long channelId) {
        return conversationMapper.selectOne(new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getUserId, userId)
                .eq(Conversation::getType, Constants.CONV_CHANNEL)
                .eq(Conversation::getTypeId, channelId));
    }

    Conversation getOrCreateChannelConversationLocked(Long userId, Long channelId) {
        Conversation existing = getChannelConversation(userId, channelId);
        if (existing != null) {
            if (existing.getVisibility() != Conversation.Visibility.OPEN) {
                existing.setVisibility(Conversation.Visibility.OPEN);
                conversationMapper.updateById(existing);
            }
            return existing;
        }
        Conversation conv = new Conversation();
        conv.setType(Constants.CONV_CHANNEL);
        conv.setTypeId(channelId);
        conv.setUserId(userId);
        conv.setUnreadCount(0);
        conversationMapper.insert(conv);
        return conv;
    }

    public Channel requireChannel(Long id) {
        Channel channel = channelMapper.selectById(id);
        if (channel == null) throw BusinessException.badRequest("频道不存在");
        return channel;
    }

    public Channel lockAvailable(Long id) {
        Channel channel = channelMapper.lockById(id);
        if (channel == null || "DISSOLVED".equals(channel.effectiveStatus())) throw unavailable();
        return channel;
    }

    public Channel lockActive(Long id) {
        Channel channel = lockAvailable(id);
        requireActive(channel);
        return channel;
    }

    public static void requireActive(Channel channel) {
        if ("SUSPENDED".equals(channel.effectiveStatus())) {
            throw new BusinessException(403, "频道已暂停", "CHANNEL_SUSPENDED");
        }
    }

    private static BusinessException unavailable() {
        return new BusinessException(403, "频道已不可访问", "CHANNEL_UNAVAILABLE");
    }

    static boolean isGovernanceDenial(BusinessException e) {
        return "CHANNEL_UNAVAILABLE".equals(e.getReason()) || "CHANNEL_SUSPENDED".equals(e.getReason());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Conversation openRobotConversation(Long userId, Long channelId) {
        lockActive(channelId);
        requireCurrentMember(channelId, userId);
        return getOrCreateChannelConversationLocked(userId, channelId);
    }

    public ChannelMember getMemberRole(Long channelId, Long userId) {
        return channelMemberMapper.selectOne(new LambdaQueryWrapper<ChannelMember>()
                .eq(ChannelMember::getChannelId, channelId)
                .eq(ChannelMember::getUserId, userId));
    }

    public void requireChannelAdmin(Long channelId, Long userId) {
        if (!canBroadcast(getMemberRole(channelId, userId))) {
            throw BusinessException.forbidden("无权操作该频道");
        }
    }

    public void requireChannelOwner(Long channelId, Long userId) {
        ChannelMember member = getMemberRole(channelId, userId);
        if (member == null || !Constants.ROLE_OWNER.equals(member.getRole())) {
            throw BusinessException.forbidden("只有频道主可以执行此操作");
        }
    }

    public void requireChannelMember(Long channelId, Long userId) {
        if (channelMapper.selectById(channelId) == null) throw unavailable();
        requireCurrentMember(channelId, userId);
    }

    private void requireCurrentMember(Long channelId, Long userId) {
        if (getMemberRole(channelId, userId) == null) throw unavailable();
    }

    public List<ChannelMember> getMembers(Long channelId) {
        return channelMemberMapper.selectList(new LambdaQueryWrapper<ChannelMember>()
                .eq(ChannelMember::getChannelId, channelId));
    }

    public long getMemberCount(Long channelId) {
        return channelMemberMapper.selectCount(new LambdaQueryWrapper<ChannelMember>()
                .eq(ChannelMember::getChannelId, channelId));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void joinDirect(Long channelId, Long userId) {
        lockActive(channelId);
        if (getMemberRole(channelId, userId) != null) return;
        ChannelMember member = new ChannelMember();
        member.setChannelId(channelId);
        member.setUserId(userId);
        member.setRole(Constants.ROLE_MEMBER);
        channelMemberMapper.insert(member);
        getOrCreateChannelConversationLocked(userId, channelId);
        notifyMemberChange(channelId, "JOIN", userId);
        User joiner = userMapper.selectById(userId);
        messageService.sendChannelSystemBroadcast(channelId,
                joinSystemMessage(userId, joiner != null ? joiner.getUsername() : null));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String joinChannel(Long channelId, Long userId, String reason) {
        Channel channel = lockAvailable(channelId);
        boolean already = getMemberRole(channelId, userId) != null;
        if (!already && "PRIVATE".equals(channel.getType())) throw unavailable();
        requireActive(channel);
        boolean hasPending = channelJoinRequestMapper.selectCount(new LambdaQueryWrapper<ChannelJoinRequest>()
                .eq(ChannelJoinRequest::getChannelId, channelId)
                .eq(ChannelJoinRequest::getUserId, userId)
                .eq(ChannelJoinRequest::getStatus, Constants.REQUEST_PENDING)) > 0;
        return switch (decideJoinAction(channel.getType(), channel.getNeedAudit(), already, hasPending)) {
            case "ALREADY" -> "ALREADY";
            case "PENDING" -> "PENDING";
            case "JOIN" -> {
                joinDirect(channelId, userId);
                yield "JOINED";
            }
            case "REQUEST" -> {
                requestJoin(channelId, userId, reason);
                yield "REQUESTED";
            }
            default -> throw BusinessException.forbidden("私密频道请通过邀请链接加入");
        };
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void requestJoin(Long channelId, Long userId, String reason) {
        lockActive(channelId);
        ChannelJoinRequest req = new ChannelJoinRequest();
        req.setChannelId(channelId);
        req.setUserId(userId);
        req.setReason(reason);
        req.setStatus(Constants.REQUEST_PENDING);
        channelJoinRequestMapper.insert(req);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Long joinByInviteCode(String code, Long userId) {
        Channel channel = lockInviteChannel(code);
        joinDirect(channel.getId(), userId);
        return channel.getId();
    }

    Channel lockInviteChannel(String code) {
        Channel channel = findByInviteCode(code);
        if (channel == null) throw invalidInvite();
        channel = channelMapper.lockById(channel.getId());
        if (channel == null || "DISSOLVED".equals(channel.effectiveStatus()) || !code.equals(channel.getInviteCode())) {
            throw invalidInvite();
        }
        requireActive(channel);
        return channel;
    }

    public static BusinessException invalidInvite() {
        return new BusinessException(404, "邀请链接无效", "CHANNEL_INVITE_UNAVAILABLE");
    }

    public Channel findByInviteCode(String code) {
        return channelMapper.selectOne(new LambdaQueryWrapper<Channel>()
                .eq(Channel::getInviteCode, code));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void handleJoinRequest(Long requestId, Long reviewerId, String action) {
        ChannelJoinRequest req = channelJoinRequestMapper.selectById(requestId);
        if (req == null) throw BusinessException.badRequest("申请不存在");
        Channel channel = lockAvailable(req.getChannelId());
        req = channelJoinRequestMapper.selectById(requestId);
        if (req == null) throw BusinessException.badRequest("申请不存在");
        requireChannelAdmin(req.getChannelId(), reviewerId);
        if (!Constants.REQUEST_PENDING.equals(req.getStatus())) throw BusinessException.badRequest("申请已处理");
        if ("AGREE".equals(action)) {
            requireActive(channel);
            req.setStatus(Constants.REQUEST_AGREED);
            req.setReviewerId(reviewerId);
            channelJoinRequestMapper.updateById(req);
            joinDirect(req.getChannelId(), req.getUserId());
        } else if ("REJECT".equals(action)) {
            req.setStatus(Constants.REQUEST_REJECTED);
            req.setReviewerId(reviewerId);
            channelJoinRequestMapper.updateById(req);
        } else {
            throw BusinessException.badRequest("无效操作");
        }
    }

    public List<ChannelJoinRequest> getJoinRequests(Long channelId) {
        return channelJoinRequestMapper.selectList(new LambdaQueryWrapper<ChannelJoinRequest>()
                .eq(ChannelJoinRequest::getChannelId, channelId)
                .orderByDesc(ChannelJoinRequest::getCreateTime));
    }

    public List<ChannelSummary> listForUser(Long userId) {
        List<ChannelMember> memberships = channelMemberMapper.selectList(
                new LambdaQueryWrapper<ChannelMember>().eq(ChannelMember::getUserId, userId));
        List<ChannelSummary> result = new ArrayList<>();
        for (ChannelMember m : memberships) {
            Channel channel = channelMapper.selectById(m.getChannelId());
            if (channel == null) continue;
            result.add(toSummary(channel, m, userId));
        }
        return result;
    }

    private ChannelSummary toSummary(Channel channel, ChannelMember member, Long userId) {
        ChannelSummary summary = new ChannelSummary();
        summary.setId(channel.getId());
        summary.setName(channel.getName());
        summary.setDescription(channel.getDescription());
        summary.setAvatar(channel.getAvatar());
        summary.setType(channel.getType());
        summary.setStatus(channel.effectiveStatus());
        summary.setModerationVersion(Long.toString(channel.version()));
        summary.setNeedAudit(channel.getNeedAudit());
        summary.setAnnouncement(channel.getAnnouncement());
        summary.setOwnerId(channel.getOwnerId());
        summary.setRole(member.getRole() == null ? Constants.ROLE_MEMBER : member.getRole());
        summary.setMemberCount((int) getMemberCount(channel.getId()));
        Conversation conv = getChannelConversation(userId, channel.getId());
        summary.setConversationId(conv != null ? conv.getId() : null);
        summary.setUnreadCount(conv != null ? messageMapper.countUnread(conv.getId()) : 0);
        summary.setDiscussionUnread(countDiscussionUnread(userId, channel.getId()));
        if (canBroadcast(member)) summary.setInviteCode(channel.getInviteCode());
        return summary;
    }

    int countDiscussionUnread(Long userId, Long channelId) {
        Conversation conv = getChannelConversation(userId, channelId);
        if (conv == null || conv.getVisibility() != Conversation.Visibility.OPEN) return 0;
        return messageMapper.countDiscussionUnread(userId, channelId);
    }

    public List<Channel> searchSquare(String keyword) {
        return channelMapper.searchPublic(keyword);
    }

    private void notifyMemberChange(Long channelId, String action, Long targetUserId) {
        List<ChannelMember> members = getMembers(channelId);
        List<Long> recipients = new ArrayList<>(members.stream().map(ChannelMember::getUserId).toList());
        if ("REMOVED".equals(action) || "LEAVE".equals(action)) recipients.add(targetUserId);
        pushMemberChange(recipients, channelId, action, targetUserId, members.size());
    }

    private void pushMemberChange(List<Long> recipients, Long channelId, String action, Long targetUserId, int memberCount) {
        Map<String, Object> payload = Map.of("channelId", channelId, "action", action,
                "userId", targetUserId, "memberCount", memberCount);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                for (Long recipient : recipients) wsHandler.sendToUser(recipient, "channel_member_update", payload);
            }
        });
    }

    private void notifyChannelUpdate(Channel channel) {
        Map<String, Object> payload = Map.of(
                "channelId", channel.getId(),
                "name", channel.getName() == null ? "" : channel.getName(),
                "description", channel.getDescription() == null ? "" : channel.getDescription(),
                "avatar", channel.getAvatar() == null ? "" : channel.getAvatar(),
                "announcement", channel.getAnnouncement() == null ? "" : channel.getAnnouncement(),
                "needAudit", channel.getNeedAudit() == null ? 0 : channel.getNeedAudit());
        for (ChannelMember m : getMembers(channel.getId())) {
            wsHandler.sendToUser(m.getUserId(), "channel_update", payload);
        }
    }

    private void hideConversation(Long userId, Long channelId) {
        Conversation conv = getChannelConversation(userId, channelId);
        if (conv != null && conv.getVisibility() != Conversation.Visibility.DELETED) {
            conv.setVisibility(Conversation.Visibility.DELETED);
            conversationMapper.updateById(conv);
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void updateProfile(Long channelId, String name, String description, String avatar,
                              Integer needAudit, Long operatorId) {
        Channel channel = lockAvailable(channelId);
        requireChannelOwner(channelId, operatorId);
        if (name != null && !name.isBlank()) channel.setName(name);
        if (description != null) channel.setDescription(description);
        if (avatar != null) channel.setAvatar(avatar);
        if (needAudit != null) channel.setNeedAudit(needAudit);
        channelMapper.updateById(channel);
        notifyChannelUpdate(channel);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void updateAnnouncement(Long channelId, String announcement, Long operatorId) {
        Channel channel = lockAvailable(channelId);
        requireChannelAdmin(channelId, operatorId);
        channel.setAnnouncement(announcement);
        channelMapper.updateById(channel);
        notifyChannelUpdate(channel);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void leave(Long channelId, Long userId) {
        lockAvailable(channelId);
        ChannelMember member = getMemberRole(channelId, userId);
        if (member == null) return;
        if (Constants.ROLE_OWNER.equals(member.getRole())) {
            throw BusinessException.forbidden("频道主无法退出，请先转让或解散频道");
        }
        channelMemberMapper.deletePhysically(channelId, userId);
        hideConversation(userId, channelId);
        notifyMemberChange(channelId, "LEAVE", userId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void removeMember(Long channelId, Long targetUserId, Long operatorId) {
        lockAvailable(channelId);
        ChannelMember operator = getMemberRole(channelId, operatorId);
        if (!canBroadcast(operator)) throw BusinessException.forbidden("无权操作该频道");
        requireHigherRole(operator, getMemberRole(channelId, targetUserId));
        channelMemberMapper.deletePhysically(channelId, targetUserId);
        hideConversation(targetUserId, channelId);
        notifyMemberChange(channelId, "REMOVED", targetUserId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void setAdmin(Long channelId, Long targetUserId, boolean isAdmin, Long operatorId) {
        lockAvailable(channelId);
        requireChannelOwner(channelId, operatorId);
        ChannelMember target = getMemberRole(channelId, targetUserId);
        if (target == null) throw BusinessException.badRequest("成员不在频道中");
        target.setRole(isAdmin ? Constants.ROLE_ADMIN : Constants.ROLE_MEMBER);
        channelMemberMapper.updateById(target);
        notifyMemberChange(channelId, "ROLE", targetUserId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void transferOwnership(Long channelId, Long newOwnerId, Long operatorId) {
        Channel channel = lockAvailable(channelId);
        requireChannelOwner(channelId, operatorId);
        ChannelMember newOwner = getMemberRole(channelId, newOwnerId);
        if (newOwner == null) throw BusinessException.badRequest("新频道主不在频道中");
        ChannelMember oldOwner = getMemberRole(channelId, operatorId);
        oldOwner.setRole(Constants.ROLE_MEMBER);
        newOwner.setRole(Constants.ROLE_OWNER);
        channelMemberMapper.updateById(oldOwner);
        channelMemberMapper.updateById(newOwner);
        channel.setOwnerId(newOwnerId);
        channelMapper.updateById(channel);
        notifyMemberChange(channelId, "TRANSFERRED", newOwnerId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void dissolve(Long channelId, Long operatorId) {
        Channel channel = lockAvailable(channelId);
        requireChannelOwner(channelId, operatorId);
        List<Long> members = getMembers(channelId).stream().map(ChannelMember::getUserId).toList();
        dissolveLocked(channelId);
        recordAction(channel, operatorId, "OWNER", "DISSOLVE", "DISSOLVED", null, null, null);
        pushMemberChange(members, channelId, "DISSOLVED", operatorId, 0);
    }

    void dissolveLocked(Long channelId) {
        channelMemberMapper.delete(new LambdaQueryWrapper<ChannelMember>()
                .eq(ChannelMember::getChannelId, channelId));
        channelJoinRequestMapper.closeForChannel(channelId);
        conversationMapper.hideChannelConversations(channelId);
        channelMapper.dissolve(channelId);
    }

    ChannelAdminAction recordAction(Channel channel, long actor, String origin, String action, String nextState,
                                    String requestKey, String reason, String explanation) {
        ChannelAdminAction record = new ChannelAdminAction();
        record.setChannelId(channel.getId());
        record.setActorId(actor);
        record.setOrigin(origin);
        record.setAction(action);
        record.setFromState(channel.effectiveStatus());
        record.setToState(nextState);
        record.setFromVersion(channel.version());
        record.setToVersion(channel.version() + 1);
        record.setRequestKey(requestKey);
        record.setInternalReason(reason);
        record.setPublicExplanation(explanation);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        record.setOccurredAt(now.withNano(now.getNano() / 1000 * 1000));
        channelAdminActionMapper.insert(record);
        return record;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String regenerateInviteCode(Long channelId, Long operatorId) {
        Channel channel = lockAvailable(channelId);
        requireChannelOwner(channelId, operatorId);
        channel.setInviteCode(generateInviteCode());
        channelMapper.updateById(channel);
        return channel.getInviteCode();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void addRobot(Long channelId, Long robotId, Long operatorId) {
        lockActive(channelId);
        requireChannelOwner(channelId, operatorId);
        Robot robot = robotMapper.selectById(robotId);
        if (robot == null || robot.getVirtualUserId() == null) throw BusinessException.badRequest("机器人不存在");
        joinDirect(channelId, robot.getVirtualUserId());
    }
}
