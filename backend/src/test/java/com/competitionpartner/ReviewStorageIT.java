package com.competitionpartner;

import com.competitionpartner.modules.review.domain.StoredReview;
import com.competitionpartner.modules.review.mapper.ReviewStorageMapper;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

/** Real MySQL constraints and transactions; all inserted ratings are synthetic test data. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000",
    "app.review-windows.reads-per-minute=1000","app.review-windows.writes-per-minute=1000"})
class ReviewStorageIT extends CooperationWindowApiTestSupport {
    @Autowired ReviewStorageMapper reviews;
    @Autowired PlatformTransactionManager transactions;
    private static final List<String> DIMENSIONS=List.of("COMPLETION","COMMUNICATION","PUNCTUALITY","COLLABORATION","RESPONSIBILITY");
    @AfterEach void removeReviews(){
        for(var s:sources){db.update("DELETE FROM review_scores WHERE team_id=?",s.team());db.update("DELETE FROM collaboration_reviews WHERE team_id=?",s.team());}
    }
    private StoredReview sample(Fixture f)throws Exception{
        data(f.a().send("POST",url(f,f.b().user),body(),key(),true),200);
        return new StoredReview(f.source().team(),f.a().user,f.b().user,Math.min(f.a().user,f.b().user),Math.max(f.a().user,f.b().user),"P10_V1",Instant.now().truncatedTo(ChronoUnit.MICROS));
    }
    private void complete(StoredReview r){
        reviews.insert(r);for(String dimension:DIMENSIONS)reviews.insertScore(r.teamId(),r.reviewerId(),r.revieweeId(),dimension,3);
    }
    @Test void migrationAndExactHeaderAndFiveScoresRoundTrip()throws Exception{
        var r=sample(fixture());new TransactionTemplate(transactions).executeWithoutResult(s->complete(r));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version='63' AND success=1",Integer.class));
        assertEquals(r,reviews.read(r.teamId(),r.reviewerId(),r.revieweeId()));
        assertEquals(1,reviews.exists(r.teamId(),r.reviewerId(),r.revieweeId()));
        assertEquals(new TreeSet<>(DIMENSIONS),new TreeSet<>(reviews.scores(r.teamId(),r.reviewerId(),r.revieweeId()).stream().map(ReviewStorageMapper.Score::dimension).toList()));
        assertTrue(reviews.scores(r.teamId(),r.reviewerId(),r.revieweeId()).stream().allMatch(s->s.score()==3));
    }
    @Test void sameDirectionIsUniqueAndReverseDirectionIsIndependent()throws Exception{
        var r=sample(fixture());reviews.insert(r);assertThrows(DuplicateKeyException.class,()->reviews.insert(r));
        assertEquals(0,reviews.exists(r.teamId(),r.revieweeId(),r.reviewerId()));
        var reverse=new StoredReview(r.teamId(),r.revieweeId(),r.reviewerId(),r.userLowId(),r.userHighId(),r.policyVersion(),r.submittedAt());
        reviews.insert(reverse);assertEquals(reverse,reviews.read(r.teamId(),r.revieweeId(),r.reviewerId()));
        assertEquals(r,reviews.read(r.teamId(),r.reviewerId(),r.revieweeId()));
    }
    @Test void selfWrongPairWrongTeamAndMissingWindowAreRejected()throws Exception{
        var f=fixture();var r=sample(f);var stranger=account();var other=source(stranger,"TECHNOLOGY",false);
        for(var bad:List.of(
            new StoredReview(r.teamId(),r.reviewerId(),r.reviewerId(),r.userLowId(),r.userHighId(),r.policyVersion(),r.submittedAt()),
            new StoredReview(r.teamId(),r.reviewerId(),stranger.user,r.userLowId(),r.userHighId(),r.policyVersion(),r.submittedAt()),
            new StoredReview(other.team(),r.reviewerId(),r.revieweeId(),r.userLowId(),r.userHighId(),r.policyVersion(),r.submittedAt())))assertThrows(DataAccessException.class,()->reviews.insert(bad));
        assertEquals(0,reviews.exists(r.teamId(),r.reviewerId(),r.revieweeId()));
    }
    @Test void policyAndPairOrderAreExact()throws Exception{
        var r=sample(fixture());
        for(String policy:List.of("OTHER","p10_v1"))assertThrows(DataAccessException.class,()->reviews.insert(new StoredReview(r.teamId(),r.reviewerId(),r.revieweeId(),r.userLowId(),r.userHighId(),policy,r.submittedAt())));
        assertThrows(DataAccessException.class,()->reviews.insert(new StoredReview(r.teamId(),r.reviewerId(),r.revieweeId(),r.userHighId(),r.userLowId(),r.policyVersion(),r.submittedAt())));
    }
    @Test void scoresRejectUnknownDuplicateOutOfRangeAndMissingParent()throws Exception{
        var r=sample(fixture());reviews.insert(r);
        for(String d:DIMENSIONS){
            for(int value:List.of(0,6))assertThrows(DataAccessException.class,()->reviews.insertScore(r.teamId(),r.reviewerId(),r.revieweeId(),d,value));
            reviews.insertScore(r.teamId(),r.reviewerId(),r.revieweeId(),d,1);
            assertThrows(DuplicateKeyException.class,()->reviews.insertScore(r.teamId(),r.reviewerId(),r.revieweeId(),d,5));
        }
        for(String d:List.of("OTHER","completion"))assertThrows(DataAccessException.class,()->reviews.insertScore(r.teamId(),r.reviewerId(),r.revieweeId(),d,3));
        assertThrows(DataAccessException.class,()->reviews.insertScore(r.teamId(),r.revieweeId(),r.reviewerId(),"COMPLETION",3));
    }
    @Test void transactionRollsBackHeaderAndPartialScoresAndAllowsRetry()throws Exception{
        var r=sample(fixture());var tx=new TransactionTemplate(transactions);
        assertThrows(IllegalStateException.class,()->tx.executeWithoutResult(s->{reviews.insert(r);reviews.insertScore(r.teamId(),r.reviewerId(),r.revieweeId(),"COMPLETION",3);throw new IllegalStateException("synthetic rollback");}));
        assertNull(reviews.read(r.teamId(),r.reviewerId(),r.revieweeId()));assertTrue(reviews.scores(r.teamId(),r.reviewerId(),r.revieweeId()).isEmpty());
        tx.executeWithoutResult(s->complete(r));assertEquals(5,reviews.scores(r.teamId(),r.reviewerId(),r.revieweeId()).size());
    }
    @Test void concurrentSameDirectionHasOneWinnerAndOneCompleteSet()throws Exception{
        var r=sample(fixture());var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        Callable<Boolean> action=()->{gate.await();try{new TransactionTemplate(transactions).executeWithoutResult(s->complete(r));return true;}catch(DuplicateKeyException duplicate){return false;}};
        try{var a=pool.submit(action);var b=pool.submit(action);gate.countDown();assertNotEquals(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));}finally{pool.shutdownNow();}
        assertEquals(1,reviews.exists(r.teamId(),r.reviewerId(),r.revieweeId()));assertEquals(5,reviews.scores(r.teamId(),r.reviewerId(),r.revieweeId()).size());
    }
    @Test void referencedWindowsAndReviewsCannotBeDeletedAccidentally()throws Exception{
        var r=sample(fixture());new TransactionTemplate(transactions).executeWithoutResult(s->complete(r));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM review_cooperation_windows WHERE team_id=?",r.teamId()));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM collaboration_reviews WHERE team_id=?",r.teamId()));
        assertEquals(5,reviews.scores(r.teamId(),r.reviewerId(),r.revieweeId()).size());
    }
}
