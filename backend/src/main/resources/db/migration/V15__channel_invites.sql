CREATE TABLE channel_invite (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    channel_id BIGINT NOT NULL,
    code VARCHAR(512) COLLATE utf8mb4_bin NOT NULL,
    note VARCHAR(100) NULL,
    created_by BIGINT NULL,
    created_at DATETIME(6) NULL,
    expires_at DATETIME(6) NULL,
    max_uses INT NULL,
    used_count BIGINT NOT NULL DEFAULT 0,
    revoked_at DATETIME(6) NULL,
    UNIQUE KEY uk_channel_invite_code (code),
    KEY ix_channel_invite_channel (channel_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO channel_invite (channel_id, code, note)
SELECT id, invite_code, '原有永久邀请'
FROM channel WHERE deleted=0 AND invite_code IS NOT NULL;
