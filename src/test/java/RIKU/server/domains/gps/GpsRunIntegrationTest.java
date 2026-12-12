package RIKU.server.domains.gps;

import RIKU.server.config.SecurityConfig;
import RIKU.server.domains.community.CommunityService;
import RIKU.server.domains.user.entity.User;
import RIKU.server.domains.user.entity.UserRole;
import RIKU.server.domains.user.repository.UserRepository;
import RIKU.server.global.entity.BaseStatus;
import RIKU.server.security.AuthMember;
import RIKU.server.security.JwtTokenProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// The concurrency case commits real transactions. Do not reuse the shared
// admin or recruitment database across independently cached test contexts.
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:gps_runs;MODE=MySQL")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class GpsRunIntegrationTest {
    private static final String ROOT = "/user/gps-runs";
    private static final String ID = "4294967295-2-3-4";
    private static final String PATH = ROOT + "/" + ID;
    private static final String BODY = """
            {"id":"4294967295-2-3-4","startedAt":1717000000000.125,"elapsedMs":5000.25,
             "distanceM":12.375,"activeMs":4000.125,"finished":true,"revision":11,"pointCount":2,
             "points":[
                {"lat":37.12345678,"lng":127,"accuracy":5,"t":1717000000000.125,
                 "segment":0,"distanceM":0,"activeMs":0},
                {"lat":37.12356789,"lng":127,"accuracy":4,"t":1717000004000.5,"speed":null,
                 "segment":0,"distanceM":12.375,"activeMs":4000.125}
             ]}
            """;
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider jwt;
    @Autowired GpsRunService service;
    @Autowired CommunityService community;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired jakarta.persistence.EntityManager entityManager;

    private User member(UserRole role) {
        User user = User.create(UUID.randomUUID().toString(), "hash", "테스트", "단과대", "학과", null);
        user.updateUserRole(role);
        return users.saveAndFlush(user);
    }

    private String token(User user) {
        var authorities = AuthorityUtils.createAuthorityList(user.getUserRole().getRole());
        var actor = AuthMember.of(user.getId(), user.getStudentId(), null, authorities, user.getStatus());
        return jwt.createToken(new UsernamePasswordAuthenticationToken(actor, null, authorities)).getAccessToken();
    }

    private MockHttpServletRequestBuilder upload(String token, String body) {
        return put(PATH).header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void allOperationsRequireAuthenticationAndAnAdminCannotAccessOtherRunners() throws Exception {
        for (var request : List.of(get(ROOT), get(PATH), put(PATH), delete(PATH), delete(PATH + "/route"))) {
            mvc.perform(request).andExpect(status().isUnauthorized());
        }
        var owner = token(member(UserRole.MEMBER));
        var other = token(member(UserRole.ADMIN));
        mvc.perform(upload(owner, BODY)).andExpect(status().isOk());
        mvc.perform(get(ROOT).header("Authorization", other)).andExpect(status().isOk())
                .andExpect(jsonPath("$.result").isArray()).andExpect(jsonPath("$.result.length()").value(0));
        for (var request : List.of(get(PATH), delete(PATH), delete(PATH + "/route"))) {
            mvc.perform(request.header("Authorization", other)).andExpect(status().isNotFound());
        }
        mvc.perform(upload(other, BODY.replace("5000.25", "6000"))).andExpect(status().isOk());
        mvc.perform(delete(PATH).header("Authorization", other)).andExpect(status().isOk());
        mvc.perform(get(PATH).header("Authorization", owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.elapsedMs").value(5000.25));
    }

    @Test
    void repeatUploadRoundTripsDecimalsAndHistoryNeverExposesPointsOrCreditsMileage() throws Exception {
        User user = member(UserRole.NEW_MEMBER);
        String token = token(user);
        for (int i = 0; i < 2; i++) {
            mvc.perform(upload(token, BODY)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.isSuccess").value(true))
                    .andExpect(jsonPath("$.result.pointCount").value(2))
                    .andExpect(jsonPath("$.result.points").doesNotExist());
        }
        mvc.perform(upload(token, BODY.replace("37.12356789", "37.12357890"))).andExpect(status().isConflict());
        mvc.perform(get(ROOT).header("Authorization", token))
                .andExpect(jsonPath("$.result.length()").value(1))
                .andExpect(jsonPath("$.result[0].id").value(ID))
                .andExpect(jsonPath("$.result[0].points").doesNotExist());
        mvc.perform(get(PATH).header("Authorization", token)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.result.startedAt").value(1717000000000.125))
                .andExpect(jsonPath("$.result.activeMs").value(4000.125))
                .andExpect(jsonPath("$.result.points[1].lat").value(37.12356789))
                .andExpect(jsonPath("$.result.points[1].t").value(1717000004000.5))
                .andExpect(jsonPath("$.result.userId").doesNotExist());
        var activity = community.activity(user.getId());
        assertTrue(activity.records().isEmpty());
        assertEquals(0, activity.verifiedKm().signum());
        assertEquals(0, activity.personalKm().signum());
    }

    @Test
    void removingRouteKeepsStatsAndStaleUploadCannotRestoreIt() throws Exception {
        User owner = member(UserRole.MEMBER);
        String token = token(owner);
        mvc.perform(upload(token, BODY)).andExpect(status().isOk());
        for (int i = 0; i < 2; i++) {
            mvc.perform(delete(PATH + "/route").header("Authorization", token)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.result.revision").value(12))
                    .andExpect(jsonPath("$.result.pointCount").value(0));
            entityManager.flush();
            entityManager.clear();
            assertEquals(1, jdbc.queryForObject(
                    "select count(*) from gps_run where user_id = ? and route is null and point_count = 0",
                    Integer.class, owner.getId()));
        }
        mvc.perform(upload(token, BODY)).andExpect(status().isConflict());
        var result = mvc.perform(get(PATH).header("Authorization", token))
                .andExpect(jsonPath("$.result.distanceM").value(12.375))
                .andExpect(jsonPath("$.result.activeMs").value(4000.125))
                .andExpect(jsonPath("$.result.points.length()").value(0))
                .andReturn().getResponse();
        mvc.perform(upload(token, mapper.readTree(result.getContentAsByteArray()).path("result").toString()))
                .andExpect(status().isOk());
        mvc.perform(delete(PATH).header("Authorization", token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.deleted").value(true));
        mvc.perform(get(PATH).header("Authorization", token)).andExpect(status().isNotFound());
    }

    @Test
    void rejectsMalformedIncompleteOrInconsistentSamplesWithoutEchoingCoordinates() throws Exception {
        String token = token(member(UserRole.MEMBER));
        for (String invalid : List.of(
                BODY.replace(ID, "1-2-3-4"), BODY.replace("true", "false"),
                BODY.replace("37.12356789", "91"), BODY.replace("\"lng\":127", "\"lng\":-181"),
                BODY.replace("\"lng\":127,", ""), BODY.replace("\"lat\":37.12345678", "\"lat\":null"),
                BODY.replace("37.12356789", "1e500"), BODY.replace("37.12356789", "\"37.12356789\""),
                BODY.replace("\"accuracy\":5", "\"accuracy\":36"), BODY.replace("5000.25", "3999"),
                BODY.replace("\"segment\":0", "\"segment\":1"), BODY.replace("\"pointCount\":2", "\"pointCount\":3"),
                BODY.replace("\"pointCount\":2", "\"pointCount\":2.5"), BODY.replace("\"revision\":11", "\"revision\":0"),
                BODY.replace("\"finished\":true", "\"finished\":true,\"userId\":1"),
                BODY.replace("\"finished\":true", "\"finished\":false,\"finished\":true"), BODY + "{}",
                BODY.replaceFirst("12.375", "12.376"))) {
            mvc.perform(upload(token, invalid)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.isSuccess").value(false))
                    .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("37.123"))));
        }
        for (String id : List.of("4294967296-2-3-4", "1-2-3", "a-b-c-d")) {
            mvc.perform(put(ROOT + "/" + id).header("Authorization", token)
                    .contentType(MediaType.APPLICATION_JSON).content(BODY.replace(ID, id)))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(get(ROOT).header("Authorization", token)).andExpect(jsonPath("$.result.length()").value(0));
    }

    @Test
    void limitsSamplesAndRawBodyIncludingUnknownContentLength() throws Exception {
        String token = token(member(UserRole.MEMBER));
        mvc.perform(upload(token, BODY.replace("\"pointCount\":2", "\"pointCount\":20001")))
                .andExpect(status().isPayloadTooLarge());
        var request = new MockHttpServletRequest() {
            @Override public long getContentLengthLong() { return -1; }
        };
        request.setContent(new byte[4 * 1024 * 1024 + 1]);
        var failure = assertThrows(ResponseStatusException.class, () -> SavedRun.read(ID, request));
        assertEquals(413, failure.getStatusCode().value());
    }

    @Test
    void revocationBlocksAccessAndDeletingAccountCascadesToPrivateArchive() throws Exception {
        User user = member(UserRole.MEMBER);
        String token = token(user);
        mvc.perform(upload(token, BODY)).andExpect(status().isOk());
        user.updateStatus(BaseStatus.INACTIVE);
        users.flush();
        mvc.perform(get(PATH).header("Authorization", token)).andExpect(status().isUnauthorized());
        assertEquals(1, count(user));
        users.delete(user);
        users.flush();
        assertEquals(0, count(user));
    }

    private Integer count(User user) {
        return jdbc.queryForObject("select count(*) from gps_run where user_id = ?", Integer.class, user.getId());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void twoSimultaneousFirstUploadsCommitExactlyOneCopy() throws Exception {
        User user = member(UserRole.MEMBER);
        var data = mapper.readValue(BODY, SavedRun.class);
        var start = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<RunSummary> save = () -> {
                start.await(5, TimeUnit.SECONDS);
                return service.save(user.getId(), data);
            };
            var first = pool.submit(save);
            var second = pool.submit(save);
            assertEquals(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
            assertEquals(1, count(user));
        } finally {
            pool.shutdownNow();
            users.delete(user);
        }
    }

    @Test
    void nativeOriginsOnlyApplyToDevelopmentAndTestProfiles() throws Exception {
        for (String origin : List.of("capacitor://localhost", "https://localhost", "http://localhost")) {
            // MockMvc's default server is http://localhost, which would be same-origin.
            mvc.perform(options("http://127.0.0.1:18089" + PATH).header("Origin", origin)
                            .header("Access-Control-Request-Method", "PUT")
                            .header("Access-Control-Request-Headers", "Authorization,Content-Type"))
                    .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", origin));
            for (String profile : List.of("local", "dev", "prod", "prodDB")) {
                var env = new MockEnvironment().withProperty("riku.cors.origins", "https://riku.run");
                if (profile.startsWith("prod")) env.setActiveProfiles(profile, "test");
                else env.setActiveProfiles(profile);
                var source = new SecurityConfig(jwt, env).corsConfigurationSource();
                var config = source.getCorsConfiguration(new MockHttpServletRequest("OPTIONS", PATH));
                assertNotNull(config);
                assertEquals(profile.startsWith("prod") ? null : origin, config.checkOrigin(origin));
            }
        }
        mvc.perform(options(PATH).header("Origin", "https://localhost.example.org")
                .header("Access-Control-Request-Method", "PUT")).andExpect(status().isForbidden());
    }
}
