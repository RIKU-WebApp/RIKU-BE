package RIKU.server.domains.user.entity;

import RIKU.server.global.entity.BaseEntity;
import jakarta.annotation.Nullable;
import jakarta.persistence.*;
import lombok.*;

@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "users")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "user_id")
    private Long id;

    private String name;

    @Column(name = "student_id", unique = true)
    private String studentId; // 학번

    private String password;

    @Column(unique = true)
    @Nullable
    private String phone;

    private String college; // 단과대학

    private String major; // 학과

    @Column(name = "profile_image_url")
    @Nullable
    private String profileImageUrl;

    @Column(name = "user_role")
    @Enumerated(EnumType.STRING)
    private UserRole userRole;

    @Column(name = "is_pacer")
    private Boolean isPacer;

    private boolean rankingExcluded;
    private boolean rankingTabHidden;
    private String sessionVersion;
    private java.time.Instant temporaryPasswordExpiresAt;

    @Override
    public void updateStatus(RIKU.server.global.entity.BaseStatus status) {
        if (getStatus() != status) sessionVersion = java.util.UUID.randomUUID().toString();
        super.updateStatus(status);
    }

    public void issueTemporaryPassword(String hash) {
        password = hash;
        temporaryPasswordExpiresAt = java.time.Instant.now().plus(java.time.Duration.ofHours(1));
    }

    private User(String studentId, String password, String name, String college, String major, String phone, UserRole userRole, Boolean isPacer) {
        this.studentId = studentId;
        this.password = password;
        this.name = name;
        this.college = college;
        this.major = major;
        this.phone = phone;
        this.userRole = userRole;
        this.isPacer = isPacer;
    }

    public static User create(String studentId, String password, String name, String college, String major, String phone) {
        return new User(studentId, password, name, college, major, phone, UserRole.NEW_MEMBER, Boolean.FALSE);
    }

    public void updateProfile(String phone, String password, String profileImageUrl) {
        this.phone = phone;
        this.password = password;
        this.profileImageUrl = profileImageUrl;
    }

    public void updatePacer(Boolean isPacer) { this.isPacer = isPacer; }

    public void updateUserRole(UserRole userRole) {
        if (this.userRole != userRole) sessionVersion = java.util.UUID.randomUUID().toString();
        this.userRole = userRole;
    }

    public void updatePassword(String password) {
        this.password = password;
        temporaryPasswordExpiresAt = null;
    }
}
