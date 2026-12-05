CREATE TABLE avatar_image (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    image MEDIUMBLOB NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB;
