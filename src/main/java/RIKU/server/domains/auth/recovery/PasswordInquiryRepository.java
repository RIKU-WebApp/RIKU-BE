package RIKU.server.domains.auth.recovery;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;

interface PasswordInquiryRepository extends JpaRepository<PasswordInquiry, Long> {
    // InnoDB takes an exclusive row lock on both the insert and duplicate-update paths.
    @Modifying
    @Query(value = """
            INSERT INTO password_inquiry_lock (slot) VALUES (:slot)
            ON DUPLICATE KEY UPDATE slot = :slot
            """, nativeQuery = true)
    void lockSubmissionSlot(int slot);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PasswordInquiry p where p.id=:id")
    java.util.Optional<PasswordInquiry> findForUpdate(long id);

    @Modifying
    @Query("delete from PasswordInquiry p where p.completedAt <= :cutoff")
    int purge(Instant cutoff);

    boolean existsByStudentIdAndNameAndMajorAndPhoneAndCreatedAtAfter(
            String studentId, String name, String major, String phone, Instant cutoff);
}
