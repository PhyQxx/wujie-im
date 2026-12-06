package com.wujie.im.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.wujie.im.entity.Channel;
import com.wujie.im.entity.ChannelInvite;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.mapper.ChannelInviteMapper;
import com.wujie.im.mapper.ChannelMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
public class ChannelInviteService {
    private static final Instant LATEST_EXPIRY = Instant.parse("9999-12-31T23:59:59.499999Z");
    private final ChannelInviteMapper invites;
    private final ChannelMapper channels;
    private final Clock clock;

    @Autowired
    public ChannelInviteService(ChannelInviteMapper invites, ChannelMapper channels) {
        this(invites, channels, Clock.systemUTC());
    }

    ChannelInviteService(ChannelInviteMapper invites, ChannelMapper channels, Clock clock) {
        this.invites = invites;
        this.channels = channels;
        this.clock = clock;
    }

    public record NewInvite(String note, String expiresAt, Integer maxUses, Integer validDays) {}
    public record Invitation(long id, String code, String note, Long createdBy, Instant createdAt,
                             Instant expiresAt, Integer maxUses, long usedCount, String status) {}

    ChannelInvite createPrimary(long channelId, long creator) {
        return create(channelId, creator, new NewInvite(null, null, null, null));
    }

    ChannelInvite create(long channelId, long creator, NewInvite input) {
        String label = input.note() == null ? null : input.note().strip();
        if (label != null && label.length() > 100) throw BusinessException.badRequest("备注最多 100 字");
        if (input.maxUses() != null && input.maxUses() < 1) {
            throw BusinessException.badRequest("入频次数上限必须为正整数");
        }
        LocalDateTime now = now();
        LocalDateTime expiry = resolveExpiry(input, now);
        ChannelInvite link = new ChannelInvite();
        link.setChannelId(channelId);
        link.setCode(UUID.randomUUID().toString().replace("-", ""));
        link.setNote(label == null || label.isEmpty() ? null : label);
        link.setCreatedBy(creator);
        link.setCreatedAt(now.truncatedTo(ChronoUnit.MICROS));
        link.setExpiresAt(expiry);
        link.setMaxUses(input.maxUses());
        invites.insert(link);
        return link;
    }

    private static LocalDateTime resolveExpiry(NewInvite input, LocalDateTime now) {
        Integer days = input.validDays();
        if (input.expiresAt() == null) {
            // 显式传入有效天数的旧客户端仍可使用原请求格式。
            if (days == null || days == 0) return null;
            if (days < 0 || days > 365) throw BusinessException.badRequest("有效期须为 1 至 365 天");
            return now.plusDays(days).truncatedTo(ChronoUnit.MICROS);
        }
        if (days != null) throw BusinessException.badRequest("到期时间和有效天数只能设置一项");
        Instant instant;
        try {
            instant = Instant.parse(input.expiresAt());
        } catch (DateTimeParseException e) {
            throw BusinessException.badRequest("到期时间须为带时区的 ISO 8601 时间");
        }
        if (instant.isAfter(LATEST_EXPIRY)) throw BusinessException.badRequest("到期时间超出可保存范围");
        LocalDateTime expiry = LocalDateTime.ofInstant(instant, ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        if (!expiry.isAfter(now)) throw BusinessException.badRequest("到期时间必须晚于当前时间");
        return expiry;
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
        ChannelInvite link = invites.lockById(found.getId());
        if (link == null || !code.equals(link.getCode()) || link.getRevokedAt() != null || expired(link, now())) {
            throw ChannelService.invalidInvite();
        }
        ChannelService.requireActive(channel);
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

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private static Instant instant(LocalDateTime time) {
        return time == null ? null : time.toInstant(ZoneOffset.UTC);
    }
}
