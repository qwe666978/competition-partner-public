package com.competitionpartner;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.user.dto.PersonalSportVenueDtos.*;
import com.competitionpartner.modules.user.mapper.*;
import com.competitionpartner.modules.user.service.*;
import com.competitionpartner.modules.matching.mapper.CityCatalogMapper;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class PersonalSportVenueValidationTest {
    final AccountService accounts=mock(AccountService.class);
    final UserBlockMapper users=mock(UserBlockMapper.class);
    final PersonalSportVenueMapper preferences=mock(PersonalSportVenueMapper.class);
    final CityCatalogMapper cities=mock(CityCatalogMapper.class);
    final PersonalSportVenueService service=new PersonalSportVenueService(accounts,users,preferences,cities,Clock.systemUTC());
    @BeforeEach void actor(){when(users.lockUser(1)).thenReturn(new UserBlockMapper.LockedUser(1,"ACTIVE","ADULT"));}
    CityCatalogMapper.Row city(){var r=new CityCatalogMapper.Row();r.id=9L;r.regionName="合成";r.cityName="合成城市";r.enabled=false;return r;}
    @Test void invalidModeAndIdsStopBeforeDictionaryReads(){
        for(var input:List.of(new Update(-1L,Mode.NONE,List.of()),new Update(0L,Mode.NONE,List.of("1")),new Update(0L,Mode.SELECTED,List.of()),new Update(0L,Mode.SELECTED,List.of("1","1")),new Update(0L,Mode.SELECTED,List.of("9223372036854775808"))))assertThrows(ApiException.class,()->service.save(1,9,input));
        verifyNoInteractions(preferences,cities);
    }
    @Test void unknownDisabledContextCannotBeCreated(){
        when(cities.selectionLock(9)).thenReturn(city());assertThrows(ApiException.class,()->service.save(1,9,new Update(0L,Mode.UNKNOWN,List.of())));verify(preferences,never()).insert(anyLong(),anyLong(),any(),any());verify(preferences,never()).clear(anyLong(),anyLong());
    }
    @Test void clearExistingDisabledContextWithoutReadingVenueChoicesForValidation(){
        var row=city();when(cities.selectionLock(9)).thenReturn(row);when(cities.find(9)).thenReturn(row);when(preferences.find(1,9)).thenReturn(new PersonalSportVenueMapper.Row(2,Mode.SELECTED),new PersonalSportVenueMapper.Row(3,Mode.UNKNOWN));when(preferences.update(eq(1L),eq(9L),eq(2L),eq(Mode.UNKNOWN),any())).thenReturn(1);when(preferences.choices(1,9)).thenReturn(List.of());
        var result=service.save(1,9,new Update(2L,Mode.UNKNOWN,List.of()));assertEquals(3,result.version());assertEquals(Mode.UNKNOWN,result.mode());assertTrue(result.venues().isEmpty());verify(preferences,never()).selectionLock(anyLong(),anyLong());verify(preferences).clear(1,9);
    }
}
