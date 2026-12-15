package RIKU.server.domains.community;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

interface RunCertificateRepository extends JpaRepository<RunCertificate, Long> {
    @Query(value="select coalesce(sum(size_bytes), 0) + (select coalesce(sum(octet_length(image)),0) from run_certificate where user_id=:id and size_bytes is null) from run_certificate where user_id = :id", nativeQuery=true)
    long storedBytes(Long id);

    interface Summary {
        Long getId();
        String getTitle();
        LocalDate getDate();
        java.math.BigDecimal getDistanceKm();
    }
    List<Summary> findByUserIdAndIdLessThanOrderByIdDesc(Long userId, Long before, org.springframework.data.domain.Pageable page);
    long countByUserId(Long userId);

    @Query("select c.image from RunCertificate c where c.id = :id and c.userId = :userId")
    Optional<byte[]> findImage(Long id, Long userId);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.transaction.annotation.Transactional
    @Query("delete from RunCertificate c where c.id = :id and c.userId = :userId")
    int deleteOwned(Long id, Long userId);
}
