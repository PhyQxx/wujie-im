-- 频道功能：频道主体、成员、加入申请、消息表情回应；消息双流与已读水位线 stream 维度

CREATE TABLE IF NOT EXISTS `channel` (
  `id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  `name` VARCHAR(512) NULL,
  `description` VARCHAR(512) NULL,
  `avatar` VARCHAR(512) NULL,
  `type` VARCHAR(512) NULL COMMENT 'PUBLIC/PRIVATE',
  `need_audit` INT DEFAULT 0,
  `owner_id` BIGINT NULL,
  `announcement` LONGTEXT NULL,
  `invite_code` VARCHAR(512) NULL,
  `create_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  `deleted` INT DEFAULT 0,
  KEY `idx_channel_type` (`type`),
  UNIQUE KEY `uk_channel_invite` (`invite_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `channel_member` (
  `id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  `channel_id` BIGINT NULL,
  `user_id` BIGINT NULL,
  `role` VARCHAR(512) NULL COMMENT 'OWNER/ADMIN/MEMBER',
  `join_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  `deleted` INT DEFAULT 0,
  UNIQUE KEY `uk_channel_member` (`channel_id`, `user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `channel_join_request` (
  `id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  `channel_id` BIGINT NULL,
  `user_id` BIGINT NULL,
  `reason` VARCHAR(512) NULL,
  `status` VARCHAR(512) NULL COMMENT 'PENDING/AGREED/REJECTED',
  `reviewer_id` BIGINT NULL,
  `create_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  `deleted` INT DEFAULT 0,
  KEY `idx_cjr_channel` (`channel_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS `message_reaction` (
  `id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  `message_id` BIGINT NULL,
  `user_id` BIGINT NULL,
  `emoji` VARCHAR(512) NULL,
  `create_time` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,
  `deleted` INT DEFAULT 0,
  UNIQUE KEY `uk_reaction` (`message_id`, `user_id`, `emoji`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE `message`
  ADD COLUMN `stream` VARCHAR(512) NOT NULL DEFAULT 'DEFAULT' COMMENT 'DEFAULT/BROADCAST/DISCUSSION',
  ADD COLUMN `edited` INT DEFAULT 0,
  ADD COLUMN `edited_at` DATETIME NULL;

ALTER TABLE `message_read`
  ADD COLUMN `stream` VARCHAR(512) NOT NULL DEFAULT 'DEFAULT' COMMENT 'DEFAULT/BROADCAST/DISCUSSION';

CREATE INDEX `idx_message_stream` ON `message` (`conversation_id`, `stream`, `id`);
