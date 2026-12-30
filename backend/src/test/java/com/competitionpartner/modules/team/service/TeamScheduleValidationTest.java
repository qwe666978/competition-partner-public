package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.TeamScheduleDtos.*;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import static org.junit.jupiter.api.Assertions.*;

class TeamScheduleValidationTest {
    static Slot slot(int day,int start,int end,String from,String to){return new Slot(day,start,end,from,to);}
    static Update body(String zone,Slot... slots){return new Update(1L,zone,Arrays.asList(slots));}
    @Test void canonicalOrderDoesNotMutateTheCallersList() {
        var first=slot(7,1380,1440,null,null);var second=slot(1,0,60,null,null);
        var value=body("Asia/Shanghai",first,second);var normalized=TeamScheduleValidation.normalize(value);
        assertEquals(List.of(second,first),normalized.availability());assertEquals(first,value.availability().get(0));
        assertThrows(UnsupportedOperationException.class,()->normalized.availability().clear());
    }
    @Test void explicitlyEmptyAvailabilityIsValidButNotInventedAsAllDay() {
        assertTrue(TeamScheduleValidation.normalize(body("Asia/Shanghai")).availability().isEmpty());
    }
    @Test void inclusiveDatesAndAdjacentSlotsPreserveTheirMeaning() {
        var a=slot(1,0,60,"2026-11-16","2026-11-16");var b=slot(1,60,120,null,null);
        assertEquals(2,TeamScheduleValidation.normalize(body("Asia/Shanghai",a,b)).availability().size());
    }
    @Test void sameWeeklyTimeInDisjointValidityDatesIsAllowed() {
        assertEquals(2,TeamScheduleValidation.normalize(body("Asia/Shanghai",slot(1,60,120,"2026-11-16","2026-11-16"),slot(1,60,120,"2026-11-23","2026-11-23"))).availability().size());
    }
    @Test void differentWeekdaysAreNotOverlapsAndMidnightIsSplit() {
        assertEquals(2,TeamScheduleValidation.normalize(body("Asia/Shanghai",slot(7,1380,1440,null,null),slot(1,0,60,null,null))).availability().size());
    }
    @Test void dstWallClockIntervalsAreStoredWithoutFabricatingAnActualOverlap() {
        var value=body("America/New_York",slot(7,120,180,"2027-03-14","2027-03-14"));
        assertEquals(value,TeamScheduleValidation.normalize(value)); // The existing calculator handles nonexistent/repeated minutes later.
    }
    static Stream<Update> invalid() {
        return Stream.of(body("+08:00"),body("Invalid/Zone"),body(" Asia/Shanghai"),body(null),
            body("Asia/Shanghai",slot(0,0,60,null,null)),body("Asia/Shanghai",slot(8,0,60,null,null)),
            body("Asia/Shanghai",slot(1,-1,60,null,null)),body("Asia/Shanghai",slot(1,60,60,null,null)),
            body("Asia/Shanghai",slot(1,1380,60,null,null)),body("Asia/Shanghai",slot(1,1380,1441,null,null)),
            body("Asia/Shanghai",slot(1,0,60,"2026-02-30",null)),body("Asia/Shanghai",slot(1,0,60,"0999-01-01",null)),
            body("Asia/Shanghai",slot(1,0,60,"2026-11-17","2026-11-16")),
            body("Asia/Shanghai",slot(1,0,60,"2026-11-17","2026-11-17")),
            body("Asia/Shanghai",slot(1,0,60,"2026-1-01",null)),
            body("Asia/Shanghai",slot(1,0,60,null,null),slot(1,30,90,null,null)),
            body("Asia/Shanghai",slot(1,0,60,"2026-11-16","2026-11-23"),slot(1,0,60,"2026-11-23","2026-11-30")),
            new Update(1L,"Asia/Shanghai",Collections.nCopies(29,slot(1,0,1,null,null))),
            new Update(0L,"Asia/Shanghai",List.of()),new Update(1L,"Asia/Shanghai",null),
            body("Asia/Shanghai",(Slot)null),body("Asia/Shanghai",new Slot(null,0,60,null,null)));
    }
    @ParameterizedTest @MethodSource("invalid") void invalidOrOverlappingInputFailsBeforeWriting(Update value) {
        var exception=assertThrows(ApiException.class,()->TeamScheduleValidation.normalize(value));
        assertEquals("TEAM_SCHEDULE_INVALID",exception.code());
    }
}
