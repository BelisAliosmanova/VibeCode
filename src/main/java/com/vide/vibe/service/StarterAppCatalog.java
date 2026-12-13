package com.vide.vibe.service;

import com.vide.vibe.model.App;
import com.vide.vibe.model.AppCategoryEntry;
import com.vide.vibe.model.Category;
import com.vide.vibe.model.CategoryEntry;
import com.vide.vibe.model.Pricing;
import com.vide.vibe.model.User;
import com.vide.vibe.repository.AppCategoryEntryRepository;
import com.vide.vibe.repository.AppRepository;
import com.vide.vibe.repository.CategoryEntryRepository;
import com.vide.vibe.repository.CategoryRepository;
import com.vide.vibe.repository.PricingRepository;
import com.vide.vibe.repository.UserRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.Session;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.vide.vibe.service.CatalogData.key;
import static com.vide.vibe.service.CatalogData.slugify;
import static com.vide.vibe.service.CatalogData.websiteKey;

@Component
@ConditionalOnProperty(name = "app.starter-catalog.enabled", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
public class StarterAppCatalog implements ApplicationRunner {

    private static final String OWNER_EMAIL = "starter-catalog@vibe.invalid";
    private static final Set<String> PRICING_CATEGORIES = Set.of("pricing", "price", "pricing-model", "pricing-type",
            "subscription", "subscriptions", "subscription-plans", "billing", "payment-model");

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final EntityManager entityManager;
    private final AppRepository apps;
    private final UserRepository users;
    private final CategoryRepository categories;
    private final CategoryEntryRepository entries;
    private final AppCategoryEntryRepository selections;
    private final PricingRepository pricing;

    @Override
    public void run(ApplicationArguments args) throws Exception {
        List<CatalogData.Listing> listings = CatalogData.listings();
        Map<String, CatalogData.Price> prices = CatalogData.prices();
        // Keep the lock across the transaction commit when Railway starts overlapping replicas.
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            boolean acquired = lock(connection, "SELECT GET_LOCK('vibe-starter-app-catalog', 30)");
            if (!acquired) {
                throw new IllegalStateException("Could not lock the starter app catalog");
            }
            try {
                transactions.executeWithoutResult(status -> importCatalog(listings, prices));
            } finally {
                lock(connection, "SELECT RELEASE_LOCK('vibe-starter-app-catalog')");
            }
            return null;
        });
    }

    private static boolean lock(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement(); var result = statement.executeQuery(sql)) {
            return result.next() && result.getInt(1) == 1;
        }
    }

    private void importCatalog(List<CatalogData.Listing> listings, Map<String, CatalogData.Price> prices) {
        entityManager.unwrap(Session.class).setJdbcBatchSize(64);
        List<App> existing = apps.findAll();
        List<CatalogData.Listing> missing = findMissing(listings, existing);
        List<App> created = List.of();
        if (!missing.isEmpty()) {
            User owner = users.findByEmail(OWNER_EMAIL).orElseGet(() -> users.save(User.builder()
                    .email(OWNER_EMAIL).role(User.Role.USER).status(User.Status.BANNED).build()));
            Instant publishedAt = Instant.now();
            created = apps.saveAll(missing.stream().map(listing -> App.builder()
                    .name(listing.name()).slug(listing.slug()).owner(owner)
                    .description(listing.description()).url(listing.url()).iconUrl(listing.iconUrl())
                    .status(App.Status.APPROVED).visibility(App.Visibility.PUBLIC)
                    .publishedAt(publishedAt).build()).toList());
        }
        List<App> all = new ArrayList<>(existing);
        all.addAll(created);
        int featureCount = addMissingFeatures(listings, all);
        int priceCount = addMissingPricing(listings, prices, all);
        log.info("Catalog import checked {} listings, added {} apps, {} feature links and {} pricing records",
                listings.size(), created.size(), featureCount, priceCount);
    }

    private static List<CatalogData.Listing> findMissing(List<CatalogData.Listing> listings, List<App> existing) {
        Set<String> names = new HashSet<>(), slugs = new HashSet<>(), urls = new HashSet<>();
        for (App app : existing) {
            names.add(key(app.getName()));
            slugs.add(key(app.getSlug()));
            urls.add(websiteKey(app.getUrl()));
        }
        List<CatalogData.Listing> missing = new ArrayList<>();
        for (CatalogData.Listing listing : listings) {
            String name = key(listing.name()), url = websiteKey(listing.url());
            if (names.contains(name) || slugs.contains(listing.slug()) || urls.contains(url)) continue;
            names.add(name);
            slugs.add(listing.slug());
            urls.add(url);
            missing.add(listing);
        }
        return missing;
    }

    private int addMissingFeatures(List<CatalogData.Listing> listings, List<App> all) {
        Category category = featureCategory();
        category.setFilterVisible(true);
        Set<UUID> tagged = selections.findAppIdsWithSelectableEntriesInCategory(category.getId());

        Map<String, CatalogData.Listing> byWebsite = new HashMap<>();
        for (CatalogData.Listing listing : listings) {
            byWebsite.putIfAbsent(websiteKey(listing.url()), listing);
        }

        Map<String, CategoryEntry> features = new LinkedHashMap<>();
        Set<String> usedSlugs = new HashSet<>();
        for (CategoryEntry entry : entries.findAll()) {
            usedSlugs.add(key(entry.getSlug()));
            if (entry.getCategory().getId().equals(category.getId())) {
                features.merge(key(entry.getName()), entry, (first, second) -> selectable(first) ? first : second);
            }
        }
        List<AppCategoryEntry> links = new ArrayList<>();
        for (App app : all) {
            if (tagged.contains(app.getId()) || !isPublicListing(app)) continue;
            CatalogData.Listing listing = byWebsite.get(websiteKey(app.getUrl()));
            if (listing == null) continue;
            listing.features().stream()
                    .map(name -> features.computeIfAbsent(key(name), ignored -> {
                        String base = "feature-" + slugify(name);
                        String slug = base;
                        for (int suffix = 2; !usedSlugs.add(slug); suffix++) slug = base + "-" + suffix;
                        return entries.save(CategoryEntry.builder().category(category).name(name).slug(slug).build());
                    }))
                    .distinct()
                    .filter(StarterAppCatalog::selectable)
                    .map(entry -> AppCategoryEntry.builder().app(app).entry(entry).build())
                    .forEach(links::add);
        }
        selections.saveAll(links);
        return links.size();
    }

    private int addMissingPricing(List<CatalogData.Listing> listings, Map<String, CatalogData.Price> prices,
                                  List<App> existing) {
        Set<UUID> priced = new HashSet<>(pricing.findAppIdsWithPricing());
        Set<UUID> pricingCategories = categories.findAll().stream()
                .filter(category -> PRICING_CATEGORIES.contains(slugify(category.getName()))
                        || PRICING_CATEGORIES.contains(slugify(category.getSlug())))
                .map(Category::getId).collect(Collectors.toSet());
        if (!pricingCategories.isEmpty()) {
            priced.addAll(selections.findAppIdsWithSelectionsInCategories(pricingCategories));
        }

        Map<String, CatalogData.Listing> byName = new HashMap<>();
        for (CatalogData.Listing listing : listings) byName.putIfAbsent(key(listing.name()), listing);
        List<Pricing> additions = new ArrayList<>();
        for (App app : existing) {
            if (priced.contains(app.getId()) || !isPublicListing(app)) continue;
            CatalogData.Listing listing = byName.get(key(app.getName()));
            if (listing == null || !websiteKey(listing.url()).equals(websiteKey(app.getUrl()))) continue;
            CatalogData.Price price = listing.fdroid() ? CatalogData.Price.fdroid(listing.url()) : prices.get(key(app.getName()));
            if (price != null) {
                additions.add(Pricing.builder().app(app).type(price.type()).amount(price.amount()).currency(price.currency())
                        .billingCycle(price.cycle()).description(price.description()).sourceUrl(price.sourceUrl()).build());
            }
        }
        pricing.saveAll(additions);
        return additions.size();
    }

    private Category featureCategory() {
        List<Category> existing = categories.findAll();
        List<Category> active = existing.stream()
                .filter(FeatureSuggestions::isFeatureCategory)
                .filter(category -> !category.isDeleted()).toList();
        return active.stream().filter(category -> Boolean.TRUE.equals(category.getFilterVisible()))
                .findFirst()
                .or(() -> active.stream().filter(category -> "features".equalsIgnoreCase(category.getSlug()))
                        .findFirst())
                .or(() -> active.stream().findFirst())
                .orElseGet(() -> {
                    Set<String> usedSlugs = existing.stream().map(category -> key(category.getSlug()))
                            .collect(Collectors.toSet());
                    String slug = "features";
                    for (int suffix = 2; usedSlugs.contains(slug); suffix++) slug = "features-" + suffix;
                    return categories.save(Category.builder().name("Features").slug(slug)
                            .visibility(false).filterVisible(true).maxSelected(10).build());
                });
    }

    private static boolean isPublicListing(App app) {
        return !app.isDeleted() && app.getStatus() == App.Status.APPROVED
                && app.getVisibility() == App.Visibility.PUBLIC;
    }

    private static boolean selectable(CategoryEntry entry) {
        return !entry.isDeleted() && Boolean.TRUE.equals(entry.getVisibility())
                && !"new".equals(key(entry.getName()));
    }
}
