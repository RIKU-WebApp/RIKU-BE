package RIKU.server.domains.community;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RankHonorEligibilityTest {
    private final JdbcTemplate db = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:h2:mem:eligibility_"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", ""));

    private RankHonors fixture(int ordinaryMembers) throws Exception {
        db.execute("CREATE TABLE users(user_id bigint primary key,status varchar(20),ranking_excluded boolean default false,ranking_tab_hidden boolean default false)");
        db.execute("CREATE TABLE user_point(user_id bigint,point int,created_at timestamp)");
        for (int i=100;i<100+ordinaryMembers;i++)
            db.update("INSERT INTO users(user_id,status,ranking_tab_hidden) VALUES(?,'ACTIVE',?)",i,i==100);
        for (int id:List.of(231,331,412))
            db.update("INSERT INTO users(user_id,status,ranking_tab_hidden) VALUES(?,'ACTIVE',TRUE)",id);
        db.execute("INSERT INTO users VALUES(6,'ACTIVE',TRUE,FALSE),(999,'INACTIVE',FALSE,FALSE)");
        var storage=mock(BadgeStorage.class);
        return new RankHonors(db,new MockEnvironment(),LocalDate.of(2026,8,31),storage);
    }
    private void scores(String date,int ordinaryMembers) {
        for (int i=100;i<100+ordinaryMembers;i++)
            db.update("INSERT INTO user_point VALUES(?,?,?)",i,i==101?100:200-i,date+" 12:00:00");
        for (int id:List.of(231,331,412,6,999))
            db.update("INSERT INTO user_point VALUES(?,?,?)",id,1000+id,date+" 12:00:00");
    }
    private RankHonors.Period month(int year,int month) {
        var start=LocalDate.of(year,month,1);
        return new RankHonors.Period("MONTH",start,start.plusMonths(1));
    }
    private final List<RankHonors.Winner> visibleWinners=List.of(
            new RankHonors.Winner(100,1),new RankHonors.Winner(101,1),new RankHonors.Winner(102,3));
    private final List<RankHonors.Winner> unrestrictedWinners=List.of(
            new RankHonors.Winner(412,1),new RankHonors.Winner(331,2),new RankHonors.Winner(231,3));

    @Test void autumnMonthsAndSemesterExcludeOnlyApprovedAccountsBeforeRanking() throws Exception {
        var honors=fixture(20);
        for(int month=9;month<=12;month++) {
            scores(LocalDate.of(2026,month,10).toString(),20);
            assertEquals(visibleWinners,honors.podium(month(2026,month)));
        }
        assertEquals(visibleWinners,honors.podium(new RankHonors.Period("SEMESTER",
                LocalDate.of(2026,8,31),LocalDate.of(2026,12,18))));
    }
    @Test void januaryAndOtherSemestersRestoreEligibilityWithoutChangingPastPolicy() throws Exception {
        var honors=fixture(20);
        scores("2026-08-10",20);
        scores("2026-12-10",20);
        scores("2027-01-10",20);
        scores("2027-03-10",20);
        assertEquals(unrestrictedWinners,honors.podium(month(2026,8)));
        assertEquals(visibleWinners,honors.podium(month(2026,12)));
        assertEquals(unrestrictedWinners,honors.podium(month(2027,1)));
        assertEquals(unrestrictedWinners,honors.podium(new RankHonors.Period("SEMESTER",
                LocalDate.of(2026,3,2),LocalDate.of(2026,8,31))));
        assertEquals(unrestrictedWinners,honors.podium(new RankHonors.Period("SEMESTER",
                LocalDate.of(2027,3,2),LocalDate.of(2027,9,1))));
    }
    @Test void excludedAccountsDoNotFillMonthlyMinimumButSemesterStillQualifies() throws Exception {
        var honors=fixture(19);
        scores("2026-12-10",19);
        assertTrue(honors.podium(month(2026,12)).isEmpty());
        assertEquals(visibleWinners,honors.podium(new RankHonors.Period("SEMESTER",
                LocalDate.of(2026,8,31),LocalDate.of(2026,12,18))));
        db.execute("INSERT INTO users(user_id,status) VALUES(119,'ACTIVE')");
        db.execute("INSERT INTO user_point VALUES(119,1,'2026-12-11 12:00:00')");
        assertEquals(visibleWinners,honors.podium(month(2026,12)));
    }
}
