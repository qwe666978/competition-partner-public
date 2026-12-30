package com.competitionpartner.modules.resume.dto;
import java.time.*;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;
public final class PublicationSettingsDtos {
 private PublicationSettingsDtos(){}
 public enum Field { ROLE,RESULT,START_DATE,END_DATE,AWARDS }
 public record Save(@JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedVersion,
   @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedContentVersion,
   @JsonDeserialize(using=EvidenceReviewDtos.ConsentDeserializer.class) Boolean enabled,@JsonDeserialize(contentUsing=FieldDeserializer.class) List<Field> fields,
   @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String policyVersion,
   @JsonDeserialize(using=EvidenceReviewDtos.ConsentDeserializer.class) Boolean consentAccepted){}
 public record Settings(long version,Long contentVersion,boolean enabled,List<Field> fields,String state,boolean publicAvailable){}
 public record Receipt(long version,long contentVersion,boolean enabled,Instant recordedAt){}
 public record Award(String name,String levelText,LocalDate awardedOn,String sourceType){}
 public record Content(String title,String categoryCode,String sourceType,String roleText,String resultText,
   LocalDate startDate,LocalDate endDate,List<Award> awards){}
 public record Preview(Settings settings,Content content){}
 public static final class FieldDeserializer extends tools.jackson.databind.ValueDeserializer<Field>{
  @Override public Field deserialize(tools.jackson.core.JsonParser p,tools.jackson.databind.DeserializationContext c){
   if(p.currentToken()!=tools.jackson.core.JsonToken.VALUE_STRING)return c.reportInputMismatch(Field.class,"Expected explicit field name");
   try{return Field.valueOf(p.getString());}catch(IllegalArgumentException e){return c.reportInputMismatch(Field.class,"Unknown publication field");}
  }
 }
}
