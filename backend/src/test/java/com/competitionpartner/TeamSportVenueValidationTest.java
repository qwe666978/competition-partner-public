package com.competitionpartner;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.TeamSportVenueDtos.*;
import com.competitionpartner.modules.team.service.TeamSportVenueValidation;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TeamSportVenueValidationTest {
    @Test void canonicalOrderMakesSameSelectionOneOperationWithoutMutatingInput(){
        var values=new ArrayList<>(List.of("11","2"));
        var normalized=TeamSportVenueValidation.normalize(new Update(1L,Mode.SELECTED,"3",values));
        assertEquals(List.of("2","11"),normalized.venueIds());assertEquals(List.of("11","2"),values);
    }
    @Test void unknownIsNotAnEmptySelectedRequirement(){
        assertEquals(Mode.UNKNOWN,TeamSportVenueValidation.normalize(new Update(1L,Mode.UNKNOWN,null,List.of())).mode());
        assertThrows(ApiException.class,()->TeamSportVenueValidation.normalize(new Update(1L,Mode.SELECTED,"3",List.of())));
        assertThrows(ApiException.class,()->TeamSportVenueValidation.normalize(new Update(1L,Mode.UNKNOWN,"3",List.of())));
    }
    @Test void ambiguousAndUnboundedSelectionsAreRejected(){
        for(var ids:List.of(List.of("1","1"),List.of("0"),List.of("01"),List.of("9223372036854775808"),List.of("1","2","3","4","5","6")))
            assertThrows(ApiException.class,()->TeamSportVenueValidation.normalize(new Update(1L,Mode.SELECTED,"3",ids)));
        assertThrows(ApiException.class,()->TeamSportVenueValidation.normalize(new Update(0L,Mode.UNKNOWN,null,List.of())));
        assertThrows(ApiException.class,()->TeamSportVenueValidation.normalize(new Update(1L,Mode.SELECTED,null,List.of("1"))));
        assertThrows(ApiException.class,()->TeamSportVenueValidation.normalize(new Update(1L,Mode.SELECTED,"3",Arrays.asList((String)null))));
    }
}
