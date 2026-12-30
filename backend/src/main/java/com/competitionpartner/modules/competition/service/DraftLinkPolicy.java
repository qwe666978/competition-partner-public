package com.competitionpartner.modules.competition.service;

import com.competitionpartner.common.ApiException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

/** Syntactic checks only. Never resolve DNS, connect to this URL or claim the source is official. */
public final class DraftLinkPolicy {
    private static final Pattern LABEL=Pattern.compile("[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?");
    private static final Pattern ENCODED_CONTROL=Pattern.compile("(?i)%(?:0[0-9a-f]|1[0-9a-f]|7f|5c)");
    private static final Set<String> LOCAL_SUFFIXES=Set.of("localhost","local","localdomain","internal","intranet","lan","home","corp","test");
    private DraftLinkPolicy() {}
    public record Link(String url,String host) {}
    public static Link parse(String value) {
        if (value==null || value.isBlank()) return null;
        String url=value.strip();
        if (url.length()>2048 || url.chars().anyMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c) || Character.isISOControl(c))
            || url.indexOf('\\')>=0 || ENCODED_CONTROL.matcher(url).find()) invalid();
        try {
            URI uri=new URI(url);
            String scheme=uri.getScheme();
            String host=uri.getHost();
            if (scheme==null || !(scheme.equalsIgnoreCase("https") || scheme.equalsIgnoreCase("http"))
                || host==null || uri.getRawUserInfo()!=null || (uri.getPort()!=-1 && uri.getPort()!=80 && uri.getPort()!=443)) invalid();
            host=host.toLowerCase(Locale.ROOT);
            if (host.length()>253 || host.endsWith(".") || !host.contains(".") || host.indexOf(':')>=0) invalid();
            String[] labels=host.split("\\.",-1);
            for (String label:labels) if (!LABEL.matcher(label).matches()) invalid();
            String suffix=labels[labels.length-1];
            // A number-like last label may make browsers parse the entire host as IPv4 (including 0x forms).
            if (LOCAL_SUFFIXES.contains(suffix) || host.equals("home.arpa") || host.endsWith(".home.arpa")
                || !suffix.matches("[a-z][a-z0-9-]*")) invalid();
            String normalized=uri.toASCIIString();
            if (normalized.length()>2048) invalid();
            return new Link(normalized,host);
        } catch (URISyntaxException | IllegalArgumentException e) { invalid(); return null; }
    }
    private static void invalid() { throw new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR","链接须为合法的公开HTTP(S)域名地址，且不能包含账户、内网主机或特殊端口"); }
}
