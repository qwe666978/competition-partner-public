package com.competitionpartner;

import com.competitionpartner.modules.matching.service.SportVenueMatchingService;
import com.competitionpartner.modules.matching.mapper.SportVenueMatchMapper;
import com.competitionpartner.modules.matching.mapper.SportVenueMatchMapper.Venue;
import com.competitionpartner.modules.user.mapper.SportVenueConsentMapper;
import com.competitionpartner.modules.user.dto.PersonalSportVenueDtos.Mode;
import com.competitionpartner.modules.matching.domain.RuleMatch.HardState;
import java.math.*;
import java.util.List;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SportVenueCoverageTest {
    final SportVenueMatchMapper facts=mock(SportVenueMatchMapper.class);
    final SportVenueConsentMapper consents=mock(SportVenueConsentMapper.class);
    final SportVenueMatchingService service=new SportVenueMatchingService(facts,consents);
    @BeforeEach void setup(){
        when(facts.teamCity(2)).thenReturn(3L);when(facts.cityEnabled(3)).thenReturn(true);
        when(consents.permitted(4)).thenReturn(1);when(facts.personalMode(4,3)).thenReturn(Mode.SELECTED);
        when(facts.teamVenues(2,3)).thenReturn(List.of(new Venue(10,true),new Venue(11,true)));
        when(facts.personalVenues(4,3)).thenReturn(List.of(new Venue(10,true)));
    }
    BigDecimal read(){return service.coverage(4,2,HardState.PASS);}
    void noPrivate(){verify(facts,never()).personalMode(anyLong(),anyLong());verify(facts,never()).personalVenues(anyLong(),anyLong());}
    @Test void intersectionIsDividedByRequiredCountNotUnionOrPersonalCount(){
        when(facts.personalVenues(4,3)).thenReturn(List.of(new Venue(10,true),new Venue(12,true),new Venue(13,true)));
        assertEquals(0,new BigDecimal("0.5").compareTo(read()));
    }
    @Test void allRequirementsReachableIsOneEvenWithExtraPersonalVenues(){
        when(facts.personalVenues(4,3)).thenReturn(List.of(new Venue(10,true),new Venue(11,true),new Venue(12,true)));
        assertEquals(0,BigDecimal.ONE.compareTo(read()));
    }
    @Test void recurringFractionUsesExistingDecimal128Arithmetic(){
        when(facts.teamVenues(2,3)).thenReturn(List.of(new Venue(10,true),new Venue(11,true),new Venue(12,true)));
        assertEquals(BigDecimal.ONE.divide(BigDecimal.valueOf(3),MathContext.DECIMAL128),read());
    }
    @Test void unknownOrFailedProjectNeverReadsPrivateOrConsent(){
        for(var state:List.of(HardState.UNKNOWN,HardState.FAIL))assertNull(service.coverage(4,2,state));
        noPrivate();verify(consents,never()).permitted(anyLong());
    }
    @Test void revokedUseNeverReadsPrivateEvenIfPreviouslyCalculated(){
        assertNotNull(read());when(consents.permitted(4)).thenReturn(0);clearInvocations(facts);
        assertNull(read());noPrivate();
    }
    @Test void missingOrEmptyRequirementIsMissingAndNeverDividesByZero(){
        for(var list:List.of(List.<Venue>of(),List.of(new Venue(10,false)))){
            when(facts.teamVenues(2,3)).thenReturn(list);assertNull(read());
        }
        when(facts.teamCity(2)).thenReturn(null);assertNull(read());noPrivate();
    }
    @Test void unknownOrExplicitNoneNeverBecomesAnEligibleZeroScore(){
        for(var mode:new Mode[]{null,Mode.UNKNOWN,Mode.NONE}){when(facts.personalMode(4,3)).thenReturn(mode);assertNull(read());}
        verify(facts,never()).personalVenues(anyLong(),anyLong());
    }
    @Test void noOverlapHasNoFeatureBecauseItIsAlreadyAHardFailure(){
        when(facts.personalVenues(4,3)).thenReturn(List.of(new Venue(12,true)));
        assertEquals(HardState.FAIL,service.check(4,2,HardState.PASS).state());assertNull(read());
    }
    @Test void stoppedOrDuplicatePersonalSelectionRemainsMissing(){
        for(var list:List.of(List.<Venue>of(),List.of(new Venue(10,true),new Venue(12,false)),List.of(new Venue(10,true),new Venue(10,true)))){
            when(facts.personalVenues(4,3)).thenReturn(list);assertNull(read());
        }
    }
    @Test void stoppedCityPreventsConsentAndPrivateReads(){
        when(facts.cityEnabled(3)).thenReturn(false);assertNull(read());noPrivate();verify(consents,never()).permitted(anyLong());
    }
}
