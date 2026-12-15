package RIKU.server.domains.community;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.HashSet;
import java.util.concurrent.CompletableFuture;
import static org.junit.jupiter.api.Assertions.*;

/** Set RIKU_BADGE_TEST_PORT/PASSWORD for a disposable local MySQL 8, with an EMPTY riku_badge_test schema. */
@EnabledIfEnvironmentVariable(named="RIKU_BADGE_TEST_PORT",matches="[0-9]+")
class BadgeMysqlIntegrationTest {
    @Test void backfillAllCatalogTiersResumeAfterPauseAndKeepClosedPodiums() throws Exception {
        var schema=System.getenv().getOrDefault("RIKU_BADGE_TEST_DB","riku_badge_test");
        assertTrue(schema.matches("riku_badge_test(_[0-9]+)?"));
        var ds=new DriverManagerDataSource("jdbc:mysql://127.0.0.1:"+System.getenv("RIKU_BADGE_TEST_PORT")+
                "/"+schema+"?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&allowPublicKeyRetrieval=true&useSSL=false","badge_test",System.getenv("RIKU_BADGE_TEST_PASSWORD"));
        var db=new JdbcTemplate(ds);
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()",Integer.class),
                "Refusing to run fixtures against a nonempty database");
        var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        var mapper=new ObjectMapper();
        assertFalse(new BadgeStorage(db,false,true).installed());
        assertThrows(IllegalStateException.class,()->new BadgeStorage(db,true,true));
        for(String ddl:List.of("users(user_id BIGINT PRIMARY KEY,status VARCHAR(16),ranking_excluded boolean default false,ranking_tab_hidden boolean default false)",
                "post(post_id BIGINT PRIMARY KEY,user_id BIGINT,post_type VARCHAR(16),date DATETIME,status VARCHAR(16),post_status VARCHAR(16))",
                "participant(post_id BIGINT,user_id BIGINT,participant_group VARCHAR(4),participant_status VARCHAR(16))",
                "pacer(post_id BIGINT,user_id BIGINT,pacer_group VARCHAR(4),distance VARCHAR(30))","run_recruitment_group(post_id BIGINT,group_name VARCHAR(4),distance_km DECIMAL(7,2))",
                "user_point(user_id BIGINT,point INT,point_type VARCHAR(24),created_at DATETIME)",
                "run_certificate(user_id BIGINT,date DATE)","personal_run_record(user_id BIGINT,distance_km DECIMAL(7,2))"))
            db.execute("CREATE TABLE "+ddl);
        var migration=new ResourceDatabasePopulator(new FileSystemResource("deploy/sql/automatic-badge-grant.mysql.sql"));
        migration.execute(ds); migration.execute(ds);
        var off=new BadgeStorage(db,false,true);
        var on=new BadgeStorage(db,true,true);
        var paused=new AutomaticBadges(db,mapper,off);
        var engine=new AutomaticBadges(db,mapper,on);
        var env=new MockEnvironment();
        var ranks=new RankHonors(db,env,LocalDate.of(2026,3,2),on);
        var pausedRanks=new RankHonors(db,env,LocalDate.of(2026,3,2),off);
        tx.executeWithoutResult(ignored->{
            for(int i=100;i<=121;i++)db.update("INSERT INTO users(user_id,status) VALUES(?,?)",i,i==121?"INACTIVE":"ACTIVE");
            for(int i=0;i<100;i++){
                var d=LocalDate.of(2024,1,6).plusWeeks(i);
                db.update("INSERT INTO post VALUES(?,100,?,?,'ACTIVE','CLOSED')",i,List.of("REGULAR","FLASH","TRAINING","EVENT").get(i%4),d);
                db.update("INSERT INTO participant VALUES(?,100,'A','ATTENDED'),(?,101,'A','ATTENDED')",i,i);
                db.update("INSERT INTO pacer VALUES(?,100,'A','10')",i);
                db.update("INSERT INTO run_recruitment_group VALUES(?,'A',10)",i);
            }
            // A matching legacy group is evidence only when every pacer agrees on a numeric distance.
            db.update("INSERT INTO post VALUES(105,100,'FLASH','2025-01-01','ACTIVE','CLOSED')");
            db.update("INSERT INTO post VALUES(106,100,'FLASH','2025-01-01','ACTIVE','CLOSED')");
            db.update("INSERT INTO pacer VALUES(105,101,'A','10 km'),(105,102,'A','10.0'),(106,101,'A','30'),(106,102,'A','15'),(106,103,'B','50')");
            db.update("INSERT INTO participant VALUES(105,119,'A','ATTENDED'),(106,119,'A','ATTENDED'),(106,119,NULL,'ATTENDED')");
            // Corrupt historical duplicate must not count the same outing twice, even across groups.
            db.update("INSERT INTO participant VALUES(0,101,'B','ATTENDED')");
            db.update("INSERT INTO run_recruitment_group VALUES(0,'B',9)");
            db.update("INSERT INTO personal_run_record VALUES(100,1000),(121,10)");
            db.update("INSERT INTO badge_record_peak(user_id,personal_km) VALUES(100,1000)");
            db.update("DELETE FROM personal_run_record WHERE user_id=100");
            off.rememberCertificate(100);
            for(int i=0;i<250;i++)
                db.update("INSERT INTO user_point VALUES(100,1,'ADD_ATTENDANCE',?)",LocalDate.of(2024,1,1).plusDays(i));
            for(int i=100;i<120;i++)db.update("INSERT INTO user_point VALUES(?,?,'ADD_ATTENDANCE','2025-10-15')",i,i==100?1000:1);
            paused.reconcile(); pausedRanks.settle();
        });
        // Compare the member-scoped calculation with the full award calculation on the same snapshot.
        String allVisits = new ClassPathResource("badges/verified-visits.sql")
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8).replace("__MEMBER_FILTER__", "");
        tx.executeWithoutResult(status -> {
            db.update("INSERT INTO pacer VALUES(105,104,'A','invalid'),(106,105,'A','')");
            db.update("INSERT INTO participant VALUES(105,118,'A','ATTENDED'),(0,118,'A','PENDING')");
            db.update("INSERT INTO post VALUES(107,100,'FLASH','2025-01-01','ACTIVE','NOW')");
            db.update("INSERT INTO participant VALUES(107,118,'A','ATTENDED')");
            db.update("INSERT INTO pacer VALUES(107,100,'A','18')");
            for (long member : List.of(100L, 101L, 118L, 119L, 999L)) {
                var expected = db.queryForObject(allVisits + " SELECT COALESCE(SUM(km),0) FROM visits WHERE user_id=?",
                        java.math.BigDecimal.class, member);
                assertEquals(0, expected.compareTo(engine.verifiedKm(member)), "member " + member);
            }
            status.setRollbackOnly();
        });
        var actor = org.mockito.Mockito.mock(RIKU.server.security.AuthMember.class);
        org.mockito.Mockito.when(actor.getId()).thenReturn(100L);
        var progress = new BadgeProgressController(db,on).progress(actor).getResult();
        assertEquals(db.queryForObject("SELECT COUNT(DISTINCT DATE(TIMESTAMPADD(HOUR,9,created_at))) FROM user_point WHERE user_id=100 AND point_type='ADD_ATTENDANCE'", Integer.class), progress.checkins());
        assertEquals(db.queryForObject("SELECT COUNT(DISTINCT date) FROM run_certificate WHERE user_id=100", Integer.class), progress.certificateDays());
        assertEquals(db.queryForObject("SELECT COUNT(*) FROM post p WHERE p.user_id=100 AND p.status='ACTIVE' AND p.post_status='CLOSED' AND EXISTS(SELECT 1 FROM participant a WHERE a.post_id=p.post_id AND a.user_id<>100 AND a.participant_status='ATTENDED')", Integer.class), progress.hosted());
        tx.executeWithoutResult(status -> {
            assertDoesNotThrow(() -> compareMemberMonthAfterCorrections(db));
            status.setRollbackOnly();
        });
        assertTrue(paused.grants(100).isEmpty());
        assertTrue(pausedRanks.forMember(100).isEmpty());
        var activityOnly=new BadgeStorage(db,true,false);
        var firstRelease=new AutomaticBadges(db,mapper,activityOnly);
        var hiddenRanks=new RankHonors(db,env,LocalDate.of(2026,3,2),activityOnly);
        // Member 102 has enough total visits for both platinum tiers, but lacks an event and a winter visit.
        tx.executeWithoutResult(status -> {
            String[] types = {"REGULAR","REGULAR","REGULAR","FLASH","FLASH","FLASH","TRAINING","TRAINING","EVENT","REGULAR"};
            int[] months = {3,3,3,6,6,6,9,9,9,12};
            for (int i=0;i<types.length;i++) {
                db.update("INSERT INTO post VALUES(?,100,?,?,'ACTIVE','CLOSED')",200+i,types[i],LocalDate.of(2025,months[i],1));
                db.update("INSERT INTO participant VALUES(?,102,'A','ATTENDED')",200+i);
            }
            firstRelease.reconcile();
            var before = firstRelease.grants(102).stream().map(CommunityService.Badge::code).toList();
            assertTrue(before.containsAll(List.of("kinds_4","fourSeasons_4")));
            assertFalse(before.contains("kinds_5")); assertFalse(before.contains("fourSeasons_5"));
            db.update("INSERT INTO post VALUES(210,100,'EVENT','2026-01-05','ACTIVE','CLOSED')");
            db.update("INSERT INTO participant VALUES(210,102,'A','ATTENDED')");
            firstRelease.reconcile();
            var after = firstRelease.grants(102).stream().map(CommunityService.Badge::code).toList();
            assertTrue(after.containsAll(List.of("kinds_5","fourSeasons_5")));
            assertFalse(after.contains("kinds_6")); assertFalse(after.contains("fourSeasons_6"));
            status.setRollbackOnly();
        });
        tx.executeWithoutResult(s->{firstRelease.reconcile(); hiddenRanks.settle();});
        assertEquals(1, db.update("DELETE FROM badge_activity_date WHERE user_id=100 AND badge_code='checkins_7'"));
        tx.executeWithoutResult(s -> firstRelease.reconcile());
        assertEquals(LocalDate.of(2024,1,7), db.queryForObject("SELECT achieved_on FROM badge_activity_date WHERE user_id=100 AND badge_code='checkins_7'",LocalDate.class));
        assertEquals(LocalDate.of(2024,1,6), db.queryForObject("SELECT achieved_on FROM badge_activity_date WHERE user_id=100 AND badge_code='CLUB_10'",LocalDate.class));
        assertEquals(LocalDate.of(2024,1,13), db.queryForObject("SELECT achieved_on FROM badge_activity_date WHERE user_id=100 AND badge_code='streak_2'",LocalDate.class));
        assertNull(db.queryForObject("SELECT achieved_on FROM badge_activity_date WHERE user_id=100 AND badge_code='certificateDays_1'",LocalDate.class));
        assertEquals(db.queryForObject("SELECT COUNT(*) FROM automatic_badge_grant",Integer.class),db.queryForObject("SELECT COUNT(*) FROM badge_activity_date",Integer.class));
        assertEquals(72,firstRelease.grants(100).size());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM automatic_badge_grant WHERE badge_code LIKE 'monthlyRank%'",Integer.class));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM rank_honor_period",Integer.class));
        tx.executeWithoutResult(s->{engine.reconcile(); ranks.settle();});
        var expected=new HashSet<String>();
        for(var family:mapper.readTree(new ClassPathResource("badges/series.json").getInputStream())){
            if (family.path("id").asText().equals("personalKm")) continue;
            for(var goal:family.has("codeLevels") ? family.get("codeLevels") : family.get("levels"))expected.add(family.path("prefix").asText(family.path("id").asText())+"_"+goal.asInt());
        }
        assertEquals(75,expected.size());
        assertEquals(expected,new HashSet<>(paused.grants(100).stream().map(CommunityService.Badge::code).toList()));
        assertEquals(10,engine.verifiedKm(119).intValueExact());
        assertTrue(paused.grants(119).stream().anyMatch(b->b.code().equals("CLUB_10")));
        assertTrue(paused.grants(120).isEmpty());
        assertTrue(paused.grants(121).isEmpty());
        assertEquals(72,firstRelease.grants(100).size());
        assertTrue(hiddenRanks.forMember(100).isEmpty());
        assertTrue(hiddenRanks.issuedForMember(100).isEmpty());
        var medals=pausedRanks.forMember(100);
        var ownHistory=new BadgeHistoryController(db,off,org.mockito.Mockito.mock(BadgeAwardRepository.class));
        var allDates=ownHistory.mine(actor).getResult();
        assertEquals(expected,allDates.keySet(), "Every issued tier must have an issuance date");
        assertTrue(allDates.values().stream().allMatch(date->date.issuedOn()!=null));
        for (var entry : allDates.entrySet()) {
            if (entry.getKey().startsWith("monthlyRank_") || entry.getKey().equals("certificateDays_1")) continue;
            assertNotNull(entry.getValue().activityOn(), "Missing activity date for "+entry.getKey());
            assertFalse(entry.getValue().activityOn().isAfter(entry.getValue().issuedOn()), entry.getKey());
        }
        var emptyActor=org.mockito.Mockito.mock(RIKU.server.security.AuthMember.class);
        org.mockito.Mockito.when(emptyActor.getId()).thenReturn(120L);
        assertTrue(ownHistory.mine(emptyActor).getResult().isEmpty(), "Dates must be scoped to the authenticated member");
        var privateStamp=allDates.get("CLUB_10");
        assertEquals(LocalDate.of(2024,1,6),privateStamp.activityOn());
        assertFalse(privateStamp.issuedOn().isBefore(privateStamp.activityOn()));
        // IDs survive threshold changes and remain usable in previously saved showcases.
        for (int[] tier : new int[][]{{300,200},{500,400},{1000,600}}) {
            String code="CLUB_"+tier[0];
            assertEquals(LocalDate.of(2024,1,6).plusWeeks(tier[1]/10-1), allDates.get(code).activityOn());
            assertTrue(engine.clubBadgesAt(java.math.BigDecimal.valueOf(tier[1])).stream().anyMatch(b->b.code().equals(code)));
            assertFalse(engine.clubBadgesAt(java.math.BigDecimal.valueOf(tier[1]).subtract(new java.math.BigDecimal("0.01"))).stream().anyMatch(b->b.code().equals(code)));
        }
        assertEquals(medals.size(),pausedRanks.own(100).size());
        assertTrue(pausedRanks.own(100).stream().allMatch(m->m.issuedOn()!=null));
        assertEquals("첫 기록증",paused.grants(100).stream().filter(b->b.code().equals("certificateDays_1")).findFirst().orElseThrow().name());
        assertTrue(medals.stream().anyMatch(m->m.kind().equals("MONTH") && m.place()==1));
        assertTrue(medals.stream().anyMatch(m->m.kind().equals("SEMESTER") && m.place()==1));
        var members=org.mockito.Mockito.mock(RIKU.server.domains.user.repository.UserRepository.class);
        var user=RIKU.server.domains.user.entity.User.create("private-id","hash","공개 이름","private school","private major","private phone");
        user.updateStatus(RIKU.server.global.entity.BaseStatus.ACTIVE);
        org.mockito.Mockito.when(members.findById(100L)).thenReturn(java.util.Optional.of(user));
        var community=new CommunityService(members,null,null,null,null,null,pausedRanks,paused,off);
        var preview=community.badgePreview(100L);
        assertEquals(List.of("visits_50","CLUB_1000","REGULAR_25"),preview.badges().stream().map(CommunityService.Badge::code).toList());
        assertEquals(medals.size(),preview.medalCount());
        assertEquals(medals.stream().limit(3).toList(),preview.medals());
        var profile=community.profile(100L);
        assertEquals("공개 이름",profile.name()); assertEquals(paused.grants(100),profile.badges()); assertEquals(medals,profile.medals());
        user.updateStatus(RIKU.server.global.entity.BaseStatus.INACTIVE);
        assertEquals(404,assertThrows(org.springframework.web.server.ResponseStatusException.class,()->community.profile(100L)).getStatusCode().value());
        var stamp=db.queryForObject("SELECT MIN(granted_at) FROM automatic_badge_grant WHERE user_id=100",java.sql.Timestamp.class);
        db.update("UPDATE users SET status='ACTIVE' WHERE user_id=121");
        db.update("INSERT INTO run_certificate VALUES(121,'2025-01-05')");
        paused.reconcile(); assertTrue(paused.grants(121).isEmpty());
        // Simulate a transaction failure after all inserts; retry from two workers.
        tx.executeWithoutResult(s -> engine.markChanged(new BadgeMembersChanged(java.util.Set.of(121L))));
        tx.executeWithoutResult(s->{engine.reconcileChanges();s.setRollbackOnly();});
        assertTrue(paused.grants(121).isEmpty());
        Runnable run=()->tx.executeWithoutResult(s->engine.reconcileChanges());
        CompletableFuture.allOf(CompletableFuture.runAsync(run),CompletableFuture.runAsync(run)).join();
        assertEquals(List.of("certificateDays_1"),paused.grants(121).stream().map(CommunityService.Badge::code).toList());
        assertEquals(stamp,db.queryForObject("SELECT MIN(granted_at) FROM automatic_badge_grant WHERE user_id=100",java.sql.Timestamp.class));
        assertEquals(allDates,ownHistory.mine(actor).getResult(), "Retries must preserve existing acquisition dates");
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM automatic_badge_grant WHERE user_id=120",Integer.class));
        // A previously undersized month can qualify on a late import; an already-issued podium is immutable.
        for(int i=100;i<120;i++)db.update("INSERT INTO user_point VALUES(?,?,'ADD_ATTENDANCE','2025-09-10')",i,i==100?500:1);
        tx.executeWithoutResult(s->ranks.settle());
        assertTrue(pausedRanks.forMember(100).stream().anyMatch(m->m.kind().equals("MONTH") && m.start().equals(LocalDate.of(2025,9,1))));
        assertTrue(pausedRanks.forMember(100).containsAll(medals));
        // A configured start observed during OFF survives later rollovers even if absent from the static file.
        new RankHonors(db,env,LocalDate.of(2026,4,1),off);
        var nextTerm=new RankHonors(db,env,LocalDate.of(2026,7,1),on);
        assertTrue(nextTerm.closedPeriods(LocalDate.of(2026,7,1)).contains(
                new RankHonors.Period("SEMESTER",LocalDate.of(2026,4,1),LocalDate.of(2026,7,1))));
        // Production retained the obsolete points-season date one day after the official start.
        var autumn = new RankHonors(db,env,LocalDate.of(2026,9,1),on);
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM badge_semester_start WHERE starts_on='2026-09-01'",Integer.class));
        db.update("INSERT INTO badge_semester_start VALUES ('2026-09-01')");
        tx.executeWithoutResult(s -> autumn.settleClosedPeriods(LocalDate.of(2026,11,7)));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM rank_honor_period WHERE kind='SEMESTER' AND starts_on='2026-08-31'",Integer.class));
        var spring = new RankHonors(db,env,LocalDate.of(2027,3,2),on);
        assertTrue(spring.closedPeriods(LocalDate.of(2027,3,2)).contains(
                new RankHonors.Period("SEMESTER",LocalDate.of(2026,8,31),LocalDate.of(2026,12,16))));
        var close=LocalDate.of(2026,12,16);
        tx.executeWithoutResult(s->autumn.settleClosedPeriods(close.minusDays(1)));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM rank_honor_period WHERE kind='SEMESTER' AND starts_on='2026-08-31'",Integer.class));
        db.update("INSERT INTO user_point VALUES(100,1000,'ADD_ATTENDANCE','2026-12-15 14:59:59'),(119,10000,'ADD_ATTENDANCE','2026-12-15 15:00:00')");
        var closingWinners=autumn.podium(new RankHonors.Period("SEMESTER",LocalDate.of(2026,8,31),close));
        assertTrue(closingWinners.contains(new RankHonors.Winner(100,1)));
        Runnable settle=()->tx.executeWithoutResult(s->autumn.settleClosedPeriods(close));
        CompletableFuture.allOf(CompletableFuture.runAsync(settle),CompletableFuture.runAsync(settle)).join();
        assertEquals(closingWinners,db.query("SELECT user_id,place_no FROM rank_honor WHERE kind='SEMESTER' AND starts_on='2026-08-31' ORDER BY place_no,user_id",(rs,n)->new RankHonors.Winner(rs.getLong(1),rs.getInt(2))));
        assertEquals(close,db.queryForObject("SELECT ends_before FROM rank_honor_period WHERE kind='SEMESTER' AND starts_on='2026-08-31'",java.sql.Date.class).toLocalDate());
        var snapshot = new SemesterScores(db,on,java.time.Clock.fixed(close.atStartOfDay().toInstant(java.time.ZoneOffset.UTC),java.time.ZoneOffset.UTC));
        var startUtc=LocalDate.of(2026,8,31).atStartOfDay().minusHours(9);
        var endUtc=close.atStartOfDay().minusHours(9);
        assertTrue(snapshot.read(LocalDate.of(2026,12,1).atStartOfDay().minusHours(9),
                LocalDate.of(2027,1,1).atStartOfDay().minusHours(9)).isEmpty());
        int original = snapshot.points(100,startUtc,endUtc).orElseThrow();
        db.update("INSERT INTO user_point VALUES(100,-500,'REMOVE','2026-12-15 14:00:00')");
        tx.executeWithoutResult(s -> autumn.settleClosedPeriods(close));
        assertEquals(original,snapshot.points(100,startUtc,endUtc).orElseThrow());
        assertEquals(1,db.queryForObject("SELECT place_no FROM rank_honor WHERE kind='SEMESTER' AND starts_on='2026-08-31' AND user_id=100",Integer.class));
        assertTrue(snapshot.read(startUtc,endUtc).stream().anyMatch(row -> row.userId()==100 && row.points()==original));
        // The production initializer must upgrade an existing archive and remain safe on restart.
        var archive = new ResourceDatabasePopulator(new ClassPathResource("db/member-archive.sql"));
        db.execute("ALTER TABLE run_certificate ADD COLUMN image MEDIUMBLOB");
        db.update("UPDATE run_certificate SET image=REPEAT('x',1024)");
        archive.execute(ds);
        assertEquals(1024,db.queryForObject("SELECT size_bytes FROM run_certificate WHERE user_id=121",Integer.class));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM run_certificate WHERE user_id=121 AND distance_km IS NULL",Integer.class));
        db.update("UPDATE run_certificate SET distance_km=5.25 WHERE user_id=121");
        archive.execute(ds);
        assertEquals(5.25, db.queryForObject("SELECT distance_km FROM run_certificate WHERE user_id=121",Double.class));
        var imageFit = new ResourceDatabasePopulator(new ClassPathResource("db/regular-run-image-fit.sql"));
        imageFit.execute(ds);
        assertEquals(0, db.queryForObject("SELECT COUNT(show_full_image) FROM post", Integer.class));
        assertEquals(1, db.update("UPDATE post SET show_full_image=TRUE WHERE post_id=105"));
        imageFit.execute(ds);
        assertEquals(true, db.queryForObject("SELECT show_full_image FROM post WHERE post_id=105", Boolean.class));
        var renewal = new ResourceDatabasePopulator(new ClassPathResource("db/semester-renewal.sql"));
        renewal.execute(ds);
        String confirm = "INSERT INTO semester_renewal(term,member_id,confirmed_by,confirmed_at) VALUES(?,100,101,NOW())";
        db.update(confirm, "2027-1");
        renewal.execute(ds);
        assertThrows(org.springframework.dao.DuplicateKeyException.class, () -> db.update(confirm, "2027-1"));
        assertEquals(1, db.update(confirm, "2027-2"));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM badge_dirty_member", Integer.class));
        // Keep the deliberate duplicate attendance fixture. A release must refuse it until reconciled.
        db.execute("ALTER TABLE users ADD COLUMN phone VARCHAR(255)");
        new ResourceDatabasePopulator(new ClassPathResource("db/password-inquiry.sql")).execute(ds);
        new ResourceDatabasePopulator(new ClassPathResource("db/regular-run-records.sql")).execute(ds);
        // Simulate a process stop between ADD COLUMN and the first policy backfill.
        db.execute("ALTER TABLE users MODIFY COLUMN ranking_tab_hidden BOOLEAN NULL");
        db.update("INSERT INTO users(user_id,status) VALUES(231,'ACTIVE')");
        var release = new ResourceDatabasePopulator(new ClassPathResource("db/release-integrity.sql"));
        assertThrows(org.springframework.jdbc.datasource.init.ScriptStatementFailedException.class, () -> release.execute(ds));
        db.execute("RENAME TABLE participant TO participant_badge_fixture");
        db.execute("CREATE TABLE participant LIKE participant_badge_fixture");
        db.update("INSERT INTO participant SELECT post_id,user_id,MIN(participant_group),MIN(participant_status) FROM participant_badge_fixture GROUP BY post_id,user_id");
        release.execute(ds);
        assertEquals(true, db.queryForObject("SELECT ranking_tab_hidden FROM users WHERE user_id=231", Boolean.class));
        db.update("UPDATE users SET ranking_tab_hidden=FALSE WHERE user_id=231");
        release.execute(ds);
        assertEquals(false, db.queryForObject("SELECT ranking_tab_hidden FROM users WHERE user_id=231", Boolean.class));
        assertThrows(org.springframework.dao.DuplicateKeyException.class,
                () -> db.update("INSERT INTO participant(post_id,user_id) VALUES(0,101)"));
        assertThrows(org.springframework.dao.DuplicateKeyException.class, () -> db.update("INSERT INTO pacer(post_id,user_id) VALUES(0,100)"));
        db.update("UPDATE users SET phone='010-1234-5678' WHERE user_id=100");
        assertThrows(org.springframework.dao.DuplicateKeyException.class,
                () -> db.update("UPDATE users SET phone='01012345678' WHERE user_id=101"));
        for (String query : List.of(
                "SELECT point FROM user_point WHERE user_id=100 AND point_type='ADD_ATTENDANCE' AND created_at='2025-10-15'",
                "SELECT user_id,SUM(point) FROM user_point WHERE created_at>='2025-10-01' AND created_at<'2025-11-01' GROUP BY user_id")) {
            System.out.println("RELEASE_INDEX_PLAN " + db.queryForObject("EXPLAIN ANALYZE " + query, String.class));
        }
        var plan = db.queryForMap("EXPLAIN SELECT point FROM user_point WHERE user_id=100 AND point_type='ADD_ATTENDANCE' AND created_at='2025-10-15'");
        assertTrue(plan.get("possible_keys").toString().contains("ix_point_daily"));
        db.update("INSERT INTO user_point(user_id,attendance_day) VALUES(100,'2026-12-02')");
        assertThrows(org.springframework.dao.DuplicateKeyException.class,
                () -> db.update("INSERT INTO user_point(user_id,attendance_day) VALUES(100,'2026-12-02')"));
        db.execute("ALTER TABLE user_point ADD COLUMN point_id BIGINT AUTO_INCREMENT UNIQUE, ADD COLUMN post_id BIGINT");
        db.update("INSERT INTO user_point(user_id,point,point_type,created_at,post_id) VALUES(100,5,'ADD_FLASH_JOIN','2025-02-01',105)");
        try (var connection = ds.getConnection()) {
            connection.createStatement().execute("SET @first_point_id=1, @last_point_id=100000");
            var repair = new ResourceDatabasePopulator(new FileSystemResource("deploy/sql/repair-run-point-period.mysql.sql"));
            repair.populate(connection);
            repair.populate(connection);
        }
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM run_point_period_repair WHERE original_created_at='2025-02-01' AND run_at='2025-01-01'", Integer.class));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM user_point WHERE post_id=105 AND created_at='2025-01-01'", Integer.class));
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            for (int id=10000;id<10020;id++) {
                db.update("INSERT INTO users(user_id,status) VALUES(?,'ACTIVE')",id);
                for (String date:List.of("2026-12-10","2027-01-10"))
                    db.update("INSERT INTO user_point(user_id,point,created_at) VALUES(?,?,?)",id,1000000-id,date);
            }
            for (int id:List.of(231,331,412)) {
                db.update("INSERT INTO users(user_id,status) VALUES(?,'ACTIVE') ON DUPLICATE KEY UPDATE status='ACTIVE'",id);
                for (String date:List.of("2026-12-10","2027-01-10"))
                    db.update("INSERT INTO user_point(user_id,point,created_at) VALUES(?,?,?)",id,2000000+id,date);
            }
            var decemberWinners=List.of(new RankHonors.Winner(10000,1),new RankHonors.Winner(10001,2),new RankHonors.Winner(10002,3));
            assertEquals(decemberWinners,ranks.podium(new RankHonors.Period("MONTH",LocalDate.of(2026,12,1),LocalDate.of(2027,1,1))));
            assertEquals(decemberWinners,ranks.podium(new RankHonors.Period("SEMESTER",LocalDate.of(2026,8,31),LocalDate.of(2026,12,16))));
            assertEquals(List.of(new RankHonors.Winner(412,1),new RankHonors.Winner(331,2),new RankHonors.Winner(231,3)),
                    ranks.podium(new RankHonors.Period("MONTH",LocalDate.of(2027,1,1),LocalDate.of(2027,2,1))));
        });
    }

    private void compareMemberMonthAfterCorrections(JdbcTemplate db) throws Exception {
        String oldSql = "SELECT MIN(best_rank) FROM (" + new ClassPathResource("badges/monthly-ranks.sql")
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8).replace("__MONTH_KEY__", "?")
                + ") ranks WHERE user_id=?";
        String memberSql = new ClassPathResource("badges/member-monthly-rank.sql")
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        // January through June 2023 KST. Only June has points for the test member.
        var cutoff = java.time.LocalDateTime.of(2023, 6, 30, 15, 0);
        for (int i = 900; i <= 920; i++) db.update("INSERT INTO users(user_id,status) VALUES (?,'ACTIVE')", i);
        for (int month = 1; month <= 6; month++) {
            for (int i = 901; i <= 920; i++) {
                db.update("INSERT INTO user_point VALUES(?,10,'TEST',?)", i, LocalDate.of(2023,month,2));
            }
        }
        db.update("INSERT INTO user_point VALUES(900,10,'TEST','2023-05-31 15:00:00')," +
                "(900,999,'TEST','2023-06-30 15:00:00'),(901,1,'BONUS','2023-06-01')");
        java.util.function.Consumer<Integer> check = expected -> {
            assertEquals(expected, db.queryForObject(oldSql, Integer.class, 202307, 900));
            assertEquals(expected, db.queryForObject(memberSql, Integer.class, cutoff, 900));
        };
        check.accept(2);
        // Use one transaction/connection to measure actual MySQL handler reads, including temp tables.
        for (int member : List.of(900, 901)) {
            for (String sql : List.of(oldSql, memberSql)) {
                boolean legacy = sql.equals(oldSql);
                Object[] params = legacy ? new Object[]{202307,member} : new Object[]{cutoff,member};
                long before = handlerReads(db);
                Integer rank = db.queryForObject(sql, Integer.class, params);
                System.out.printf("MONTH_IO %s member=%d rank=%d handlerReads=%d%n",
                        legacy ? "old" : "new", member, rank, handlerReads(db) - before);
                System.out.println("MONTH_PLAN_" + (legacy ? "OLD" : "NEW") + "_" + member + " "
                        + db.queryForObject("EXPLAIN ANALYZE " + sql, String.class, params));
            }
        }
        db.update("DELETE FROM user_point WHERE user_id=901 AND point_type='BONUS'");
        check.accept(1); // tie for first
        db.update("UPDATE user_point SET point=-1 WHERE user_id=900 AND created_at='2023-05-31 15:00:00'");
        check.accept(null);
        db.update("UPDATE user_point SET point=9 WHERE user_id=900 AND created_at='2023-05-31 15:00:00'");
        check.accept(21);
        db.update("UPDATE users SET status='INACTIVE' WHERE user_id IN (919,920)");
        check.accept(null); // only 19 eligible competitors
        db.update("UPDATE users SET status='ACTIVE' WHERE user_id=919");
        check.accept(20);
        db.update("UPDATE users SET status='INACTIVE' WHERE user_id=900");
        check.accept(null);
    }
    private long handlerReads(JdbcTemplate db) {
        return db.query("SHOW SESSION STATUS LIKE 'Handler_read_%'", rs -> {
            long total = 0;
            while (rs.next()) total += rs.getLong(2);
            return total;
        });
    }
}
