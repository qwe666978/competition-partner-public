package com.competitionpartner;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.auth-rate-limit.registrations-per-minute=1000","app.auth-rate-limit.logins-per-minute=1000","app.review-windows.reads-per-minute=1000","app.review-windows.writes-per-minute=1000"})
class PrivateReviewClosedApiIT extends CooperationWindowApiTestSupport {
    @Test void privateReadsAreClosedByDefault()throws Exception{var f=fixture();String p="/me/teams/"+f.source().team()+"/reviews/"+f.b().user;assertEquals(404,f.a().send("GET",p,null,null,false).statusCode());assertEquals(404,f.a().send("POST",p,java.util.Map.of(),key(),true).statusCode());}
}
