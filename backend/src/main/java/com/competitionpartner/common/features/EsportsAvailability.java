package com.competitionpartner.common.features;

import com.competitionpartner.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Release scope only: never changes stored categories, records or permissions. */
@Component
public class EsportsAvailability {
    private final boolean enabled;
    public EsportsAvailability(@Value("${app.esports.enabled:false}") boolean enabled) { this.enabled=enabled; }
    public boolean enabled() { return enabled; }
    public void requireEnabled() {
        if (!enabled) throw new ApiException(HttpStatus.FORBIDDEN,"ESPORTS_DISABLED","本地自用版暂未开放电竞功能，历史记录仍按原权限保留");
    }
    public void checkCategory(String category) { if (category!=null && "ESPORTS".equals(category.strip())) requireEnabled(); }
}
