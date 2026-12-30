package com.competitionpartner.modules.user.mapper;

import com.competitionpartner.modules.user.domain.AccountRow;
import com.competitionpartner.modules.user.dto.MeResponse;
import com.competitionpartner.modules.user.dto.ProfileUpdate;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface AccountMapper {
    @Select("SELECT * FROM users WHERE email_normalized=#{email}")
    AccountRow findByEmail(String email);
    @Select("SELECT * FROM users WHERE id=#{id}")
    AccountRow findById(long id);
    record SessionState(String status,long securityVersion,java.time.Instant emailVerifiedAt) {}
    @Select("SELECT status,security_version,email_verified_at FROM users WHERE id=#{id}")
    SessionState sessionState(long id);
    @Update("UPDATE users SET password_hash=#{hash},security_version=security_version+1 WHERE id=#{id} AND security_version=#{version} AND status='ACTIVE'")
    int changePassword(@Param("id") long id,@Param("version") long version,@Param("hash") String hash);
    @Update("UPDATE users SET security_version=security_version+1 WHERE id=#{id} AND security_version=#{version} AND status='ACTIVE'")
    int revokeSessions(@Param("id") long id,@Param("version") long version);
    @Insert("INSERT INTO users(email_normalized,password_hash,age_band) VALUES(#{emailNormalized},#{passwordHash},#{ageBand})")
    @Options(useGeneratedKeys=true,keyProperty="id")
    void insert(AccountRow account);
    @Insert("INSERT INTO user_profiles(user_id,nickname) VALUES(#{id},#{nickname})")
    void insertProfile(@Param("id") long id, @Param("nickname") String nickname);
    @Insert("INSERT INTO user_roles(user_id,role) VALUES(#{id},'USER')")
    void insertUserRole(long id);
    @Insert("INSERT INTO user_match_preferences(user_id) VALUES(#{id})")
    void insertMatchPreferences(long id);
    @Select("SELECT role FROM user_roles WHERE user_id=#{id} ORDER BY role")
    List<String> roles(long id);
    @Select("""
        SELECT CAST(u.id AS CHAR) AS id, u.email_normalized AS email,p.nickname,p.school,p.major,
          p.city_code,p.bio,p.background,p.visibility,p.discoverable,p.version,
          (u.email_verified_at IS NOT NULL) AS email_verified
        FROM users u JOIN user_profiles p ON p.user_id=u.id WHERE u.id=#{id}
        """)
    @ConstructorArgs({@Arg(column="id",javaType=String.class), @Arg(column="email",javaType=String.class),
        @Arg(column="nickname",javaType=String.class), @Arg(column="school",javaType=String.class),
        @Arg(column="major",javaType=String.class), @Arg(column="city_code",javaType=String.class),
        @Arg(column="bio",javaType=String.class), @Arg(column="background",javaType=String.class),
        @Arg(column="visibility",javaType=String.class), @Arg(column="discoverable",javaType=boolean.class),
        @Arg(column="version",javaType=long.class), @Arg(column="email_verified",javaType=boolean.class)})
    ProfileProjection profile(long id);
    record ProfileProjection(String id,String email,String nickname,String school,String major,String cityCode,
                             String bio,String background,String visibility,boolean discoverable,long version,boolean emailVerified) {
        public MeResponse response(List<String> roles) {
            return new MeResponse(id,email,nickname,school,major,cityCode,bio,background,visibility,discoverable,version,emailVerified,roles);
        }
    }
    @Update("""
        UPDATE user_profiles SET nickname=#{p.nickname},school=#{p.school},major=#{p.major},
          city_code=#{p.cityCode},bio=#{p.bio},background=#{p.background},version=version+1
        WHERE user_id=#{id} AND version=#{p.expectedVersion}
        """)
    int updateProfile(@Param("id") long id, @Param("p") ProfileUpdate profile);
}
