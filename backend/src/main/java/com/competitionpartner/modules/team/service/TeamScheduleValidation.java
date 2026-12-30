package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.domain.TimeMatch;
import com.competitionpartner.modules.team.dto.TeamScheduleDtos.*;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import org.springframework.http.HttpStatus;

/** Team declaration only. No member profile or authorization is read here. */
public final class TeamScheduleValidation {
    private TeamScheduleValidation() {}
    public static Update normalize(Update input) {
        if(input==null || input.expectedVersion()==null || input.expectedVersion()<1 ||
           input.timeZone()==null || input.timeZone().length()>64 ||
           !ZoneId.getAvailableZoneIds().contains(input.timeZone()) ||
           input.availability()==null || input.availability().size()>28) throw invalid();
        var parsed=new ArrayList<TimeMatch.Slot>();
        try {
            for(var slot:input.availability()) {
                if(slot==null || slot.weekday()==null || slot.startMinute()==null || slot.endMinute()==null) throw invalid();
                parsed.add(new TimeMatch.Slot(slot.weekday(),slot.startMinute(),slot.endMinute(),date(slot.validFrom()),date(slot.validTo())));
            }
        } catch(IllegalArgumentException | DateTimeException exception) { throw invalid(); }
        for(int i=0;i<parsed.size();i++) for(int j=i+1;j<parsed.size();j++) {
            var a=parsed.get(i);var b=parsed.get(j);
            if(a.weekday()!=b.weekday() || a.startMinute()>=b.endMinute() || b.startMinute()>=a.endMinute()) continue;
            var from=later(a.validFrom(),b.validFrom());var to=earlier(a.validTo(),b.validTo());
            if(!from.isAfter(to) && !from.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(a.weekday()))).isAfter(to)) throw invalid();
        }
        var canonical=input.availability().stream().sorted(Comparator.comparing(Slot::weekday)
            .thenComparing(Slot::startMinute).thenComparing(Slot::endMinute)
            .thenComparing(Slot::validFrom,Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(Slot::validTo,Comparator.nullsLast(Comparator.naturalOrder()))).toList();
        return new Update(input.expectedVersion(),input.timeZone(),canonical);
    }
    private static LocalDate date(String value) {
        if(value==null)return null;
        if(!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))throw invalid();
        return LocalDate.parse(value);
    }
    private static LocalDate later(LocalDate a,LocalDate b) {
        if(a==null)a=LocalDate.of(1000,1,1);if(b==null)b=LocalDate.of(1000,1,1);return a.isAfter(b)?a:b;
    }
    private static LocalDate earlier(LocalDate a,LocalDate b) {
        if(a==null)a=LocalDate.of(9999,12,31);if(b==null)b=LocalDate.of(9999,12,31);return a.isBefore(b)?a:b;
    }
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"TEAM_SCHEDULE_INVALID","请提供有效团队版本、IANA时区和最多28条不重叠周时段；跨日请拆分，空列表表示未知");}
}
