package com.vide.vibe.service;

import com.vide.vibe.model.App;
import com.vide.vibe.model.AppCategoryEntry;
import com.vide.vibe.model.Category;
import com.vide.vibe.model.CategoryEntry;
import com.vide.vibe.model.User;
import com.vide.vibe.repository.AppCategoryEntryRepository;
import com.vide.vibe.repository.AppRepository;
import com.vide.vibe.repository.CategoryEntryRepository;
import com.vide.vibe.repository.CategoryRepository;
import com.vide.vibe.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Component
@ConditionalOnProperty(name = "app.starter-catalog.enabled", matchIfMissing = true)
@RequiredArgsConstructor
public class StarterAppCatalog implements ApplicationRunner {

    private static final String OWNER_EMAIL = "starter-catalog@vibe.invalid";

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final AppRepository apps;
    private final UserRepository users;
    private final CategoryRepository categories;
    private final CategoryEntryRepository entries;
    private final AppCategoryEntryRepository selections;

    private record Listing(String name, String website, String description, List<String> features) {
        static Listing parse(String line) {
            String[] fields = line.split("\\|");
            return new Listing(fields[0], fields[1], fields[2], Arrays.asList(fields[3].split(",")));
        }
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        List<Listing> listings = new ClassPathResource("catalog/starter-apps.txt")
                .getContentAsString(StandardCharsets.UTF_8).lines()
                .filter(line -> !line.isBlank()).map(Listing::parse).toList();
        // Keep the lock across the transaction commit when Railway starts overlapping replicas.
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            boolean acquired = lock(connection, "SELECT GET_LOCK('vibe-starter-app-catalog', 30)");
            if (!acquired) {
                throw new IllegalStateException("Could not lock the starter app catalog");
            }
            try {
                transactions.executeWithoutResult(status -> insertMissingListings(listings));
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

    private void insertMissingListings(List<Listing> listings) {
        Set<String> names = new HashSet<>();
        Set<String> slugs = new HashSet<>();
        for (App app : apps.findAll()) {
            names.add(key(app.getName()));
            slugs.add(app.getSlug());
        }
        List<Listing> missing = listings.stream().filter(listing ->
                !names.contains(key(listing.name())) && !slugs.contains(appSlug(listing))).toList();
        if (missing.isEmpty()) return;

        User owner = users.findByEmail(OWNER_EMAIL).orElseGet(() -> users.save(User.builder()
                .email(OWNER_EMAIL).role(User.Role.USER).status(User.Status.BANNED).build()));
        Category category = featureCategory();
        Map<String, CategoryEntry> features = new HashMap<>();
        Set<String> usedFeatureSlugs = new HashSet<>();
        for (CategoryEntry entry : entries.findAll()) {
            usedFeatureSlugs.add(entry.getSlug());
            if (entry.getCategory().getId().equals(category.getId())) {
                features.merge(key(entry.getName()), entry,
                        (first, second) -> selectable(first) ? first : second);
            }
        }

        for (Listing listing : missing) {
            String domain = listing.website().split("/", 2)[0];
            App app = apps.save(App.builder()
                    .name(listing.name()).slug(appSlug(listing)).owner(owner)
                    .description(listing.description()).url("https://" + listing.website())
                    .iconUrl("https://www.google.com/s2/favicons?sz=128&domain=" + domain)
                    .status(App.Status.APPROVED).visibility(App.Visibility.PUBLIC)
                    .publishedAt(java.time.Instant.now()).build());
            if (category.getDeletedAt() != null || !Boolean.TRUE.equals(category.getVisibility())) continue;
            for (String name : listing.features()) {
                CategoryEntry entry = features.get(key(name));
                if (entry == null) {
                    String slug = "feature-" + slugify(name);
                    if (!usedFeatureSlugs.add(slug)) continue;
                    entry = entries.save(CategoryEntry.builder().category(category).name(name).slug(slug).build());
                    features.put(key(name), entry);
                }
                if (selectable(entry)) {
                    selections.save(AppCategoryEntry.builder().app(app).entry(entry).build());
                }
            }
        }
    }

    private Category featureCategory() {
        return categories.findAll().stream()
                .filter(FeatureSuggestions::isFeatureCategory)
                .sorted(java.util.Comparator.comparing(category -> category.getDeletedAt() != null
                        || !Boolean.TRUE.equals(category.getVisibility())))
                .findFirst()
                .orElseGet(() -> categories.save(Category.builder().name("Features").slug("features")
                        .filterVisible(true).maxSelected(10).build()));
    }

    private static boolean selectable(CategoryEntry entry) {
        return entry.getDeletedAt() == null && Boolean.TRUE.equals(entry.getVisibility());
    }

    private static String appSlug(Listing listing) {
        return "catalog-" + slugify(listing.name());
    }

    private static String slugify(String value) {
        return key(value).replaceAll("[^a-z0-9]+", "-").replaceAll("-+$", "");
    }

    private static String key(String value) {
        return value.strip().toLowerCase(Locale.ROOT);
    }
}
