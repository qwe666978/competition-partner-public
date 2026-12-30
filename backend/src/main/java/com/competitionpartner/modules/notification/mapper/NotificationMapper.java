package com.competitionpartner.modules.notification.mapper;

import com.competitionpartner.modules.notification.domain.NotificationRow;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface NotificationMapper {
    @Insert("""
        INSERT INTO notifications(recipient_id,event_key,kind,scope_id,revision_id,title,body,target_path)
        SELECT #{recipient},CONCAT('review-recheck:',a.id),'REVIEW_RECHECK_DECIDED',w.scope_id,w.source_revision_id,
          '合作评价复核已有结果','本次复核已结案。请前往结果页查看最新处理说明，原始评分保持不变。',
          CASE WHEN a.reviewee_id=#{recipient}
            THEN CONCAT('/account/teams/',a.team_id,'/received-reviews/',a.reviewer_id,'/appeal/decision')
            ELSE CONCAT('/account/teams/',a.team_id,'/reviews/',a.reviewee_id,'/appeal-decision') END
        FROM review_appeals a JOIN review_reconsiderations x ON x.appeal_id=a.id AND x.decided_at IS NOT NULL
        JOIN review_cooperation_windows w ON w.team_id=a.team_id
          AND w.user_low_id=LEAST(a.reviewer_id,a.reviewee_id) AND w.user_high_id=GREATEST(a.reviewer_id,a.reviewee_id)
        WHERE a.id=#{appeal} AND #{recipient} IN (a.reviewer_id,a.reviewee_id)
        """)
    int insertRecheck(long recipient,String appeal);
    /** The database source, rather than a caller-supplied path, determines party and destination. */
    @Insert("""
        INSERT INTO notifications(recipient_id,event_key,kind,review_appeal_id,title,body,target_path)
        SELECT #{recipient},CONCAT('review-appeal-decision:',a.id),'REVIEW_APPEAL_DECIDED',a.id,
          '合作评价申诉处理结果已更新',
          '一份与你有关的合作评价申诉已结案。请主动查看处理结果；通知不包含评分、申诉理由或处理说明，也不代表官方认定。',
          CASE WHEN #{received}=TRUE
            THEN CONCAT('/account/teams/',a.team_id,'/received-reviews/',a.reviewer_id,'/appeal/decision')
            ELSE CONCAT('/account/teams/',a.team_id,'/reviews/',a.reviewee_id,'/appeal-decision') END
        FROM review_appeals a JOIN review_appeal_decisions d ON d.appeal_id=a.id
        WHERE a.id=#{appeal} AND #{recipient}=CASE WHEN #{received}=TRUE THEN a.reviewee_id ELSE a.reviewer_id END
        """)
    int insertReviewAppealDecision(@Param("recipient") long recipient,@Param("appeal") String appeal,
                                  @Param("received") boolean received);
    @Insert("""
        INSERT INTO notifications(recipient_id,event_key,kind,evidence_review_id,title,body,target_path)
        VALUES(#{recipient},#{eventKey},'EVIDENCE_REVIEW_DECIDED',#{request},
          '材料审核结果已更新',
          '你的一份材料审核申请已结案。请在本人申请记录查看版本、目标和结论。平台材料审核不代表主办方确认。',#{target})
        """)
    void insertEvidenceDecision(@Param("recipient") long recipient,@Param("eventKey") String eventKey,
                                @Param("request") String request,@Param("target") String target);
    @Insert("INSERT INTO notifications(recipient_id,event_key,kind,lead_id,title,body,target_path) VALUES(#{recipient},#{eventKey},'LEAD_RESULT',#{lead},'赛事线索处理结果',#{body},#{target})")
    void insertLead(@Param("recipient") long recipient,@Param("eventKey") String eventKey,@Param("lead") long lead,@Param("body") String body,@Param("target") String target);
    @Insert("""
        INSERT INTO notifications(recipient_id,event_key,kind,scope_id,revision_id,title,body,target_path)
        VALUES(#{recipient},#{eventKey},#{kind},#{scope},#{revision},#{title},#{body},#{target})
        """)
    void insert(@Param("recipient") long recipient,@Param("eventKey") String eventKey,@Param("kind") String kind,
                @Param("scope") long scope,@Param("revision") long revision,@Param("title") String title,
                @Param("body") String body,@Param("target") String target);
    @Select("""
        <script>
        SELECT id,kind,title,body,target_path,read_at,created_at FROM notifications
        WHERE recipient_id=#{recipient} <if test="unreadOnly">AND read_at IS NULL</if>
        ORDER BY id DESC LIMIT #{size} OFFSET #{offset}
        </script>
        """)
    List<NotificationRow> list(@Param("recipient") long recipient,@Param("size") int size,
                               @Param("offset") long offset,@Param("unreadOnly") boolean unreadOnly);
    @Select("SELECT COUNT(*) FROM notifications WHERE recipient_id=#{recipient}") long count(long recipient);
    @Select("SELECT COUNT(*) FROM notifications WHERE recipient_id=#{recipient} AND read_at IS NULL") long unread(long recipient);
    @Select("SELECT id,kind,title,body,target_path,read_at,created_at FROM notifications WHERE recipient_id=#{recipient} AND id=#{id}")
    NotificationRow own(@Param("recipient") long recipient,@Param("id") long id);
    @Update("UPDATE notifications SET read_at=COALESCE(read_at,CURRENT_TIMESTAMP(6)) WHERE recipient_id=#{recipient} AND id=#{id}")
    void markRead(@Param("recipient") long recipient,@Param("id") long id);
    @Update("""
        UPDATE notifications SET read_at=CURRENT_TIMESTAMP(6)
        WHERE recipient_id=#{recipient} AND id<=#{upper} AND read_at IS NULL
        """)
    int markThrough(@Param("recipient") long recipient,@Param("upper") long upper);
}
