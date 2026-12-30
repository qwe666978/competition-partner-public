package com.competitionpartner.modules.user.mapper;
import com.competitionpartner.modules.user.dto.UserBlockDtos.Item;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;
@Mapper
public interface UserBlockMapper {
    record LockedUser(long id,String status,String ageBand) {}
    @Select("SELECT id,status,age_band FROM users WHERE id=#{id} FOR UPDATE") LockedUser lockUser(long id);
    @Select("SELECT COUNT(*) FROM user_blocks WHERE (owner_user_id=#{a} AND target_user_id=#{b}) OR (owner_user_id=#{b} AND target_user_id=#{a})")
    int between(@Param("a") long a,@Param("b") long b);
    @Insert("INSERT INTO user_blocks(owner_user_id,target_user_id,created_at) VALUES(#{owner},#{target},#{now}) ON DUPLICATE KEY UPDATE target_user_id=target_user_id")
    void put(@Param("owner") long owner,@Param("target") long target,@Param("now") Instant now);
    @Delete("DELETE FROM user_blocks WHERE owner_user_id=#{owner} AND target_user_id=#{target}") int remove(@Param("owner") long owner,@Param("target") long target);
    @Select("SELECT CAST(target_user_id AS CHAR) AS target_user_id,created_at FROM user_blocks WHERE owner_user_id=#{owner} ORDER BY created_at DESC,target_user_id DESC LIMIT #{size} OFFSET #{offset}")
    List<Item> list(@Param("owner") long owner,@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(*) FROM user_blocks WHERE owner_user_id=#{owner}") long count(long owner);
}
