package com.competitionpartner;
import com.competitionpartner.modules.resume.dto.ExperienceLinkDtos.Change;
import com.competitionpartner.modules.resume.service.ExperienceLinkService;
import com.competitionpartner.common.ApiException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ExperienceLinkValidationTest {
    static final String KEY="synthetic-operation-key";
    @Test void explicitLinkAndUnlinkAccept(){assertDoesNotThrow(()->ExperienceLinkService.validate(new Change(1L,"LINK","42"),KEY));assertDoesNotThrow(()->ExperienceLinkService.validate(new Change(2L,"UNLINK",null),KEY));}
    @Test void ambiguousOrInvalidMembershipAndVersionReject(){for(var c:new Change[]{new Change(1L,null,null),new Change(1L,"UNLINK","42"),new Change(1L,"LINK",null),new Change(0L,"LINK","42"),new Change(1L,"LINK","01"),new Change(1L,"LINK","9223372036854775808"),new Change(9007199254740992L,"LINK","42")})assertThrows(ApiException.class,()->ExperienceLinkService.validate(c,KEY));}
    @Test void invalidOrMissingKeysReject(){for(String k:new String[]{null,"short","invalid.key_1234567890"})assertThrows(ApiException.class,()->ExperienceLinkService.validate(new Change(1L,"LINK","42"),k));}
}
