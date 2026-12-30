package com.competitionpartner.modules.assistant;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Operator-reviewed CNY price ceilings; unset/expired pricing fails closed. */
@Component
public class AssistantSettings {
    final boolean enabled;
    final String key,model,priceValidUntil;
    final BigDecimal inputRate,outputRate;
    public static final long DAILY_MICROS=1_000_000;
    public static final int OUTPUT_TOKENS=1200, INPUT_BYTES=24000, TIMEOUT_SECONDS=45;
    public AssistantSettings(@Value("${app.assistant.enabled:false}") boolean enabled,
        @Value("${app.assistant.api-key:}") String key,
        @Value("${app.assistant.model:deepseek-flash}") String model,
        @Value("${app.assistant.input-cny-per-million:0}") BigDecimal inputRate,
        @Value("${app.assistant.output-cny-per-million:0}") BigDecimal outputRate,
        @Value("${app.assistant.price-valid-until:}") String priceValidUntil) {
        this.enabled=enabled;this.key=key;this.model=model;this.inputRate=inputRate;
        this.outputRate=outputRate;this.priceValidUntil=priceValidUntil;
    }
    record Availability(boolean ready, String reason, String validUntil, boolean expiringSoon) {}

    boolean ready(LocalDate today) { return availability(today).ready(); }

    Availability availability(LocalDate today) {
        var unavailable = new Availability(false, "本机尚未启用助手，请检查密钥和计价设置。", "", false);
        if (!enabled || key.isBlank() || !model.matches("[a-zA-Z0-9._-]{1,80}")
            || inputRate.signum() <= 0 || outputRate.signum() <= 0
            || inputRate.compareTo(new BigDecimal("1000")) > 0
            || outputRate.compareTo(new BigDecimal("1000")) > 0) return unavailable;
        try {
            var expires = LocalDate.parse(priceValidUntil);
            if (expires.isAfter(today.plusDays(31))) return unavailable;
            if (expires.isBefore(today)) {
                return new Availability(false, "计价已过期，请本机维护者核对价格并更新配置。", expires.toString(), false);
            }
            return new Availability(true, "", expires.toString(), !expires.isAfter(today.plusDays(7)));
        } catch (java.time.format.DateTimeParseException e) { return unavailable; }
    }
}
