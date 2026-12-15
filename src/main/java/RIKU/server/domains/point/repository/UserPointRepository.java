package RIKU.server.domains.point.repository;

import RIKU.server.domains.run.post.entity.Post;
import RIKU.server.domains.point.entity.PointType;
import RIKU.server.domains.user.entity.User;
import RIKU.server.domains.point.entity.UserPoint;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import RIKU.server.domains.point.ranking.RankingTotal;

@Repository
public interface UserPointRepository extends JpaRepository<UserPoint, Long> {
    List<UserPoint> findByPostIdAndUserIdIn(Long postId, List<Long> userIds);

    @Query("select new RIKU.server.domains.point.ranking.RankingTotal(up.user.id, sum(up.point)) " +
            "from UserPoint up where up.createdAt >= :start group by up.user.id")
    List<RankingTotal> sumByUserSince(@Param("start") LocalDateTime start);

    @Query("select new RIKU.server.domains.point.ranking.RankingTotal(up.user.id, sum(up.point)) " +
            "from UserPoint up where up.createdAt >= :start and up.createdAt < :end group by up.user.id")
    List<RankingTotal> sumByUserInPeriod(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Query("select new RIKU.server.domains.point.ranking.RankingTotal(up.user.id, sum(up.point)) " +
            "from UserPoint up where up.createdAt >= :start and up.createdAt < :end " +
            "and up.pointType in :types group by up.user.id")
    List<RankingTotal> sumByUserInEvent(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end,
                                      @Param("types") Set<PointType> types);
    // 유저 출석 내역 중복 확인
    boolean existsByUserAndPointTypeAndCreatedAtBetween(User user, PointType pointType, LocalDateTime start, LocalDateTime end);

    // 포인트 리스트 조회
    record ActivityRow(LocalDateTime createdAt, PointType type, String description, String title, int point) {}

    @Query("""
            select new RIKU.server.domains.point.repository.UserPointRepository$ActivityRow(
                up.createdAt,up.pointType,up.description,p.title,up.point)
            from UserPoint up left join up.post p
            where up.user=:user and up.createdAt>=:start and (:endUtc is null or up.createdAt<:endUtc)
            order by up.createdAt desc,up.id desc
            """)
    List<ActivityRow> activity(@Param("user") User user, @Param("start") LocalDateTime start,
                               @Param("endUtc") LocalDateTime endUtc);

    @Query("select coalesce(sum(up.point),0) from UserPoint up where up.user=:user and up.createdAt>=:start and up.createdAt<:endUtc")
    int sumInPeriod(@Param("user") User user, @Param("start") LocalDateTime start, @Param("endUtc") LocalDateTime endUtc);

    // 유저 포인트 총합
    @Query("SELECT COALESCE(SUM(up.point), 0) " +
            "FROM UserPoint up " +
            "WHERE up.user = :user " +
            "AND up.createdAt >= :fromUtc")
    int sumPointsByUserSince(@Param("user") User user, @Param("fromUtc") LocalDateTime fromUtc);

    // 해당 월 출석 현황 리스트 조회
    @Query("SELECT up.createdAt FROM UserPoint  up " +
            "WHERE up.user = :user " +
            "AND up.pointType = :pointType " +
            "AND up.createdAt >= :start AND up.createdAt < :end ORDER BY up.createdAt")
    List<LocalDateTime> findAttendanceDatesInMonth(@Param("user") User user,
                                                   @Param("pointType") PointType pointType,
                                                   @Param("start") LocalDateTime start,
                                                   @Param("end") LocalDateTime end);

    // 기간별 유저 포인트 조회
    List<UserPoint> findByUserAndCreatedAtBetween(User user, LocalDateTime start, LocalDateTime end);

    List<UserPoint> deleteByPost(Post post);

    boolean existsByUserIdAndPostId(Long userId, Long postId);

    List<UserPoint> deleteByUserIdAndPostId(Long userId, Long postId);
}
