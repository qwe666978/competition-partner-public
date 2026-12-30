package com.competitionpartner.modules.team.dto;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** Confirmation accepts JSON booleans, never coerced strings or numbers. */
public final class StrictConfirmationDeserializer extends ValueDeserializer<Boolean> {
    @Override public Boolean deserialize(JsonParser parser,DeserializationContext context) throws JacksonException {
        if(parser.currentToken()==JsonToken.VALUE_TRUE) return true;
        if(parser.currentToken()==JsonToken.VALUE_FALSE) return false;
        return context.reportInputMismatch(Boolean.class,"Expected a JSON boolean confirmation");
    }
}
