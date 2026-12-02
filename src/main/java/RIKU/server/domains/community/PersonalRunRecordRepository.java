package RIKU.server.domains.community;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface PersonalRunRecordRepository extends JpaRepository<PersonalRunRecord,Long> {
    List<PersonalRunRecord> findByUserIdOrderByDateDescIdDesc(Long id, org.springframework.data.domain.Pageable page);

    @org.springframework.data.jpa.repository.Query("select coalesce(sum(r.distanceKm), 0) from PersonalRunRecord r where r.userId=:id")
    java.math.BigDecimal totalDistance(Long id);

    @org.springframework.data.jpa.repository.Query("select r from PersonalRunRecord r where r.userId=:id and (r.date<:date or (r.date=:date and r.id<:before)) order by r.date desc, r.id desc")
    List<PersonalRunRecord> before(Long id, java.time.LocalDate date, Long before, org.springframework.data.domain.Pageable page);
}
