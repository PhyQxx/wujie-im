CREATE TABLE channel_broadcast_plan (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    channel_id BIGINT NOT NULL,
    creator_id BIGINT NOT NULL,
    request_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    content_type VARCHAR(8) NOT NULL,
    content TEXT NOT NULL,
    state VARCHAR(16) NOT NULL,
    due_at DATETIME(6) NULL,
    message_id BIGINT NULL,
    error_text VARCHAR(120) NULL,
    version INT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_channel_plan_request (channel_id, creator_id, request_id),
    KEY ix_channel_plan_channel (channel_id, id),
    KEY ix_channel_plan_due (state, due_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE message
    ADD COLUMN broadcast_topic_id BIGINT NULL,
    ADD INDEX ix_channel_topic_message (broadcast_topic_id, id);
