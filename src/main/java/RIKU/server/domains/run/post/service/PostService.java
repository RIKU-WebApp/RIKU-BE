package RIKU.server.domains.run.post.service;

import RIKU.server.domains.run.recruitment.RunWaitlist;
import RIKU.server.domains.run.pacer.dto.request.UpdatePacerRequest;
import RIKU.server.domains.run.post.dto.request.UpdatePostRequest;
import RIKU.server.domains.run.pacer.dto.response.ReadPaceGroupResponse;
import RIKU.server.domains.run.post.dto.response.ReadPostListResponse;
import RIKU.server.domains.run.post.dto.response.ReadPostPreviewResponse;
import RIKU.server.global.entity.BaseStatus;
import RIKU.server.domains.run.post.entity.Attachment;
import RIKU.server.domains.run.pacer.entity.Pacer;
import RIKU.server.domains.run.post.entity.EventPost;
import RIKU.server.domains.run.post.entity.Post;
import RIKU.server.domains.run.post.entity.PostType;
import RIKU.server.domains.run.post.entity.TrainingPost;
import RIKU.server.domains.run.post.entity.PostStatus;
import RIKU.server.domains.run.participant.entity.Participant;
import RIKU.server.domains.user.entity.User;
import RIKU.server.domains.run.post.repository.*;
import RIKU.server.domains.user.repository.UserRepository;
import RIKU.server.domains.point.repository.UserPointRepository;
import RIKU.server.domains.run.participant.repository.ParticipantRepository;
import RIKU.server.domains.run.pacer.repository.PacerRepository;
import RIKU.server.domains.run.comment.repository.CommentRepository;
import RIKU.server.security.AuthMember;
import RIKU.server.infra.storage.S3Uploader;
import RIKU.server.global.response.BaseResponseStatus;
import RIKU.server.domains.point.ranking.RankingChanged;
import RIKU.server.domains.run.participant.repository.PostParticipantCount;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import RIKU.server.domains.run.post.exception.PostException;
import RIKU.server.domains.user.exception.UserException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.time.LocalDate;
import java.util.stream.Stream;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static RIKU.server.global.util.DateTimeUtils.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class PostService {
    private final RunWaitlist waitlist;

    private final ApplicationEventPublisher events;
    private final PostRepository postRepository;
    private final RIKU.server.domains.run.recruitment.RecruitmentService recruitmentService;
    private final RIKU.server.domains.run.recruitment.RunEnrollmentRepository enrollments;
    private final RIKU.server.domains.run.recruitment.RunRecruitmentRepository recruitment;
    private final UserRepository userRepository;
    private final UserPointRepository userPointRepository;
    private final ParticipantRepository participantRepository;
    private final AttachmentRepository attachmentRepository;
    private final CommentRepository commentRepository;
    private final PacerRepository pacerRepository;
    private final RegularPostRepository regularPostRepository;
    private final FlashPostRepository flashPostRepository;
    private final TrainingPostRepository trainingPostRepository;
    private final EventPostRepository eventPostRepository;
    private final S3Uploader s3Uploader;
    private final org.springframework.transaction.PlatformTransactionManager transactions;


    // 러닝 타입별 게시글 리스트 조회
    @Transactional(readOnly = true)
    public ReadPostListResponse getPostsByRunType(String runType) {
        // 1. runType에 해당하는 PostType 정의
        PostType postType;
        try {
            postType = PostType.valueOf(runType.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("잘못된 runType입니다: " + runType);
        }

        LocalDate today = LocalDate.now(getDefaultZone());
        LocalDateTime start = startOfDayUtc(today);
        LocalDateTime tomorrow = startOfDayUtc(today.plusDays(1));
        var todayRows = postRepository.findTodayPreviews(BaseStatus.ACTIVE, postType, start, tomorrow, PostStatus.NOW);
        var upcomingRows = postRepository.findUpcomingPreviews(BaseStatus.ACTIVE, postType, tomorrow);
        var pastRows = postRepository.findPastPreviews(BaseStatus.ACTIVE, postType, PostStatus.CLOSED, start, PageRequest.of(0, 6));
        var ids = Stream.of(todayRows, upcomingRows, pastRows).flatMap(List::stream).map(PostPreviewRow::id).toList();
        Map<Long, Long> counts = ids.isEmpty() ? Map.of() : participantRepository.countByPostIds(ids).stream()
                .collect(Collectors.toMap(PostParticipantCount::postId, PostParticipantCount::count));
        return ReadPostListResponse.of(previews(todayRows, counts), previews(upcomingRows, counts), previews(pastRows, counts));
    }

    private List<ReadPostPreviewResponse> previews(List<PostPreviewRow> rows, Map<Long, Long> counts) {
        return rows.stream().map(row -> ReadPostPreviewResponse.of(row, Math.toIntExact(counts.getOrDefault(row.id(), 0L)))).toList();
    }

    // 게시글 수정하기
    public void updatePost(AuthMember authMember, String runType, Long postId, UpdatePostRequest request) {
        MultipartFile cover = request.getPostImage();
        var files = request.getAttachments();
        boolean hasNewCover = cover != null && !cover.isEmpty();
        final PostRepository.MediaVersion editVersion;
        if (hasNewCover || (files != null && !files.isEmpty())) {
            PostType expectedType;
            try { expectedType = PostType.valueOf(runType.toUpperCase(java.util.Locale.ROOT)); }
            catch (IllegalArgumentException invalid) { throw new PostException(BaseResponseStatus.INVALID_RUN_TYPE); }
            editVersion = postRepository.editableVersion(postId, authMember.getId(), PostStatus.NOW, expectedType)
                    .orElseThrow(() -> new PostException(BaseResponseStatus.UNAUTHORIZED_POST_ACCESS));
        } else {
            editVersion = null;
        }
        if (request.isClearAttachments() && files != null && !files.isEmpty()) {
            throw new PostException(BaseResponseStatus.INVALID_FIELD);
        }
        if (request.getPacers() != null) {
            Set<Long> members = new HashSet<>();
            for (var pacer : request.getPacers()) {
                if (pacer == null || pacer.getPacerId() == null) throw new PostException(BaseResponseStatus.INVALID_FIELD);
                if (!members.add(pacer.getPacerId())) throw new PostException(BaseResponseStatus.DUPLICATED_PACER);
            }
        }
        var pending = new ArrayList<String>();
        try {
            String uploadedCover = hasNewCover ? uploadImage(cover, "postImg") : null;
            if (uploadedCover != null) pending.add(uploadedCover);
            List<String> uploadedFiles = request.isClearAttachments() || files != null ? new ArrayList<>() : null;
            if (files != null) {
                for (var file : files) {
                    String url = uploadImage(file, "attachmentImg");
                    pending.add(url);
                    uploadedFiles.add(url);
                }
            }
            var write = new org.springframework.transaction.support.TransactionTemplate(transactions);
            write.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
            write.executeWithoutResult(status -> {
                if (!pending.isEmpty()) {
                    var uploads = List.copyOf(pending);
                    org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                            new org.springframework.transaction.support.TransactionSynchronization() {
                                @Override public void afterCompletion(int outcome) {
                                    if (outcome == STATUS_ROLLED_BACK) uploads.forEach(s3Uploader::discardUnreferencedUpload);
                                }
                            });
                    pending.clear();
                }
                applyPostUpdate(authMember, runType, postId, request, editVersion, uploadedCover, uploadedFiles);
            });
        } finally {
            pending.forEach(s3Uploader::discardUnreferencedUpload);
        }
    }

    private void applyPostUpdate(AuthMember authMember, String runType, Long postId, UpdatePostRequest request,
                                 PostRepository.MediaVersion editVersion, String uploadedCover, List<String> uploadedFiles) {
        // 1. 게시글 조회
        Post post = postRepository.findForUpdate(postId)
                .orElseThrow(() -> new PostException(BaseResponseStatus.POST_NOT_FOUND));

        if (editVersion != null && !java.util.Objects.equals(editVersion.getStamp(), post.getUpdatedAt())) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,
                    "사진을 올리는 동안 게시물이 변경되었습니다. 새로 확인해주세요.");
        }
        if (request.getPostImage() != null || uploadedFiles != null) post.markMediaEdited();
        // 2. 게시글 작성자 검증
        validatePostCreator(authMember, post);

        // 3. PostType 검증
        PostType postType = validatePostType(runType, post.getPostType(), post.getId());

        // 4. PostStatus 검증
        validatePostIsOpen(post);
        if (request.getCapacity() != null || request.isClearCapacity()) {
            if (request.getCapacity() != null && request.isClearCapacity()) {
                throw new PostException(BaseResponseStatus.INVALID_FIELD);
            }

        }

        boolean changeTotal = request.getCapacity() != null || request.isClearCapacity();
        if (postType == PostType.REGULAR && (changeTotal || request.isReplaceGroups()))
            recruitmentService.edit(post, changeTotal, request.getCapacity(), request.isReplaceGroups() ? request.plans() : null);
        // 5. 날짜 유효성 검증
        if (request.getDate() != null) {
            validateDate(request); // ← 날짜 유효성 검사
        }

        // Validate the complete replacement list before changing files in S3.
        if ((request.getPacers() != null || request.isReplacePacers()) &&
                (postType == PostType.REGULAR || postType == PostType.TRAINING)) {
            if (postType == PostType.REGULAR && recruitment.existsById(postId)) {
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,
                        "페이서는 정규런 신청 명단에서 관리합니다.");
            }
            boolean groupBased = postType == PostType.TRAINING && (request.isReplaceGroups()
                    ? !request.getGroupPlans().isEmpty() : waitlist.hasGroups(post));
            updatePacers(post, request.getPacers() == null ? List.of() : request.getPacers(), request.isReplacePacers(), groupBased);
        }
        if (postType != PostType.REGULAR) {
            if (changeTotal || request.isReplaceGroups())
                waitlist.configure(post, changeTotal, request.getCapacity(), request.isReplaceGroups() ? request.plans() : null);
            else if (postType == PostType.TRAINING && (request.isReplacePacers() || request.getPacers() != null))
                waitlist.fillVacancies(post);
        }


        // 6. 공통 필드 처리
        String title = request.getTitle() != null ? request.getTitle() : post.getTitle();
        String location = request.getLocation() != null ? request.getLocation() : post.getLocation();
        LocalDateTime date = request.getDate() != null ? request.getDate() : post.getDate();
        String content = request.getContent() != null ? request.getContent() : post.getContent();
        String postImageUrl = post.getPostImageUrl();
        if (request.getPostImage() != null) {
            s3Uploader.deleteFileByUrl(postImageUrl);
            postImageUrl = uploadedCover;
        }

        post.updatePost(title, location, date, content, postImageUrl);
        if (request.getShowFullImage() != null) {
            post.setShowFullImage(request.getShowFullImage());
        }

        // 7. 첨부파일 처리
        replaceAttachments(post, uploadedFiles);

        // 8. 러닝 유형별 분기 처리
        switch (postType) {
            case REGULAR -> {}
            case TRAINING -> updateTrainingPost(post, request);
            case EVENT -> updateEventPost(post, request);
            case FLASH -> {}
            default -> throw new PostException(BaseResponseStatus.INVALID_RUN_TYPE);
        }
    }

    // 게시글 삭제하기
    @Transactional
    public void deletePost(AuthMember authMember, String runType, Long postId) {
        // 1. 게시글 조회
        Post post = postRepository.findForUpdate(postId)
                .orElseThrow(() -> new PostException(BaseResponseStatus.POST_NOT_FOUND));

        // 2. 운영진 권한 검증
        if(!authMember.isAdmin()) {
            throw new UserException(BaseResponseStatus.UNAUTHORIZED_USER);
        }

        // 3. PostType 검증
        PostType postType = validatePostType(runType, post.getPostType(), post.getId());

        // 4. 관련 엔티티 삭제
        if (recruitment.existsById(postId)) {
            enrollments.deleteByPostId(postId);
            recruitment.deleteById(postId);
        }
        var deletedPoints = userPointRepository.deleteByPost(post);
        participantRepository.deleteByPost(post);
        commentRepository.deleteByPost(post);
        pacerRepository.deleteByPost(post);

        if (post.getPostImageUrl() != null) s3Uploader.deleteFileByUrl(post.getPostImageUrl());
        attachmentRepository.findByPost(post).forEach(a -> s3Uploader.deleteFileByUrl(a.getImageUrl()));
        attachmentRepository.deleteByPost(post);

        switch(postType) {
            case REGULAR -> regularPostRepository.deleteByPost(post);
            case TRAINING -> trainingPostRepository.deleteByPost(post);
            case EVENT -> eventPostRepository.deleteByPost(post);
            case FLASH -> flashPostRepository.deleteByPost(post);
        }
        postRepository.delete(post);
        if (!deletedPoints.isEmpty()) events.publishEvent(RankingChanged.points(deletedPoints));
    }

    private void updateTrainingPost(Post post, UpdatePostRequest request) {
        // trainingType 수정
        if (request.getTrainingType() != null) {
            TrainingPost trainingPost = trainingPostRepository.findByPost(post)
                    .orElseThrow(() -> new PostException(BaseResponseStatus.POST_NOT_FOUND));
            trainingPost.updateTrainingType(request.getTrainingType());
        }
    }

    private void updateEventPost(Post post, UpdatePostRequest request) {
        if (request.getEventType() != null) {
            EventPost eventPost = eventPostRepository.findByPost(post)
                    .orElseThrow(() -> new PostException(BaseResponseStatus.POST_NOT_FOUND));
            eventPost.updateEventType(request.getEventType());
        }
    }

    // 게시글 러닝 취소
    @Transactional
    public void cancelPost(AuthMember authMember, String runType, Long postId) {
        // 1. 게시글 조회
        Post post = postRepository.findForUpdate(postId)
                .orElseThrow(() -> new PostException(BaseResponseStatus.POST_NOT_FOUND));

        // 2. PostType 검증
        validatePostType(runType, post.getPostType(), post.getId());

        // 3. 게시글 작성자 검증
        validatePostCreator(authMember, post);

        // 4. 게시글 취소 처리
        validatePostIsOpen(post);
        post.updatePostStatus(PostStatus.CANCELED);
    }

    // 페이스 그룹 조회
    @Transactional(readOnly = true)
    public List<ReadPaceGroupResponse> getPaceGroups(String runType, Long postId) {
        // 1. 게시글 조회
        Post post = postRepository.findById(postId)
                .orElseThrow(() -> new PostException(BaseResponseStatus.POST_NOT_FOUND));

        // 2. PostType 검증
        PostType postType = validatePostType(runType, post.getPostType(), post.getId());
        if (postType != PostType.REGULAR && postType != PostType.TRAINING) {
            throw new PostException(BaseResponseStatus.UNAUTHORIZED_POST_TYPE);
        }

        return pacerRepository.findByPost(post)
                .stream()
                .map(ReadPaceGroupResponse::of)
                .toList();
    }

    private PostType validatePostType(String runType, PostType postType, Long postId) {
        log.info("[validatePostType] 원본 runType: '{}'", runType);

        try {
            PostType requestType = PostType.valueOf(runType.toUpperCase().trim());
            log.info("[validatePostType] requestType(enum): {}", requestType);
            log.info("[validatePostType] actual postType(enum from DB): {}", postType);

            if (!postType.equals(requestType)) {
                log.warn("[validatePostType] 게시글 타입 불일치 - postId: {}, 요청 runType: {}, 실제 postType: {}", postId, runType, postType);
                throw new PostException(BaseResponseStatus.INVALID_POST_TYPE);
            }
            return postType;
        } catch (IllegalArgumentException e) {
            log.error("[validatePostType] 잘못된 runType 요청: {}, postId: {}", runType, postId);
            throw new PostException(BaseResponseStatus.INVALID_RUN_TYPE);
        }
    }

    private void validatePostCreator(AuthMember authMember, Post post) {
        // 게시글 작성자 검증
        if (!post.getPostCreator().getId().equals(authMember.getId())) {
            throw new UserException(BaseResponseStatus.UNAUTHORIZED_USER);
        }
    }

    private void validateDate(UpdatePostRequest request) {
        // 유효한 집합 날짜인지 확인
        LocalDateTime now = LocalDateTime.now();
        if (request.getDate().isBefore(now)) {
            throw new PostException(BaseResponseStatus.INVALID_DATE_AND_TIME);
        }
    }

    private void validatePostIsOpen(Post post) {
        if (!post.getPostStatus().equals(PostStatus.NOW)) {
            throw new PostException(BaseResponseStatus.INVALID_POST_STATUS);
        }
    }

    private String uploadImage(MultipartFile file, String directory) {
        try {
            return s3Uploader.upload(file, directory);
        } catch (IOException failure) {
            throw new PostException(BaseResponseStatus.POST_IMAGE_UPLOAD_FAILED);
        }
    }

    private void replaceAttachments(Post post, List<String> urls) {
        if (urls == null) return;
        List<Attachment> previous = attachmentRepository.findByPost(post);
        previous.forEach(attachment -> s3Uploader.deleteFileByUrl(attachment.getImageUrl()));
        attachmentRepository.deleteAll(previous);
        attachmentRepository.saveAll(urls.stream().map(url -> Attachment.create(post, url)).toList());
    }

    private void updatePacers(Post post, List<UpdatePacerRequest> pacerRequests, boolean replace, boolean groupBased) {
        List<Pacer> existingPacers = pacerRepository.findByPost(post);
        if (!replace && pacerRequests.size() != existingPacers.size()) {
            throw new PostException(BaseResponseStatus.INVALID_PACER_COUNT);
        }
        Set<Long> requestedIds = new HashSet<>();
        var ids = pacerRequests.stream().filter(Objects::nonNull).map(UpdatePacerRequest::getPacerId)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, User> users = userRepository.findMembersByIds(ids);
        for (UpdatePacerRequest request : pacerRequests) {
            if (request == null || request.getPacerId() == null || request.getPacerId() <= 0 ||
                    request.getGroup() == null || request.getGroup().isBlank() ||
                    request.getPace() == null || request.getPace().isBlank() ||
                    request.getDistance() == null || request.getDistance().isBlank()) {
                throw new PostException(BaseResponseStatus.INVALID_FIELD);
            }
            if (!requestedIds.add(request.getPacerId())) {
                throw new PostException(BaseResponseStatus.DUPLICATED_PACER);
            }
            User user = users.get(request.getPacerId());
            if (user == null) throw new UserException(BaseResponseStatus.USER_NOT_FOUND);
            if (user.getStatus() != BaseStatus.ACTIVE) {
                throw new UserException(BaseResponseStatus.INACTIVE_USER);
            }
            if (!Boolean.TRUE.equals(user.getIsPacer())) {
                throw new UserException(BaseResponseStatus.UNAUTHORIZED_USER);
            }
        }
        if (!groupBased && !requestedIds.contains(post.getPostCreator().getId())) {
            throw new PostException(BaseResponseStatus.CREATOR_NOT_IN_PACER_LIST);
        }
        Map<Long, Pacer> pacersByUser = existingPacers.stream()
                .collect(Collectors.toMap(p -> p.getUser().getId(), p -> p));
        Map<Long, Participant> participantsByUser = participantRepository.findByPost(post).stream()
                .collect(Collectors.toMap(p -> p.getUser().getId(), p -> p));

        if (post.getPostType() == PostType.TRAINING) {
            var newMembers = ids.stream().filter(id -> !participantsByUser.containsKey(id)).toList();
            waitlist.checkQueuedPacers(post.getId(), newMembers);
        }

        // Removing the pacer role does not cancel participation or erase attendance.
        pacerRepository.deleteAll(existingPacers.stream()
                .filter(p -> !requestedIds.contains(p.getUser().getId())).toList());
        for (UpdatePacerRequest request : pacerRequests) {
            User user = users.get(request.getPacerId());
            Pacer pacer = pacersByUser.get(user.getId());
            if (pacer == null) {
                pacerRepository.save(request.toEntity(user, post));
            } else {
                pacer.updateDetails(request.getGroup(), request.getPace(), request.getDistance());
            }
            Participant participant = participantsByUser.get(user.getId());
            if (participant == null) {
                participantRepository.save(Participant.createWithGroup(post, user, request.getGroup()));
            } else {
                // Keep identity, createdAt and attendance, including promoted participants.
                participant.updateGroup(request.getGroup());
            }
        }
    }
}
