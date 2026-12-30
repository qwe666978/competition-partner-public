package com.competitionpartner.modules.competition.dto;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** The draft contract accepts an ISO date-time string with an explicit offset, never epoch numbers. */
public final class StrictDraftInstantDeserializer extends ValueDeserializer<Instant> {
    @Override public Instant deserialize(JsonParser parser,DeserializationContext context) throws JacksonException {
        if (parser.currentToken()!=JsonToken.VALUE_STRING)
            return context.reportInputMismatch(Instant.class,"Expected an ISO date-time string with a timezone offset");
        try { return OffsetDateTime.parse(parser.getString().strip()).toInstant(); }
        catch (DateTimeParseException e) {
            return context.reportInputMismatch(Instant.class,"Expected a valid ISO date-time string with a timezone offset");
        }
    }
}
