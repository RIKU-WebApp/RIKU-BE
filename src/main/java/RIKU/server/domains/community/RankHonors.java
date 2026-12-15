package RIKU.server.domains.community;

import RIKU.server.security.AuthMember;
import RIKU.server.domains.season.SemesterCalendar;
import RIKU.server.global.response.BaseResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

@Service
public class RankHonors implements org.springframework.context.ApplicationEventPublisherAware {
    private org.springframework.context.ApplicationEventPublisher events;
    @Override public void setApplicationEventPublisher(org.springframework.context.ApplicationEventPublisher events) {
        this.events = events;
    }
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private final JdbcTemplate db;
    private final String podiumSql;
    private final List<LocalDate> terms;
    private final BadgeStorage storage;
    private final boolean preview;
    private final boolean podiumsEnabled;
    private static final LocalDate LAST_RELEASED_TERM = LocalDate.of(2026,8,31);
    // The old points-season setting was September 1. The official term began August 31.
    private static final LocalDate LEGACY_AUTUMN_START = LocalDate.of(2026,9,1);
    // Monthly editions run through February. Semester closing dates come from the calendar.
    private static final LocalDate LAST_RELEASED_MONTH = LocalDate.of(2027,2,1);
    public RankHonors(JdbcTemplate db, Environment env, @Value("${season.start-date}") LocalDate currentStart,
                      BadgeStorage storage) throws IOException {
        this.db=db;
        podiumSql=new ClassPathResource("badges/rank-podium.sql").getContentAsString(StandardCharsets.UTF_8);
        this.storage=storage;
        this.podiumsEnabled=env.getProperty("riku.badges.podiums-enabled",Boolean.class,storage.rankingsEnabled());
        this.preview=env.acceptsProfiles(Profiles.of("preview"));
        var history=new ClassPathResource("badges/semester-starts.txt").getContentAsString(StandardCharsets.UTF_8);
        var starts=new TreeSet<LocalDate>();
        history.lines().filter(s->!s.isBlank()).map(LocalDate::parse).forEach(starts::add);
        if (!currentStart.equals(LEGACY_AUTUMN_START)) starts.add(currentStart);
        if(storage.hasCalendar()) for(var start:starts)db.update("""
            INSERT INTO badge_semester_start(starts_on) VALUES(?)
            ON DUPLICATE KEY UPDATE starts_on=badge_semester_start.starts_on
            """,start);
        terms=storage.hasCalendar()
                ? db.query("SELECT starts_on FROM badge_semester_start WHERE starts_on<>? ORDER BY starts_on",
                        (rs,n)->rs.getDate(1).toLocalDate(),LEGACY_AUTUMN_START)
                : List.copyOf(starts);
    }
    record Period(String kind, LocalDate start, LocalDate endExclusive) {}
    record Winner(long member, int place) {}
    public record Medal(String kind, LocalDate start, LocalDate achievedOn, int place) {}

    // Compare places only within the current and preceding terms. Monthly editions
    // belong to their calendar month (March 2026 is spring, August is still spring).
    private record Window(LocalDate term, LocalDate month) {
        Comparator<Medal> order() {
            return Comparator.comparing((Medal m)->!m.kind().equals("SEMESTER"))
                    .thenComparingInt(m->m.start().isBefore(m.kind().equals("SEMESTER") ? term : month) ? 4 : m.place())
                    .thenComparing(Medal::achievedOn,Comparator.reverseOrder())
                    .thenComparing(Medal::start,Comparator.reverseOrder())
                    .thenComparingInt(Medal::place);
        }
    }
    private Window displayWindow(LocalDate today) {
        var begun=terms.stream().filter(d->!d.isAfter(today)).toList();
        var term=begun.isEmpty() ? terms.get(0) : begun.get(Math.max(0,begun.size()-2));
        var month=term.withDayOfMonth(1);
        if(term.getDayOfMonth()>15)month=month.plusMonths(1);
        return new Window(term,month);
    }

    List<Period> closedPeriods(LocalDate today) {
        return closedPeriods(today, false);
    }
    private List<Period> closedPeriods(LocalDate today, boolean semestersOnly) {
        var periods=new ArrayList<Period>();
        LocalDateTime first=semestersOnly ? null : db.queryForObject("SELECT MIN(created_at) FROM user_point", LocalDateTime.class);
        if(first!=null){
            var month=YearMonth.from(first.plusHours(9));
            while(month.isBefore(YearMonth.from(today)) && !month.isAfter(YearMonth.from(LAST_RELEASED_MONTH))){
                periods.add(new Period("MONTH",month.atDay(1),month.plusMonths(1).atDay(1)));
                month=month.plusMonths(1);
            }
        }
        var calendar=storage.hasCalendar()
                ? db.query("SELECT starts_on FROM badge_semester_start WHERE starts_on<>? ORDER BY starts_on",
                        (rs,n)->rs.getDate(1).toLocalDate(),LEGACY_AUTUMN_START) : terms;
        for(int i=0;i<calendar.size();i++) {
            var start=calendar.get(i);
            var end=SemesterCalendar.endExclusive(start,i+1<calendar.size()?calendar.get(i+1):null);
            if(end!=null && !end.isAfter(today) && !start.isAfter(LAST_RELEASED_TERM))
                periods.add(new Period("SEMESTER",start,end));
        }
        periods.sort(Comparator.comparing(Period::endExclusive).thenComparing(Period::kind));
        return periods;
    }
    // The period row is locked. Both the awards and the final scores derive from this one read.
    private List<Winner> freezeScores(Period p) {
        var scores = db.query("""
                SELECT u.user_id,COALESCE(t.total,0),u.status='ACTIVE' AND u.ranking_excluded=FALSE,u.ranking_tab_hidden
                FROM users u LEFT JOIN (
                  SELECT user_id,SUM(point) total FROM user_point WHERE created_at>=? AND created_at<? GROUP BY user_id
                ) t ON t.user_id=u.user_id
                """, (rs,n) -> new SemesterScores.Score(rs.getLong(1),rs.getLong(2),rs.getBoolean(3),rs.getBoolean(4)),
                utcStart(p.start()), utcStart(p.endExclusive()));
        if (scores.isEmpty()) return List.of();
        db.batchUpdate("""
                INSERT INTO semester_score(starts_on,ends_before,user_id,points,eligible,tab_hidden)
                VALUES (?,?,?,?,?,?)
                """, scores, 250, (ps,row) -> {
            ps.setObject(1,p.start());
            ps.setObject(2,p.endExclusive());
            ps.setLong(3,row.userId());
            ps.setLong(4,row.points());
            ps.setBoolean(5,row.eligible());
            ps.setBoolean(6,row.hidden());
        });
        var winners = db.query("""
                SELECT user_id,place_no FROM (
                    SELECT user_id,RANK() OVER(ORDER BY points DESC) place_no FROM semester_score
                    WHERE starts_on=? AND eligible AND points>0 AND (?=FALSE OR user_id NOT IN (231,331,412))
                ) ranked WHERE place_no<=3 ORDER BY place_no,user_id
                """, (rs,n) -> new Winner(rs.getLong(1),rs.getInt(2)),p.start(),excludesAutumnOrganizers(p));
        if (winners.isEmpty()) db.update("DELETE FROM semester_score WHERE starts_on=?",p.start());
        return winners;
    }

    List<Winner> podium(Period period) {
        return db.query(podiumSql,(rs,n)->new Winner(rs.getLong(1),rs.getInt(2)), utcStart(period.start()),utcStart(period.endExclusive()),
                excludesAutumnOrganizers(period),period.kind().equals("MONTH")?20:1);
    }
    // Eligibility follows the award period, not the day the delayed job executes.
    // Only the three approved accounts are excluded; UI hiding is a separate policy.
    private static boolean excludesAutumnOrganizers(Period period) {
        return period.kind().equals("SEMESTER") && period.start().equals(LocalDate.of(2026,8,31))
                || period.kind().equals("MONTH")
                && !period.start().isBefore(LocalDate.of(2026,9,1))
                && period.start().isBefore(LocalDate.of(2027,1,1));
    }
    private static LocalDateTime utcStart(LocalDate date) {return date.atStartOfDay(SEOUL).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();}

    @Transactional
    public void settle() {
        settleClosedPeriods(LocalDate.now(SEOUL));
    }
    @Transactional
    public void settleSemesters() {
        settleClosedPeriods(LocalDate.now(SEOUL), true);
    }
    void settleClosedPeriods(LocalDate today) {
        settleClosedPeriods(today, false);
    }
    private void settleClosedPeriods(LocalDate today, boolean semestersOnly) {
        if(!storage.enabled() || !podiumsEnabled)return;
        var done=new HashSet<>(db.query("SELECT kind,starts_on FROM rank_honor_period WHERE settled=TRUE",
                (rs,n)->rs.getString(1)+rs.getDate(2)));
        for(var p:closedPeriods(today, semestersOnly)) {
            if(done.contains(p.kind()+p.start()))continue;
            db.update("""
                    INSERT INTO rank_honor_period(kind,starts_on,ends_before,settled) VALUES(?,?,?,FALSE)
                    ON DUPLICATE KEY UPDATE kind=rank_honor_period.kind
                    """,p.kind(),p.start(),p.endExclusive());
            boolean settled=Boolean.TRUE.equals(db.queryForObject("SELECT settled FROM rank_honor_period WHERE kind=? AND starts_on=? FOR UPDATE",Boolean.class,p.kind(),p.start()));
            if(settled)continue;
            // An earlier unsuccessful settlement may have recorded a provisional end.
            // Only unissued periods can be adjusted, under the same row lock.
            db.update("UPDATE rank_honor_period SET ends_before=? WHERE kind=? AND starts_on=?",
                    p.endExclusive(),p.kind(),p.start());
            boolean freeze=p.kind().equals("SEMESTER")
                    && !p.endExclusive().isBefore(SemesterCalendar.AUTUMN_CLOSE);
            var winners=freeze ? freezeScores(p) : podium(p);
            if(winners.isEmpty())continue; // A late import can make an empty/undersized period eligible.
            for(var w:winners)db.update("INSERT INTO rank_honor(kind,starts_on,user_id,place_no) VALUES(?,?,?,?)",p.kind(),p.start(),w.member(),w.place());
            db.update("UPDATE rank_honor_period SET settled=TRUE WHERE kind=? AND starts_on=?",p.kind(),p.start());
            if (freeze && events != null) {
                events.publishEvent(RIKU.server.domains.point.ranking.RankingChanged.members());
                events.publishEvent(new SemesterReleased());
            }
        }
    }
    @Transactional(readOnly=true)
    public List<Medal> forMember(long id) {
        if(!podiumsEnabled)return List.of();
        if(storage.hasRanks())return issuedForMember(id);
        if(!preview)return List.of();
        var medals=new ArrayList<Medal>();
        for(var p:closedPeriods(LocalDate.now(SEOUL)))for(var w:podium(p))if(w.member()==id)
            medals.add(new Medal(p.kind(),p.start(),p.endExclusive().minusDays(1),w.place()));
        medals.sort(displayWindow(LocalDate.now(SEOUL)).order());
        return medals;
    }
    private static final String VISIBLE_HONORS = """
                FROM rank_honor h JOIN rank_honor_period p ON p.kind=h.kind AND p.starts_on=h.starts_on
                WHERE h.user_id=? AND p.settled=TRUE
                AND ((h.kind='MONTH' AND h.starts_on<=?) OR (h.kind='SEMESTER' AND h.starts_on<=?))
                """;

    private Medal readMedal(java.sql.ResultSet row) throws java.sql.SQLException {
        return new Medal(row.getString("kind"), row.getDate("starts_on").toLocalDate(),
                row.getDate("ends_before").toLocalDate().minusDays(1), row.getInt("place_no"));
    }
    private static final String DISPLAY_ORDER = """
            ORDER BY CASE WHEN h.kind='SEMESTER' THEN 0 ELSE 1 END,
            CASE WHEN (h.kind='SEMESTER' AND h.starts_on>=?) OR (h.kind='MONTH' AND h.starts_on>=?)
                 THEN h.place_no ELSE 4 END, p.ends_before DESC,h.starts_on DESC,h.place_no
            """;
    public List<Medal> issuedForMember(long id) {
        if (!podiumsEnabled || !storage.hasRanks()) return List.of();
        var w=displayWindow(LocalDate.now(SEOUL));
        return db.query("SELECT h.kind,h.starts_on,p.ends_before,h.place_no " + VISIBLE_HONORS
                + DISPLAY_ORDER, (rs,n)->readMedal(rs),id,LAST_RELEASED_MONTH,LAST_RELEASED_TERM,w.term(),w.month());
    }
    record OwnMedal(String kind, LocalDate start, LocalDate achievedOn, int place, LocalDate issuedOn) {
        OwnMedal(Medal m, LocalDate issued) {this(m.kind(),m.start(),m.achievedOn(),m.place(),issued);}
    }
    List<OwnMedal> own(long id) {
        if(!podiumsEnabled || !storage.hasRanks()) return forMember(id).stream().map(m->new OwnMedal(m,null)).toList();
        var w=displayWindow(LocalDate.now(SEOUL));
        return db.query("SELECT h.kind,h.starts_on,p.ends_before,h.place_no,UNIX_TIMESTAMP(h.issued_at) AS issued " + VISIBLE_HONORS
                + DISPLAY_ORDER, (rs,n)->new OwnMedal(readMedal(rs),java.time.Instant.ofEpochSecond(rs.getLong("issued"))
                .atZone(SEOUL).toLocalDate()),id,LAST_RELEASED_MONTH,LAST_RELEASED_TERM,w.term(),w.month());
    }
    public record Preview(List<Medal> medals, int total) {}
    Preview previewForMember(long id) {
        return previewForMember(id,LocalDate.now(SEOUL));
    }
    Preview previewForMember(long id, LocalDate today) {
        if (!podiumsEnabled) return new Preview(List.of(),0);
        var w=displayWindow(today);
        if (!storage.hasRanks()) {
            var medals = forMember(id);
            var first = medals.stream().sorted(w.order()).limit(3).toList();
            return new Preview(first,medals.size());
        }
        return db.query("SELECT h.kind,h.starts_on,p.ends_before,h.place_no,COUNT(*) OVER() AS total " + VISIBLE_HONORS
                + DISPLAY_ORDER + " LIMIT 3",
                rs -> {
                    var medals = new ArrayList<Medal>(3);
                    int total = 0;
                    while (rs.next()) {
                        total = rs.getInt("total");
                        medals.add(readMedal(rs));
                    }
                    return new Preview(medals,total);
                }, id,LAST_RELEASED_MONTH,LAST_RELEASED_TERM,w.term(),w.month());
    }
}

@RestController
class RankHonorController {
    private final RankHonors honors;
    RankHonorController(RankHonors honors){this.honors=honors;}
    @GetMapping("/user/activity/rank-honors")
    public BaseResponse<?> mine(@AuthenticationPrincipal AuthMember actor){return new BaseResponse<>(honors.own(actor.getId()));}
}
