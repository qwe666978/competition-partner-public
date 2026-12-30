package com.competitionpartner;

import com.competitionpartner.modules.matching.domain.RuleMatch.Domain;
import com.competitionpartner.modules.matching.mapper.MatchingExperienceMapper;
import com.competitionpartner.modules.matching.service.ExperienceMatchingService;
import com.competitionpartner.modules.team.dto.PositionExperienceDtos.*;
import com.competitionpartner.modules.team.mapper.PositionExperienceMapper;
import java.math.BigDecimal;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ExperienceMatchingFeatureTest {
    final PositionExperienceMapper positions=mock(PositionExperienceMapper.class);
    final MatchingExperienceMapper personal=mock(MatchingExperienceMapper.class);
    final ExperienceMatchingService service=new ExperienceMatchingService(positions,personal);
    BigDecimal read(){return service.read(7,11,13,Domain.TECHNOLOGY);}

    @Test void unsupportedDomainsNeverReadRequirementsOrPersonalFacts(){
        for(var d:new Domain[]{Domain.SPORTS,Domain.ESPORTS,Domain.OTHER})assertNull(service.read(7,11,13,d));
        verifyNoInteractions(positions,personal);
    }
    @Test void missingAndUnknownRequirementNeverReadPersonalFacts(){
        assertNull(read());when(positions.submitted(11,13)).thenReturn(new Rule(Mode.UNKNOWN,null));assertNull(read());
        verifyNoInteractions(personal);
    }
    @Test void unlimitedIsPublicConstantWithoutPrivateRead(){
        when(positions.submitted(11,13)).thenReturn(new Rule(Mode.UNLIMITED,null));assertEquals(BigDecimal.ONE,read());
        verifyNoInteractions(personal);
    }
    @Test void unrelatedOrAbsentPermissionNeverReadsCounts(){
        when(positions.submitted(11,13)).thenReturn(new Rule(Mode.EXPECTED,4));assertNull(read());
        when(personal.permitted(7)).thenReturn(false);assertNull(read());verify(personal,never()).currentCount(anyLong(),anyString());
    }
    @Test void missingZeroPositiveAndLargeCountsKeepTheirDifferentMeaning(){
        when(positions.submitted(11,13)).thenReturn(new Rule(Mode.EXPECTED,4));when(personal.permitted(7)).thenReturn(true);
        when(personal.currentCount(7,"TECHNOLOGY")).thenReturn((Long)null);
        assertNull(read());
        when(personal.currentCount(7,"TECHNOLOGY")).thenReturn(0L,1L,4L,Long.MAX_VALUE);
        for(var expected:new String[]{"0",".25","1","1"})assertEquals(0,new BigDecimal(expected).compareTo(read()));
    }
    @Test void corruptFrozenRequirementsAndNegativeCountsAreRejected(){
        for(var r:new Rule[]{new Rule(null,null),new Rule(Mode.UNKNOWN,1),new Rule(Mode.UNLIMITED,1),new Rule(Mode.EXPECTED,null),new Rule(Mode.EXPECTED,0),new Rule(Mode.EXPECTED,21)}){
            when(positions.submitted(11,13)).thenReturn(r);assertThrows(IllegalArgumentException.class,this::read);
        }
        verifyNoInteractions(personal);
        when(positions.submitted(11,13)).thenReturn(new Rule(Mode.EXPECTED,1));when(personal.permitted(7)).thenReturn(true);
        when(personal.currentCount(7,"TECHNOLOGY")).thenReturn(-1L);assertThrows(IllegalArgumentException.class,this::read);
    }
}
