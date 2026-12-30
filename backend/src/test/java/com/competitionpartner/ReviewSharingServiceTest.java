package com.competitionpartner;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.review.dto.ReviewSharingDtos.Save;
import com.competitionpartner.modules.review.mapper.*;
import com.competitionpartner.modules.review.service.ReviewSharingService;
import com.competitionpartner.modules.review.service.ReviewDisclosureService;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class ReviewSharingServiceTest {
    @Test void invalidDirectCommandsFailBeforeAnyStorageOrLock(){
        var accounts=mock(AccountService.class);var windows=mock(CooperationWindowMapper.class);var sharing=mock(ReviewSharingMapper.class);
        var service=new ReviewSharingService(accounts,windows,mock(ReviewStorageMapper.class),sharing,mock(TeamCompetitionAccess.class),mock(UserBlockMapper.class),Clock.systemUTC(),mock(ReviewDisclosureService.class),true,true);
        for(Save b:List.of(new Save("OTHER",0L,true,true),new Save("RECIPIENT_SCORES_V1",-1L,true,true),new Save("RECIPIENT_SCORES_V1",0L,true,false),new Save("RECIPIENT_SCORES_V1",0L,null,true))){assertEquals(400,assertThrows(ApiException.class,()->service.save(1,11,2,"synthetic-command-123",b)).status().value());}
        verifyNoInteractions(windows,sharing);
    }
    @Test void eitherFeatureFlagClosesEveryOperationWithoutLookingUpPrivateFacts(){
        for(boolean privateEnabled:List.of(true,false)){
            var windows=mock(CooperationWindowMapper.class);var sharing=mock(ReviewSharingMapper.class);var service=new ReviewSharingService(mock(AccountService.class),windows,mock(ReviewStorageMapper.class),sharing,mock(TeamCompetitionAccess.class),mock(UserBlockMapper.class),Clock.systemUTC(),mock(ReviewDisclosureService.class),privateEnabled,!privateEnabled);
            assertEquals(404,assertThrows(ApiException.class,()->service.settings(1,11,2)).status().value());
            assertEquals(404,assertThrows(ApiException.class,()->service.received(1,11,2)).status().value());
            assertEquals(404,assertThrows(ApiException.class,()->service.save(1,11,2,"synthetic-command-123",new Save("RECIPIENT_SCORES_V1",0L,true,true))).status().value());verifyNoInteractions(windows,sharing);
        }
    }
}
