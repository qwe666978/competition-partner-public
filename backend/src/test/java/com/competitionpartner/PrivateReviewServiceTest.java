package com.competitionpartner;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.review.domain.CooperationWindow;
import com.competitionpartner.modules.review.dto.PrivateReviewDtos.*;
import com.competitionpartner.modules.review.mapper.*;
import com.competitionpartner.modules.review.service.PrivateReviewService;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.time.*;
import java.util.List;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PrivateReviewServiceTest {
    private final AccountService accounts=mock(AccountService.class);
    private final CooperationWindowMapper windows=mock(CooperationWindowMapper.class);
    private final ReviewStorageMapper reviews=mock(ReviewStorageMapper.class);
    private final PrivateReviewMapper privateReviews=mock(PrivateReviewMapper.class);
    private final TeamCompetitionAccess competitions=mock(TeamCompetitionAccess.class);
    private final UserBlockMapper users=mock(UserBlockMapper.class);
    private final Instant end=Instant.parse("2026-11-01T00:00:00Z"),open=end.plus(Duration.ofHours(48)),close=end.plus(Duration.ofDays(30));
    @BeforeEach void facts(){
        when(windows.scope(11)).thenReturn(21L);when(windows.lockTeam(11)).thenReturn(new CooperationWindowMapper.Team(11,21,41,null));
        when(users.lockUser(1)).thenReturn(new UserBlockMapper.LockedUser(1,"ACTIVE","ADULT"));
        when(windows.history(anyLong(),anyLong())).thenReturn(List.of(new CooperationWindowMapper.Member(31,1,end.minus(Duration.ofDays(9)),end)));
        when(windows.read(11,1,2)).thenReturn(new CooperationWindow(11,21,1,2,31,32,41,end,null,"P10_V1",777600000000L,end.minus(Duration.ofDays(2)),end,open,close,1,open));
    }
    private Receipt at(Instant now){return new PrivateReviewService(accounts,windows,reviews,privateReviews,competitions,users,Clock.fixed(now,ZoneOffset.UTC),true)
        .submit(1,11,2,"synthetic-boundary-123",new Submit("P10_V1",true,new Scores(1,2,3,4,5),null));}
    @Test void beforeOpeningRejectsWithoutInsert(){assertEquals("COOLING_OFF",assertThrows(ApiException.class,()->at(open.minusNanos(1))).code());verify(privateReviews,never()).insert(any(),any());}
    @Test void exactOpeningAccepts(){assertEquals(open,at(open).submittedAt());verify(reviews,times(5)).insertScore(anyLong(),anyLong(),anyLong(),anyString(),anyInt());}
    @Test void beforeClosingAcceptsAndStoresMicroseconds(){assertEquals(close.minusNanos(1000),at(close.minusNanos(1)).submittedAt());}
    @Test void exactClosingRejectsWithoutInsert(){assertEquals("WINDOW_EXPIRED",assertThrows(ApiException.class,()->at(close)).code());verify(privateReviews,never()).insert(any(),any());}
}
