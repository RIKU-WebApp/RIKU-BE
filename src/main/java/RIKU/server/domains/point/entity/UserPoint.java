package RIKU.server.domains.point.entity;

import RIKU.server.domains.user.entity.User;

import RIKU.server.global.entity.BaseEntity;
import RIKU.server.domains.run.post.entity.Post;
import jakarta.annotation.Nullable;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "user_point",
        uniqueConstraints = {@UniqueConstraint(columnNames = {"user_id", "post_id"}),
                @UniqueConstraint(name = "uq_daily_attendance", columnNames = {"user_id", "attendance_day"})})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserPoint extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "point_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @Override
    protected java.time.LocalDateTime creationTime(java.time.LocalDateTime now) {
        return post == null ? (checkInTime == null ? now : checkInTime) : post.getDate();
    }

    @Column(name="attendance_day")
    private java.time.LocalDate attendanceDay;
    @Transient private java.time.LocalDateTime checkInTime;

    public static UserPoint dailyCheckIn(User user, java.time.LocalDateTime now) {
        UserPoint entry = create(user, 1, "오늘의 출석", PointType.ADD_ATTENDANCE);
        entry.checkInTime = now;
        entry.attendanceDay = RIKU.server.global.util.DateTimeUtils.toUserLocalDate(now);
        return entry;
    }

    private int point;  // 적립(+) or 차감(-) 포인트 값

    private String description;

    @Column(name = "point_type")
    @Enumerated(EnumType.STRING)
    private PointType pointType;    // 적립(add), 차감(remove)

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "post_id")
    @Nullable
    private Post post;

    private UserPoint(User user, int point, String description, PointType pointType) {
        this.user = user;
        this.point = point;
        this.description = description;
        this.pointType = pointType;
    }

    public static UserPoint create(User user, int point, String description, PointType pointType) {
        return new UserPoint(user, point, description, pointType);
    }

    public static UserPoint createWithPost(User user, int point, String description, PointType pointType, Post post) {
        UserPoint userPoint = new UserPoint(user, point, description, pointType);
        userPoint.post = post;
        return userPoint;
    }
}
