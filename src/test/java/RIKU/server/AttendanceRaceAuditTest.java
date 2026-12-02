package RIKU.server;

import RIKU.server.domains.user.entity.User;
import RIKU.server.domains.user.repository.UserRepository;
import RIKU.server.domains.user.service.UserService;
import RIKU.server.global.entity.BaseStatus;
import RIKU.server.security.AuthMember;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.context.ActiveProfiles;
import RIKU.server.domains.user.exception.UserException;
import RIKU.server.global.response.BaseResponseStatus;
import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:release_race;MODE=MySQL;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class AttendanceRaceAuditTest {
    @Autowired UserRepository users;
    @Autowired UserService service;
    @Autowired JdbcTemplate jdbc;

    @Test void overlappingCheckInsAwardOnePointForTheKoreanDay() throws Exception {
        var user = users.saveAndFlush(User.create("900000999","fixture","test","c","m",null));
        var actor = AuthMember.of(user.getId(),user.getStudentId(),"",AuthorityUtils.createAuthorityList("ROLE_MEMBER"),BaseStatus.ACTIVE);
        var ready = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Boolean> request = () -> {
                ready.await(10, TimeUnit.SECONDS);
                try {
                    service.attendProfile(actor);
                    return true;
                } catch (UserException rejected) {
                    assertEquals(BaseResponseStatus.ALREADY_ATTENDED_TODAY, rejected.getStatus());
                    return false;
                }
            };
            var results = pool.invokeAll(List.of(request, request), 30, TimeUnit.SECONDS);
            int successes = 0;
            for (var result : results) if (result.get()) successes++;
            assertEquals(1, successes);
            assertEquals(1, jdbc.queryForObject("SELECT SUM(point) FROM user_point WHERE user_id=? AND point_type='ADD_ATTENDANCE'",Integer.class,user.getId()));
        } finally {
            pool.shutdownNow();
        }
    }
}
