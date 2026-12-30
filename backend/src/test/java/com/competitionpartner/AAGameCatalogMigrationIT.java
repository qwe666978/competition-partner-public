package com.competitionpartner;

import java.sql.*;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Runs first in the dedicated runner, against a fresh private MySQL only. Never cleans a schema. */
class AAGameCatalogMigrationIT {
    @Test void targetedGameMigrationsPreserveExistingRows()throws Exception{
        String target=System.getProperty("spring.flyway.target","92");
        assertTrue(java.util.Set.of("90","91","92","93","94","95","96","97","98","99","100").contains(target),"Explicit supported migration target required");
        int requested=Integer.parseInt(target);
        String url=System.getenv("DB_URL");
        assertNotNull(url);assertTrue(url.startsWith("jdbc:mysql://127.0.0.1:13316/competition_partner_test?"),"Only the dedicated fresh test instance is allowed");
        try(var c=DriverManager.getConnection(url,System.getenv("SPRING_DATASOURCE_USERNAME"),System.getenv("SPRING_DATASOURCE_PASSWORD"))){
            assertEquals("MySQL",c.getMetaData().getDatabaseProductName());
            assertEquals("0",scalar(c,"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='flyway_schema_history'"));
            var initial=Flyway.configure().dataSource(url,System.getenv("SPRING_FLYWAY_USER"),System.getenv("SPRING_FLYWAY_PASSWORD")).locations("classpath:db/migration").target("89").load();
            initial.migrate();assertEquals("89",version(c));
            assertEquals("0",scalar(c,"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='matching_games'"));
            String code="MIG_"+UUID.randomUUID().toString().replace("-","").toUpperCase(java.util.Locale.ROOT);
            try(var insert=c.prepareStatement("INSERT INTO matching_sports(code,name,enabled,version,created_at,updated_at) VALUES(?,'迁移合成项目',FALSE,1,CURRENT_TIMESTAMP(6),CURRENT_TIMESTAMP(6))")){
                insert.setString(1,code);insert.executeUpdate();
            }
            try{
                String before=fingerprint(c,code);
                var next=Flyway.configure().dataSource(url,System.getenv("SPRING_FLYWAY_USER"),System.getenv("SPRING_FLYWAY_PASSWORD")).locations("classpath:db/migration").target("90").load();
                assertEquals(1,next.migrate().migrationsExecuted);next.validate();assertEquals("90",version(c));assertEquals(before,fingerprint(c,code));
                assertEquals("0",scalar(c,"SELECT COUNT(*) FROM matching_games"));assertEquals("0",scalar(c,"SELECT COUNT(*) FROM matching_game_events"));
            }finally{try(var delete=c.prepareStatement("DELETE FROM matching_sports WHERE code=?")){delete.setString(1,code);delete.executeUpdate();}}
            if(requested>=91){
                assertEquals("0",scalar(c,"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='matching_game_platforms'"));
                String gameCode="MIG_"+UUID.randomUUID().toString().replace("-","").toUpperCase(java.util.Locale.ROOT);
                try(var insert=c.prepareStatement("INSERT INTO matching_games(code,name,enabled,version,created_at,updated_at) VALUES(?,'迁移合成游戏',FALSE,1,CURRENT_TIMESTAMP(6),CURRENT_TIMESTAMP(6))")){insert.setString(1,gameCode);insert.executeUpdate();}
                try{
                    String before=gameFingerprint(c,gameCode);
                    var next=Flyway.configure().dataSource(url,System.getenv("SPRING_FLYWAY_USER"),System.getenv("SPRING_FLYWAY_PASSWORD")).locations("classpath:db/migration").target("91").load();
                    assertEquals(1,next.migrate().migrationsExecuted);next.validate();assertEquals("91",version(c));assertEquals(before,gameFingerprint(c,gameCode));
                    assertEquals("0",scalar(c,"SELECT COUNT(*) FROM matching_game_platforms"));assertEquals("0",scalar(c,"SELECT COUNT(*) FROM matching_game_platform_events"));
                }finally{try(var delete=c.prepareStatement("DELETE FROM matching_games WHERE code=?")){delete.setString(1,gameCode);delete.executeUpdate();}}
            }
            if(requested>=92){
                assertEquals("0",scalar(c,"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='matching_game_regions'"));
                String gameCode="MIG_"+UUID.randomUUID().toString().replace("-","").toUpperCase(java.util.Locale.ROOT);
                try(var insert=c.prepareStatement("INSERT INTO matching_games(code,name,enabled,version,created_at,updated_at) VALUES(?,'区服迁移合成游戏',FALSE,1,CURRENT_TIMESTAMP(6),CURRENT_TIMESTAMP(6))")){insert.setString(1,gameCode);insert.executeUpdate();}
                long game;
                try(var s=c.prepareStatement("SELECT id FROM matching_games WHERE code=?")){s.setString(1,gameCode);try(var rows=s.executeQuery()){assertTrue(rows.next());game=rows.getLong(1);}}
                try{
                    try(var insert=c.prepareStatement("INSERT INTO matching_game_platforms(game_id,code,name,enabled,version,created_at,updated_at) VALUES(?,'MIG_PLATFORM','区服迁移合成平台',FALSE,7,CURRENT_TIMESTAMP(6),CURRENT_TIMESTAMP(6))")){insert.setLong(1,game);insert.executeUpdate();}
                    String before=platformFingerprint(c,game),parentBefore=gameFingerprint(c,gameCode);
                    var next=Flyway.configure().dataSource(url,System.getenv("SPRING_FLYWAY_USER"),System.getenv("SPRING_FLYWAY_PASSWORD")).locations("classpath:db/migration").target("92").load();
                    assertEquals(1,next.migrate().migrationsExecuted);next.validate();assertEquals("92",version(c));
                    assertEquals(before,platformFingerprint(c,game));assertEquals(parentBefore,gameFingerprint(c,gameCode));
                    assertEquals("0",scalar(c,"SELECT COUNT(*) FROM matching_game_regions"));assertEquals("0",scalar(c,"SELECT COUNT(*) FROM matching_game_region_events"));
                    if(requested>=93){
                        assertEquals("0",scalar(c,"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='user_game_preferences'"));
                        try(var insert=c.prepareStatement("INSERT INTO matching_game_regions(platform_id,code,name,enabled,version,created_at,updated_at) SELECT id,'MIG_REGION','意愿迁移合成区服',FALSE,4,CURRENT_TIMESTAMP(6),CURRENT_TIMESTAMP(6) FROM matching_game_platforms WHERE game_id=?")){insert.setLong(1,game);insert.executeUpdate();}
                        String regionBefore=scalar(c,"SELECT SHA2(CONCAT_WS('|',id,platform_id,code,name,enabled,version,created_at,updated_at),256) FROM matching_game_regions");
                        var preference=Flyway.configure().dataSource(url,System.getenv("SPRING_FLYWAY_USER"),System.getenv("SPRING_FLYWAY_PASSWORD")).locations("classpath:db/migration").target("93").load();
                        assertEquals(1,preference.migrate().migrationsExecuted);preference.validate();assertEquals("93",version(c));
                        assertEquals(parentBefore,gameFingerprint(c,gameCode));assertEquals(before,platformFingerprint(c,game));
                        assertEquals(regionBefore,scalar(c,"SELECT SHA2(CONCAT_WS('|',id,platform_id,code,name,enabled,version,created_at,updated_at),256) FROM matching_game_regions"));
                        assertEquals("0",scalar(c,"SELECT COUNT(*) FROM user_game_preferences"));assertEquals("0",scalar(c,"SELECT COUNT(*) FROM user_game_choices"));
                        if(requested>=94){
                            assertEquals("0",scalar(c,"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='team_game_drafts'"));
                            var teamGame=Flyway.configure().dataSource(url,System.getenv("SPRING_FLYWAY_USER"),System.getenv("SPRING_FLYWAY_PASSWORD")).locations("classpath:db/migration").target("94").load();
                            assertEquals(1,teamGame.migrate().migrationsExecuted);teamGame.validate();assertEquals("94",version(c));
                            assertEquals(parentBefore,gameFingerprint(c,gameCode));assertEquals(before,platformFingerprint(c,game));
                            assertEquals(regionBefore,scalar(c,"SELECT SHA2(CONCAT_WS('|',id,platform_id,code,name,enabled,version,created_at,updated_at),256) FROM matching_game_regions"));
                            assertEquals("0",scalar(c,"SELECT COUNT(*) FROM team_game_drafts"));assertEquals("0",scalar(c,"SELECT COUNT(*) FROM team_submission_games"));
                            assertEquals("0",scalar(c,"SELECT COUNT(*) FROM user_game_preferences"));assertEquals("0",scalar(c,"SELECT COUNT(*) FROM user_game_choices"));
                            if(requested>=95) {
                                assertEquals("0",scalar(c,"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='user_game_matching_consents'"));
                                var consent=Flyway.configure().dataSource(url,System.getenv("SPRING_FLYWAY_USER"),System.getenv("SPRING_FLYWAY_PASSWORD")).locations("classpath:db/migration").target("95").load();
                                assertEquals(1,consent.migrate().migrationsExecuted);consent.validate();assertEquals("95",version(c));
                                assertEquals(parentBefore,gameFingerprint(c,gameCode));assertEquals(before,platformFingerprint(c,game));
                                assertEquals(regionBefore,scalar(c,"SELECT SHA2(CONCAT_WS('|',id,platform_id,code,name,enabled,version,created_at,updated_at),256) FROM matching_game_regions"));
                                for(String table:java.util.List.of("user_game_matching_consents","user_game_preferences","user_game_choices","team_game_drafts","team_submission_games"))
                                    assertEquals("0",scalar(c,"SELECT COUNT(*) FROM "+table));
                                if(requested>=96) migratePrivatePlatforms(c,url,game);
                            }
                        }
                    }
                }finally{
                    try(var d=c.prepareStatement("DELETE r FROM matching_game_regions r JOIN matching_game_platforms p ON p.id=r.platform_id WHERE p.game_id=?")){d.setLong(1,game);d.executeUpdate();}
                    try(var d=c.prepareStatement("DELETE FROM matching_game_platforms WHERE game_id=?")){d.setLong(1,game);d.executeUpdate();}
                    try(var d=c.prepareStatement("DELETE FROM matching_games WHERE id=?")){d.setLong(1,game);d.executeUpdate();}
                }
            }
        }
    }
    private static void migratePrivatePlatforms(Connection c,String url,long game)throws Exception {
        String email="migration-"+UUID.randomUUID()+"@example.invalid";
        long user;
        try(var q=c.prepareStatement("INSERT INTO users(email_normalized,password_hash,age_band,status) VALUES(?,'SYNTHETIC_NOT_AUTHENTICATABLE','ADULT','DISABLED')",Statement.RETURN_GENERATED_KEYS)){
            q.setString(1,email);q.executeUpdate();try(var keys=q.getGeneratedKeys()){assertTrue(keys.next());user=keys.getLong(1);}
        }
        try {
            try(var q=c.prepareStatement("INSERT INTO user_game_preferences(user_id,version,mode,updated_at) VALUES(?,7,'SELECTED',CURRENT_TIMESTAMP(6))")){q.setLong(1,user);q.executeUpdate();}
            try(var q=c.prepareStatement("INSERT INTO user_game_choices(user_id,game_id) VALUES(?,?)")){q.setLong(1,user);q.setLong(2,game);q.executeUpdate();}
            try(var q=c.prepareStatement("INSERT INTO user_game_matching_consents(user_id,version,use_for_matching,updated_at) VALUES(?,3,FALSE,CURRENT_TIMESTAMP(6))")){q.setLong(1,user);q.executeUpdate();}
            String sql="SELECT SHA2(CONCAT_WS('|',p.user_id,p.version,p.mode,p.updated_at,c.game_id,a.version,a.use_for_matching,a.updated_at),256) FROM user_game_preferences p JOIN user_game_choices c ON c.user_id=p.user_id JOIN user_game_matching_consents a ON a.user_id=p.user_id WHERE p.user_id="+user;
            String before=scalar(c,sql);
            assertEquals("0",scalar(c,"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN ('user_game_platform_preferences','user_game_platform_choices')"));
            var migration=Flyway.configure().dataSource(url,System.getenv("SPRING_FLYWAY_USER"),System.getenv("SPRING_FLYWAY_PASSWORD")).locations("classpath:db/migration").target("96").load();
            assertEquals(1,migration.migrate().migrationsExecuted);migration.validate();assertEquals("96",version(c));
            assertEquals(before,scalar(c,sql));
            assertEquals("0",scalar(c,"SELECT COUNT(*) FROM user_game_platform_preferences"));
            assertEquals("0",scalar(c,"SELECT COUNT(*) FROM user_game_platform_choices"));
            if(Integer.parseInt(System.getProperty("spring.flyway.target"))>=97)migrateTeamPlatforms(c,url,game,user);
        } finally {
            for(String table:java.util.List.of("user_game_choices","user_game_matching_consents","user_game_preferences"))try(var q=c.prepareStatement("DELETE FROM "+table+" WHERE user_id=?")){q.setLong(1,user);q.executeUpdate();}
            try(var q=c.prepareStatement("DELETE FROM users WHERE id=?")){q.setLong(1,user);q.executeUpdate();}
        }
    }
    private static void migrateTeamPlatforms(Connection c,String url,long game,long user)throws Exception {
        long series=0,event=0,scope=0,revision=0,team=0,submission=0;
        try {
            series=insert(c,"INSERT INTO competition_series(owner_user_id,name,organizer) VALUES(?,'迁移合成系列','非真实主办方')",user);
            event=insert(c,"INSERT INTO competition_events(series_id,owner_user_id,edition_code,edition_name) VALUES(?,?,'MIG','合成届次')",series,user);
            scope=insert(c,"INSERT INTO competition_scopes(event_id,owner_user_id,scope_code,publication_status) VALUES(?,?,'MAIN','PUBLISHED')",event,user);
            revision=insert(c,"INSERT INTO competition_revisions(scope_id,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status) VALUES(?,?,'迁移合成赛事','ESPORTS','TEAM',2,5,'ONLINE','UTC','DRAFT')",scope,user);
            team=insert(c,"INSERT INTO teams(scope_id,captain_id,creation_revision_id) VALUES(?,?,?)",scope,user,revision);
            try(var q=c.prepareStatement("INSERT INTO team_game_drafts(team_id,game_id) VALUES(?,?)")){q.setLong(1,team);q.setLong(2,game);q.executeUpdate();}
            submission=insert(c,"INSERT INTO team_recruitment_submissions(team_id,scope_id,competition_revision_id,submitted_by,submitted_version,name,goal,capacity,recruitment_deadline,cooperation_mode,captain_position_code,created_at) VALUES(?,?,?,?,2,'迁移合成团队','非真实招募',3,CURRENT_TIMESTAMP(6),'ONLINE','DEV',CURRENT_TIMESTAMP(6))",team,scope,revision,user);
            try(var q=c.prepareStatement("INSERT INTO team_submission_games(submission_id,team_id,game_id,code,name) VALUES(?,?,?,'MIG','固定旧游戏名')")){q.setLong(1,submission);q.setLong(2,team);q.setLong(3,game);q.executeUpdate();}
            String fingerprint="SELECT SHA2(CONCAT_WS('|',d.team_id,d.game_id,s.submission_id,s.team_id,s.game_id,s.code,s.name),256) FROM team_game_drafts d JOIN team_submission_games s ON s.team_id=d.team_id WHERE d.team_id="+team;
            String before=scalar(c,fingerprint);
            var next=Flyway.configure().dataSource(url,System.getenv("SPRING_FLYWAY_USER"),System.getenv("SPRING_FLYWAY_PASSWORD")).locations("classpath:db/migration").target("97").load();
            assertEquals(1,next.migrate().migrationsExecuted);next.validate();assertEquals("97",version(c));assertEquals(before,scalar(c,fingerprint));
            assertEquals("0",scalar(c,"SELECT COUNT(*) FROM team_game_platform_drafts"));assertEquals("0",scalar(c,"SELECT COUNT(*) FROM team_submission_game_platforms"));
            assertEquals("2",scalar(c,"SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics WHERE table_schema=DATABASE() AND index_name IN ('uq_team_game_parent','uq_submission_game_parent') AND non_unique=0"));
            if(Integer.parseInt(System.getProperty("spring.flyway.target"))>=98){
                var consent=Flyway.configure().dataSource(url,System.getenv("SPRING_FLYWAY_USER"),System.getenv("SPRING_FLYWAY_PASSWORD")).locations("classpath:db/migration").target("98").load();
                assertEquals(1,consent.migrate().migrationsExecuted);consent.validate();assertEquals("98",version(c));
                assertEquals(before,scalar(c,fingerprint));
                assertEquals("0",scalar(c,"SELECT COUNT(*) FROM user_game_platform_matching_consents"));
                if(Integer.parseInt(System.getProperty("spring.flyway.target"))>=99){
                    var regions=Flyway.configure().dataSource(url,System.getenv("SPRING_FLYWAY_USER"),System.getenv("SPRING_FLYWAY_PASSWORD")).locations("classpath:db/migration").target("99").load();
                    assertEquals(1,regions.migrate().migrationsExecuted);regions.validate();assertEquals("99",version(c));assertEquals(before,scalar(c,fingerprint));
                    assertEquals("0",scalar(c,"SELECT COUNT(*) FROM user_game_region_preferences"));assertEquals("0",scalar(c,"SELECT COUNT(*) FROM user_game_region_choices"));
                    if(Integer.parseInt(System.getProperty("spring.flyway.target"))>=100){
                        var teamRegions=Flyway.configure().dataSource(url,System.getenv("SPRING_FLYWAY_USER"),System.getenv("SPRING_FLYWAY_PASSWORD")).locations("classpath:db/migration").target("100").load();
                        assertEquals(1,teamRegions.migrate().migrationsExecuted);teamRegions.validate();assertEquals("100",version(c));assertEquals(before,scalar(c,fingerprint));
                        assertEquals("0",scalar(c,"SELECT COUNT(*) FROM team_game_region_drafts"));assertEquals("0",scalar(c,"SELECT COUNT(*) FROM team_submission_game_regions"));
                        assertEquals("2",scalar(c,"SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics WHERE table_schema=DATABASE() AND index_name IN ('uq_team_platform_parent','uq_submission_platform_parent') AND non_unique=0"));
                    }

                }
                for(String values:java.util.List.of(user+",0,FALSE",user+",1,2",Long.MAX_VALUE+",1,FALSE")){
                    assertThrows(SQLException.class,()->{try(var q=c.createStatement()){q.executeUpdate("INSERT INTO user_game_platform_matching_consents(user_id,version,use_for_matching,updated_at) VALUES("+values+",CURRENT_TIMESTAMP(6))");}});
                }
                assertEquals("0",scalar(c,"SELECT COUNT(*) FROM user_game_platform_matching_consents"));
            }
        } finally {
            for(String statement:java.util.List.of("DELETE FROM team_submission_games WHERE submission_id="+submission,"DELETE FROM team_recruitment_submissions WHERE id="+submission,"DELETE FROM team_game_drafts WHERE team_id="+team,"DELETE FROM teams WHERE id="+team,"DELETE FROM competition_revisions WHERE id="+revision,"DELETE FROM competition_scopes WHERE id="+scope,"DELETE FROM competition_events WHERE id="+event,"DELETE FROM competition_series WHERE id="+series))try(var q=c.createStatement()){q.executeUpdate(statement);}
        }
    }
    private static long insert(Connection c,String sql,Object... args)throws Exception {
        try(var q=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS)){for(int i=0;i<args.length;i++)q.setObject(i+1,args[i]);q.executeUpdate();try(var r=q.getGeneratedKeys()){assertTrue(r.next());return r.getLong(1);}}
    }
    private static String version(Connection c)throws Exception{return scalar(c,"SELECT MAX(CAST(version AS UNSIGNED)) FROM flyway_schema_history WHERE success=1");}
    private static String scalar(Connection c,String sql)throws Exception{try(var s=c.createStatement();var r=s.executeQuery(sql)){assertTrue(r.next());return r.getString(1);}}
    private static String fingerprint(Connection c,String code)throws Exception{
        try(var s=c.prepareStatement("SELECT SHA2(CONCAT_WS('|',id,code,name,enabled,version,created_at,updated_at),256) FROM matching_sports WHERE code=?")){s.setString(1,code);try(var r=s.executeQuery()){assertTrue(r.next());return r.getString(1);}}
    }
    private static String gameFingerprint(Connection c,String code)throws Exception{
        try(var s=c.prepareStatement("SELECT SHA2(CONCAT_WS('|',id,code,name,enabled,version,created_at,updated_at),256) FROM matching_games WHERE code=?")){s.setString(1,code);try(var r=s.executeQuery()){assertTrue(r.next());return r.getString(1);}}
    }
    private static String platformFingerprint(Connection c,long game)throws Exception{
        try(var s=c.prepareStatement("SELECT SHA2(CONCAT_WS('|',id,game_id,code,name,enabled,version,created_at,updated_at),256) FROM matching_game_platforms WHERE game_id=?")){s.setLong(1,game);try(var r=s.executeQuery()){assertTrue(r.next());return r.getString(1);}}
    }
}
