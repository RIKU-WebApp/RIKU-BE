package RIKU.server;

import RIKU.server.domains.point.entity.PointType;
import RIKU.server.domains.point.entity.UserPoint;
import RIKU.server.domains.point.repository.UserPointRepository;
import RIKU.server.domains.run.home.service.HomeService;
import RIKU.server.domains.run.participant.entity.Participant;
import RIKU.server.domains.run.participant.repository.ParticipantRepository;
import RIKU.server.domains.run.participant.service.ParticipantService;
import RIKU.server.domains.run.post.entity.Post;
import RIKU.server.domains.run.post.entity.PostStatus;
import RIKU.server.domains.run.post.entity.PostType;
import RIKU.server.domains.run.post.repository.PostRepository;
import RIKU.server.domains.run.post.service.PostService;
import RIKU.server.domains.user.entity.User;
import RIKU.server.domains.user.entity.UserRole;
import RIKU.server.domains.user.repository.UserRepository;
import RIKU.server.domains.user.service.UserService;
import RIKU.server.global.exception.CustomException;
import RIKU.server.security.AuthMember;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:release_rules;MODE=MySQL;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class ReleaseBusinessRulesTest {
    @Autowired UserRepository users;
    @Autowired PostRepository posts;
    @Autowired ParticipantRepository roster;
    @Autowired UserPointRepository points;
    @Autowired ParticipantService attendance;
    @Autowired PostService runs;
    @Autowired UserService profiles;
    @Autowired HomeService home;
    @Autowired RIKU.server.domains.admin.service.AdminService adminService;
    @Autowired JdbcTemplate db;

    private User member() {
        String id = UUID.randomUUID().toString();
        return users.save(User.create(id, "fixture", "Member", "College", "Major", null));
    }

    private AuthMember actor(User user) {
        return AuthMember.builder().id(user.getId()).username(user.getStudentId()).status(user.getStatus())
                .authorities(AuthorityUtils.createAuthorityList(UserRole.NEW_MEMBER.getRole())).build();
    }

    private Post post(User owner, PostType type, String title, LocalDateTime date) {
        return posts.save(Post.create(owner, title, "Park", date, "Run", null, type));
    }

    private void attended(Post post, User user) {
        Participant participant = Participant.create(post, user);
        participant.attend();
        roster.save(participant);
    }

    private void allowBusinessRejection(Runnable operation) {
        try {
            operation.run();
        } catch (CustomException | ResponseStatusException acceptable) {
            // A rejected operation must leave the stored state unchanged.
        }
    }

    @Test void canceledRunKeepsItsStatusAndAwardsNoPointsWhenClosed() {
        User owner = member();
        User runner = member();
        Post run = post(owner, PostType.FLASH, "Canceled", LocalDateTime.now(ZoneOffset.UTC).minusHours(1));
        attended(run, runner);
        runs.cancelPost(actor(owner), "flash", run.getId());
        allowBusinessRejection(() -> attendance.closeRun("flash", run.getId(), actor(owner)));
        assertAll(
                () -> assertEquals(PostStatus.CANCELED, posts.findById(run.getId()).orElseThrow().getPostStatus()),
                () -> assertEquals(0, points.findByPostIdAndUserIdIn(run.getId(), List.of(owner.getId(), runner.getId())).size()));
    }

    @Test void closedRunKeepsItsStatusWhenCanceled() {
        User owner = member();
        Post run = post(owner, PostType.FLASH, "Closed", LocalDateTime.now(ZoneOffset.UTC).minusHours(1));
        attendance.closeRun("flash", run.getId(), actor(owner));
        allowBusinessRejection(() -> runs.cancelPost(actor(owner), "flash", run.getId()));
        assertEquals(PostStatus.CLOSED, posts.findById(run.getId()).orElseThrow().getPostStatus());
    }

    @Test void checkedInRunnerRemainsOnRosterAfterCancellation() {
        User owner = member();
        User runner = member();
        Post run = post(owner, PostType.FLASH, "Checked in", LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1));
        attended(run, runner);
        allowBusinessRejection(() -> attendance.joinRun("flash", run.getId(), null, actor(runner)));
        assertEquals(1, roster.countByPostId(run.getId()));
    }

    @Test void invalidClosingEditRollsBackOtherEditsAndSettlement() throws Exception {
        User owner = member();
        User runner = member();
        Post run = post(owner, PostType.EVENT, "Event", LocalDateTime.now(ZoneOffset.UTC).minusHours(1));
        roster.save(Participant.create(run, runner));
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var type = RIKU.server.domains.run.participant.dto.request.ManualAttendParticipantRequest.class;
        var valid = mapper.convertValue(java.util.Map.of("userId", runner.getId(), "isAttend", true), type);
        var missing = mapper.convertValue(java.util.Map.of("userId", -1, "isAttend", true), type);
        assertThrows(CustomException.class,
                () -> attendance.closeWithAttendance("event", run.getId(), actor(owner), List.of(valid, missing)));
        assertEquals(PostStatus.NOW, posts.findById(run.getId()).orElseThrow().getPostStatus());
        assertEquals(RIKU.server.domains.run.participant.entity.ParticipantStatus.PENDING,
                roster.findByPostAndUser(run, runner).orElseThrow().getParticipantStatus());
        assertFalse(points.existsByUserIdAndPostId(runner.getId(), run.getId()));
    }

    @Test void concurrentAdminDemotionsRetainOneActiveAdministrator() throws Exception {
        User first = member(), second = member();
        for (var user : List.of(first, second)) {
            user.updateUserRole(UserRole.ADMIN);
            users.saveAndFlush(user);
        }
        var start = new java.util.concurrent.CyclicBarrier(2);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var futures = List.of(first, second).stream().map(user -> pool.submit(() -> {
                var actor = AuthMember.builder().id(user.getId()).username(user.getStudentId()).status(user.getStatus())
                        .authorities(AuthorityUtils.createAuthorityList(UserRole.ADMIN.getRole())).build();
                var request = new com.fasterxml.jackson.databind.ObjectMapper().convertValue(
                        java.util.Map.of("studentId", user.getStudentId(), "userRole", "MEMBER"),
                        RIKU.server.domains.admin.dto.request.UpdateUsersRequest.class);
                start.await(5, java.util.concurrent.TimeUnit.SECONDS);
                try {
                    adminService.updateUsers(actor, List.of(request));
                    return true;
                } catch (ResponseStatusException conflict) {
                    assertEquals(409, conflict.getStatusCode().value());
                    return false;
                }
            })).toList();
            int changed = 0;
            for (var result : futures) if (result.get(10, java.util.concurrent.TimeUnit.SECONDS)) changed++;
            assertEquals(1, changed);
            assertEquals(1, users.countActiveAdmins());
        } finally { pool.shutdownNow(); }
    }

    @org.springframework.boot.test.mock.mockito.MockBean RIKU.server.infra.storage.S3Uploader storage;

    @Test void slowUploadAllowsClosingAndDiscardsTheObsoleteCover() throws Exception {
        var creator = member();
        var run = post(creator, PostType.EVENT, "Slow cover", LocalDateTime.now(ZoneOffset.UTC).minusHours(1));
        var request = new RIKU.server.domains.run.post.dto.request.UpdatePostRequest();
        var cover = new org.springframework.mock.web.MockMultipartFile("postImage", new byte[]{1, 2});
        request.setPostImage(cover);
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        org.mockito.Mockito.when(storage.upload(cover, "postImg")).thenAnswer(invocation -> {
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
            entered.countDown();
            assertTrue(release.await(10, java.util.concurrent.TimeUnit.SECONDS));
            return "https://media.example.test/new-cover";
        });
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var edit = pool.submit(() -> runs.updatePost(actor(creator), "event", run.getId(), request));
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            pool.submit(() -> attendance.closeRun("event", run.getId(), actor(creator)))
                    .get(5, java.util.concurrent.TimeUnit.SECONDS);
            release.countDown();
            var rejected = assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> edit.get(5, java.util.concurrent.TimeUnit.SECONDS));
            assertInstanceOf(ResponseStatusException.class, rejected.getCause());
            assertEquals(409, ((ResponseStatusException) rejected.getCause()).getStatusCode().value());
            org.mockito.Mockito.verify(storage).discardUnreferencedUpload("https://media.example.test/new-cover");
            assertNull(posts.findById(run.getId()).orElseThrow().getPostImageUrl());
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test void staleAttendanceConflictKeepsRunOpenAndAwardsNoPoints() {
        User owner = member(), runner = member();
        Post run = post(owner, PostType.EVENT, "Conflict", LocalDateTime.now(ZoneOffset.UTC).minusHours(1));
        attended(run, runner);
        var edit = new com.fasterxml.jackson.databind.ObjectMapper().convertValue(
                java.util.Map.of("userId", runner.getId(), "isAttend", true, "previouslyAttended", false),
                RIKU.server.domains.run.participant.dto.request.ManualAttendParticipantRequest.class);
        var conflict = assertThrows(ResponseStatusException.class,
                () -> attendance.closeWithAttendance("event", run.getId(), actor(owner), List.of(edit)));
        assertEquals(409, conflict.getStatusCode().value());
        assertEquals(PostStatus.NOW, posts.findById(run.getId()).orElseThrow().getPostStatus());
        assertFalse(points.existsByUserIdAndPostId(runner.getId(), run.getId()));
    }

    @Test void decemberCalendarContainsKoreanDecemberFirstOnly() {
        User runner = member();
        for (int month : List.of(11, 12)) {
            var point = points.save(UserPoint.create(runner, 1, "Daily check-in", PointType.ADD_ATTENDANCE));
            LocalDateTime utc = LocalDate.of(2026, month, 1).plusMonths(1).atTime(0, 30).minusHours(9);
            assertEquals(1, db.update("update user_point set created_at = ? where point_id = ?", utc, point.getId()));
        }
        assertEquals(List.of(LocalDate.of(2026, 12, 1)),
                profiles.getProfile(actor(runner), LocalDate.of(2026, 12, 15)).getProfileAttendanceDates());
    }

    @Test void homePrefersUpcomingRunToOverdueUnclosedRun() {
        User owner = member();
        var now = LocalDateTime.now(ZoneOffset.UTC);
        post(owner, PostType.EVENT, "Overdue unclosed run", now.minusDays(5));
        post(owner, PostType.EVENT, "Next scheduled run", now.plusDays(1));
        assertEquals("Next scheduled run", home.getHome(actor(owner)).getEventRun().getTitle());
    }
}
