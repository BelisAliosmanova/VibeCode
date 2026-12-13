package com.vide.vibe.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.BatchSize;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Entity
@Table(
        name = "apps",
        indexes = {
                @Index(name = "idx_apps_owner_id",        columnList = "owner_id"),
                @Index(name = "idx_apps_status",          columnList = "status"),
                @Index(name = "idx_apps_visibility",      columnList = "visibility"),
                @Index(name = "idx_apps_deleted_at",      columnList = "deleted_at"),
                @Index(name = "idx_apps_verified_score",  columnList = "verified_score"),
                @Index(name = "idx_apps_user_rating_avg", columnList = "user_rating_avg"),
                @Index(name = "idx_apps_claimed_at",      columnList = "claimed_at")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class App extends SoftDeletableEntity {

    public enum Status {
        DRAFT, SUBMITTED, APPROVED, REJECTED
    }

    public enum Visibility {
        PUBLIC, PRIVATE
    }

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false,
            foreignKey = @ForeignKey(name = "fk_apps_owner"))
    private User owner;

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
            name = "app_collaborators",
            joinColumns        = @JoinColumn(name = "app_id",  foreignKey = @ForeignKey(name = "fk_colabs_app")),
            inverseJoinColumns = @JoinColumn(name = "user_id", foreignKey = @ForeignKey(name = "fk_colabs_user"))
    )
    @Builder.Default
    private Set<User> collaborators = new LinkedHashSet<>();

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "slug", nullable = false, length = 255)
    private String slug;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "url", length = 2048)
    private String url;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    @Builder.Default
    private Status status = Status.DRAFT;

    @Enumerated(EnumType.STRING)
    @Column(name = "visibility", nullable = false, length = 20)
    @Builder.Default
    private Visibility visibility = Visibility.PRIVATE;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "icon_url")
    private String iconUrl;

    @Column(name = "version", length = 50)
    @Builder.Default
    private String version = "1";

    /**
     * Admin-set quality score (0.0–5.0). Null means not yet rated.
     */
    @Column(name = "verified_score")
    private Double verifiedScore;

    @Column(name = "user_rating_count", nullable = false)
    @Builder.Default
    private Integer userRatingCount = 0;

    @Column(name = "user_rating_avg", nullable = false)
    @Builder.Default
    private Double userRatingAvg = 0.0;

    /**
     * When the submitter clicked the verification link for THIS app.
     * Null = not yet claimed. Each app is claimed independently — verifying
     * app A never affects app B, even if they share the same owner email.
     */
    @Column(name = "claimed_at")
    private Instant claimedAt;

    /** Convenience: true once the owner has verified their email for this app. */
    public boolean isClaimed() {
        return claimedAt != null;
    }

    @OneToMany(mappedBy = "app", cascade = CascadeType.ALL,
            orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("position ASC")
    @BatchSize(size = 128)
    @Builder.Default
    private List<AppMedia> media = new ArrayList<>();

    @OneToMany(mappedBy = "app", cascade = CascadeType.ALL,
            orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("position ASC")
    @BatchSize(size = 128)
    @Builder.Default
    private List<Workflow> workflows = new ArrayList<>();

    @OneToMany(mappedBy = "app", cascade = CascadeType.ALL,
            orphanRemoval = true, fetch = FetchType.LAZY)
    @BatchSize(size = 128)
    @Builder.Default
    private List<AppCategoryEntry> categorySelections = new ArrayList<>();

    @Column(name = "github_url", length = 2048)
    private String githubUrl;
}
