package RIKU.server.domains.user.service;

import RIKU.server.domains.point.ranking.RankingChanged;
import org.springframework.context.ApplicationEventPublisher;
import RIKU.server.infra.storage.S3Uploader;

import RIKU.server.domains.season.SeasonProvider;
import RIKU.server.domains.user.dto.request.UpdateProfileRequest;
import RIKU.server.domains.user.dto.request.SignUpUserRequest;
import RIKU.server.domains.user.dto.response.ReadUserProfileDetailResponse;
import RIKU.server.domains.user.dto.response.ReadUserProfileResponse;
import RIKU.server.domains.run.participant.entity.ParticipantStatus;
import RIKU.server.domains.point.entity.PointType;
import RIKU.server.domains.user.entity.User;
import RIKU.server.domains.point.entity.UserPoint;
import RIKU.server.domains.run.participant.repository.ParticipantRepository;
import RIKU.server.domains.point.repository.UserPointRepository;
import RIKU.server.domains.user.repository.UserRepository;
import RIKU.server.security.AuthMember;
import RIKU.server.global.response.BaseResponseStatus;
import RIKU.server.global.util.DateTimeUtils;
import RIKU.server.domains.user.exception.UserException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.dao.DataIntegrityViolationException;
import org.hibernate.exception.ConstraintViolationException;
import RIKU.server.domains.user.exception.SignupConflictException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Service
@Slf4j
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class UserService {

    private final ApplicationEventPublisher events;

    private final RIKU.server.domains.community.SemesterScores semesterScores;
    private final UserRepository userRepository;
    private final UserPointRepository userPointRepository;
    private final ParticipantRepository participantRepository;
    private final PasswordEncoder passwordEncoder;
    private final S3Uploader s3Uploader;
    private final SeasonProvider seasonProvider;

    // 회원가입
    @Transactional
    public Long signUp(SignUpUserRequest request) {
        if (userRepository.existsByStudentId(request.getStudentId())) {
            throw SignupConflictException.studentId();
        }
        String phone = request.getPhone();
        if (phone != null) {
            String digits = phone.replace("-", "");
            String prefix = digits.substring(0, 3);
            String middle = digits.substring(3, digits.length() - 4);
            String end = digits.substring(digits.length() - 4);
            // Existing members may have either or both separators.
            if (userRepository.existsByPhoneIn(List.of(digits, prefix + "-" + middle + end,
                    prefix + middle + "-" + end, prefix + "-" + middle + "-" + end))) {
                throw SignupConflictException.phone();
            }
        }
        String encodedPassword = passwordEncoder.encode(request.getPassword());
        User user = request.toEntity(request, encodedPassword);
        Long userId = saveAccount(user).getId();
        events.publishEvent(RankingChanged.members());
        return userId;
    }

    private User saveAccount(User user) {
        try {
            return userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException failure) {
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof ConstraintViolationException violation && violation.getConstraintName() != null) {
                    String key = violation.getConstraintName().toLowerCase(java.util.Locale.ROOT);
                    if (key.contains("uq_phone_normalized") || key.contains("ukdu5v5sr43g5bfnji4vb8hg5s3")) {
                        throw SignupConflictException.phone();
                    }
                    if (key.contains("ukqh3otyipv2k9hqte4a1abcyhq")) throw SignupConflictException.studentId();
                }
            }
            throw failure;
        }
    }

    // 마이페이지 조회
    public ReadUserProfileResponse getProfile(AuthMember authMember, LocalDate date) {
        // 1. 유저 조회
        User user = userRepository.findById(authMember.getId())
                .orElseThrow(() -> new UserException(BaseResponseStatus.USER_NOT_FOUND));

        // 2. 유저 포인트 총합
        LocalDateTime fromUtc = seasonProvider.seasonStartUtc();
        LocalDateTime until = seasonProvider.seasonEndUtc();
        int totalPoints = semesterScores.points(user.getId(),fromUtc,until).orElseGet(() -> until == null
                ? userPointRepository.sumPointsByUserSince(user, fromUtc)
                : userPointRepository.sumInPeriod(user, fromUtc, until));

        // 3. 출석 완료한 참여내역 수
        int participationCount = participantRepository.countAttendance(user, ParticipantStatus.ATTENDED, fromUtc, until);

        // 4. 해당 월의 출석 현황 리스트
        LocalDate startDate = date.withDayOfMonth(1);

        LocalDateTime startDateTime = DateTimeUtils.startOfDayUtc(startDate);
        LocalDateTime endDateTime = DateTimeUtils.startOfDayUtc(startDate.plusMonths(1));

        List<LocalDateTime> dateTimes = userPointRepository.findAttendanceDatesInMonth(user, PointType.ADD_ATTENDANCE, startDateTime, endDateTime);
        List<LocalDate> attendanceDates = dateTimes.stream()
                .map(DateTimeUtils::toUserLocalDate)
                .distinct()
                .toList();

        return ReadUserProfileResponse.of(user, totalPoints, participationCount, attendanceDates);
    }

    // 마이페이지 상세조회
    public ReadUserProfileDetailResponse getProfileDetail(AuthMember authMember) {
        // 유저 조회
        User user = userRepository.findById(authMember.getId())
                .orElseThrow(() -> new UserException(BaseResponseStatus.USER_NOT_FOUND));

        return ReadUserProfileDetailResponse.of(user);
    }

    // 마이페이지 수정
    @Transactional
    public void updateProfile(AuthMember authMember, UpdateProfileRequest request) {
        // 유저 조회
        User user = userRepository.findForUpdate(authMember.getId())
                .orElseThrow(() -> new UserException(BaseResponseStatus.USER_NOT_FOUND));

        // 전화번호 업데이트 (입력값이 있는 경우만 변경)
        String phone = (request.getPhone() != null && !request.getPhone().isEmpty()) ? request.getPhone() : user.getPhone();

        if (request.getPhone() != null && !request.getPhone().isBlank()) {
            phone = request.getPhone().replace("-", "");
            if (userRepository.countOtherPhones(phone, user.getId()) != 0) throw SignupConflictException.phone();
        }
        if (request.getPassword() != null && !request.getPassword().isEmpty() &&
                (request.getCurrentPassword() == null || !passwordEncoder.matches(request.getCurrentPassword(), user.getPassword()))) {
            throw new UserException(BaseResponseStatus.INVALID_PASSWORD);
        }
        // 비밀번호 업데이트 (입력값이 있는 경우만 변경)
        String password = (request.getPassword() != null && !request.getPassword().isEmpty())
                ? passwordEncoder.encode(request.getPassword())
                : user.getPassword();

        // 프로필 이미지 업데이트
        String profileImageUrl = user.getProfileImageUrl();
        MultipartFile requestImg =  request.getUserProfileImg();

        if (requestImg != null && !requestImg.isEmpty()) {
            try {
                // 기존 이미지가 있다면 삭제
                if (profileImageUrl != null) {
                    s3Uploader.deleteFileByUrl(profileImageUrl);
                }
                // 새 이미지 업로드
                profileImageUrl = s3Uploader.upload(requestImg, "profileImg");
            } catch (IOException e) {
                throw new UserException(BaseResponseStatus.PROFILE_IMAGE_UPLOAD_FAILED);
            }
        } else if (requestImg != null && requestImg.isEmpty()) {
            // 사용자가 기존 프로필 이미지를 삭제하려는 경우
            if (profileImageUrl != null) {
                s3Uploader.deleteFileByUrl(profileImageUrl);
            }
            profileImageUrl = null;
        }

        // 프로필 업데이트
        boolean rankingChanged = !Objects.equals(user.getProfileImageUrl(), profileImageUrl);
        user.updateProfile(phone, password, profileImageUrl);
        saveAccount(user);
        if (rankingChanged) events.publishEvent(RankingChanged.members());
    }

    // 출석하기
    @Transactional
    public void attendProfile(AuthMember authMember) {
        // 1. 유저 조회
        User user = userRepository.findForUpdate(authMember.getId())
                .orElseThrow(() -> new UserException(BaseResponseStatus.USER_NOT_FOUND));

        // 2. UTC 기준 날짜로 변환
        LocalDateTime now = LocalDateTime.now(java.time.ZoneOffset.UTC);
        LocalDate kstToday = DateTimeUtils.toUserLocalDate(now);
        LocalDateTime utcStartOfToday = DateTimeUtils.startOfDayUtc(kstToday);
        LocalDateTime utcEndOfToday = DateTimeUtils.endOfDayUtc(kstToday);

        // 3. 출석 중복 확인 (UTC 기준 검사)
        if(userPointRepository.existsByUserAndPointTypeAndCreatedAtBetween(user, PointType.ADD_ATTENDANCE, utcStartOfToday, utcEndOfToday)) {
            throw new UserException(BaseResponseStatus.ALREADY_ATTENDED_TODAY);
        }

        // 3. 출석 포인트 1점 적립
        UserPoint userPoint = UserPoint.dailyCheckIn(user, now);
        userPointRepository.save(userPoint);
        events.publishEvent(new RIKU.server.domains.community.BadgeMembersChanged(java.util.Set.of(user.getId())));
        events.publishEvent(RankingChanged.points(List.of(userPoint)));
    }
}
