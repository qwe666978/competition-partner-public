package com.competitionpartner.modules.competition.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.domain.CompetitionDraftRow;
import com.competitionpartner.modules.competition.dto.DiscoveryDtos.*;
import com.competitionpartner.modules.competition.mapper.CompetitionDraftMapper;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class CompetitionSearch {
    private static final Instant EARLIEST=Instant.parse("1000-01-01T00:00:00Z");
    private static final Instant LATEST=Instant.parse("9999-12-31T23:59:59.999999Z");
    @org.springframework.beans.factory.annotation.Value("${app.esports.enabled:false}")
    private boolean esportsEnabled;
    private final CompetitionDraftMapper drafts;
    public CompetitionSearch(CompetitionDraftMapper drafts) { this.drafts=drafts; }

    public Filter validate(Search input) {
        String q=text(input.q()),location=text(input.location()),category=optional(input.categoryCode());
        if (category!=null && drafts.enabledCategory(category)!=1) invalid("请选择有效赛事分类");
        String entry=choice(input.entryMode(),Set.of("INDIVIDUAL","TEAM"),"参赛方式不正确");
        boolean teamCreatable="true".equals(choice(input.teamCreatable(),Set.of("true","false"),"建队筛选值不正确"));
        if (teamCreatable && "INDIVIDUAL".equals(entry)) invalid("个人赛不适用建队筛选");
        String mode=choice(input.locationMode(),Set.of("ONLINE","OFFLINE","HYBRID"),"举办方式不正确");
        String status=choice(input.registrationStatus(),Set.of("UNKNOWN","NOT_OPEN","OPEN","CLOSED","SUSPENDED"),"报名时间状态不正确");
        String sort=choice(input.sort(),Set.of("VERIFIED_DESC","DEADLINE_ASC"),"排序方式不正确");
        Instant from=instant(input.closesFrom()),before=instant(input.closesBefore());
        if (from!=null && before!=null && !from.isBefore(before)) invalid("报名截止筛选的起点必须早于终点");
        String progress=choice(input.eventProgress(),Set.of("UNREPORTED","SCHEDULED","ONGOING","ENDED","CANCELLED"),"赛事进行状态不正确");
        return new Filter(pattern(q),category,entry,mode,pattern(location),status,from,before,
            sort==null?"VERIFIED_DESC":sort,progress,esportsEnabled,teamCreatable);
    }

    public static String status(CompetitionDraftRow row,Instant now) {
        if ("SUSPENDED".equals(row.registrationSuspension)) return "SUSPENDED";
        // A deadline can rule out registration but cannot establish an open
        // window on its own. Keep the filter in DiscoveryMapper in sync.
        if (row.registrationClosesAt!=null && !now.isBefore(row.registrationClosesAt)) return "CLOSED";
        if (row.registrationOpensAt==null || row.registrationClosesAt==null) return "UNKNOWN";
        return now.isBefore(row.registrationOpensAt) ? "NOT_OPEN" : "OPEN";
    }
    private static String text(String value) {
        value=optional(value);
        if (value!=null && value.codePointCount(0,value.length())>100) invalid("关键词最多100个字符");
        return value;
    }
    private static String pattern(String value) {
        return value==null?null:"%"+value.replace("!","!!").replace("%","!%").replace("_","!_")+"%";
    }
    private static String choice(String value,Set<String> allowed,String message) {
        value=optional(value);
        if (value!=null && !allowed.contains(value)) invalid(message);
        return value;
    }
    private static Instant instant(String value) {
        value=optional(value);
        if (value==null) return null;
        try {
            Instant result=OffsetDateTime.parse(value).toInstant().truncatedTo(ChronoUnit.MICROS);
            if (result.isBefore(EARLIEST) || result.isAfter(LATEST)) invalid("筛选时间超出可存储范围");
            return result;
        } catch (DateTimeException e) { throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","筛选时间须为带时区偏移的ISO日期时间"); }
    }
    private static String optional(String value) { return value==null || value.isBlank()?null:value.strip(); }
    private static void invalid(String message) { throw new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR",message); }
}
