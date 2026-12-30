package com.competitionpartner.modules.notification.domain;

import java.time.Instant;

public class NotificationRow {
    public Long id;
    public String kind;
    public String title;
    public String body;
    public String targetPath;
    public Instant readAt;
    public Instant createdAt;
}
