package com.competitionpartner.modules.matching.mapper;

import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface EsportsCatalogMapper {
    record Entry(long id,String code,String name,boolean enabled,long version) {}
    @Select("SELECT id,code,name,enabled,version FROM esports_roles WHERE game_id=#{game} AND (#{all} OR enabled=1) ORDER BY code")
    List<Entry> roles(long game,boolean all);
    @Select("SELECT id,code,name,enabled,version FROM esports_seasons WHERE game_id=#{game} AND (#{all} OR enabled=1) ORDER BY id DESC")
    List<Entry> seasons(long game,boolean all);
    @Select("SELECT id,code,name,enabled,version FROM esports_roles WHERE game_id=#{game} AND id=#{role}")
    Entry role(long game,long role);
    @Select("SELECT id,code,name,enabled,version FROM esports_seasons WHERE game_id=#{game} AND id=#{season}")
    Entry season(long game,long season);
    @Select("SELECT name FROM esports_tiers WHERE season_id=#{season} ORDER BY tier")
    List<String> tiers(long season);
    @Insert("INSERT INTO esports_roles(game_id,code,name) VALUES(#{game},#{code},#{name})")
    void insertRole(long game,String code,String name);
    @Insert("INSERT INTO esports_seasons(game_id,code,name) VALUES(#{game},#{code},#{name})")
    void insertSeason(long game,String code,String name);
    @Select("SELECT LAST_INSERT_ID()") long inserted();
    @Insert("INSERT INTO esports_tiers(season_id,tier,name) VALUES(#{season},#{tier},#{name})")
    void addTier(long season,int tier,String name);
    @Update("UPDATE esports_roles SET enabled=#{enabled},version=version+1 WHERE id=#{id} AND version=#{version}")
    int toggleRole(long id,long version,boolean enabled);
    @Update("UPDATE esports_seasons SET enabled=#{enabled},version=version+1 WHERE id=#{id} AND version=#{version}")
    int toggleSeason(long id,long version,boolean enabled);
    @Insert("""
        INSERT INTO esports_catalog_changes(game_id,actor_id,kind,ref_id,version,enabled,reason)
        VALUES(#{game},#{actor},#{kind},#{item},#{version},#{enabled},#{reason})
        """)
    void audit(long game,long actor,String kind,long item,long version,boolean enabled,String reason);
}
