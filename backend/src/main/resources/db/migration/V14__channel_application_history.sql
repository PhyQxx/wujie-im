ALTER TABLE channel_join_request
    ADD INDEX ix_channel_join_user_history (user_id, id);
