CREATE TABLE channel_membership_event (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    channel_id BIGINT NOT NULL,
    action VARCHAR(12) NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    KEY ix_channel_membership_metric (channel_id, occurred_at, action)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO channel_membership_event (channel_id, action, occurred_at)
SELECT cm.channel_id, 'JOIN', TIMESTAMPADD(SECOND, TIMESTAMPDIFF(SECOND, CURRENT_TIMESTAMP, UTC_TIMESTAMP), cm.join_time)
FROM channel_member cm JOIN `user` u ON u.id=cm.user_id AND u.deleted=0
WHERE cm.deleted=0 AND cm.join_time IS NOT NULL AND COALESCE(u.role,'')<>'ROBOT';

CREATE TABLE channel_discussion_summary (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    channel_id BIGINT NOT NULL,
    requester_id BIGINT NOT NULL,
    request_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    state VARCHAR(16) NOT NULL,
    source_ids JSON NOT NULL,
    summary_json JSON NULL,
    created_at DATETIME(6) NOT NULL,
    completed_at DATETIME(6) NULL,
    UNIQUE KEY uk_channel_summary_request (channel_id, requester_id, request_id),
    KEY ix_channel_summary_latest (channel_id, state, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
