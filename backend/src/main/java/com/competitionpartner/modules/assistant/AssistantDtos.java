package com.competitionpartner.modules.assistant;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;

public final class AssistantDtos {
    private AssistantDtos() {}
    public record Turn(@NotBlank @Pattern(regexp="user|assistant") String role,
                       @NotBlank @Size(max=6000) String content) {}
    public record Message(@NotNull java.util.UUID operationKey,
                          @NotBlank @Size(max=1000) String question,
                          @NotNull @Size(max=12) List<@Valid Turn> history,
                          @AssertTrue(message="请确认本次问题及近期对话将交由DeepSeek处理") boolean externalProcessingConfirmed) {}
    public record Source(String title,String path) {}
    public record Status(boolean eligible,boolean configured,String reason,long remainingMicros,
                         String disclosureVersion,String disclosure,String priceValidUntil,boolean priceExpiringSoon) {}
    public record Answer(String operationKey,String text,List<Source> sources) {}
}
