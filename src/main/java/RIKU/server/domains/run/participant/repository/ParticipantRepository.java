package RIKU.server.domains.run.participant.repository;

import RIKU.server.domains.run.post.entity.Post;
import RIKU.server.domains.run.recruitment.GroupOccupancy;
import RIKU.server.domains.run.participant.entity.Participant;
import RIKU.server.domains.run.participant.entity.ParticipantStatus;
import RIKU.server.domains.user.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface ParticipantRepository extends JpaRepository<Participant, Long> {
    boolean existsByPostAndParticipantStatusAndUserIdNot(Post post, ParticipantStatus status, Long userId);

    @EntityGraph(attributePaths = "post")
    @Query("select p from Participant p where p.user.id=:userId and p.participantStatus=:attendance and p.post.postStatus=:closed and p.post.status=:active")
    List<Participant> findAttendedForBadges(@Param("userId") Long userId,@Param("attendance") ParticipantStatus attendance,
            @Param("closed") RIKU.server.domains.run.post.entity.PostStatus closed,@Param("active") RIKU.server.global.entity.BaseStatus active);

    @Query("select new RIKU.server.domains.run.participant.repository.UserParticipationCount(p.user.id, count(p)) " +
            "from Participant p where p.participantStatus = :status and p.post.date >= :fromUtc and (:until is null or p.post.date < :until) group by p.user.id")
    List<UserParticipationCount> countAttendedInPeriod(@Param("status") ParticipantStatus status,
                                                        @Param("fromUtc") LocalDateTime fromUtc,
                                                        @Param("until") LocalDateTime until);

    @Query("select count(p) from Participant p where p.user=:user and p.participantStatus=:status " +
           "and p.post.date>=:start and (:until is null or p.post.date<:until)")
    int countAttendance(@Param("user") User user, @Param("status") ParticipantStatus status,
                        @Param("start") LocalDateTime start, @Param("until") LocalDateTime until);

    List<Participant> findByPostIdAndUserIdIn(Long postId, List<Long> userIds);

    @Query("select p from Participant p where p.post = :post and p.user.status = RIKU.server.global.entity.BaseStatus.ACTIVE and p.user.id in " +
            "(select pacer.user.id from Pacer pacer where pacer.post = :post)")
    List<Participant> findPacerParticipants(@Param("post") Post post);

    // 특정 유저의 해당 게시글 참여 중복 확인
    Boolean existsByPostAndUser(Post post, User user);

    // 특정 게시글에서 특정 유저의 참여 내역 조회
    Optional<Participant> findByPostAndUser(Post post, User user);

    // 특정 게시글에서 특정 유저의 참여 내역 조회
    Optional<Participant> findByPostIdAndUserId(Long postId, Long userId);

    // 특정 게시글의 모든 참여자 리스트 조회
    List<Participant> findByPost(Post post);

    @EntityGraph(attributePaths = "user")
    @Query("select p from Participant p where p.post = :post order by p.id")
    List<Participant> findWithUserByPost(@Param("post") Post post);

    @Query("select new RIKU.server.domains.run.participant.repository.PostParticipantCount(p.post.id, count(p)) " +
            "from Participant p where p.post.id in :postIds group by p.post.id")
    List<PostParticipantCount> countByPostIds(@Param("postIds") List<Long> postIds);

    interface AttendanceRow {
        Long getUserId();
        ParticipantStatus getAttendance();
    }

    @Query("select p.user.id as userId, p.participantStatus as attendance from Participant p where p.post.id = :postId order by p.id")
    List<AttendanceRow> findAttendanceRows(@Param("postId") Long postId);

    @Query(value = """
            select participant_group as name, count(*) as used from participant where post_id = ?1
            group by participant_group, cast(participant_group as binary) order by min(participant_id)
            """, nativeQuery = true)
    List<GroupOccupancy> countOccupiedGroups(Long postId);

    // 특정 postId에 대한 참여자 수 조회
    @Query("SELECT COUNT(p) FROM Participant p WHERE p.post.id = :postId")
    int countByPostId(@Param("postId") Long postId);

    // 특정 유저가 특정 상태로 참여한 횟수 조회
    int countByUserAndParticipantStatusAndPostDateGreaterThanEqual(User user, ParticipantStatus participantStatus, LocalDateTime fromUtc);

    // 특정 게시글 페이저 유저 ID 조회
    @Query("SELECT p.user.id FROM Pacer p WHERE p.post = :post")
    List<Long> findPacerUserIdsByPost(@Param("post") Post post);

    void deleteByPost(Post post);
}
