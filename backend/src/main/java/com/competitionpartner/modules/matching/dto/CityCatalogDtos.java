package com.competitionpartner.modules.matching.dto;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import tools.jackson.core.*;
import tools.jackson.databind.*;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class CityCatalogDtos {
    private CityCatalogDtos() {}
    @Schema(name="CityCatalogCreate")
    public record Create(@NotBlank @Size(max=60) String regionName,@NotBlank @Size(max=60) String cityName,@NotBlank @Size(max=400) String reason) {}
    @Schema(name="CityCatalogStateUpdate")
    public record StateUpdate(@NotNull @Positive @JsonDeserialize(using=IntegerValue.class) Long expectedVersion,@NotNull @JsonDeserialize(using=BooleanValue.class) Boolean enabled,@NotBlank @Size(max=400) String reason) {}
    @Schema(name="CityCatalogCity")
    public record City(String id,String regionName,String cityName) {}
    @Schema(name="CityCatalogAdminCity")
    public record AdminCity(String id,String regionName,String cityName,boolean enabled,long version) {}
    @Schema(name="CityCatalogPublicPage")
    public record PublicPage(List<City> items,int page,int size,long total) {}
    @Schema(name="CityCatalogAdminPage")
    public record AdminPage(List<AdminCity> items,int page,int size,long total) {}
    public static final class BooleanValue extends ValueDeserializer<Boolean> {
        @Override public Boolean deserialize(JsonParser p,DeserializationContext c){if(p.currentToken()==JsonToken.VALUE_TRUE)return true;if(p.currentToken()==JsonToken.VALUE_FALSE)return false;return c.reportInputMismatch(Boolean.class,"Expected JSON boolean");}
    }
    public static final class IntegerValue extends ValueDeserializer<Long> {
        @Override public Long deserialize(JsonParser p,DeserializationContext c){if(p.currentToken()!=JsonToken.VALUE_NUMBER_INT)return c.reportInputMismatch(Long.class,"Expected integer version");return p.getLongValue();}
    }
}
