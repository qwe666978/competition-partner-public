-- 仅保存用途隔离的摘要。密码更新、会话撤销及账号停用会使此前签发的所有凭据失效。
CREATE TABLE account_recovery_tokens (
    user_id BIGINT NOT NULL,
    purpose VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    digest BINARY(32) NOT NULL,
    security_version BIGINT NOT NULL,
    issued_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    consumed_at DATETIME(6),
    PRIMARY KEY (user_id,purpose),
    CONSTRAINT fk_recovery_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT ck_recovery_purpose CHECK (purpose IN ('OFFLINE','VERIFY','RESET')),
    CONSTRAINT ck_recovery_time CHECK (expires_at>issued_at AND (consumed_at IS NULL OR consumed_at>=issued_at))
) ENGINE=InnoDB;

-- 处理只改变登录状态，不删除成员、履历或证据。本人可以在受理前取消。
CREATE TABLE account_change_requests (
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    user_id BIGINT NOT NULL,
    change_type VARCHAR(16) NOT NULL,
    security_version BIGINT NOT NULL,
    state VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    pending_owner BIGINT AS (CASE WHEN state='PENDING' THEN user_id ELSE NULL END) STORED,
    created_at DATETIME(6) NOT NULL,
    handled_at DATETIME(6),
    handler_id BIGINT,
    explanation VARCHAR(500),
    UNIQUE KEY uq_account_pending (pending_owner),
    KEY ix_account_history (user_id,created_at,request_id),
    KEY ix_account_inbox (state,created_at,request_id),
    FOREIGN KEY(user_id) REFERENCES users(id),
    FOREIGN KEY(handler_id) REFERENCES users(id),
    CHECK(change_type IN ('DEACTIVATE','CLOSE')),
    CHECK(state IN ('PENDING','ACCEPTED','REJECTED','CANCELLED')),
    CHECK((state='PENDING' AND handled_at IS NULL AND handler_id IS NULL AND explanation IS NULL)
        OR (state='CANCELLED' AND handled_at IS NOT NULL AND handler_id=user_id AND handler_id IS NOT NULL)
        OR (state IN ('ACCEPTED','REJECTED') AND handler_id IS NOT NULL AND handler_id<>user_id
            AND handled_at IS NOT NULL AND explanation IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE account_status_actions (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    previous_status VARCHAR(20) NOT NULL,
    new_status VARCHAR(20) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
    created_at DATETIME(6) NOT NULL,
    FOREIGN KEY(user_id) REFERENCES users(id),
    FOREIGN KEY(actor_id) REFERENCES users(id),
    FOREIGN KEY(request_id) REFERENCES account_change_requests(request_id),
    KEY ix_status_user (user_id,created_at),
    CHECK(user_id<>actor_id),
    CHECK((previous_status='ACTIVE' AND new_status IN ('DISABLED','CLOSING') AND request_id IS NOT NULL)
      OR (previous_status='DISABLED' AND new_status='ACTIVE' AND request_id IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
