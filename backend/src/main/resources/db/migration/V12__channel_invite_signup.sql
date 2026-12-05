ALTER TABLE `user`
    ADD COLUMN channel_signup_key CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD UNIQUE KEY uk_user_channel_signup_key (channel_signup_key);
