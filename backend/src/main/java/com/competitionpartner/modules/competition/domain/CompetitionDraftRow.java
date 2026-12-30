package com.competitionpartner.modules.competition.domain;

import java.time.Instant;

/** Explicit MyBatis projection; IDs are converted to JSON strings only at the service boundary. */
public class CompetitionDraftRow {
    public Long id;
    public Long seriesId;
    public Long eventId;
    public Long revisionId;
    public int revisionNo;
    public Long ownerUserId;
    public Long currentRevisionId;
    public Long approvedRevisionId;
    public Long assigneeUserId;
    public Instant submittedAt;
    public String reviewNote;
    public String seriesName;
    public String organizer;
    public String editionCode;
    public String editionName;
    public String scopeCode;
    public String scopeName;
    public long version;
    public String reviewStatus;
    public String publicationStatus;
    public long publicationVersion;
    public String registrationSuspension;
    public String eventProgress;
    public String title;
    public String categoryCode;
    public String summary;
    public String eligibilityText;
    public String entryMode;
    public Integer minMembers;
    public Integer maxMembers;
    public String locationMode;
    public String locationText;
    public Instant registrationOpensAt;
    public Instant registrationClosesAt;
    public Instant startsAt;
    public Instant endsAt;
    public String timeZone;
    public String announcementUrl;
    public String registrationUrl;
    public String announcementHost;
    public String registrationHost;
    public Instant sourceObservedAt;
    public Instant sourceVerifiedAt;
    public Instant updatedAt;
}
