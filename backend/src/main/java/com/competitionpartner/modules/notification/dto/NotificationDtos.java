package com.competitionpartner.modules.notification.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

public final class NotificationDtos {
    private NotificationDtos() {}
    @Schema(name="NotificationItem")
    public record Item(String id,String kind,String title,String body,String targetPath,Instant readAt,Instant createdAt) {}
    @Schema(name="NotificationPage")
    public record Page(List<Item> items,int page,int size,long total,long unreadCount) {}
    public record ReadResult(String id,Instant readAt) {}
}
