-- 只在本人明确保存后建立设置，旧账号默认全部关闭。
CREATE TABLE user_reminder_settings (
    user_id BIGINT NOT NULL PRIMARY KEY,
    deadline_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    matching_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    review_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL,
    changed_at DATETIME(6) NOT NULL,
    last_checked_at DATETIME(6) NULL,
    FOREIGN KEY(user_id) REFERENCES users(id),
    CHECK(version > 0 AND deadline_enabled IN(0,1) AND matching_enabled IN(0,1) AND review_enabled IN(0,1))
) ENGINE=InnoDB;
