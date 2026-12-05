package com.wujie.im.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.wujie.im.entity.Channel;
import com.wujie.im.entity.ChannelInvite;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.mapper.ChannelInviteMapper;
import com.wujie.im.mapper.ChannelMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ChannelInviteService {
    private static final int DEFAULT_DAYS = 7;
    private final ChannelInviteMapper invites;
    private final ChannelMapper channels;

    public record Invitation(long id, String code, String note, Long createdBy, Instant createdAt,
                             Instant expiresAt, Integer maxUses, long usedCount, String status) {}

    ChannelInvite create(long channelId, long creator, String note, Integer validDays, Integer maxUses) {
        String label = note == null ? null : note.strip();
        if (label != null && label.length() > 100) throw BusinessException.badRequest("备注最多 100 字");
        int days = validDays == null ? DEFAULT_DAYS : validDays;
        if (days < 0 || days > 365 || (maxUses != null && maxUses < 1) || (days == 0 && maxUses == null)) {
            throw BusinessException.badRequest("请设置 1 至 365 天有效期或正整数入频次数上限");
        }
        LocalDateTime now = now();
        ChannelInvite link = new ChannelInvite();
        link.setChannelId(channelId);
        link.setCode(UUID.randomUUID().toString().replace("-", ""));
        link.setNote(label == null || label.isEmpty() ? null : label);
        link.setCreatedBy(creator);
        link.setCreatedAt(now);
        link.setExpiresAt(days == 0 ? null : now.plusDays(days));
        link.setMaxUses(maxUses);
        invites.insert(link);
        return link;
    }

    List<Invitation> list(Channel channel) {
        LocalDateTime now = now();
        return invites.selectList(new LambdaQueryWrapper<ChannelInvite>().eq(ChannelInvite::getChannelId, channel.getId())
                        .orderByDesc(ChannelInvite::getId))
                .stream().map(row -> view(channel, row, now)).toList();
    }

    Invitation view(Channel channel, ChannelInvite link) {
        return view(channel, link, now());
    }

    private Invitation view(Channel channel, ChannelInvite link, LocalDateTime now) {
        String status = status(link, now);
        if ("ACTIVE".equals(status) && "SUSPENDED".equals(channel.effectiveStatus())) status = "SUSPENDED";
        return new Invitation(link.getId(), link.getCode(), link.getNote(), link.getCreatedBy(), instant(link.getCreatedAt()),
                instant(link.getExpiresAt()), link.getMaxUses(), link.getUsedCount(), status);
    }

    void revoke(long channelId, long linkId) {
        ChannelInvite link = invites.lockById(linkId);
        if (link == null || link.getChannelId() != channelId) throw ChannelService.invalidInvite();
        revoke(link);
    }

    void revokePrimary(long channelId, String code) {
        if (code == null) return;
        ChannelInvite link = find(code);
        if (link != null && link.getChannelId() == channelId) revoke(link);
    }

    private void revoke(ChannelInvite link) {
        if (link.getRevokedAt() != null) return;
        link.setRevokedAt(now());
        invites.updateById(link);
    }

    Channel preview(String code) {
        ChannelInvite link = find(code);
        if (link == null) throw ChannelService.invalidInvite();
        Channel channel = channels.selectById(link.getChannelId());
        if (channel == null || !"ACTIVE".equals(status(link, now()))) throw ChannelService.invalidInvite();
        ChannelService.requireActive(channel);
        return channel;
    }

    ChannelInvite lock(String code) {
        ChannelInvite found = find(code);
        if (found == null) throw ChannelService.invalidInvite();
        Channel channel = channels.lockById(found.getChannelId());
        if (channel == null || "DISSOLVED".equals(channel.effectiveStatus())) throw ChannelService.invalidInvite();
        ChannelService.requireActive(channel);
        ChannelInvite link = invites.lockById(found.getId());
        if (link == null || !code.equals(link.getCode()) || link.getRevokedAt() != null || expired(link, now())) {
            throw ChannelService.invalidInvite();
        }
        return link;
    }

    void consume(ChannelInvite link) {
        if (expired(link, now()) || exhausted(link)) throw ChannelService.invalidInvite();
        link.setUsedCount(link.getUsedCount() + 1);
        invites.updateById(link);
    }

    private ChannelInvite find(String code) {
        if (code == null || code.isBlank() || code.length() > 512) return null;
        return invites.selectOne(new LambdaQueryWrapper<ChannelInvite>().eq(ChannelInvite::getCode, code));
    }

    private static boolean expired(ChannelInvite link, LocalDateTime now) {
        return link.getExpiresAt() != null && !link.getExpiresAt().isAfter(now);
    }

    private static boolean exhausted(ChannelInvite link) {
        return link.getMaxUses() != null && link.getUsedCount() >= link.getMaxUses();
    }

    private static String status(ChannelInvite link, LocalDateTime now) {
        if (link.getRevokedAt() != null) return "REVOKED";
        if (expired(link, now)) return "EXPIRED";
        return exhausted(link) ? "EXHAUSTED" : "ACTIVE";
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    private static Instant instant(LocalDateTime time) {
        return time == null ? null : time.toInstant(ZoneOffset.UTC);
    }
}
