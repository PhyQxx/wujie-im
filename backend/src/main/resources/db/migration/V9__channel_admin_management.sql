ALTER TABLE channel
    ADD COLUMN moderation_state VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    ADD COLUMN moderation_version BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_channel_moderation CHECK (moderation_state IN ('ACTIVE', 'SUSPENDED')),
    ADD INDEX ix_channel_admin_created (deleted, create_time, id);

CREATE TABLE channel_admin_action (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    channel_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    origin VARCHAR(16) NOT NULL,
    action VARCHAR(16) NOT NULL,
    from_state VARCHAR(16) NOT NULL,
    to_state VARCHAR(16) NOT NULL,
    from_version BIGINT NOT NULL,
    to_version BIGINT NOT NULL,
    request_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    internal_reason VARCHAR(500) NULL,
    public_explanation VARCHAR(500) NULL,
    occurred_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_channel_action_request (channel_id, actor_id, request_key),
    UNIQUE KEY uk_channel_action_version (channel_id, to_version),
    KEY ix_channel_action_time (occurred_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE notification
    ADD COLUMN channel_admin_action_id BIGINT NULL,
    ADD UNIQUE INDEX uk_notification_channel_action_user (channel_admin_action_id, user_id);

ALTER TABLE conversation ADD INDEX ix_conversation_channel (type_id, type(16), deleted, id);
