package com.competitionpartner;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.mapper.GameCatalogMapper;
import com.competitionpartner.modules.user.dto.PersonalGameDtos.*;
import com.competitionpartner.modules.user.mapper.PersonalGameMapper;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import com.competitionpartner.modules.user.service.AccountService;
import com.competitionpartner.modules.user.service.PersonalGameService;
import java.time.Clock;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PersonalGameValidationTest {
    final AccountService accounts = mock(AccountService.class);
    final UserBlockMapper users = mock(UserBlockMapper.class);
    final PersonalGameMapper preferences = mock(PersonalGameMapper.class);
    final GameCatalogMapper games = mock(GameCatalogMapper.class);
    final PersonalGameService service = new PersonalGameService(accounts, users, preferences, games, Clock.systemUTC());

    @Test void invalidDirectCallsCannotReachPreferenceOrCatalogWrites() {
        when(users.lockUser(1)).thenReturn(new UserBlockMapper.LockedUser(1, "ACTIVE", "ADULT"));
        var invalid = new ArrayList<Update>(Arrays.asList(null,
                new Update(null, Mode.NONE, List.of()), new Update(-1L, Mode.NONE, List.of()),
                new Update(0L, null, List.of()), new Update(0L, Mode.NONE, null),
                new Update(0L, Mode.SELECTED, List.of()), new Update(0L, Mode.NONE, List.of("1")),
                new Update(0L, Mode.SELECTED, List.of("1", "1")),
                new Update(0L, Mode.SELECTED, List.of("1", "2", "3", "4", "5", "6"))));
        for (String id : Arrays.asList(null, "0", "-1", "01", "1.0", " 1", "9223372036854775808"))
            invalid.add(new Update(0L, Mode.SELECTED, Collections.singletonList(id)));
        for (Update input : invalid) assertEquals(400, assertThrows(ApiException.class, () -> service.save(1, input)).status().value());
        verifyNoInteractions(preferences, games);
    }
    @Test void exhaustedVersionCannotOverflowOrReadGameChoices() {
        when(users.lockUser(1)).thenReturn(new UserBlockMapper.LockedUser(1, "ACTIVE", "ADULT"));
        when(preferences.find(1)).thenReturn(new PersonalGameMapper.Row(Long.MAX_VALUE, Mode.NONE));
        assertEquals(409, assertThrows(ApiException.class,
                () -> service.save(1, new Update(Long.MAX_VALUE, Mode.NONE, List.of()))).status().value());
        verifyNoInteractions(games);
        verify(preferences, never()).clear(anyLong());
    }
    @Test void missingAccountCannotReadOrChangePreferenceRows() {
        assertEquals(401, assertThrows(ApiException.class,
                () -> service.save(1, new Update(0L, Mode.NONE, List.of()))).status().value());
        verifyNoInteractions(accounts, preferences, games);
    }
}
