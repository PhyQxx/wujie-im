CREATE TABLE IF NOT EXISTS self_conversation (
  user_id BIGINT PRIMARY KEY,
  conversation_id BIGINT NOT NULL UNIQUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS attachment (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  owner_id BIGINT NOT NULL,
  conversation_id BIGINT NOT NULL,
  request_id VARCHAR(64) NOT NULL,
  storage_key CHAR(36) NOT NULL UNIQUE,
  filename VARCHAR(255) NOT NULL,
  media_type VARCHAR(100) NOT NULL,
  size_bytes BIGINT NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  attached BOOLEAN NOT NULL DEFAULT FALSE,
  UNIQUE KEY uk_attachment_request (owner_id, request_id),
  KEY idx_attachment_cleanup (attached, expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS message_asset (
  message_id BIGINT NOT NULL,
  ordinal INT NOT NULL,
  kind VARCHAR(8) NOT NULL,
  attachment_id BIGINT NULL,
  name VARCHAR(255) NOT NULL,
  size_bytes BIGINT NULL,
  legacy_url TEXT NULL,
  PRIMARY KEY (message_id, ordinal),
  KEY idx_asset_kind (kind, message_id),
  KEY idx_asset_attachment (attachment_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS desktop_backfill (
  name VARCHAR(32) PRIMARY KEY,
  last_id BIGINT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
INSERT IGNORE INTO desktop_backfill (name, last_id) VALUES ('message_asset', 0);

CREATE TABLE IF NOT EXISTS message_reminder (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  conversation_id BIGINT NOT NULL,
  message_id BIGINT NOT NULL,
  request_id VARCHAR(64) NOT NULL,
  due_at DATETIME(6) NOT NULL,
  state VARCHAR(12) NOT NULL,
  version INT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_reminder_request (user_id, request_id),
  KEY idx_reminder_due (state, due_at),
  KEY idx_reminder_user (user_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS message_mention (
  message_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  conversation_id BIGINT NOT NULL,
  handled BOOLEAN NOT NULL DEFAULT FALSE,
  PRIMARY KEY (message_id, user_id),
  KEY idx_mention_user (user_id, handled, message_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS group_summary_setting (
  group_id BIGINT PRIMARY KEY,
  config_id BIGINT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
