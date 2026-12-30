package com.competitionpartner;

import com.competitionpartner.modules.review.domain.CooperationWindow;
import com.competitionpartner.modules.review.mapper.CooperationWindowMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

/** Actual MySQL storage/transaction tests. HTTP is only used to create synthetic accounts. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000"})
class CooperationWindowStorageIT extends ExperienceLinkTestSupport {
    @Autowired CooperationWindowMapper windows;
    @Autowired PlatformTransactionManager transactions;
    @AfterEach void removeWindows(){for(var s:sources)db.update("DELETE FROM review_cooperation_windows WHERE team_id=?",s.team());}
    private CooperationWindow sample() throws Exception {
        var a=account();var b=account();var source=source(a,"TECHNOLOGY",false);
        long second=insert("INSERT INTO team_memberships(team_id,scope_id,user_id,role_snapshot,joined_at) VALUES(?,?,?,'MEMBER',UTC_TIMESTAMP(6)-INTERVAL 10 DAY)",source.team(),source.scope(),b.user);
        Instant now=Instant.parse("2026-11-28T00:00:00Z");
        Instant start=now.minus(Duration.ofDays(12)),end=now.minus(Duration.ofDays(3));
        db.update("UPDATE team_memberships SET joined_at=? WHERE team_id=?",Timestamp.from(start),source.team());
        db.update("UPDATE competition_revisions SET ends_at=? WHERE id=?",Timestamp.from(end),source.revision());
        return new CooperationWindow(source.team(),source.scope(),Math.min(a.user,b.user),Math.max(a.user,b.user),
            a.user<b.user?source.membership():second,a.user<b.user?second:source.membership(),source.revision(),end,null,
            "P10_V1",Duration.ofDays(9).toSeconds()*1000000,start.plus(Duration.ofDays(7)),end,
            end.plus(Duration.ofHours(48)),end.plus(Duration.ofDays(30)),a.user,now);
    }
    @Test void migrationAndRecordRoundTripPreserveExactSnapshots() throws Exception {
        var w=sample();windows.insert(w);
        assertEquals(w,windows.read(w.teamId(),w.userLowId(),w.userHighId()));
        assertTrue(db.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version='62' AND success=1",Integer.class)==1);
        assertEquals(w.scopeId(),windows.scope(w.teamId()));
        assertEquals(1,windows.history(w.teamId(),w.userLowId()).size());
    }
    @Test void duplicatePairIsRejectedRatherThanOverwritingWindow() throws Exception {
        var w=sample();windows.insert(w);
        assertThrows(DataAccessException.class,()->windows.insert(w));
        assertEquals(w,windows.read(w.teamId(),w.userLowId(),w.userHighId()));
    }
    @Test void subsequentSourceAndTeamChangesDoNotRewriteStoredDates() throws Exception {
        var w=sample();windows.insert(w);
        db.update("UPDATE competition_revisions SET ends_at=? WHERE id=?",Timestamp.from(w.sourceEndsAt().plus(Duration.ofDays(20))),w.sourceRevisionId());
        db.update("UPDATE teams SET lifecycle='COMPLETED',recruitment_status='CLOSED',ended_at=?,end_reason='合成结束' WHERE id=?",Timestamp.from(w.preparedAt()),w.teamId());
        assertEquals(w,windows.read(w.teamId(),w.userLowId(),w.userHighId()));
    }
    @Test void differentOrReversedPairDoesNotReadTheRecord() throws Exception {
        var w=sample();windows.insert(w);
        assertNull(windows.read(w.teamId(),w.userHighId(),w.userLowId()));
        assertNull(windows.read(w.teamId(),w.userLowId(),Long.MAX_VALUE));
        assertThrows(DataAccessException.class,()->db.update("UPDATE review_cooperation_windows SET user_low_id=user_high_id WHERE team_id=?",w.teamId()));
    }
    @Test void sameScopeAndMembershipForeignKeysRejectSubstitution() throws Exception {
        var w=sample();windows.insert(w);var c=account();var foreign=source(c,"TECHNOLOGY",false);
        assertThrows(DataAccessException.class,()->db.update("UPDATE review_cooperation_windows SET source_revision_id=? WHERE team_id=?",foreign.revision(),w.teamId()));
        assertThrows(DataAccessException.class,()->db.update("UPDATE review_cooperation_windows SET low_membership_id=? WHERE team_id=?",foreign.membership(),w.teamId()));
        assertThrows(DataAccessException.class,()->db.update("UPDATE review_cooperation_windows SET prepared_by=? WHERE team_id=?",c.user,w.teamId()));
    }
    @Test void checksRejectInvalidPolicyDurationAndWindowBoundaries() throws Exception {
        var w=sample();windows.insert(w);
        for(String set:List.of("policy_version='OTHER'","overlap_micros=604799999999","opens_at=termination_at","closes_at=opens_at","threshold_reached_at=termination_at+INTERVAL 1 DAY","prepared_at=termination_at-INTERVAL 1 DAY")){
            assertThrows(DataAccessException.class,()->db.update("UPDATE review_cooperation_windows SET "+set+" WHERE team_id=?",w.teamId()));
        }
        assertEquals(w,windows.read(w.teamId(),w.userLowId(),w.userHighId()));
    }
    @Test void transactionFailureRollsBackAndRetryCanStore() throws Exception {
        var w=sample();var tx=new TransactionTemplate(transactions);
        assertThrows(IllegalStateException.class,()->tx.executeWithoutResult(status->{windows.insert(w);throw new IllegalStateException("synthetic rollback");}));
        assertNull(windows.read(w.teamId(),w.userLowId(),w.userHighId()));
        tx.executeWithoutResult(status->windows.insert(w));
        assertEquals(w,windows.read(w.teamId(),w.userLowId(),w.userHighId()));
    }
    @Test void concurrentInsertHasOneDatabaseWinner() throws Exception {
        var w=sample();var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        Callable<Boolean> action=()->{start.await();try{new TransactionTemplate(transactions).executeWithoutResult(status->windows.insert(w));return true;}catch(DuplicateKeyException duplicate){return false;}};
        try{var a=pool.submit(action);var b=pool.submit(action);start.countDown();assertNotEquals(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));}
        finally{pool.shutdownNow();}
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM review_cooperation_windows WHERE team_id=?",Integer.class,w.teamId()));
        assertEquals(w,windows.read(w.teamId(),w.userLowId(),w.userHighId()));
    }
    @Test void storedMemberAndSourceHistoryCannotBeDeletedAccidentally() throws Exception {
        var w=sample();windows.insert(w);
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM team_memberships WHERE id=?",w.lowMembershipId()));
        assertThrows(DataAccessException.class,()->db.update("DELETE FROM competition_revisions WHERE id=?",w.sourceRevisionId()));
        assertEquals(w,windows.read(w.teamId(),w.userLowId(),w.userHighId()));
    }
}
