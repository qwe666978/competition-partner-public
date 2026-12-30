package com.competitionpartner.modules.auth.mapper;

import com.competitionpartner.modules.user.domain.AccountRow;
import java.time.Instant;
import org.apache.ibatis.annotations.*;

@Mapper
public interface RecoveryMapper {
    record Token(byte[] digest,long securityVersion,Instant issuedAt,Instant expiresAt,Instant consumedAt) {}

    @Select("SELECT * FROM users WHERE id=#{id} FOR UPDATE")
    AccountRow lock(long id);
    @Select("SELECT * FROM users WHERE email_normalized=#{address} FOR UPDATE")
    AccountRow lockEmail(String address);
    @Select("""
        SELECT digest,security_version,issued_at,expires_at,consumed_at FROM account_recovery_tokens
        WHERE user_id=#{user} AND purpose=#{purpose}
        """)
    Token token(long user,String purpose);

    @Insert("""
        INSERT INTO account_recovery_tokens(user_id,purpose,digest,security_version,issued_at,expires_at)
        VALUES(#{user},#{purpose},#{digest},#{version},#{issued},#{expires})
        ON DUPLICATE KEY UPDATE digest=#{digest},security_version=#{version},
            issued_at=#{issued},expires_at=#{expires},consumed_at=NULL
        """)
    void replace(long user,String purpose,byte[] digest,long version,Instant issued,Instant expires);

    @Update("""
        UPDATE account_recovery_tokens SET consumed_at=#{now}
        WHERE user_id=#{user} AND purpose=#{purpose} AND digest=#{digest}
          AND security_version=#{version} AND consumed_at IS NULL AND expires_at>#{now}
        """)
    int consume(long user,String purpose,long version,byte[] digest,Instant now);

    @Update("UPDATE users SET email_verified_at=#{now} WHERE id=#{user} AND status='ACTIVE' AND email_verified_at IS NULL")
    int verify(long user,Instant now);

    @Update("""
        UPDATE account_change_requests SET state='CANCELLED',handler_id=user_id,handled_at=#{now},
               explanation='安全凭据已更新，请重新确认。'
        WHERE user_id=#{user} AND state='PENDING'
        """)
    void cancelPending(long user,Instant now);
}
