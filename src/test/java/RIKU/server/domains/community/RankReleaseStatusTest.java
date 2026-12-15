package RIKU.server.domains.community;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RankReleaseStatusTest {
    @Test void gateReadsTheActualSettledLedgerWithoutMemberDetails() {
        var db=new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:release_gate;MODE=MySQL;DB_CLOSE_DELAY=-1","sa",""));
        db.execute("CREATE TABLE rank_honor_period(kind varchar(12),starts_on date,ends_before date,settled boolean)");
        db.execute("CREATE TABLE rank_honor(kind varchar(12),starts_on date,user_id bigint)");
        var storage=mock(BadgeStorage.class); when(storage.hasRanks()).thenReturn(true);
        var gate=new RankReleaseStatus(db,storage);
        assertFalse(gate.status().getBody().settled());
        db.execute("INSERT INTO rank_honor_period VALUES('SEMESTER','2026-08-31','2026-12-16',FALSE)");
        db.execute("INSERT INTO rank_honor VALUES('SEMESTER','2026-08-31',100),('SEMESTER','2026-08-31',101)");
        assertFalse(gate.status().getBody().settled());
        db.execute("UPDATE rank_honor_period SET settled=TRUE");
        gate.settled(new SemesterReleased());
        assertTrue(gate.status().getBody().settled());
        assertEquals(2,gate.status().getBody().issuedCount());
        assertEquals("2026-12-16",gate.status().getBody().endsBefore().toString());
    }
}
