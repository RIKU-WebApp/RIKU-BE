package RIKU.server.domains.run.post.repository;

import RIKU.server.global.entity.BaseStatus;
import RIKU.server.domains.run.post.entity.Post;
import RIKU.server.domains.run.post.entity.PostType;
import RIKU.server.domains.run.post.entity.PostStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface PostRepository extends JpaRepository<Post, Long> {
    interface MediaVersion { Long getId(); LocalDateTime getStamp(); }

    @Query("select p.id as id, p.updatedAt as stamp from Post p where p.id=:id and p.postCreator.id=:creator and p.postStatus=:status and p.postType=:type")
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    Optional<MediaVersion> editableVersion(Long id, Long creator, PostStatus status, PostType type);

    record SharePreview(String title, LocalDateTime date, String location, String postImageUrl) {}

    Optional<SharePreview> findSharePreviewByIdAndPostTypeAndStatusAndPostStatusNot(
            Long id, PostType postType, BaseStatus status, PostStatus excludedStatus);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Post p where p.id = :id")
    Optional<Post> findForUpdate(@Param("id") Long id);

    @Query("select new RIKU.server.domains.run.post.repository.PostPreviewRow(p.id, p.title, p.date, p.postStatus, p.postImageUrl, p.showFullImage) " +
            "from Post p where p.status = :status and p.postType = :type and p.date >= :start and p.date < :end " +
            "order by case when p.postStatus = :openStatus then 0 else 1 end, p.date, p.id")
    List<PostPreviewRow> findTodayPreviews(@Param("status") BaseStatus status, @Param("type") PostType type,
            @Param("start") LocalDateTime start, @Param("end") LocalDateTime end, @Param("openStatus") PostStatus openStatus);

    @Query("select new RIKU.server.domains.run.post.repository.PostPreviewRow(p.id, p.title, p.date, p.postStatus, p.postImageUrl, p.showFullImage) " +
            "from Post p where p.status = :status and p.postType = :type and p.date >= :start order by p.date, p.id")
    List<PostPreviewRow> findUpcomingPreviews(@Param("status") BaseStatus status, @Param("type") PostType type,
            @Param("start") LocalDateTime start);

    @Query("select new RIKU.server.domains.run.post.repository.PostPreviewRow(p.id, p.title, p.date, p.postStatus, p.postImageUrl, p.showFullImage) " +
            "from Post p where p.status = :status and p.postType = :type and p.postStatus = :closedStatus " +
            "and p.date < :before order by p.date desc, p.id desc")
    List<PostPreviewRow> findPastPreviews(@Param("status") BaseStatus status, @Param("type") PostType type,
            @Param("closedStatus") PostStatus closedStatus, @Param("before") LocalDateTime before, Pageable pageable);

    List<Post> findByStatusAndPostType(BaseStatus baseStatus, PostType postType);

    // 해당 날짜 게시글 조회
    List<Post> findByStatusAndDateBetween(BaseStatus status, LocalDateTime startDate, LocalDateTime endDate);

    @Query("select p.date from Post p where p.status = :status and p.date between :start and :end")
    List<LocalDateTime> findScheduleDates(@Param("status") BaseStatus status, @Param("start") LocalDateTime start,
                                         @Param("end") LocalDateTime end);

    // 러닝 유형별 가장 가까운 날짜의 게시글 1개 조회
    Optional<Post> findTopByStatusAndPostTypeAndPostStatusAndDateGreaterThanEqualOrderByDateAscIdAsc(BaseStatus status, PostType postType, PostStatus postStatus, LocalDateTime now);

    // 같은 제목, 같은 작성자, 같은 날짜가 존재하는 게시글 조회
    Optional<Post> findByPostCreatorIdAndTitleAndDate(Long creatorId, String title, LocalDateTime date);

}
