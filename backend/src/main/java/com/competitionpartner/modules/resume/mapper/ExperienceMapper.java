package com.competitionpartner.modules.resume.mapper;

import com.competitionpartner.modules.resume.dto.ExperienceDtos.Create;
import com.competitionpartner.modules.resume.dto.ExperienceDtos.Item;
import com.competitionpartner.modules.resume.dto.ExperienceDtos.OwnerStatus;
import com.competitionpartner.modules.resume.dto.ExperienceDtos.DomainCount;
import com.competitionpartner.modules.resume.dto.ExperienceDtos.RecentAward;
import com.competitionpartner.modules.resume.dto.ExperienceDtos.PublicationCount;
import com.competitionpartner.modules.resume.dto.ExperienceDtos.Revision;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface ExperienceMapper {
    String FIELDS="SELECT e.id,e.version,e.visibility,r.source_type,r.title,r.category_code,r.role_text,r.result_text,r.start_date,r.end_date,e.created_at FROM experiences e JOIN experience_revisions r ON r.experience_id=e.id AND r.revision_no=e.version ";
    record Receipt(String id,String requestHash) {}
    @Select("SELECT id,request_hash FROM experiences WHERE owner_id=#{actor} AND request_key=#{key}")
    Receipt receipt(@Param("actor") long actor,@Param("key") String key);
    @Insert("INSERT INTO experiences(id,owner_id,request_key,request_hash,created_at) VALUES(#{id},#{actor},#{key},#{hash},#{now})")
    void insert(@Param("id") String id,@Param("actor") long actor,@Param("key") String key,@Param("hash") String hash,@Param("now") Instant now);
    @Insert("INSERT INTO experience_revisions(experience_id,revision_no,title,category_code,role_text,result_text,start_date,end_date,recorded_at) SELECT id,1,#{c.title},#{c.categoryCode},#{c.roleText},#{c.resultText},#{c.startDate},#{c.endDate},created_at FROM experiences WHERE id=#{id}")
    void revision(@Param("id") String id,@Param("c") Create content);
    @Select(FIELDS+"WHERE e.owner_id=#{actor} AND e.id=#{id}")
    // Some write paths authorize before waiting for a source/user lock. Never reuse that
    // pre-lock version from MyBatis' session cache when rechecking after the lock.
    @Options(useCache=false,flushCache=Options.FlushCachePolicy.TRUE)
    Item read(@Param("actor") long actor,@Param("id") String id);
    @Select(FIELDS+"WHERE e.owner_id=#{actor} ORDER BY e.created_at DESC,e.id DESC LIMIT #{size} OFFSET #{offset}")
    List<Item> list(@Param("actor") long actor,@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(*) FROM experiences WHERE owner_id=#{actor}") long count(long actor);

    @Select("""
        SELECT r.category_code, COUNT(*) AS amount
        FROM experiences e JOIN experience_revisions r ON r.experience_id=e.id AND r.revision_no=e.version
        WHERE e.owner_id=#{owner} GROUP BY r.category_code ORDER BY amount DESC,r.category_code
        """)
    List<DomainCount> domains(long owner);

    // An edit copies surviving awards to a new revision. Count only the owner's current copy.
    String CURRENT_AWARDS = """
        FROM experiences e JOIN experience_revision_awards a
          ON a.experience_id=e.id AND a.revision_no=e.version AND a.owner_id=e.owner_id
        WHERE e.owner_id=#{owner}
        """;
    @Select("SELECT COUNT(*) " + CURRENT_AWARDS)
    long currentAwardCount(long owner);
    @Select("SELECT a.experience_id,a.name,a.level_text,a.awarded_on " + CURRENT_AWARDS
          + " ORDER BY a.created_at DESC,a.award_id DESC LIMIT 4")
    List<RecentAward> recentAwards(long owner);
    @Select("SELECT COUNT(*) AS amount, MAX(r.public_id) AS public_id " + PublicResumeMapper.VISIBLE)
    PublicationCount publications(long owner);

    // Use the same consent, generation and revision checks as the public page.
    // A review for an award or a previous revision never verifies this experience.
    @Select("""
        <script>
        SELECT own.id, own.version, (published.experience_id IS NOT NULL) AS publicly_visible,
               COALESCE((
                   SELECT q.status FROM evidence_review_requests q
                   WHERE q.experience_id=own.id AND q.revision_no=own.version AND q.award_id IS NULL
                   ORDER BY (q.status='APPROVED') DESC, (q.status='PENDING') DESC,
                            q.consented_at DESC, q.id DESC LIMIT 1
               ), 'NONE') AS material_review
        FROM experiences own
        LEFT JOIN (SELECT p.experience_id
        """ + PublicResumeMapper.VISIBLE + """
        ) published ON published.experience_id=own.id
        WHERE own.owner_id=#{owner} AND own.id IN
        <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
        </script>
        """)
    List<OwnerStatus> statuses(@Param("owner") long owner, @Param("ids") List<String> ids);
    @Select("SELECT e.id,r.revision_no AS version,e.visibility,r.source_type,r.title,r.category_code,r.role_text,r.result_text,r.start_date,r.end_date,e.created_at FROM experiences e JOIN experience_revisions r ON r.experience_id=e.id WHERE e.owner_id=#{actor} AND e.id=#{id} AND r.revision_no=#{version}")
    Item readVersion(@Param("actor") long actor,@Param("id") String id,@Param("version") long version);
    record RevisionReceipt(long revisionNo,String requestHash) {}
    @Select("SELECT revision_no,request_hash FROM experience_revision_requests WHERE experience_id=#{id} AND request_key=#{key}")
    RevisionReceipt revisionReceipt(@Param("id") String id,@Param("key") String key);
    @Insert("INSERT INTO experience_revisions(experience_id,revision_no,title,category_code,role_text,result_text,start_date,end_date,recorded_at) VALUES(#{id},#{version},#{c.title},#{c.categoryCode},#{c.roleText},#{c.resultText},#{c.startDate},#{c.endDate},#{now})")
    void append(@Param("id") String id,@Param("version") long version,@Param("c") Create content,@Param("now") Instant now);
    @Update("UPDATE experiences SET version=version+1 WHERE owner_id=#{actor} AND id=#{id} AND version=#{expected}")
    int advance(@Param("actor") long actor,@Param("id") String id,@Param("expected") long expected);
    @Insert("INSERT INTO experience_revision_requests(experience_id,request_key,request_hash,revision_no) VALUES(#{id},#{key},#{hash},#{version})")
    void saveRevisionReceipt(@Param("id") String id,@Param("key") String key,@Param("hash") String hash,@Param("version") long version);
    @Select("SELECT r.revision_no AS version,r.title,r.category_code,r.role_text,r.result_text,r.start_date,r.end_date,r.source_type,r.recorded_at FROM experience_revisions r JOIN experiences e ON e.id=r.experience_id WHERE e.owner_id=#{actor} AND e.id=#{id} ORDER BY r.revision_no DESC LIMIT #{size} OFFSET #{offset}")
    List<Revision> history(@Param("actor") long actor,@Param("id") String id,@Param("size") int size,@Param("offset") long offset);
}
