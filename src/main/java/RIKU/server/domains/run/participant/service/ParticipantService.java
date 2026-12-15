package RIKU.server.domains.run.participant.service;

import RIKU.server.domains.run.recruitment.RunWaitlist;
import RIKU.server.domains.point.ranking.RankingChanged;
import org.springframework.context.ApplicationEventPublisher;
import RIKU.server.domains.run.participant.dto.request.ManualAttendParticipantRequest;
import RIKU.server.domains.run.participant.dto.response.UpdateParticipantResponse;
import RIKU.server.domains.run.post.entity.*;
import RIKU.server.domains.run.post.entity.PostStatus;
import RIKU.server.domains.run.participant.entity.AttendanceCorrection;
import RIKU.server.domains.run.participant.entity.Participant;
import RIKU.server.domains.run.participant.entity.ParticipantStatus;
import RIKU.server.domains.point.entity.PointType;
import RIKU.server.domains.user.entity.User;
import RIKU.server.domains.point.entity.UserPoint;
import RIKU.server.domains.run.post.repository.*;
import RIKU.server.domains.user.repository.UserRepository;
import RIKU.server.domains.point.repository.UserPointRepository;
import RIKU.server.domains.run.participant.repository.ParticipantRepository;
import RIKU.server.domains.run.pacer.repository.PacerRepository;
import RIKU.server.domains.run.comment.repository.CommentRepository;
import RIKU.server.security.AuthMember;
import RIKU.server.global.response.BaseResponseStatus;
import RIKU.server.domains.run.participant.exception.ParticipantException;
import RIKU.server.domains.run.post.exception.PostException;
import RIKU.server.domains.user.exception.UserException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ParticipantService {
    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();
    private final com.github.benmanes.caffeine.cache.Cache<String, Integer> attempts =
            com.github.benmanes.caffeine.cache.Caffeine.newBuilder().maximumSize(50_000)
                    .expireAfterWrite(java.time.Duration.ofMinutes(10)).build();
    private final RunWaitlist waitlist;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    private final ApplicationEventPublisher events;

    private final PostRepository postRepository;
    private final FlashPostRepository flashPostRepository;
    private final RegularPostRepository regularPostRepository;
    private final TrainingPostRepository trainingPostRepository;
    private final UserRepository userRepository;
    private final UserPointRepository userPointRepository;
    private final PacerRepository pacerRepository;
    private final ParticipantRepository participantRepository;
    private final RIKU.server.domains.run.recruitment.RunRecruitmentRepository recruitmentRepository;


    // 출석 코드 생성
    @Transactional
    public String createAttendanceCode(String runType, Long postId, AuthMember authMember) {
        // 1. 게시글 조회
        Post post = postRepository.findForUpdate(postId)
                .orElseThrow(() -> new PostException(BaseResponseStatus.POST_NOT_FOUND));

        // 2. PostType 검증
        PostType postType = validatePostType(runType, post.getPostType());

        if (postType == PostType.EVENT) {
            throw new PostException(BaseResponseStatus.UNAUTHORIZED_POST_TYPE);
        }

        // 3. PostStatus 검증
        validatePostIsOpen(post);

        // 4. 출석 코드 생성자 검증
        validatePostCreator(post, authMember);

        // 5. 날짜 검증
        LocalDateTime now = LocalDateTime.now(java.time.ZoneOffset.UTC);
        LocalDateTime openFrom = post.getDate().minusMinutes(10);
        if (now.isBefore(openFrom) || !now.isBefore(post.getDate().plusHours(4))) {
            throw new ParticipantException(BaseResponseStatus.INVALID_ATTENDANCE_TIME);
        }

        Optional<String> existingCode;
        if (postType == PostType.REGULAR) {
            var details = regularPostRepository.findCodeAndOrganizer(postId, authMember.getId());
            details.map(RegularPostRepository.CodeAndOrganizer::getOrganizer)
                    .filter(participant -> participant.getParticipantStatus() == ParticipantStatus.PENDING)
                    .ifPresent(Participant::attend);
            existingCode = details.map(RegularPostRepository.CodeAndOrganizer::getCode);
        } else {
            existingCode = getExistingAttendanceCode(post, postType);
        }

        return existingCode
                .orElseGet(() -> {
                    // 7. 출석 코드 생성 및 저장
                    String code = generateAttendanceCode();
                    saveAttendanceCode(post, postType, code);

                    // 8. 생성자 출석 처리
                    // 정규런/훈련의 경우, 페이서도 출석 처리
                    if (postType == PostType.REGULAR || postType == PostType.TRAINING) {
                        attendPacers(post);
                    } else if (postType == PostType.FLASH) {
                        // 번개런은 작성자만 출석 처리
                        Participant participant = participantRepository.findByPostIdAndUserId(postId, authMember.getId())
                                .orElseThrow(() -> new ParticipantException(BaseResponseStatus.NOT_PARTICIPATED));

                        if (participant.getParticipantStatus() != ParticipantStatus.ATTENDED) {
                            participant.attend();
                        }
                    }
                    return code;
                });
    }

    private void attendPacers(Post post) {
        var byUser = participantRepository.findPacerParticipants(post).stream()
                .collect(Collectors.groupingBy(participant -> participant.getUser().getId()));
        for (Long userId : byUser.keySet()) {
            Participant participant = requiredParticipant(byUser, userId);
            if (participant.getParticipantStatus() != ParticipantStatus.ATTENDED) {
                participant.attend();
            }
        }
    }

    // 러닝 참여하기
    @Transactional
    public UpdateParticipantResponse joinRun(String runType, Long postId, String group, AuthMember authMember) {
        return joinRun(runType, postId, group, authMember, null);
    }

    @Transactional
    public UpdateParticipantResponse joinRun(String runType, Long postId, String group, AuthMember authMember, Boolean participating) {
        // 1. 게시글 조회
        Post post = postRepository.findForUpdate(postId)
                .orElseThrow(() -> new PostException(BaseResponseStatus.POST_NOT_FOUND));

        if (post.getPostType() == PostType.REGULAR && recruitmentRepository.existsById(postId)) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,
                    "정규런 신청 화면을 이용해주세요.");
        }

        // 2. 유저 조회
        User user = userRepository.findById(authMember.getId())
                .orElseThrow(() -> new UserException(BaseResponseStatus.USER_NOT_FOUND));

        // 3. PostType 검증
        PostType postType = validatePostType(runType, post.getPostType());

        // 4. PostStatus 검증
        validatePostIsOpen(post);

        validatePacer(postType, post, user);

        // 6. 참여 여부 검증
        Participant existing = participantRepository.findByPostAndUser(post, user).orElse(null);

        if (Boolean.FALSE.equals(participating) && existing == null) {
            if (postType != PostType.REGULAR) waitlist.removeWaitingMember(postId, user.getId());
            return UpdateParticipantResponse.message("참여가 취소되었습니다.");
        }
        if (Boolean.TRUE.equals(participating) && existing != null && (group == null || group.equals(existing.getGroup()))) {
            return UpdateParticipantResponse.of(existing);
        }
        if (Boolean.FALSE.equals(participating)) group = null;

        // 7. 참여 정보 저장
        if (existing == null) {
            // 기존 참여자 아님 -> 참여하기
            if (postType == PostType.TRAINING && (group == null || group.isBlank()))
                throw new ParticipantException(BaseResponseStatus.GROUP_REQUIRED);
            if (postType != PostType.REGULAR && waitlist.enqueueIfFull(post, user, group))
                return UpdateParticipantResponse.message("대기명단에 등록되었습니다.");
            if (postType == PostType.REGULAR || postType == PostType.TRAINING || (group != null && !group.isBlank())) {
                if (group == null || group.isBlank()) {
                    throw new ParticipantException(BaseResponseStatus.GROUP_REQUIRED);
                }
                Participant participant = Participant.createWithGroup(post, user, group);
                participantRepository.save(participant);
                return UpdateParticipantResponse.of(participant);
            } else {
                Participant participant = Participant.create(post, user);
                participantRepository.save(participant);
                return UpdateParticipantResponse.of(participant);
            }
        } else {
            // 기존 참여자
            if (group == null || group.isBlank()) {
                if (existing.getParticipantStatus() == ParticipantStatus.ATTENDED) {
                    throw new ParticipantException(BaseResponseStatus.ALREADY_ATTENDED);
                }
                if (postType == PostType.FLASH && post.getPostCreator().getId().equals(user.getId())) {
                    throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,
                            "번개런 작성자는 명단에 남아야 합니다.");
                }
                participantRepository.delete(existing);
                if (postType != PostType.REGULAR) waitlist.fillVacancies(post);
                return UpdateParticipantResponse.message("참여가 취소되었습니다.");
            } else {
                // 그룹 변경 (정규런, 훈련만 허용)
                if (postType != PostType.REGULAR && postType != PostType.TRAINING && !recruitmentRepository.existsById(postId)) {
                    throw new ParticipantException(BaseResponseStatus.UNAUTHORIZED_POST_TYPE);
                }

                if (existing.getParticipantStatus() == ParticipantStatus.ATTENDED) {
                    throw new ParticipantException(BaseResponseStatus.ALREADY_ATTENDED);
                }

                if (postType == PostType.REGULAR) existing.updateGroup(group);
                else waitlist.move(post, existing, group);
                return UpdateParticipantResponse.of(existing);
            }
        }
    }

    // 러닝 출석하기
    @Transactional
    public UpdateParticipantResponse attendRun(String runType, Long postId, AuthMember authMember, String inputCode) {
        // 1. 게시글 조회
        Post post = postRepository.findForUpdate(postId)
                .orElseThrow(() -> new PostException(BaseResponseStatus.POST_NOT_FOUND));

        // 2. 유저 조회
        User user = userRepository.findById(authMember.getId())
                .orElseThrow(() -> new UserException(BaseResponseStatus.USER_NOT_FOUND));

        // 3. PostType 검증
        PostType postType = validatePostType(runType, post.getPostType());

        if (postType == PostType.EVENT) {
            throw new PostException(BaseResponseStatus.UNAUTHORIZED_POST_TYPE);
        }

        // 4. PostStatus 검증
        validatePostIsOpen(post);



        // 6. 출석 코드 조회 및 검증
        Optional<String> storedCode = getExistingAttendanceCode(post, postType);
        if (storedCode.isEmpty()) {
            throw new ParticipantException(BaseResponseStatus.ATTENDANCE_CODE_NOT_YET_CREATED);
        }
        if (!LocalDateTime.now(java.time.ZoneOffset.UTC).isBefore(post.getDate().plusHours(4))) {
            throw new ParticipantException(BaseResponseStatus.INVALID_ATTENDANCE_TIME);
        }
        String attemptKey = postId + "/" + user.getId();
        if (attempts.asMap().getOrDefault(attemptKey, 0) >= 5) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS);
        }
        if (!storedCode.get().equals(inputCode)) {
            attempts.asMap().merge(attemptKey, 1, Integer::sum);
            throw new ParticipantException(BaseResponseStatus.INVALID_ATTENDANCE_CODE);
        }

        // 7. 참여자 조회
        Participant participant = participantRepository.findByPostAndUser(post, user)
                .orElseThrow(() -> new ParticipantException(BaseResponseStatus.NOT_PARTICIPATED));

        // 8. 이미 출석한 경우 예외 발생
        if (participant.getParticipantStatus() == ParticipantStatus.ATTENDED) {
            throw new ParticipantException(BaseResponseStatus.ALREADY_ATTENDED);
        }

        // 9. 출석 상태 변경
        participant.attend();

        return UpdateParticipantResponse.of(participant);
    }

    @Transactional
    public void closeWithAttendance(String runType, Long postId, AuthMember member,
                                    List<ManualAttendParticipantRequest> changes) {
        if (!changes.isEmpty()) manualAttendRun(runType, postId, member, changes);
        closeRun(runType, postId, member);
    }

    // 출석 종료하기
    @Transactional
    public void closeRun(String runType, Long postId, AuthMember authMember) {
        // 1. 게시글 조회
        Post post = postRepository.findForUpdate(postId)
                .orElseThrow(() -> new PostException(BaseResponseStatus.POST_NOT_FOUND));

        // 2. PostType 검증
        PostType postType = validatePostType(runType, post.getPostType());

        // 3. 출석 종료 권한 검증
        validatePostCreator(post, authMember);

        // 4. 이미 종료된 게시글이라면 예외 발생
        if (post.getPostStatus() == PostStatus.CLOSED) {
            throw new PostException(BaseResponseStatus.ALREADY_CLOSED_POST);
        }

        validatePostIsOpen(post);
        validateRunHasStarted(post);

        // 5. 출석 종료 처리
        post.updatePostStatus(PostStatus.CLOSED);

        // 6. 결석자 처리 및 출석 포인트 일괄 지급
        List<Participant> participants = participantRepository.findByPost(post);

        List<UserPoint> changedPoints = new ArrayList<>();
        for (Participant participant : participants) {
            if (participant.getParticipantStatus() == ParticipantStatus.ATTENDED) {
                // 번개런 생성자는 출석 포인트 지급 제외
                boolean isFlashCreator = post.getPostType() == PostType.FLASH && participant.getUser().getId().equals(post.getPostCreator().getId());

                if (!isFlashCreator) {
                    switch (postType) {
                        case REGULAR -> changedPoints.add(savePoint(participant.getUser(), 10, "정규런 참여", PointType.ADD_REGULAR_JOIN, post));
                        case FLASH -> changedPoints.add(savePoint(participant.getUser(), 5, "번개런 참여", PointType.ADD_FLASH_JOIN, post));
                        case TRAINING -> changedPoints.add(savePoint(participant.getUser(), 8, "훈련 참여", PointType.ADD_TRAINING_JOIN, post));
                        case EVENT -> changedPoints.add(savePoint(participant.getUser(), 8, "행사 참여", PointType.ADD_EVENT_JOIN, post));
                    }
                }
            } else {
                participant.absent();   // 출석하지 않은 참여자 상태 ABSENT로 변경
            }
        }

        // 7. 번개런 생성 포인트 적립 (참여자가 있는 경우에만 지급)
        if (postType == PostType.FLASH) {
            boolean hasOtherAttendee = participants.stream()
                    .anyMatch(participant ->
                            participant.getParticipantStatus() == ParticipantStatus.ATTENDED &&
                                    !participant.getUser().getId().equals(post.getPostCreator().getId()));

            if (hasOtherAttendee) {
                changedPoints.add(savePoint(post.getPostCreator(), 7, "번개런 생성", PointType.ADD_FLASH_CREATE, post));
            }
        }
        var badgeMembers = participants.stream().map(row -> row.getUser().getId()).collect(Collectors.toSet());
        badgeMembers.add(post.getPostCreator().getId());
        events.publishEvent(new RIKU.server.domains.community.BadgeMembersChanged(badgeMembers));
        if (!changedPoints.isEmpty()) events.publishEvent(RankingChanged.points(changedPoints));
    }

    // 수동 출석 처리
    @Transactional
    public void manualAttendRun(String runType, Long postId, AuthMember authMember, List<ManualAttendParticipantRequest> requests) {
        // 1. 게시글 조회
        Post post = postRepository.findForUpdate(postId)
                .orElseThrow(() -> new PostException(BaseResponseStatus.POST_NOT_FOUND));

        // 2. PostType 검증
        validatePostType(runType, post.getPostType());

        // 3. PostStatus 검증
        validatePostIsOpen(post);

        // 4. 출석 처리 권한 검증
        if (post.getPostType() == PostType.REGULAR) {
            if (!authMember.isAdmin()) {
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN,
                        "관리자만 명단을 수정할 수 있습니다.");
            }
        } else {
            validatePostCreator(post, authMember);
        }

        validateRunHasStarted(post);
        // 5. 출석 처리
        var byUser = loadParticipants(postId, requests);
        Set<Long> processed = new HashSet<>();
        requests.forEach(request -> {
            // Repeated IDs retain sequential updates and lifecycle callbacks.
            if (!processed.add(request.getUserId())) participantRepository.flush();
            Participant participant = requiredParticipant(byUser, request.getUserId());
            validatePreviousAttendance(participant, request);

            if (request.getIsAttend()) {
                participant.updateParticipantStatus(ParticipantStatus.ATTENDED);
            } else {
                participant.updateParticipantStatus(ParticipantStatus.PENDING);
            }
        });
    }

    @Transactional
    public void fixAttendRun(String runType, Long postId, AuthMember authMember, List<ManualAttendParticipantRequest> requests) {
        // 1. 게시글 조회
        Post post = postRepository.findForUpdate(postId)
                .orElseThrow(() -> new PostException(BaseResponseStatus.POST_NOT_FOUND));

        // 2. PostType 검증
        PostType postType = validatePostType(runType, post.getPostType());

        // 3. PostStatus 검증
        validatePostIsClose(post);

        // 4. 운영진 권한 검증
        if(!authMember.isAdmin()) {
            throw new UserException(BaseResponseStatus.UNAUTHORIZED_USER);
        }

        // 5. 출석 처리
        var byUser = loadParticipants(postId, requests);
        List<Long> userIds = requests.stream().map(ManualAttendParticipantRequest::getUserId).distinct().toList();
        Map<Long, List<UserPoint>> pointsByUser = userIds.isEmpty() ? new java.util.HashMap<>()
                : userPointRepository.findByPostIdAndUserIdIn(postId, userIds).stream()
                .collect(Collectors.groupingBy(point -> point.getUser().getId()));
        Set<Long> processed = new HashSet<>();
        List<AttendanceCorrection.Change> corrections = new ArrayList<>();
        List<UserPoint> changedPoints = new ArrayList<>();
        for (ManualAttendParticipantRequest request : requests) {
            // Flush a preceding deletion before an IDENTITY insert for the same (user, post).
            if (!processed.add(request.getUserId())) participantRepository.flush();
            Participant participant = requiredParticipant(byUser, request.getUserId());
            validatePreviousAttendance(participant, request);

            boolean attend = Boolean.TRUE.equals(request.getIsAttend());
            var target = attend ? ParticipantStatus.ATTENDED : ParticipantStatus.ABSENT;
            if (participant.getParticipantStatus() != target) {
                corrections.add(new AttendanceCorrection.Change(request.getUserId(), participant.getParticipantStatus(), target));
            }
            boolean isCreator = participant.getUser().getId().equals(post.getPostCreator().getId());

            if (attend) {
                if (participant.getParticipantStatus() != ParticipantStatus.ATTENDED) {
                    participant.updateParticipantStatus(ParticipantStatus.ATTENDED);
                }
                if (!(isCreator && postType == PostType.FLASH) && !pointsByUser.containsKey(request.getUserId())) {
                        UserPoint awarded = switch (postType) {
                            case REGULAR -> savePoint(participant.getUser(), 10, "정규런 참여", PointType.ADD_REGULAR_JOIN, post);
                            case TRAINING -> savePoint(participant.getUser(), 8, "훈련 참여", PointType.ADD_TRAINING_JOIN, post);
                            case EVENT -> savePoint(participant.getUser(), 8, "행사 참여", PointType.ADD_EVENT_JOIN, post);
                            case FLASH -> savePoint(participant.getUser(), 5, "번개런 참여", PointType.ADD_FLASH_JOIN, post);
                        };
                        changedPoints.add(awarded);
                        pointsByUser.put(request.getUserId(), List.of(awarded));
                }
            } else {
                if (participant.getParticipantStatus() != ParticipantStatus.ABSENT) {
                    participant.updateParticipantStatus(ParticipantStatus.ABSENT);
                }
                if (postType == PostType.FLASH && isCreator) continue;
                List<UserPoint> removed = pointsByUser.remove(request.getUserId());
                if (removed != null) {
                    // Managed entity removal, preserving per-row deletes and JPA callbacks.
                    userPointRepository.deleteAll(removed);
                    changedPoints.addAll(removed);
                }
            }
        }

        if (postType == PostType.FLASH && !requests.isEmpty()) {
            User creator = post.getPostCreator();
            boolean earned = participantRepository.existsByPostAndParticipantStatusAndUserIdNot(
                    post, ParticipantStatus.ATTENDED, creator.getId());
            List<UserPoint> awarded = userPointRepository.findByPostIdAndUserIdIn(postId, List.of(creator.getId()));
            if (earned && awarded.isEmpty()) {
                changedPoints.add(savePoint(creator, 7, "번개런 생성", PointType.ADD_FLASH_CREATE, post));
            } else if (!earned && !awarded.isEmpty()) {
                userPointRepository.deleteAll(awarded);
                changedPoints.addAll(awarded);
            }
        }
        if (!corrections.isEmpty()) AttendanceCorrection.append(jdbc, postId, authMember.getId(), corrections);
        var badgeMembers = new HashSet<>(userIds);
        badgeMembers.add(post.getPostCreator().getId());
        events.publishEvent(new RIKU.server.domains.community.BadgeMembersChanged(badgeMembers));
        if (!changedPoints.isEmpty()) events.publishEvent(RankingChanged.points(changedPoints));
    }

    private void validatePreviousAttendance(Participant participant, ManualAttendParticipantRequest request) {
        if (request.getPreviouslyAttended() != null &&
                request.getPreviouslyAttended() != (participant.getParticipantStatus() == ParticipantStatus.ATTENDED)) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,
                    "다른 화면에서 출석을 변경했습니다. 명단을 새로 확인해주세요.");
        }
    }

    private Map<Long, List<Participant>> loadParticipants(Long postId, List<ManualAttendParticipantRequest> requests) {
        if (requests == null || requests.stream().anyMatch(java.util.Objects::isNull)) throw new ParticipantException(BaseResponseStatus.INVALID_FIELD);
        if (requests.isEmpty()) return Map.of();
        List<Long> userIds = requests.stream().map(ManualAttendParticipantRequest::getUserId).distinct().toList();
        return participantRepository.findByPostIdAndUserIdIn(postId, userIds).stream()
                .collect(Collectors.groupingBy(participant -> participant.getUser().getId()));
    }

    private Participant requiredParticipant(Map<Long, List<Participant>> byUser, Long userId) {
        List<Participant> matches = byUser.get(userId);
        if (matches == null || matches.isEmpty()) throw new ParticipantException(BaseResponseStatus.NOT_PARTICIPATED);
        if (matches.size() != 1) throw new org.springframework.dao.IncorrectResultSizeDataAccessException(1, matches.size());
        return matches.get(0);
    }

    private PostType validatePostType(String runType, PostType postType) {
        try {
            PostType requestType = PostType.valueOf(runType.toUpperCase());
            if (!postType.equals(requestType)) {
                throw new PostException(BaseResponseStatus.INVALID_POST_TYPE);
            }
            return postType;
        } catch (IllegalArgumentException e) {
            throw new PostException(BaseResponseStatus.INVALID_RUN_TYPE);
        }
    }

    private void validatePostCreator(Post post, AuthMember authMember) {
        if (!post.getPostCreator().getId().equals(authMember.getId())){
            throw new UserException(BaseResponseStatus.UNAUTHORIZED_USER);
        }
    }

    private Optional<String> getExistingAttendanceCode(Post post, PostType postType) {
        switch (postType) {
            case FLASH:
                return flashPostRepository.findByPost(post)
                        .map(FlashPost::getAttendanceCode);
            case REGULAR:
                return regularPostRepository.findByPost(post)
                        .map(RegularPost::getAttendanceCode);
            case TRAINING:
                return trainingPostRepository.findByPost(post)
                        .map(TrainingPost::getAttendanceCode);
            default:
                return Optional.empty();
        }
    }

    private String generateAttendanceCode() {
        return String.valueOf(RANDOM.nextInt(900) + 100);
    }

    private void saveAttendanceCode(Post post, PostType postType, String code) {
        switch (postType) {
            case FLASH:
                flashPostRepository.findByPost(post)
                        .ifPresentOrElse(flashPost -> {
                            flashPost.updateAttendanceCode(code);
                        }, () -> {throw new PostException(BaseResponseStatus.POST_NOT_FOUND);});
                break;
            case REGULAR:
                regularPostRepository.findByPost(post)
                        .ifPresentOrElse(regularPost -> {
                            regularPost.updateAttendanceCode(code);
                        }, () -> {throw new PostException(BaseResponseStatus.POST_NOT_FOUND);});
                break;
            case TRAINING:
                trainingPostRepository.findByPost(post)
                        .ifPresentOrElse(trainingPost -> {
                            trainingPost.updateAttendanceCode(code);
                        }, () -> {throw new PostException(BaseResponseStatus.POST_NOT_FOUND);});
                break;
        }
    }

    private UserPoint savePoint(User user, int point, String description, PointType pointType, Post post) {
        UserPoint userPoint = UserPoint.createWithPost(user, point, description, pointType, post);
        return userPointRepository.save(userPoint);
    }

    private void validateRunHasStarted(Post post) {
        if (post.getDate().isAfter(LocalDateTime.now(java.time.ZoneOffset.UTC))) {
            throw new ParticipantException(BaseResponseStatus.INVALID_ATTENDANCE_TIME);
        }
    }

    private void validatePostIsOpen(Post post) {
        if (!post.getPostStatus().equals(PostStatus.NOW)) {
            throw new PostException(BaseResponseStatus.INVALID_POST_STATUS);
        }
    }

    private void validatePostIsClose(Post post) {
        if (!post.getPostStatus().equals(PostStatus.CLOSED)) {
            throw new PostException(BaseResponseStatus.INVALID_POST_STATUS);
        }
    }

    private void validatePacer(PostType postType, Post post, User user) {
        if ((postType == PostType.REGULAR || postType == PostType.TRAINING)
                && pacerRepository.existsByUserAndPost(user, post)) {
            throw new ParticipantException(BaseResponseStatus.PACER_CANNOT_PARTICIPATE);
        }
    }
}
