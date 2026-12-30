-- No conversation bodies are stored. The single control row serializes admission
-- across budget dates, so concurrent calls at midnight cannot bypass the limit.
CREATE TABLE assistant_budget_control (
  id TINYINT NOT NULL PRIMARY KEY,
  CONSTRAINT chk_assistant_control CHECK (id = 1)
) ENGINE=InnoDB;
INSERT INTO assistant_budget_control(id) VALUES (1);

CREATE TABLE assistant_requests (
  operation_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
  user_id BIGINT NOT NULL,
  fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  budget_day DATE NOT NULL,
  charge_micros BIGINT NOT NULL,
  state VARCHAR(16) NOT NULL,
  model VARCHAR(80) NOT NULL,
  input_rate DECIMAL(12,4) NOT NULL,
  output_rate DECIMAL(12,4) NOT NULL,
  input_tokens BIGINT NULL,
  output_tokens BIGINT NULL,
  created_at DATETIME(6) NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  settled_at DATETIME(6) NULL,
  CONSTRAINT fk_assistant_user FOREIGN KEY (user_id) REFERENCES users(id),
  CONSTRAINT chk_assistant_charge CHECK (charge_micros >= 0),
  CONSTRAINT chk_assistant_state CHECK (state IN ('PENDING','COMPLETED','UNKNOWN')),
  INDEX idx_assistant_day (budget_day, charge_micros),
  INDEX idx_assistant_user_time (user_id, created_at),
  INDEX idx_assistant_pending (state, expires_at)
) ENGINE=InnoDB;
