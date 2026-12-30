package com.competitionpartner.modules.resume.dto;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import tools.jackson.core.*;
import tools.jackson.databind.*;

/** Accept a date declaration, never truncate a timestamp or interpret an epoch number. */
public class StrictExperienceDateDeserializer extends ValueDeserializer<LocalDate> {
    @Override public LocalDate deserialize(JsonParser parser,DeserializationContext context) throws JacksonException {
        if(parser.currentToken()!=JsonToken.VALUE_STRING)return (LocalDate)context.handleUnexpectedToken(LocalDate.class,parser);
        String value=parser.getString();
        if(value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))try{return LocalDate.parse(value);}catch(DateTimeParseException ignored){}
        return (LocalDate)context.handleWeirdStringValue(LocalDate.class,value,"Expected ISO calendar date YYYY-MM-DD");
    }
}
