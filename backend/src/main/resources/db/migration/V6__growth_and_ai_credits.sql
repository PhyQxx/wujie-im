CREATE TABLE IF NOT EXISTS user_registration (
    user_id BIGINT PRIMARY KEY, method VARCHAR(16) NOT NULL, source VARCHAR(16) NOT NULL,
    registered_at DATETIME(6) NOT NULL, registration_policy_id BIGINT NOT NULL,
    KEY ix_registration_source (source, registered_at, user_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS signup_invite_code (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, owner_user_id BIGINT NOT NULL,
    code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    active_owner_id BIGINT, rotation_request_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    revoked_at DATETIME(6), created_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_invite_code (code), UNIQUE KEY uk_invite_active (active_owner_id),
    UNIQUE KEY uk_invite_rotation (owner_user_id, rotation_request_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS signup_referral (
    invitee_user_id BIGINT PRIMARY KEY, inviter_user_id BIGINT NOT NULL, invite_code_id BIGINT NOT NULL,
    registered_at DATETIME(6) NOT NULL, first_valid_ai_at DATETIME(6), first_ai_request_id BIGINT,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING', verified_identity_id BIGINT, reward_week DATE,
    reward_policy_id BIGINT, reward_amount BIGINT, reward_ledger_id BIGINT, rewarded_at DATETIME(6), reason VARCHAR(64),
    UNIQUE KEY uk_referral_ledger (reward_ledger_id),
    KEY ix_referral_inviter (inviter_user_id, registered_at, invitee_user_id),
    KEY ix_referral_status (status, registered_at, invitee_user_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS signup_verification_challenge (
    id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY, user_id BIGINT NOT NULL,
    channel VARCHAR(12) NOT NULL, target_fingerprint BINARY(32) NOT NULL, masked_target VARCHAR(254) NOT NULL,
    code_digest BINARY(32) NOT NULL, state VARCHAR(16) NOT NULL, expires_at DATETIME(6) NOT NULL,
    attempts INT NOT NULL DEFAULT 0, verified_at DATETIME(6), created_at DATETIME(6) NOT NULL,
    KEY ix_challenge_latest (user_id, channel, created_at, id), KEY ix_challenge_expiry (state, expires_at)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS signup_verified_identity (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, user_id BIGINT NOT NULL, channel VARCHAR(12) NOT NULL,
    target_fingerprint BINARY(32) NOT NULL, masked_target VARCHAR(254) NOT NULL, verified_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_verified_identity (user_id, channel, target_fingerprint),
    KEY ix_verified_user (user_id, verified_at, id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS signup_referral_identity_use (
    channel VARCHAR(12) NOT NULL, target_fingerprint BINARY(32) NOT NULL,
    invitee_user_id BIGINT NOT NULL, rewarded_at DATETIME(6) NOT NULL,
    PRIMARY KEY (channel, target_fingerprint), UNIQUE KEY uk_referral_identity_once (invitee_user_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS signup_inviter_week (
    inviter_user_id BIGINT NOT NULL, week_start DATE NOT NULL, awarded_count INT NOT NULL, policy_id BIGINT NOT NULL,
    PRIMARY KEY (inviter_user_id, week_start)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS ai_credit_account (
    user_id BIGINT PRIMARY KEY, balance BIGINT NOT NULL, updated_at DATETIME(6) NOT NULL,
    CHECK (balance >= 0)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS ai_credit_ledger (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, user_id BIGINT NOT NULL, type VARCHAR(24) NOT NULL,
    biz_key VARCHAR(160) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, delta BIGINT NOT NULL,
    balance_after BIGINT NOT NULL, policy_id BIGINT, actor_user_id BIGINT, reason VARCHAR(256), created_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_credit_biz (type, biz_key), KEY ix_credit_user (user_id, id),
    KEY ix_credit_type (type, created_at, id), CHECK (delta <> 0), CHECK (balance_after >= 0)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS ai_credit_request (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, user_id BIGINT NOT NULL, kind VARCHAR(24) NOT NULL,
    request_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, input_digest BINARY(32) NOT NULL,
    source_message_id BIGINT, reply_message_id BIGINT, pending_reply MEDIUMTEXT, state VARCHAR(32) NOT NULL,
    reserved_at DATETIME(6) NOT NULL, dispatching_at DATETIME(6), finished_at DATETIME(6), updated_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_ai_credit_request (user_id, kind, request_key), KEY ix_ai_credit_recovery (state, updated_at)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS ai_credit_review (
    request_id BIGINT PRIMARY KEY, operator_id BIGINT NOT NULL, sent BOOLEAN NOT NULL,
    reason VARCHAR(256) NOT NULL, created_at DATETIME(6) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS reward_checkin (
    user_id BIGINT NOT NULL, sign_date DATE NOT NULL, week_start DATE NOT NULL, policy_id BIGINT NOT NULL,
    ledger_id BIGINT NOT NULL, created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (user_id, sign_date), KEY ix_checkin_week (user_id, week_start), UNIQUE KEY uk_checkin_ledger (ledger_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS reward_task_progress (
    user_id BIGINT NOT NULL, task_key VARCHAR(24) NOT NULL, period_start DATE NOT NULL,
    policy_id BIGINT NOT NULL, progress INT NOT NULL, claimed_at DATETIME(6), ledger_id BIGINT,
    PRIMARY KEY (user_id, task_key, period_start), UNIQUE KEY uk_task_ledger (ledger_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS reward_valid_ai_chat (
    ai_request_id BIGINT PRIMARY KEY, user_id BIGINT NOT NULL, source_message_id BIGINT NOT NULL,
    reply_message_id BIGINT NOT NULL, completed_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_valid_ai_source (source_message_id), UNIQUE KEY uk_valid_ai_reply (reply_message_id),
    KEY ix_valid_ai_user (user_id, completed_at, ai_request_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS reward_policy_version (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, scope VARCHAR(16) NOT NULL, values_json JSON NOT NULL,
    effective_at DATETIME(6) NOT NULL, operator_id BIGINT, reason VARCHAR(256), created_at DATETIME(6) NOT NULL,
    KEY ix_policy_effective (scope, effective_at, id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS reward_policy_schedule (
    scope VARCHAR(16) NOT NULL, effective_date DATE NOT NULL, version_id BIGINT NOT NULL,
    PRIMARY KEY (scope, effective_date)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS growth_outbox (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, event_type VARCHAR(32) NOT NULL,
    event_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, payload_json JSON NOT NULL,
    state VARCHAR(16) NOT NULL, attempts INT NOT NULL DEFAULT 0, available_at DATETIME(6) NOT NULL,
    lease_until DATETIME(6), lease_token VARCHAR(36), last_error_code VARCHAR(64), created_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_growth_event (event_type, event_key),
    KEY ix_growth_event_ready (state, available_at, id), KEY ix_growth_lease (state, lease_until)
) ENGINE=InnoDB;

INSERT IGNORE INTO reward_policy_version(id,scope,values_json,effective_at,reason,created_at) VALUES
(1,'REGISTRATION',JSON_OBJECT('signupCredit',200),'1970-01-01 00:00:00','初始配置',UTC_TIMESTAMP(6)),
(2,'DAILY',JSON_OBJECT('checkinCredit',20,'aiChatTarget',1,'aiChatCredit',20),'1970-01-01 00:00:00','初始配置',UTC_TIMESTAMP(6)),
(3,'WEEKLY',JSON_OBJECT('checkinDaysTarget',3,'weeklyCredit',100,'inviteCredit',50,'inviteMaxUsers',10),'1970-01-01 00:00:00','初始配置',UTC_TIMESTAMP(6));
INSERT IGNORE INTO reward_policy_schedule(scope,effective_date,version_id) VALUES
('DAILY','1970-01-01',2),('WEEKLY','1970-01-01',3);
