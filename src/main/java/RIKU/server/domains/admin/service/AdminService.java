package RIKU.server.domains.admin.service;

import RIKU.server.domains.point.ranking.RankingChanged;
import org.springframework.context.ApplicationEventPublisher;
import RIKU.server.domains.season.SeasonProvider;
import RIKU.server.domains.admin.dto.request.AuthorizePacerRequest;
import RIKU.server.domains.admin.dto.response.ReadPacersResponse;
import RIKU.server.domains.admin.dto.response.ReadUsersResponse;
import RIKU.server.domains.admin.dto.response.SearchAdminUsersResponse;
import RIKU.server.domains.admin.dto.request.UpdateUsersRequest;
import RIKU.server.global.entity.BaseStatus;
import RIKU.server.domains.run.participant.entity.ParticipantStatus;
import RIKU.server.domains.user.entity.User;
import RIKU.server.domains.user.entity.UserRole;
import RIKU.server.domains.run.participant.repository.ParticipantRepository;
import RIKU.server.domains.run.participant.repository.UserParticipationCount;
import RIKU.server.domains.point.repository.UserPointRepository;
import RIKU.server.domains.user.repository.UserRepository;
import RIKU.server.security.AuthMember;
import RIKU.server.global.response.BaseResponseStatus;
import RIKU.server.domains.user.exception.UserException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@lombok.extern.slf4j.Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class AdminService {
    private static final int STUDENT_LOOKUP_BATCH_SIZE = 500;

    private final ApplicationEventPublisher events;

    private final RIKU.server.domains.community.SemesterScores semesterScores;
    private final UserRepository userRepository;
    private final UserPointRepository userPointRepository;
    private final ParticipantRepository participantRepository;
    private final PasswordEncoder passwordEncoder;
    private final SeasonProvider seasonProvider;

    public List<ReadUsersResponse> getUsers(AuthMember authMember) {
        // 운영진 권한 검증
        if(!authMember.isAdmin()) {
            throw new UserException(BaseResponseStatus.UNAUTHORIZED_USER);
        }

        LocalDateTime fromUtc = seasonProvider.seasonStartUtc();
        List<User> users = userRepository.findAll();
        if (users.isEmpty()) return List.of();
        LocalDateTime until = seasonProvider.seasonEndUtc();
        var saved = semesterScores.read(fromUtc, until);
        Map<Long, Long> points = saved.isEmpty()
                ? (until == null ? userPointRepository.sumByUserSince(fromUtc) : userPointRepository.sumByUserInPeriod(fromUtc,until))
                    .stream().collect(Collectors.toMap(row -> row.userId(), row -> row.points()))
                : saved.stream().collect(Collectors.toMap(row -> row.userId(), row -> row.points()));
        Map<Long, Long> attendance = participantRepository.countAttendedInPeriod(ParticipantStatus.ATTENDED, fromUtc, until).stream()
                .collect(Collectors.toMap(UserParticipationCount::userId, UserParticipationCount::count));
        return users
                .stream()
                .map(user -> {
                    int totalPoints = Math.toIntExact(points.getOrDefault(user.getId(), 0L));
                    int participationCount = Math.toIntExact(attendance.getOrDefault(user.getId(), 0L));
                    return ReadUsersResponse.of(user, totalPoints, participationCount);
                })
                .collect(Collectors.toList());
    }

    public List<SearchAdminUsersResponse> searchUsersByName(AuthMember authMember, String name) {
        if (!authMember.isAdmin()) {
            throw new UserException(BaseResponseStatus.UNAUTHORIZED_USER);
        }
        if (Objects.isNull(name) || name.isBlank()) {
            throw new UserException(BaseResponseStatus.EMPTY_REQUEST_PARAMETER);
        }

        return userRepository.findByNameContainingIgnoreCaseOrderByNameAscIdAsc(name.trim())
                .stream()
                .map(SearchAdminUsersResponse::of)
                .collect(Collectors.toList());
    }

    @Transactional
    public void updateUsers(AuthMember authMember, List<UpdateUsersRequest> requests) {
        // 운영진 권한 검증
        if(!authMember.isAdmin()) {
            throw new UserException(BaseResponseStatus.UNAUTHORIZED_USER);
        }

        if (requests.stream().anyMatch(Objects::isNull)) throw new UserException(BaseResponseStatus.INVALID_FIELD);
        var activeAdmins = requests.stream().anyMatch(r -> r.getUserRole() != null)
                ? userRepository.lockActiveAdmins() : List.<User>of();
        var lookup = studentLookup(requests.stream().map(UpdateUsersRequest::getStudentId).toList());
        boolean rankingChanged = false;
        for (UpdateUsersRequest request : requests) {
            User user = lookup.apply(request.getStudentId());

            // 회원 등급 수정
            BaseStatus previousStatus = user.getStatus();
            if (request.getUserRole() != null) {
                updateUserStatus(user, request.getUserRole());
                MemberAdministrationAudit.record(authMember.getId(), user.getId(), "role", request.getUserRole());
            }
            rankingChanged |= previousStatus != user.getStatus();

            // 페이서 여부 수정
            if (request.getIsPacer() != null) {
                user.updatePacer(request.getIsPacer());
                MemberAdministrationAudit.record(authMember.getId(), user.getId(), "pacer", String.valueOf(request.getIsPacer()));
            }
        }
        if (!activeAdmins.isEmpty() && userRepository.countActiveAdmins() == 0) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,
                    "활성 관리자 한 명 이상이 필요합니다.");
        }
        if (rankingChanged) events.publishEvent(RankingChanged.members());
    }

    // 페이서 조회
    public List<ReadPacersResponse> getPacers(AuthMember authMember) {
        User user = userRepository.findById(authMember.getId())
                .orElseThrow(() -> new UserException(BaseResponseStatus.USER_NOT_FOUND));


        boolean isAuthorized = user.getUserRole() == UserRole.ADMIN ||
                (user.getUserRole() == UserRole.MEMBER && Boolean.TRUE.equals(user.getIsPacer()));
        if (!isAuthorized) {
            throw new UserException(BaseResponseStatus.UNAUTHORIZED_USER);
        }

        return userRepository.findByIsPacerAndStatus(Boolean.TRUE, BaseStatus.ACTIVE)
                .stream()
                .map(ReadPacersResponse::of)
                .collect(Collectors.toList());
    }

    // 페이서 업데이트
    @Transactional
    public void authorizePacer(AuthMember authMember, List<AuthorizePacerRequest> requests) {
        // 운영진 권한 검증
        if(!authMember.isAdmin()) {
            throw new UserException(BaseResponseStatus.UNAUTHORIZED_USER);
        }

        if (requests.stream().anyMatch(Objects::isNull)) throw new UserException(BaseResponseStatus.INVALID_FIELD);
        var lookup = studentLookup(requests.stream().map(AuthorizePacerRequest::getStudentId).toList());
        requests.forEach(request -> {
            User user = lookup.apply(request.getStudentId());

            user.updatePacer(request.getIsPacer());
                MemberAdministrationAudit.record(authMember.getId(), user.getId(), "pacer", String.valueOf(request.getIsPacer()));
        });
    }

    private Function<String, User> studentLookup(List<String> studentIds) {
        // Repeated mutations rely on the original query's auto-flush and @PreUpdate callbacks.
        if (studentIds.size() < 2 || new HashSet<>(studentIds).size() != studentIds.size()) {
            return this::requireStudent;
        }
        Map<String, User> byStudentId = new HashMap<>();
        for (int start = 0; start < studentIds.size(); start += STUDENT_LOOKUP_BATCH_SIZE) {
            int end = Math.min(start + STUDENT_LOOKUP_BATCH_SIZE, studentIds.size());
            userRepository.lockStudents(studentIds.subList(start, end))
                    .forEach(user -> byStudentId.put(user.getStudentId(), user));
        }
        // Preserve error order and the database's equality rules (including collation and nulls).
        return byStudentId.keySet().containsAll(studentIds) ? byStudentId::get : this::requireStudent;
    }

    private User requireStudent(String studentId) {
        return userRepository.findForRenewal(studentId)
                .orElseThrow(() -> new UserException(BaseResponseStatus.USER_NOT_FOUND));
    }

    // 임시 비밀번호 발급
    @Transactional
    public String resetUserPassword(AuthMember authMember, Long userId) {
        // 1. 운영진 권한 검증
        if(!authMember.isAdmin()) {
            throw new UserException(BaseResponseStatus.UNAUTHORIZED_USER);
        }

        // 2. 유저 조회
        User user = userRepository.findForUpdate(userId)
                .orElseThrow(() -> new UserException(BaseResponseStatus.USER_NOT_FOUND));

        // 3. 임시 비밀번호 생성 (8~20자, 영문+숫자+특수문자 포함)
        String tempPassword = generateTempPassword();

        // 4. 비밀번호 인코딩 후 업데이트
        String encodedPassword = passwordEncoder.encode(tempPassword);
        user.issueTemporaryPassword(encodedPassword);
        MemberAdministrationAudit.record(authMember.getId(), userId, "temporary_password", "issued");

        return tempPassword;
    }

    private void updateUserStatus(User user, String userRole) {
        switch (userRole.toUpperCase()) {
            case "NEW_MEMBER" -> {
                user.updateUserRole(UserRole.NEW_MEMBER);
                user.updateStatus(BaseStatus.ACTIVE);
            }
            case "MEMBER" -> {
                user.updateUserRole(UserRole.MEMBER);
                user.updateStatus(BaseStatus.ACTIVE);
            }
            case "ADMIN" -> {
                user.updateUserRole(UserRole.ADMIN);
                user.updateStatus(BaseStatus.ACTIVE);
            }
            case "INACTIVE" -> {
                user.updateStatus(BaseStatus.INACTIVE);
            }
            default -> throw new UserException(BaseResponseStatus.INVALID_USER_ROLE);
        }
    }

    private String generateTempPassword() {
        String upper = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
        String lower = "abcdefghijklmnopqrstuvwxyz";
        String digits = "0123456789";
        String special = "!@#$%^&*()_+-=[]{};':\"\\|,.<>/?";
        String all = upper + lower + digits + special;

        SecureRandom random = new SecureRandom();
        StringBuilder password = new StringBuilder();

        // 각 조건 최소 1개씩 보장
        password.append(upper.charAt(random.nextInt(upper.length())));
        password.append(lower.charAt(random.nextInt(lower.length())));
        password.append(digits.charAt(random.nextInt(digits.length())));
        password.append(special.charAt(random.nextInt(special.length())));

        // 나머지 채우기
        for (int i = 4; i < 10; i++) {
            password.append(all.charAt(random.nextInt(all.length())));
        }

        // 셔플
        List<Character> passwordChars = password.chars()
                .mapToObj(c -> (char) c)
                .collect(Collectors.toList());
        Collections.shuffle(passwordChars);

        return passwordChars.stream()
                .map(String::valueOf)
                .collect(Collectors.joining());
    }
}
