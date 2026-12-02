package com.vide.vibe.repository;

import com.vide.vibe.model.App;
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

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from App a where a.id = :id and a.deletedAt is null")
    Optional<App> findActiveByIdForUpdate(@Param("id") UUID id);
}
