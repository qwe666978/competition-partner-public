package com.competitionpartner.modules.auth.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class LocalModeGuard {
    @Autowired
    public LocalModeGuard(@Value("${app.local-account-mode:false}") boolean localMode,
                          @Value("${server.address:127.0.0.1}") String address,
                          @Value("${spring.profiles.active:}") String activeProfiles) {
        var profiles=java.util.Arrays.asList(activeProfiles.split(","));
        if (localMode && (!profiles.contains("local") || profiles.contains("production")))
            throw new IllegalStateException("Local account mode requires only a local development profile, never production");
        if (localMode && !ListHolder.LOOPBACK.contains(address))
            throw new IllegalStateException("Local account mode must bind to loopback only");
    }
    private static final class ListHolder {
        static final java.util.Set<String> LOOPBACK=java.util.Set.of("127.0.0.1","::1","localhost");
    }
}
