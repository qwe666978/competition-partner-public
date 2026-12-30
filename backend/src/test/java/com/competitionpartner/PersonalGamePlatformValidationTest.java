package com.competitionpartner;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.mapper.*;
import com.competitionpartner.modules.user.dto.PersonalGamePlatformDtos.*;
import com.competitionpartner.modules.user.mapper.*;
import com.competitionpartner.modules.user.service.*;
import java.time.Clock;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PersonalGamePlatformValidationTest {
    final AccountService accounts=mock(AccountService.class);
    final UserBlockMapper users=mock(UserBlockMapper.class);
    final PersonalGamePlatformMapper preferences=mock(PersonalGamePlatformMapper.class);
    final GameCatalogMapper games=mock(GameCatalogMapper.class);
    final GamePlatformMapper platforms=mock(GamePlatformMapper.class);
    final PersonalGamePlatformService service=new PersonalGamePlatformService(accounts,users,preferences,games,platforms,Clock.systemUTC());

    @Test void invalidDirectInputNeverReadsOrWritesPrivatePreferenceOrCatalog() {
        when(users.lockUser(1)).thenReturn(new UserBlockMapper.LockedUser(1,"ACTIVE","ADULT"));
        var inputs=new ArrayList<Update>(Arrays.asList(null,new Update(null,Mode.NONE,List.of()),
            new Update(-1L,Mode.NONE,List.of()),new Update(0L,null,List.of()),new Update(0L,Mode.NONE,null),
            new Update(0L,Mode.SELECTED,List.of()),new Update(0L,Mode.NONE,List.of("1")),
            new Update(0L,Mode.SELECTED,List.of("1","1")),new Update(0L,Mode.SELECTED,List.of("1","2","3","4","5","6"))));
        for(String id:Arrays.asList(null,"0","-1","01","1.0"," 1","9223372036854775808"))
            inputs.add(new Update(0L,Mode.SELECTED,Collections.singletonList(id)));
        for(var input:inputs) assertEquals(400,assertThrows(ApiException.class,()->service.save(1,2,input)).status().value());
        verifyNoInteractions(preferences,games,platforms);
    }

    @Test void missingAccountCannotTouchPrivatePlatformRows() {
        assertEquals(401,assertThrows(ApiException.class,()->service.save(1,2,new Update(0L,Mode.NONE,List.of()))).status().value());
        verifyNoInteractions(accounts,preferences,games,platforms);
    }

    @Test void exhaustedVersionCannotOverflowOrAcquireDictionaryLocks() {
        when(users.lockUser(1)).thenReturn(new UserBlockMapper.LockedUser(1,"ACTIVE","ADULT"));
        when(preferences.find(1,2)).thenReturn(new PersonalGamePlatformMapper.Row(Long.MAX_VALUE,Mode.NONE));
        assertEquals(409,assertThrows(ApiException.class,()->service.save(1,2,new Update(Long.MAX_VALUE,Mode.NONE,List.of()))).status().value());
        verifyNoInteractions(games,platforms);verify(preferences,never()).clear(anyLong(),anyLong());
    }
}
