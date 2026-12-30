package com.competitionpartner.modules.competition.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.dto.CompetitionDraftDtos.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import org.springframework.http.HttpStatus;

final class CompetitionDraftValidation {
    private static final Instant EARLIEST=Instant.parse("1000-01-01T00:00:00Z");
    private static final Instant LATEST=Instant.parse("9999-12-31T23:59:59.999999Z");
    private CompetitionDraftValidation() {}
    static Identity identity(Identity input) {
        Identity i=new Identity(input.seriesName().strip(),input.organizer().strip(),input.editionCode().strip(),
            input.editionName().strip(),input.scopeCode().strip(),optional(input.scopeName()));
        if (i.seriesName().isEmpty() || i.organizer().isEmpty() || i.editionName().isEmpty()
            || !i.editionCode().matches("[A-Za-z0-9_-]{1,40}") || !i.scopeCode().matches("[A-Za-z0-9_-]{1,40}")) invalid("系列、届次或赛道标识不正确");
        if (("MAIN".equals(i.scopeCode()))!=(i.scopeName()==null)) invalid("无赛道须使用MAIN且不填写赛道名；其他赛道须填写名称");
        return i;
    }
    static Content content(Content input,Clock clock) {
        Content p=new Content(input.title().strip(),input.categoryCode().strip(),optional(input.summary()),optional(input.eligibilityText()),
            input.entryMode().strip(),input.minMembers(),input.maxMembers(),input.locationMode().strip(),optional(input.locationText()),
            micros(input.registrationOpensAt()),micros(input.registrationClosesAt()),micros(input.startsAt()),micros(input.endsAt()),input.timeZone().strip(),
            optional(input.announcementUrl()),optional(input.registrationUrl()),micros(input.sourceObservedAt()),input.registrationSuspension(),input.eventProgress());
        if (p.title().isEmpty()) invalid("赛事标题不能为空");
        if (!Set.of("UNKNOWN","INDIVIDUAL","TEAM").contains(p.entryMode())) invalid("参赛方式不正确");
        if ("UNKNOWN".equals(p.entryMode()) && (p.minMembers()!=null || p.maxMembers()!=null)) invalid("人数未知时不能填写人数");
        if ("INDIVIDUAL".equals(p.entryMode()) && (!Integer.valueOf(1).equals(p.minMembers()) || !Integer.valueOf(1).equals(p.maxMembers()))) invalid("个人赛人数须为1人");
        if ("TEAM".equals(p.entryMode()) && (p.minMembers()==null || p.maxMembers()==null || p.minMembers()<1 || p.maxMembers()>100 || p.minMembers()>p.maxMembers())) invalid("团队人数须为1至100且最小人数不大于最大人数");
        if (!Set.of("UNKNOWN","ONLINE","OFFLINE","HYBRID").contains(p.locationMode())) invalid("比赛方式不正确");
        if (!ZoneId.getAvailableZoneIds().contains(p.timeZone())) invalid("请选择有效IANA时区");
        for (Instant instant:new Instant[]{p.registrationOpensAt(),p.registrationClosesAt(),p.startsAt(),p.endsAt(),p.sourceObservedAt()}) {
            if (instant!=null && (instant.isBefore(EARLIEST) || instant.isAfter(LATEST))) invalid("时间超出可存储范围");
        }
        before(p.registrationOpensAt(),p.registrationClosesAt(),"报名开始必须早于结束");
        before(p.startsAt(),p.endsAt(),"比赛开始必须早于结束");
        if (p.sourceObservedAt()!=null && p.sourceObservedAt().isAfter(clock.instant())) invalid("来源查看时间不能在未来");
        return p;
    }
    private static String optional(String value) { return value==null || value.isBlank()?null:value.strip(); }
    // Compare precisely the values MySQL DATETIME(6) will store; sub-microsecond intervals must fail as 400.
    private static Instant micros(Instant value) { return value==null?null:value.truncatedTo(ChronoUnit.MICROS); }
    private static void before(Instant start,Instant end,String message) { if (start!=null && end!=null && !start.isBefore(end)) invalid(message); }
    static void invalid(String message) { throw new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR",message); }
}
