package com.vide.vibe.repository;

import com.vide.vibe.model.Pricing;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface PricingRepository extends JpaRepository<Pricing, UUID> {

    List<Pricing> findAllByAppIdAndDeletedAtIsNullOrderByAmountAsc(UUID appId);

    @Query("select distinct p.app.id from Pricing p where p.app is not null")
    Set<UUID> findAppIdsWithPricing();
}
