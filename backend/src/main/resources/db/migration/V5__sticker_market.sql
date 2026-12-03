CREATE TABLE IF NOT EXISTS sticker_pack (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NULL,
    source VARCHAR(16) NOT NULL,
    seed_key VARCHAR(80) NULL UNIQUE,
    visibility VARCHAR(16) NOT NULL DEFAULT 'HIDDEN',
    current_version_id BIGINT NULL,
    featured_rank INT NOT NULL DEFAULT 0,
    revision BIGINT NOT NULL DEFAULT 1,
    published_at DATETIME(6) NULL,
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    INDEX idx_sticker_market (visibility, published_at, id),
    INDEX idx_sticker_owner (owner_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS sticker_asset (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NULL,
    sha256 CHAR(64) NOT NULL,
    size_bytes INT NOT NULL,
    blocked BOOLEAN NOT NULL DEFAULT FALSE,
    blocked_by BIGINT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX idx_sticker_upload_owner (owner_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS sticker_asset_payload (
    asset_id BIGINT PRIMARY KEY,
    image MEDIUMBLOB NOT NULL,
    thumbnail BLOB NOT NULL,
    FOREIGN KEY (asset_id) REFERENCES sticker_asset(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS sticker_pack_version (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    pack_id BIGINT NOT NULL,
    version_no INT NOT NULL,
    title VARCHAR(96) NOT NULL,
    description VARCHAR(480) NOT NULL,
    category VARCHAR(24) NOT NULL,
    author VARCHAR(96) NOT NULL,
    rights_kind VARCHAR(16) NOT NULL DEFAULT 'ORIGINAL',
    license_text VARCHAR(1200) NOT NULL DEFAULT '',
    rights_accepted BOOLEAN NOT NULL DEFAULT FALSE,
    proof_asset_id BIGINT NULL,
    cover_position INT NOT NULL DEFAULT 0,
    review_state VARCHAR(16) NOT NULL,
    decision_note VARCHAR(800) NOT NULL DEFAULT '',
    submitted_at DATETIME(6) NULL,
    UNIQUE KEY uk_sticker_version (pack_id, version_no),
    INDEX idx_sticker_review (review_state, submitted_at, id),
    FOREIGN KEY (pack_id) REFERENCES sticker_pack(id),
    FOREIGN KEY (proof_asset_id) REFERENCES sticker_asset(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS sticker_item (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    version_id BIGINT NULL,
    owner_id BIGINT NULL,
    asset_id BIGINT NOT NULL,
    position INT NOT NULL DEFAULT 0,
    label VARCHAR(64) NOT NULL,
    removed BOOLEAN NOT NULL DEFAULT FALSE,
    removed_at DATETIME(6) NULL,
    UNIQUE KEY uk_sticker_position (version_id, position),
    INDEX idx_sticker_personal (owner_id, removed, id),
    FOREIGN KEY (version_id) REFERENCES sticker_pack_version(id),
    FOREIGN KEY (asset_id) REFERENCES sticker_asset(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS user_sticker_pack (
    user_id BIGINT NOT NULL,
    pack_id BIGINT NOT NULL,
    position INT NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id, pack_id),
    INDEX idx_sticker_library (user_id, position, pack_id),
    FOREIGN KEY (pack_id) REFERENCES sticker_pack(id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS user_sticker_recent (
    user_id BIGINT NOT NULL,
    item_id BIGINT NOT NULL,
    used_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (user_id, item_id),
    INDEX idx_sticker_recent (user_id, used_at, item_id),
    FOREIGN KEY (item_id) REFERENCES sticker_item(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS sticker_library (
    user_id BIGINT PRIMARY KEY,
    revision BIGINT NOT NULL DEFAULT 0
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS message_sticker (
    message_id BIGINT NOT NULL,
    ordinal INT NOT NULL DEFAULT 0,
    item_id BIGINT NOT NULL,
    pack_id BIGINT NULL,
    version_id BIGINT NULL,
    asset_id BIGINT NOT NULL,
    label VARCHAR(64) NOT NULL,
    PRIMARY KEY (message_id, ordinal),
    FOREIGN KEY (item_id) REFERENCES sticker_item(id),
    FOREIGN KEY (asset_id) REFERENCES sticker_asset(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS sticker_report (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    reporter_id BIGINT NOT NULL,
    target_kind VARCHAR(16) NOT NULL,
    target_id BIGINT NOT NULL,
    pack_id BIGINT NULL,
    asset_id BIGINT NULL,
    item_id BIGINT NULL,
    reason VARCHAR(16) NOT NULL,
    detail VARCHAR(800) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
    resolution VARCHAR(800) NOT NULL DEFAULT '',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE KEY uk_sticker_report (reporter_id, target_kind, target_id),
    INDEX idx_sticker_report_account (reporter_id, created_at),
    INDEX idx_sticker_report_status (status, id),
    FOREIGN KEY (asset_id) REFERENCES sticker_asset(id),
    FOREIGN KEY (item_id) REFERENCES sticker_item(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS sticker_audit_event (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    actor_id BIGINT NULL,
    pack_id BIGINT NULL,
    version_id BIGINT NULL,
    action VARCHAR(32) NOT NULL,
    previous_state VARCHAR(32) NULL,
    next_state VARCHAR(32) NULL,
    note VARCHAR(800) NOT NULL DEFAULT '',
    request_key VARCHAR(64) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE KEY uk_sticker_command (actor_id, request_key),
    INDEX idx_sticker_audit_pack (pack_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS sticker_permission (
    user_id BIGINT NOT NULL,
    permission VARCHAR(24) NOT NULL,
    PRIMARY KEY (user_id, permission)
) ENGINE=InnoDB;
