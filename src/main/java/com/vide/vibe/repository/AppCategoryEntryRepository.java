package com.vide.vibe.repository;

import com.vide.vibe.model.AppCategoryEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@Repository
public interface AppCategoryEntryRepository extends JpaRepository<AppCategoryEntry, UUID> {

    // All selections for an app (all categories combined)
    List<AppCategoryEntry> findAllByAppId(UUID appId);

    @Query("""
        SELECT ace FROM AppCategoryEntry ace
        WHERE ace.app.id = :appId
          AND ace.entry.category.id = :categoryId
        """)
    List<AppCategoryEntry> findByAppIdAndCategoryId(UUID appId, UUID categoryId);

    // Check if an app already selected a specific entry
    boolean existsByAppIdAndEntryId(UUID appId, UUID entryId);

    void deleteByAppIdAndEntryId(UUID appId, UUID entryId);

    @Query("SELECT ace.entry.id, COUNT(ace) FROM AppCategoryEntry ace GROUP BY ace.entry.id")
    List<Object[]> countGroupedByEntryId();

    @Query("SELECT ace.entry.id, COUNT(DISTINCT ace.app.id) " +
            "FROM AppCategoryEntry ace " +
            "WHERE ace.entry.category.id = :categoryId " +
            "GROUP BY ace.entry.id")
    List<Object[]> countAppsByEntryForCategory(@Param("categoryId") UUID categoryId);

    List<AppCategoryEntry> findAllByEntryId(UUID entryId);

    @Query("""
        select distinct ace.app.id from AppCategoryEntry ace
        where ace.entry.category.id in :categoryIds
        """)
    Set<UUID> findAppIdsWithSelectionsInCategories(@Param("categoryIds") Set<UUID> categoryIds);

    @Query("""
        select distinct ace.app.id from AppCategoryEntry ace
        where ace.entry.category.id = :categoryId
          and ace.entry.deletedAt is null and ace.entry.visibility = true
          and lower(trim(ace.entry.name)) <> 'new'
        """)
    Set<UUID> findAppIdsWithSelectableEntriesInCategory(@Param("categoryId") UUID categoryId);
}
