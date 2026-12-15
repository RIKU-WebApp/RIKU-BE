package RIKU.server.domains.community;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Opt-in: requires the separate automatic-grant table. Never changes manually awarded badges. */
@Service
public class AutomaticBadges {
    // Metrics implemented by eligibility.sql. Reject catalog edits that would silently issue nothing.
    private static final Set<String> METRICS = Set.of("visits","months","kinds","leads","weekends","streak",
            "REGULAR","FLASH","TRAINING","EVENT","hosted","verifiedKm","personalKm","monthlyRank","checkins","fourSeasons","certificateDays");
    private final JdbcTemplate db;
    private final String snapshot, catalog, memberDistance, history;
    private static final int HISTORY_SCOPE_LIMIT = 100;
    private final String scopedSnapshot, scopedHistory;
    private static final String MISSING_HISTORY = " WHERE NOT EXISTS (SELECT 1 FROM badge_activity_date d WHERE d.user_id=g.user_id AND d.badge_code=g.badge_code)";
    private final NavigableMap<Integer, CommunityService.Badge> clubMilestones = new TreeMap<>();
    private final BadgeStorage storage;
    private final Map<String, CommunityService.Badge> labels = new LinkedHashMap<>();
    private final List<List<String>> previewFamilies = new ArrayList<>();

    public AutomaticBadges(JdbcTemplate db, ObjectMapper mapper, BadgeStorage storage) throws IOException {
        this.db = db;
        this.storage=storage;
        var monthly = new ClassPathResource("badges/monthly-ranks.sql").getContentAsString(StandardCharsets.UTF_8)
                .replace("__MONTH_KEY__", "EXTRACT(YEAR_MONTH FROM TIMESTAMPADD(HOUR,9,UTC_TIMESTAMP()))");
        String visits=new ClassPathResource("badges/verified-visits.sql").getContentAsString(StandardCharsets.UTF_8);
        memberDistance = visits.replace("/*__MEMBER_PACER_SCOPE__*/", """
                AND EXISTS (
                    SELECT 1 FROM participant a JOIN post p ON p.post_id=a.post_id
                    WHERE a.user_id=? AND a.participant_status='ATTENDED'
                      AND p.status='ACTIVE' AND p.post_status='CLOSED'
                      AND a.post_id=legacy.post_id AND a.participant_group=legacy.pacer_group
                )
                """).replace("__MEMBER_FILTER__", "AND a.user_id=?")
                + " SELECT COALESCE(SUM(km),0) FROM visits";
        String eligibility = new ClassPathResource("badges/eligibility.sql").getContentAsString(StandardCharsets.UTF_8)

                .replace("__RECORD_PEAKS__", new ClassPathResource("badges/record-peaks.sql").getContentAsString(StandardCharsets.UTF_8));
        String noRanks = "SELECT NULL AS user_id, NULL AS best_rank WHERE FALSE";
        snapshot = eligibility.replace("__VISITS__", visits.replace("__MEMBER_FILTER__", ""))
                .replace("__MONTHLY_RANKS__", storage.rankingsEnabled() ? monthly : noRanks);
        String memberVisits = visits.replace("__MEMBER_FILTER__", "AND a.user_id IN (:members)")
                .replace("/*__MEMBER_PACER_SCOPE__*/", "AND EXISTS (SELECT 1 FROM participant m WHERE m.post_id=legacy.post_id AND m.user_id IN (:members))");
        scopedSnapshot = memberScope(eligibility.replace("__VISITS__", memberVisits).replace("__MONTHLY_RANKS__", noRanks));
        String definitions = new ClassPathResource("badges/series.json").getContentAsString(StandardCharsets.UTF_8);
        String historyTemplate = new ClassPathResource("badges/achievement-history.sql").getContentAsString(StandardCharsets.UTF_8)
                .replace("__MISSING__", MISSING_HISTORY);
        history = historyTemplate.replace("__VISITS__", visits.replace("__MEMBER_FILTER__", ""));
        scopedHistory = memberScope(historyTemplate.replace("__VISITS__", memberVisits))
                .replace(MISSING_HISTORY, MISSING_HISTORY + " AND g.user_id IN (:members)");
        var families = new HashSet<String>();
        var ordered = new ArrayList<com.fasterxml.jackson.databind.JsonNode>();
        var rules = mapper.createArrayNode();
        mapper.readTree(definitions).forEach(ordered::add);
        ordered.sort(Comparator.comparingInt(family -> family.path("profileOrder").asInt(Integer.MAX_VALUE)));
        for (var f : ordered) {
            String id = f.required("id").asText();
            String prefix = f.path("prefix").asText(id);
            if (!METRICS.contains(id) || !families.add(id) || !prefix.matches("[A-Za-z][A-Za-z0-9]{0,31}"))
                throw new IllegalArgumentException("Unknown or duplicate badge metric: "+id);
            var tiers = f.required("tiers");
            var levels=f.required("levels");
            boolean honor = (id.equals("verifiedKm") || id.equals("personalKm")) && tiers.size()==6 &&
                    tiers.get(5).asText().equals("명예");
            if(tiers.size()<1 || tiers.size()>(honor?6:5) || tiers.size()!=levels.size()) throw new IllegalArgumentException("Invalid tiers: "+id);
            var codeLevels = f.has("codeLevels") ? f.required("codeLevels") : levels;
            if (codeLevels.size()!=levels.size()) throw new IllegalArgumentException("Invalid badge codes: "+id);
            int i=0;
            var codes = new ArrayList<String>();
            for(var target : f.required("levels")) {
                if (!target.isIntegralNumber() || !target.canConvertToInt() || target.asInt() <= (i==0 ? 0 : levels.get(i-1).asInt()))
                    throw new IllegalArgumentException("Invalid threshold: "+id);
                String code=prefix+"_"+codeLevels.get(i).asInt();
                rules.addObject().put("metric",id).put("code",code).put("goal",target.intValue());
                codes.add(code);
                String tier=tiers.get(i++).asText();
                var badge=new CommunityService.Badge(code,f.required("name").asText()+(tiers.size()==1 ? "" : " "+tier),
                        f.required("rule").asText()+" — "+(f.has("conditions") ? f.required("conditions").required(i-1).asText() : target.asText()+f.required("unit").asText()),prefix.equals("PERSONAL")?"PERSONAL":"CLUB");
                if (id.equals("verifiedKm")) clubMilestones.put(target.intValue(),badge);
                if(labels.put(code,badge)!=null) throw new IllegalArgumentException("Duplicate badge "+code);
            }
            if (!id.equals("monthlyRank")) previewFamilies.add(List.copyOf(codes));
        }
        catalog = rules.toString();
    }

    private static String memberScope(String sql) {
        return sql.replace("/* hosted-members */", "AND p.user_id IN (:members)")
                .replace("/* daily-members */", "AND user_id IN (:members)")
                .replace("/* certificate-members */", "WHERE user_id IN (:members)")
                .replace("/* peak-members */", "AND user_id IN (:members)")
                .replace("/* active-members */", "WHERE u.user_id IN (:members)")
                .replace("JSON_TABLE(?,", "JSON_TABLE(:catalog,");
    }

    @org.springframework.transaction.event.TransactionalEventListener(phase=org.springframework.transaction.event.TransactionPhase.BEFORE_COMMIT)
    public void markChanged(BadgeMembersChanged event) {
        if (!storage.enabled() || event.members().isEmpty()) return;
        db.batchUpdate("INSERT INTO badge_dirty_member(user_id) VALUES (?) ON DUPLICATE KEY UPDATE user_id=VALUES(user_id)",
                event.members().stream().sorted().toList(), 250, (ps,id) -> ps.setLong(1,id));
    }

    // Avoid locking gaps between unrelated queued members. Keep selected rows locked through deletion.
    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public void reconcileChanges() {
        if (!storage.enabled()) return;
        db.queryForObject("SELECT job_name FROM badge_job_lock WHERE job_name='catalog' FOR UPDATE", String.class);
        var ids = db.queryForList("SELECT user_id FROM badge_dirty_member ORDER BY user_id LIMIT 100 FOR UPDATE", Long.class);
        if (ids.isEmpty()) return;
        var named = new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(db);
        var params = java.util.Map.of("members", ids, "catalog", catalog);
        var due = named.query("SELECT s.user_id,s.code FROM (" + scopedSnapshot
                + ") s LEFT JOIN automatic_badge_grant g ON g.user_id=s.user_id AND BINARY g.badge_code=BINARY s.code "
                + "WHERE s.status='ACTIVE' AND s.code IS NOT NULL AND g.user_id IS NULL ORDER BY s.user_id,s.code",
                params, (rs,n) -> new Grant(rs.getLong(1), rs.getString(2)));
        persist(due);
        if (!due.isEmpty()) named.update("INSERT INTO badge_activity_date(user_id,badge_code,achieved_on) " + scopedHistory, params);
        named.update("DELETE FROM badge_dirty_member WHERE user_id IN (:members)", params);
    }

    List<CommunityService.Badge> clubBadgesAt(java.math.BigDecimal distance) {
        return clubMilestones.entrySet().stream()
                .filter(entry -> distance.compareTo(java.math.BigDecimal.valueOf(entry.getKey())) >= 0)
                .map(Map.Entry::getValue).toList();
    }

    // The periodic reconciliation also catches late attendance corrections and members who never sign in.
    @Transactional
    public void reconcile() {
        if (!storage.enabled()) return;
        db.queryForObject("SELECT job_name FROM badge_job_lock WHERE job_name='catalog' FOR UPDATE",String.class);
        var due = db.query("""
                SELECT s.user_id,s.code FROM (
                """ + snapshot + """
                ) s LEFT JOIN automatic_badge_grant g ON g.user_id=s.user_id AND BINARY g.badge_code=BINARY s.code
                WHERE s.status='ACTIVE' AND s.code IS NOT NULL AND g.user_id IS NULL ORDER BY s.user_id,s.code
                """, (rs,n)->new Grant(rs.getLong(1),rs.getString(2)), catalog);
        persist(due);
        // Existing grants can lack a history row even when no new badge is due.
        // Scope small repairs, but keep one full pass for bulk imports and initial backfills.
        var missing = db.queryForList("SELECT DISTINCT g.user_id FROM automatic_badge_grant g"
                + MISSING_HISTORY + " LIMIT " + (HISTORY_SCOPE_LIMIT + 1), Long.class);
        if (missing.size() > HISTORY_SCOPE_LIMIT) {
            db.update("INSERT INTO badge_activity_date(user_id,badge_code,achieved_on) " + history, catalog);
        } else if (!missing.isEmpty()) {
            new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(db).update(
                    "INSERT INTO badge_activity_date(user_id,badge_code,achieved_on) " + scopedHistory,
                    Map.of("members", missing, "catalog", catalog));
        }
        if (!due.isEmpty()) org.slf4j.LoggerFactory.getLogger(AutomaticBadges.class).info("Badge reconciliation: processed {} eligible grants", due.size());
    }

    record Grant(long userId,String code) {}

    void persist(List<Grant> due) {
        if(due.isEmpty()) return;
        db.batchUpdate("""
                INSERT INTO automatic_badge_grant(user_id,badge_code,badge_name,badge_rule,badge_source)
                SELECT u.user_id,?,?,?,? FROM users u WHERE u.user_id=? AND u.status='ACTIVE'
                ON DUPLICATE KEY UPDATE badge_code=automatic_badge_grant.badge_code
                """, due,250,(ps,g)->{
            if(!labels.containsKey(g.code())) throw new IllegalArgumentException("Unknown badge "+g.code());
            var label=labels.get(g.code());
            ps.setString(1,g.code()); ps.setString(2,label.name()); ps.setString(3,label.description());
            ps.setString(4,label.source()); ps.setLong(5,g.userId());
        });
    }

    java.math.BigDecimal verifiedKm(long id){
        return db.queryForObject(memberDistance,java.math.BigDecimal.class,id,id);
    }

    List<CommunityService.Badge> grants(long id) {
        if (!storage.installed()) return List.of();
        return db.query("SELECT badge_code,badge_name,badge_rule,badge_source FROM automatic_badge_grant WHERE user_id=?"
                + (storage.rankingsEnabled() ? "" : " AND badge_code NOT IN ('monthlyRank_1','monthlyRank_2','monthlyRank_3')") + " ORDER BY badge_code",
                (rs,n)->labels.getOrDefault(rs.getString(1),new CommunityService.Badge(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4))), id);
    }

    List<CommunityService.Badge> previewGrants(long id, int limit) {
        var remaining = new LinkedHashMap<String, CommunityService.Badge>();
        for (var grant : grants(id)) {
            if (!grant.code().startsWith("monthlyRank_")) remaining.put(grant.code(), grant);
        }
        var result = new ArrayList<CommunityService.Badge>(limit);
        for (var family : previewFamilies) {
            CommunityService.Badge highest = null;
            for (String code : family) {
                var owned = remaining.remove(code);
                if (owned != null) highest = owned;
            }
            if (highest != null) result.add(highest);
            if (result.size() == limit) return result;
        }
        // Retired grants keep their stored artwork fallback and their original display order.
        remaining.values().stream().limit(limit - result.size()).forEach(result::add);
        return result;
    }
}

@Configuration(proxyBeanMethods=false)
@EnableScheduling
@ConditionalOnProperty(name="riku.badges.auto-grant.enabled", havingValue="true")
class AutomaticBadgeSchedule {
    private final AutomaticBadges badges;
    AutomaticBadgeSchedule(AutomaticBadges badges){this.badges=badges;}
    @Scheduled(fixedDelayString="${riku.badges.auto-grant.delay-ms:300000}")
    public void reconcile(){badges.reconcileChanges();}

    @Scheduled(cron="0 10 4 * * *", zone="Asia/Seoul")
    public void reconcileAll(){badges.reconcile();}
}

@Service
@ConditionalOnProperty(name={"riku.badges.auto-grant.enabled","riku.badges.podiums-enabled"}, havingValue="true")
class RankHonorSchedule {
    private final RankHonors honors;
    RankHonorSchedule(RankHonors honors){this.honors=honors;}
    @Scheduled(cron="0 20 4 * * *", zone="Asia/Seoul")
    public void reconcile(){honors.settle();}

    // Settle at Seoul midnight or catch up when a server restarts.
    // Monthly awards keep their existing 04:20 reconciliation schedule.
    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    @Scheduled(cron="0 0 0 * * *", zone="Asia/Seoul")
    public void closeSemesters(){honors.settleSemesters();}

    // A transient database failure at midnight should not defer the reveal until 04:20.
    @Scheduled(cron="10,30 0-2 0 16 12 *", zone="Asia/Seoul")
    public void retryAutumnClose(){
        if (java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).equals(
                RIKU.server.domains.season.SemesterCalendar.AUTUMN_CLOSE)) honors.settleSemesters();
    }
}
