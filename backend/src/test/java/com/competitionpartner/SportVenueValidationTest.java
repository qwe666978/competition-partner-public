package com.competitionpartner;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.service.SportVenueService;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SportVenueValidationTest {
    @Test void codeIsStableAsciiAndNeverImplicitlyNormalized() {
        assertEquals("POSITION_1", SportVenueService.code("POSITION_1"));
        for (String value : new String[]{null, "", "X", "lower", " AA", "A-B", "场地", "A".repeat(41)})
            assertThrows(ApiException.class, () -> SportVenueService.code(value));
    }

    @Test void namesTrimButRejectHiddenControlsAndOversize() {
        assertEquals("合成场地", SportVenueService.name("  合成场地  "));
        for (String value : new String[]{null, " ", "隐藏\u200b字符", "x\ny", "x\u0000y", "名".repeat(61)})
            assertThrows(ApiException.class, () -> SportVenueService.name(value));
    }
}
