package com.vide.vibe.repository;

import com.vide.vibe.model.App;
import com.vide.vibe.model.AppMedia;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AppRepository extends JpaRepository<App, UUID> {
    Optional<App> findBySlugAndDeletedAtIsNull(String slug);
    List<App> findAllByDeletedAtIsNull();
    List<App> findAllByOwnerIdAndDeletedAtIsNull(UUID ownerId);
    boolean existsBySlugAndDeletedAtIsNull(String slug);

    @Query("""
        select a.id as id, a.description as description, a.iconUrl as iconUrl,
               a.githubUrl as githubUrl, a.claimedAt as claimedAt, a.verifiedScore as verifiedScore,
               a.userRatingAvg as userRatingAvg, a.userRatingCount as userRatingCount,
               (select count(m) from AppMedia m where m.app.id = a.id and m.type = :video) as videoCount,
               (select count(m) from AppMedia m where m.app.id = a.id and m.type = :image) as imageCount,
               (select count(w) from Workflow w where w.app.id = a.id) as workflowCount,
               (select count(s) from AppCategoryEntry s where s.app.id = a.id) as tagCount
        from App a
        where a.deletedAt is null and a.status <> :rejected
          and (:blankSearch = true or lower(a.name) like :pattern escape '!'
                                  or lower(a.description) like :pattern escape '!')
          and (:categoryCount = 0 or (select count(distinct s.entry.category.id)
               from AppCategoryEntry s where s.app.id = a.id and s.entry.id in :entryIds) = :categoryCount)
        """)
    List<AppRankingView> findExploreRankings(@Param("rejected") App.Status rejected,
                                             @Param("video") AppMedia.MediaType video,
                                             @Param("image") AppMedia.MediaType image,
                                             @Param("blankSearch") boolean blankSearch,
                                             @Param("pattern") String pattern,
                                             @Param("categoryCount") long categoryCount,
                                             @Param("entryIds") List<UUID> entryIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from App a where a.id = :id and a.deletedAt is null")
    Optional<App> findActiveByIdForUpdate(@Param("id") UUID id);
}
