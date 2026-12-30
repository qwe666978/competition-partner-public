package com.competitionpartner;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.domain.*;
import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.mapper.*;
import com.competitionpartner.modules.matching.service.*;
import java.time.*;
import java.util.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MatchingCandidateTest {
    final MatchingCandidateMapper rows=mock(MatchingCandidateMapper.class);
    final MatchingPreparationMapper facts=mock(MatchingPreparationMapper.class);
    final MatchingPreparationService preparation=mock(MatchingPreparationService.class);
    final Instant now=Instant.parse("2026-11-11T10:00:00Z");
    final MatchingCandidateService service=new MatchingCandidateService(rows,facts,preparation,Clock.fixed(now,ZoneOffset.UTC),new com.competitionpartner.common.features.EsportsAvailability(false));
    @BeforeEach void setup(){when(facts.account(7)).thenReturn(new MatchingPreparationMapper.Account(7,"ACTIVE","ADULT"));}
    MatchingCandidateMapper.Row row(int id){return new MatchingCandidateMapper.Row(10,20,id,4,"P"+id,"公开岗位","公开队名",now);}
    PreparedMatch prepared(Group group){
        var result=new RuleMatch.Result("rule-v1",Domain.SPORTS,group,null,null,java.math.BigDecimal.ZERO,List.of(),List.of(),List.of(),List.of(new HardCheck("OFFICIAL_ELIGIBILITY",HardState.UNKNOWN)));
        return new PreparedMatch(10,20,1,2,4,123,456,now,result,null,List.of(),Set.of());
    }
    void scan(List<MatchingCandidateMapper.Row> values){when(rows.scan(eq(now),anyString(),nullable(String.class),nullable(Instant.class),anyLong(),anyLong())).thenReturn(values);}
    @Test void explicitSportUsesTrustedActorAndOnlyPublicProjection(){
        scan(List.of(row(1)));when(preparation.prepareForPreview(7,10,20,"P1")).thenReturn(Optional.of(prepared(Group.NEEDS_CONFIRMATION)));
        var page=service.read(7,null,"SPORTS",null);assertEquals(1,page.items().size());assertFalse(page.hasMore());assertNull(page.nextCursor());
        assertEquals("公开队名",page.items().get(0).teamName());assertEquals("NEEDS_CONFIRMATION",page.items().get(0).preview().status());
        verify(rows).scan(now,"APPROVED_DESC","SPORTS",null,0,0);verify(preparation).prepareForPreview(7,10,20,"P1");
        verify(preparation,never()).prepare(anyLong(),anyLong(),anyLong(),anyString());
    }
    @Test void defaultCategoryAndSortRemainUnchanged(){scan(List.of());service.read(7,null,null,null);verify(rows).scan(now,"APPROVED_DESC",null,null,0,0);}
    @Test void enabledEsportsNeedsExplicitFilter(){
        var enabled=new MatchingCandidateService(rows,facts,preparation,Clock.fixed(now,ZoneOffset.UTC),
            new com.competitionpartner.common.features.EsportsAvailability(true));
        scan(List.of());enabled.read(7,null,"ESPORTS",null);
        verify(rows).scan(now,"APPROVED_DESC","ESPORTS",null,0,0);
    }
    @Test void disabledEsportsOtherAndUnknownFiltersAreRejectedBeforeScanning(){
        for(String category:List.of("ESPORTS","OTHER","sports"))assertThrows(ApiException.class,()->service.read(7,null,category,null));
        verifyNoInteractions(rows,preparation);
    }
    @Test void invalidAccountAndAgeCannotScanOrReadPrivatePreparation(){
        when(facts.account(7)).thenReturn(null);assertThrows(ApiException.class,()->service.read(7,null,"SPORTS",null));
        when(facts.account(7)).thenReturn(new MatchingPreparationMapper.Account(7,"ACTIVE","TEEN"));assertThrows(ApiException.class,()->service.read(7,null,"SPORTS",null));
        when(facts.account(7)).thenReturn(new MatchingPreparationMapper.Account(7,"DISABLED","ADULT"));assertThrows(ApiException.class,()->service.read(7,null,"SPORTS",null));
        verifyNoInteractions(rows,preparation);
    }
    @Test void emptyPageStopsAtFiftyAndResumesAfterLastCheckedRow(){
        scan(IntStream.rangeClosed(1,51).mapToObj(this::row).toList());when(preparation.prepareForPreview(anyLong(),anyLong(),anyLong(),anyString())).thenReturn(Optional.empty());
        var page=service.read(7,null,"SPORTS",null);assertTrue(page.items().isEmpty());assertTrue(page.hasMore());verify(preparation,times(50)).prepareForPreview(eq(7L),anyLong(),anyLong(),anyString());
        scan(List.of());service.read(7,null,"SPORTS",page.nextCursor());verify(rows).scan(now,"APPROVED_DESC","SPORTS",now,20,50);
    }
    @Test void twentyResultsStopBeforePrefetchedRowsAndCursorDoesNotSkipThem(){
        scan(IntStream.rangeClosed(1,21).mapToObj(this::row).toList());when(preparation.prepareForPreview(anyLong(),anyLong(),anyLong(),anyString())).thenReturn(Optional.of(prepared(Group.NEEDS_CONFIRMATION)));
        var page=service.read(7,"DEADLINE_ASC","SPORTS",null);assertEquals(20,page.items().size());assertTrue(page.hasMore());verify(preparation,times(20)).prepareForPreview(eq(7L),anyLong(),anyLong(),anyString());
        scan(List.of());service.read(7,"DEADLINE_ASC","SPORTS",page.nextCursor());verify(rows).scan(now,"DEADLINE_ASC","SPORTS",now,20,20);
    }
    @Test void sportCursorCannotBeReusedWithOtherDomainOrSort(){
        scan(IntStream.rangeClosed(1,21).mapToObj(this::row).toList());when(preparation.prepareForPreview(anyLong(),anyLong(),anyLong(),anyString())).thenReturn(Optional.of(prepared(Group.NEEDS_CONFIRMATION)));
        String cursor=service.read(7,null,"SPORTS",null).nextCursor();clearInvocations(rows,preparation);
        assertThrows(ApiException.class,()->service.read(7,null,"TECHNOLOGY",cursor));assertThrows(ApiException.class,()->service.read(7,"DEADLINE_ASC","SPORTS",cursor));
        verifyNoInteractions(rows,preparation);
    }
    @Test void errorsAreNotSilentlyReplacedByAnEmptyCandidatePage(){
        when(rows.scan(now,"APPROVED_DESC","SPORTS",null,0,0)).thenThrow(new IllegalStateException("synthetic database failure"));
        assertThrows(IllegalStateException.class,()->service.read(7,null,"SPORTS",null));verifyNoInteractions(preparation);
    }
    @Test void onlyNeedsConfirmationIsExposedNotExcludedUnsupportedOrRanked(){
        var groups=List.of(Group.EXCLUDED,Group.DOMAIN_UNSUPPORTED,Group.RANKED,Group.INSUFFICIENT_PROFILE,Group.NEEDS_CONFIRMATION);
        scan(IntStream.rangeClosed(1,groups.size()).mapToObj(this::row).toList());
        for(int i=0;i<groups.size();i++)when(preparation.prepareForPreview(7,10,20,"P"+(i+1))).thenReturn(Optional.of(prepared(groups.get(i))));
        var page=service.read(7,null,"SPORTS",null);assertEquals(1,page.items().size());assertEquals("P5",page.items().get(0).preview().positionCode());
    }
}
