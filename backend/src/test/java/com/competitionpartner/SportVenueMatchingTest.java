package com.competitionpartner;
import com.competitionpartner.modules.matching.service.SportVenueMatchingService;
import com.competitionpartner.modules.matching.mapper.SportVenueMatchMapper;
import com.competitionpartner.modules.matching.mapper.SportVenueMatchMapper.Venue;
import com.competitionpartner.modules.user.mapper.SportVenueConsentMapper;
import com.competitionpartner.modules.user.dto.PersonalSportVenueDtos.Mode;
import com.competitionpartner.modules.matching.domain.RuleMatch.HardState;
import java.util.List;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class SportVenueMatchingTest {
    SportVenueMatchMapper facts=mock(SportVenueMatchMapper.class);
    SportVenueConsentMapper consents=mock(SportVenueConsentMapper.class);
    SportVenueMatchingService service=new SportVenueMatchingService(facts,consents);
    @BeforeEach void setup(){when(facts.teamCity(2)).thenReturn(3L);when(facts.cityEnabled(3)).thenReturn(true);when(facts.teamVenues(2,3)).thenReturn(List.of(new Venue(10,true),new Venue(11,true)));}
    HardState check(){return service.check(4,2,HardState.PASS).state();}
    void ready(){when(consents.permitted(4)).thenReturn(1);when(facts.personalMode(4,3)).thenReturn(Mode.SELECTED);when(facts.personalVenues(4,3)).thenReturn(List.of(new Venue(10,true)));}
    void noPrivate(){verify(facts,never()).personalMode(anyLong(),anyLong());verify(facts,never()).personalVenues(anyLong(),anyLong());}
    @Test void missingTeamNeverReadsConsentOrPrivate(){when(facts.teamCity(2)).thenReturn(null);assertEquals(HardState.UNKNOWN,check());verifyNoInteractions(consents);noPrivate();}
    @Test void unknownOrFailedProjectNeverReadsConsentOrPrivate(){for(var state:List.of(HardState.UNKNOWN,HardState.FAIL))assertEquals(HardState.UNKNOWN,service.check(4,2,state).state());verifyNoInteractions(consents);noPrivate();}
    @Test void stoppedCityNeverReadsPrivate(){when(facts.cityEnabled(3)).thenReturn(false);assertEquals(HardState.UNKNOWN,check());noPrivate();}
    @Test void stoppedRequirementNeverReadsPrivate(){when(facts.teamVenues(2,3)).thenReturn(List.of(new Venue(10,false)));assertEquals(HardState.UNKNOWN,check());noPrivate();}
    @Test void ungrantedDoesNotReadAnyPrivateProfile(){assertEquals(HardState.UNKNOWN,check());noPrivate();}
    @Test void absentOrUnknownPersonalDoesNotMeanNone(){ready();for(Mode mode:new Mode[]{null,Mode.UNKNOWN}){when(facts.personalMode(4,3)).thenReturn(mode);assertEquals(HardState.UNKNOWN,check());}verify(facts,never()).personalVenues(anyLong(),anyLong());}
    @Test void explicitNoneFailsWithoutEnumeratingChoices(){ready();when(facts.personalMode(4,3)).thenReturn(Mode.NONE);assertEquals(HardState.FAIL,check());verify(facts,never()).personalVenues(anyLong(),anyLong());}
    @Test void anyOneIntersectionPassesAndNoIntersectionFails(){ready();assertEquals(HardState.PASS,check());when(facts.personalVenues(4,3)).thenReturn(List.of(new Venue(12,true)));assertEquals(HardState.FAIL,check());}
    @Test void anyStoppedPersonalChoiceIsUnknownEvenWithIntersection(){ready();when(facts.personalVenues(4,3)).thenReturn(List.of(new Venue(10,true),new Venue(12,false)));assertEquals(HardState.UNKNOWN,check());}
    @Test void emptyOrDuplicateSelectionIsUnknown(){ready();for(var list:List.of(List.<Venue>of(),List.of(new Venue(10,true),new Venue(10,true)))){when(facts.personalVenues(4,3)).thenReturn(list);assertEquals(HardState.UNKNOWN,check());}}
}
