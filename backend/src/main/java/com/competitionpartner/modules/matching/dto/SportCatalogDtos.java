package com.competitionpartner.modules.matching.dto;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import tools.jackson.core.*;
import tools.jackson.databind.*;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class SportCatalogDtos {
    @Schema(name="SportCatalogNameUpdate")
    public record NameUpdate(@NotNull @Positive @JsonDeserialize(using=IntegerValue.class) Long expectedVersion,@NotBlank @Size(max=60) String name,@NotBlank @Size(max=400) String reason) {}
    private SportCatalogDtos() {}
    @Schema(name="SportCatalogCreate")
    public record Create(@NotBlank @Size(max=40) String code,@NotBlank @Size(max=60) String name,@NotBlank @Size(max=400) String reason) {}
    @Schema(name="SportCatalogStateUpdate")
    public record StateUpdate(@NotNull @Positive @JsonDeserialize(using=IntegerValue.class) Long expectedVersion,@NotNull @JsonDeserialize(using=BooleanValue.class) Boolean enabled,@NotBlank @Size(max=400) String reason) {}
    @Schema(name="SportCatalogSport")
    public record Sport(String id,String code,String name) {}
    @Schema(name="SportCatalogAdminSport")
    public record AdminSport(String id,String code,String name,boolean enabled,long version) {}
    @Schema(name="SportCatalogPublicPage")
    public record PublicPage(List<Sport> items,int page,int size,long total) {}
    @Schema(name="SportCatalogAdminPage")
    public record AdminPage(List<AdminSport> items,int page,int size,long total) {}
    public static final class BooleanValue extends ValueDeserializer<Boolean> {
        @Override public Boolean deserialize(JsonParser p,DeserializationContext c){if(p.currentToken()==JsonToken.VALUE_TRUE)return true;if(p.currentToken()==JsonToken.VALUE_FALSE)return false;return c.reportInputMismatch(Boolean.class,"Expected JSON boolean");}
    }
    public static final class IntegerValue extends ValueDeserializer<Long> {
        @Override public Long deserialize(JsonParser p,DeserializationContext c){if(p.currentToken()!=JsonToken.VALUE_NUMBER_INT)return c.reportInputMismatch(Long.class,"Expected integer version");return p.getLongValue();}
    }
}
