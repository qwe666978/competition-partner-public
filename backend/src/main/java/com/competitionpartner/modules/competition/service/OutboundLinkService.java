package com.competitionpartner.modules.competition.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.domain.OutboundLinkRow;
import com.competitionpartner.modules.competition.dto.OutboundLinkDtos.*;
import com.competitionpartner.modules.competition.mapper.OutboundLinkMapper;
import java.net.IDN;
import java.net.InetAddress;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class OutboundLinkService {
    private final OutboundLinkMapper mapper;
    private final OutboundDnsResolver dns;
    private final Clock clock;
    public OutboundLinkService(OutboundLinkMapper mapper,OutboundDnsResolver dns,Clock clock) {
        this.mapper=mapper; this.dns=dns; this.clock=clock;
    }
    /** No enclosing transaction: DNS waits hold no DB connection and the second read is a new committed read. */
    public Target target(long id) {
        var before=required(mapper.find(id));
        var parsed=checked(before);
        InetAddress[] addresses=dns.resolve(parsed.url.host());
        if (addresses==null || addresses.length==0) throw OutboundDnsResolver.unavailable();
        for (InetAddress address:addresses) {
            if (address==null) throw OutboundDnsResolver.unavailable();
            if (!OutboundAddressPolicy.isPublic(address)) throw blocked();
        }
        var after=required(mapper.find(id));
        if (!Objects.equals(before.id,after.id) || !Objects.equals(before.revisionId,after.revisionId)
            || !Objects.equals(before.url,after.url) || !Objects.equals(before.targetHost,after.targetHost)
            || !Objects.equals(before.linkType,after.linkType)) {
            throw new ApiException(HttpStatus.CONFLICT,"LINK_CHANGED","链接版本已变化，请返回赛事详情重新读取");
        }
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        return new Target(after.linkId.toString(),after.id.toString(),after.revisionId.toString(),after.linkType,
            parsed.url.url(),parsed.url.host(),parsed.unicodeHost,after.sourceVerifiedAt,CompetitionSearch.status(after,now),now);
    }
    /** Approved address for manual copying only. Rendering never resolves DNS or fetches a URL. */
    public List<Summary> summaries(long scope,long revision) {
        return mapper.summaries(scope,revision).stream().map(row -> {
            var parsed=checked(row);
            return new Summary(row.linkId.toString(),row.linkType,parsed.url.host(),parsed.unicodeHost,parsed.url.url());
        }).toList();
    }
    private static OutboundLinkRow required(OutboundLinkRow row) {
        if (row==null) throw new ApiException(HttpStatus.NOT_FOUND,"LINK_UNAVAILABLE","未找到可访问的已审链接");
        return row;
    }
    private static Checked checked(OutboundLinkRow row) {
        try {
            var parsed=DraftLinkPolicy.parse(row.url);
            if (parsed==null || !parsed.host().equals(row.targetHost)
                || !("ANNOUNCEMENT".equals(row.linkType) || "REGISTRATION".equals(row.linkType))) throw blocked();
            String unicode=IDN.toUnicode(parsed.host(),IDN.USE_STD3_ASCII_RULES);
            if (!IDN.toASCII(unicode,IDN.USE_STD3_ASCII_RULES).equalsIgnoreCase(parsed.host())
                || unicode.codePoints().anyMatch(c -> Character.isISOControl(c) || Character.getType(c)==Character.FORMAT)) throw blocked();
            String[] asciiLabels=parsed.host().split("\\."),unicodeLabels=unicode.split("\\.");
            for (int i=0;i<asciiLabels.length;i++) {
                if (asciiLabels[i].startsWith("xn--") && (unicodeLabels.length!=asciiLabels.length
                    || asciiLabels[i].equalsIgnoreCase(unicodeLabels[i]))) throw blocked();
            }
            return new Checked(parsed,unicode);
        } catch (IllegalArgumentException | ApiException e) { throw blocked(); }
    }
    private static ApiException blocked() {
        return new ApiException(HttpStatus.CONFLICT,"LINK_TARGET_BLOCKED","目标链接无法安全打开，请返回赛事详情或稍后重试");
    }
    private record Checked(DraftLinkPolicy.Link url,String unicodeHost) {}
}
