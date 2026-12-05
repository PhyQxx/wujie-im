CREATE TABLE channel_report (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    reporter_id BIGINT NOT NULL,
    channel_id BIGINT NOT NULL,
    message_id BIGINT NULL,
    request_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reason VARCHAR(24) NOT NULL,
    explanation VARCHAR(500) NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    reviewer_id BIGINT NULL,
    resolution VARCHAR(500) NULL,
    created_at DATETIME(6) NOT NULL,
    resolved_at DATETIME(6) NULL,
    UNIQUE KEY uk_channel_report_request (reporter_id, request_id),
    KEY ix_channel_report_viewer (reporter_id, id),
    KEY ix_channel_report_status (status, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
