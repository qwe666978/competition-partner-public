package com.competitionpartner.modules.competition.domain;

/** Writable key target for JDBC generated keys; not a business identity supplied by clients. */
public class InsertedId {
    private Long id;
    public Long getId() { return id; }
    public void setId(Long id) { this.id=id; }
}
