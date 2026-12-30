package com.competitionpartner.modules.user.domain;

import java.time.Instant;

public class AccountRow {
    private Long id;
    private String emailNormalized;
    private String passwordHash;
    private String status;
    private String ageBand;
    private Instant emailVerifiedAt;
    private long securityVersion;
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getEmailNormalized() { return emailNormalized; }
    public void setEmailNormalized(String value) { emailNormalized = value; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String value) { passwordHash = value; }
    public String getStatus() { return status; }
    public void setStatus(String value) { status = value; }
    public String getAgeBand() { return ageBand; }
    public void setAgeBand(String value) { ageBand = value; }
    public Instant getEmailVerifiedAt() { return emailVerifiedAt; }
    public void setEmailVerifiedAt(Instant value) { emailVerifiedAt = value; }
    public long getSecurityVersion() { return securityVersion; }
    public void setSecurityVersion(long value) { securityVersion=value; }
}
