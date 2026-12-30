package com.competitionpartner.modules.auth.dto;

import jakarta.validation.constraints.*;
import tools.jackson.databind.annotation.JsonDeserialize;
import com.competitionpartner.modules.team.dto.StrictConfirmationDeserializer;
import java.time.Instant;

public final class AccountChanges {
    private AccountChanges(){}
    public enum Type { DEACTIVATE,CLOSE }
    public record Apply(@NotNull Type changeType,@NotBlank @Size(max=72) String currentPassword,
                        @NotNull @AssertTrue @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed){}
    public record Decision(@NotNull @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean accept,@NotBlank @Size(max=500) String explanation,
                           @NotNull @AssertTrue @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed){}
    public record Request(String requestId,String userId,Type changeType,String state,
                          Instant createdAt,Instant handledAt,String explanation){}
    public record StatusAction(String userId,String actorId,String previousStatus,String newStatus,
                              String reason,String requestId,Instant createdAt){}
}
