package com.competitionpartner.common.features;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.lang.reflect.Type;
import java.util.regex.Pattern;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

/** Runs after authentication/CSRF. Historical reads retain their existing authorization. */
@ControllerAdvice
public class EsportsRequestPolicy extends RequestBodyAdviceAdapter implements HandlerInterceptor, WebMvcConfigurer {
    private final EsportsAvailability esports;
    private final JdbcTemplate db;
    public EsportsRequestPolicy(EsportsAvailability esports, JdbcTemplate db) { this.esports=esports;this.db=db; }
    @Override public void addInterceptors(InterceptorRegistry registry) { registry.addInterceptor(this).addPathPatterns("/api/v1/**"); }
    @Override public boolean supports(MethodParameter p, Type type, Class<? extends HttpMessageConverter<?>> converter) { return true; }
    @Override public Object afterBodyRead(Object body,HttpInputMessage message,MethodParameter parameter,Type type,Class<? extends HttpMessageConverter<?>> converter) {
        checkBodyCategory(body);
        return body;
    }
    private void checkBodyCategory(Object body) {
        if(body==null || !body.getClass().isRecord()) return;
        for(var field:body.getClass().getRecordComponents()) {
            if(!field.getName().equals("categoryCode") && !field.getName().equals("content")) continue;
            try {
                Object value=field.getAccessor().invoke(body);
                if(field.getName().equals("categoryCode")) esports.checkCategory((String)value);
                else checkBodyCategory(value);
            } catch(ReflectiveOperationException e) { throw new IllegalStateException("Cannot inspect request category",e); }
        }
    }
    private boolean esportsScope(long id) {
        return db.queryForObject("SELECT COUNT(*) FROM competition_scopes s JOIN competition_revisions r ON r.id IN(s.approved_revision_id,s.current_revision_id) WHERE s.id=? AND r.category_code='ESPORTS'",Integer.class,id)>0;
    }
    private static long id(String text) {
        try { return Long.parseLong(text); }
        catch(NumberFormatException e) { throw new com.competitionpartner.common.ApiException(org.springframework.http.HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号不正确"); }
    }
    @Override public boolean preHandle(HttpServletRequest req,HttpServletResponse response,Object handler) {
        if(esports.enabled()) return true;
        String path=req.getRequestURI();
        if(Pattern.compile("/(?:matching-games|personal-game|game(?:s|-|/|$))").matcher(path).find()) esports.requireEnabled();
        esports.checkCategory(req.getParameter("categoryCode"));
        boolean read=req.getMethod().equals("GET") || req.getMethod().equals("HEAD");
        boolean preview=path.startsWith("/api/v1/me/matches/");
        boolean editor=path.matches(".*/(?:recruitment-draft|matching-draft|schedule-draft|sport-draft|sport-venue-draft)$");
        if(read && !preview && !editor) return true;
        // Historical dispute processing and safe exits are still available.
        if(path.matches(".*/(?:withdraw|reject|leave|complete|dissolve|close-recruitment)$")) return true;
        var draft=Pattern.compile("/competition-drafts/([1-9][0-9]*)(?:/|$)").matcher(path);
        if(draft.find() && esportsScope(id(draft.group(1)))) esports.requireEnabled();
        var scope=Pattern.compile("/competitions/([1-9][0-9]*)/teams(?:/.*)?$").matcher(path);
        if(scope.find() && esportsScope(id(scope.group(1)))) esports.requireEnabled();
        var team=Pattern.compile("/teams/([1-9][0-9]*)(?:/|$)").matcher(path);
        if(team.find()) {
            long teamId=id(team.group(1));
            var ids=db.queryForList("SELECT scope_id FROM teams WHERE id=?",Long.class,teamId);
            if(!ids.isEmpty() && esportsScope(ids.get(0))) esports.requireEnabled();
            if(db.queryForObject("SELECT COUNT(*) FROM teams t JOIN competition_revisions r ON r.id=COALESCE(t.working_revision_id,t.creation_revision_id) WHERE t.id=? AND r.category_code='ESPORTS'",Integer.class,teamId)>0) esports.requireEnabled();
        }
        var invitation=Pattern.compile("/team-invitations/([1-9][0-9]*)/accept$").matcher(path);
        if(invitation.find()) {
            var ids=db.queryForList("SELECT t.scope_id FROM team_requests i JOIN teams t ON t.id=i.team_id WHERE i.id=? AND i.request_type='INVITE'",Long.class,id(invitation.group(1)));
            if(!ids.isEmpty() && esportsScope(ids.get(0))) esports.requireEnabled();
        }
        var review=Pattern.compile("/admin/(competition-submissions|team-recruitment-submissions)/([1-9][0-9]*)/(?:claim|approve)$").matcher(path);
        if(review.find()) {
            String table=review.group(1).equals("competition-submissions")?"competition_revisions":"team_recruitment_submissions";
            var ids=db.queryForList("SELECT scope_id FROM "+table+" WHERE id=?",Long.class,id(review.group(2)));
            if(!ids.isEmpty() && esportsScope(ids.get(0))) esports.requireEnabled();
        }
        return true;
    }
}
