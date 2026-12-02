package RIKU.server.domains.run.pacer.entity;

import RIKU.server.global.entity.BaseEntity;
import RIKU.server.domains.run.post.entity.Post;
import RIKU.server.domains.user.entity.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "pacer", uniqueConstraints = @UniqueConstraint(name="uq_pacer_post_user", columnNames={"post_id","user_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Pacer extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "pacer_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;  // 참여한 사용자

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "post_id")
    private Post post;

    @Column(name = "pacer_group")
    private String group;

    private String pace;

    private String distance;


    private Pacer (User user, Post post, String group, String pace, String distance) {
        this.user = user;
        this.post = post;
        this.group = group;
        this.pace = pace;
        this.distance = distance;
    }

    public static Pacer create (User user, Post post, String group, String pace, String distance) {
        return new Pacer(user, post, group, pace, distance);
    }

    public void updateDetails(String group, String pace, String distance) {
        this.group = group;
        this.pace = pace;
        this.distance = distance;
    }
}
