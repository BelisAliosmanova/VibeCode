package com.vide.vibe.service;

import com.vide.vibe.model.*;
import com.vide.vibe.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CategoryService {

    private static final int SLUG_MAX_LENGTH = 255;

    private final CategoryRepository categoryRepository;
    private final CategoryEntryRepository categoryEntryRepository;
    private final AppCategoryEntryRepository appCategoryEntryRepository;
    private final AppRepository appRepository;
    private final MediaService mediaService;

    public List<Category> findAll() {
        return categoryRepository.findAllByDeletedAtIsNullOrderByPositionAsc();
    }

    public List<Category> findAllVisible() {
        return categoryRepository.findAllByVisibilityTrueAndDeletedAtIsNullOrderByPositionAsc();
    }

    public List<Category> findAllFilterVisible() {
        return categoryRepository.findAllByFilterVisibleTrueAndDeletedAtIsNullOrderByPositionAsc();
    }

    public Category findById(UUID id) {
        return categoryRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Category not found: " + id));
    }

    public Category findBySlug(String slug) {
        return categoryRepository.findBySlugAndDeletedAtIsNull(slug)
                .orElseThrow(() -> new RuntimeException("Category not found: " + slug));
    }

    @Transactional
    public Category createCategory(Category category) {
        return categoryRepository.save(category);
    }

    @Transactional
    public Category updateCategory(UUID id, Category updated) {
        Category existing = findById(id);
        existing.setName(updated.getName());
        existing.setSlug(updated.getSlug());
        existing.setVisibility(updated.getVisibility());
        existing.setFilterVisible(updated.getFilterVisible());
        existing.setMaxSelected(updated.getMaxSelected());
        existing.setPosition(updated.getPosition());
        existing.setDescription(updated.getDescription());
        existing.setAllowCustom(updated.getAllowCustom());
        return categoryRepository.save(existing);
    }

    @Transactional
    public void deleteCategory(UUID id) {
        Category category = findById(id);
        category.setSlug(mangleSlug(category.getSlug(), category.getId()));
        category.softDelete();
        categoryRepository.save(category);
    }

    public List<CategoryEntry> findEntriesByCategoryId(UUID categoryId) {
        return categoryEntryRepository
                .findAllByCategoryIdAndDeletedAtIsNullOrderByPositionAscInterestDesc(categoryId);
    }

    public List<CategoryEntry> findVisibleEntriesByCategoryId(UUID categoryId) {
        return categoryEntryRepository
                .findAllByCategoryIdAndVisibilityTrueAndDeletedAtIsNullOrderByPositionAscInterestDesc(categoryId);
    }

    public List<CategoryEntry> findSelectableEntriesByCategoryId(UUID categoryId) {
        return findVisibleEntriesByCategoryId(categoryId).stream()
                .filter(entry -> !"new".equalsIgnoreCase(entry.getName()))
                .toList();
    }

    public CategoryEntry findEntryById(UUID id) {
        return categoryEntryRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("CategoryEntry not found: " + id));
    }

    @Transactional
    public CategoryEntry createEntry(UUID categoryId, CategoryEntry entry) {
        Category category = findById(categoryId);
        entry.setCategory(category);
        return categoryEntryRepository.save(entry);
    }

    @Transactional
    public CategoryEntry createEntry(UUID categoryId, CategoryEntry entry, MultipartFile icon) {
        Category category = findById(categoryId);
        entry.setCategory(category);

        if (icon != null && !icon.isEmpty()) {
            try {
                String iconUrl = mediaService.upload(icon, "entry-icons");
                entry.setIconUrl(iconUrl);
            } catch (IOException e) {
                throw new RuntimeException("Failed to upload entry icon: " + e.getMessage(), e);
            }
        }

        return categoryEntryRepository.save(entry);
    }

    @Transactional
    public CategoryEntry updateEntry(UUID id, CategoryEntry updated) {
        CategoryEntry existing = findEntryById(id);
        existing.setName(updated.getName());
        existing.setSlug(updated.getSlug());
        existing.setInterest(updated.getInterest());
        existing.setDescription(updated.getDescription());
        existing.setPosition(updated.getPosition());
        existing.setVisibility(updated.getVisibility());
        return categoryEntryRepository.save(existing);
    }

    @Transactional
    public CategoryEntry updateEntryIcon(UUID id, MultipartFile icon) {
        CategoryEntry existing = findEntryById(id);
        if (existing.getIconUrl() != null) {
            mediaService.delete(existing.getIconUrl());
        }
        try {
            String iconUrl = mediaService.upload(icon, "entry-icons");
            existing.setIconUrl(iconUrl);
        } catch (IOException e) {
            throw new RuntimeException("Failed to upload entry icon: " + e.getMessage(), e);
        }
        return categoryEntryRepository.save(existing);
    }

    /**
     * Move a single entry to a different category.
     */
    @Transactional
    public CategoryEntry moveEntry(UUID entryId, UUID targetCategoryId) {
        CategoryEntry entry = findEntryById(entryId);
        Category target = findById(targetCategoryId);
        entry.setCategory(target);
        return categoryEntryRepository.save(entry);
    }

    /**
     * Merge one category into another: moves all of its entries onto the
     * target category, then soft-deletes the now-empty source category.
     */
    @Transactional
    public void mergeCategories(UUID sourceCategoryId, UUID targetCategoryId) {
        if (sourceCategoryId.equals(targetCategoryId)) {
            throw new RuntimeException("Cannot merge a category into itself");
        }
        Category target = findById(targetCategoryId);

        List<CategoryEntry> sourceEntries = findEntriesByCategoryId(sourceCategoryId);
        sourceEntries.forEach(entry -> entry.setCategory(target));
        categoryEntryRepository.saveAll(sourceEntries);

        deleteCategory(sourceCategoryId);
    }

    @Transactional
    public void deleteEntry(UUID id) {
        CategoryEntry entry = findEntryById(id);
        entry.setSlug(mangleSlug(entry.getSlug(), entry.getId()));
        entry.softDelete();
        categoryEntryRepository.save(entry);
    }

    @Transactional
    public void saveAppSelections(App app, UUID categoryId, List<UUID> entryIds) {
        saveAppSelections(app.getId(), categoryId, entryIds, null, true);
    }

    @Transactional
    public void saveAppSelections(UUID appId, UUID categoryId, List<UUID> entryIds, Set<UUID> expectedEntryIds) {
        saveAppSelections(appId, categoryId, entryIds, expectedEntryIds, false);
    }

    private void saveAppSelections(UUID appId, UUID categoryId, List<UUID> entryIds, Set<UUID> expectedEntryIds,
                                   boolean includeReserved) {
        // Serialize edits to this app so a concurrent retry cannot insert a duplicate link.
        App app = appRepository.findActiveByIdForUpdate(appId)
                .orElseThrow(() -> new IllegalArgumentException("App not found"));
        Category category = findById(categoryId);
        if (category.isDeleted() || !Boolean.TRUE.equals(category.getVisibility())) {
            throw new IllegalArgumentException("This category is no longer available.");
        }

        List<CategoryEntry> entries = includeReserved ? findVisibleEntriesByCategoryId(categoryId)
                : findSelectableEntriesByCategoryId(categoryId);
        Map<UUID, CategoryEntry> selectable = entries.stream()
                .collect(Collectors.toMap(CategoryEntry::getId, Function.identity()));
        List<AppCategoryEntry> existing = appCategoryEntryRepository.findByAppIdAndCategoryId(appId, categoryId);
        Map<UUID, AppCategoryEntry> editable = new LinkedHashMap<>();
        Set<UUID> knownIds = new LinkedHashSet<>(selectable.keySet());
        for (AppCategoryEntry selection : existing) {
            UUID entryId = selection.getEntry().getId();
            knownIds.add(entryId);
            if (selectable.containsKey(entryId)) editable.put(entryId, selection);
        }

        Set<UUID> requested = new LinkedHashSet<>(entryIds);
        if (!knownIds.containsAll(requested)) {
            throw new IllegalArgumentException("One or more selections are unavailable in this category.");
        }
        requested.retainAll(selectable.keySet());
        if (expectedEntryIds != null && !editable.keySet().equals(expectedEntryIds)
                && !editable.keySet().equals(requested)) {
            throw new ConcurrentModificationException("These selections changed. Reload the page before editing them.");
        }
        if (category.getMaxSelected() != null && requested.size() > category.getMaxSelected()
                && !editable.keySet().containsAll(requested)) {
            throw new IllegalArgumentException("Too many selections for category: " + category.getName());
        }

        editable.forEach((entryId, selection) -> {
            if (!requested.contains(entryId)) appCategoryEntryRepository.delete(selection);
        });
        for (UUID entryId : requested) {
            if (!editable.containsKey(entryId)) {
                appCategoryEntryRepository.save(AppCategoryEntry.builder()
                        .app(app).entry(selectable.get(entryId)).build());
            }
        }
    }

    public List<UUID> findSelectedEntryIds(UUID appId, UUID categoryId) {
        return appCategoryEntryRepository
                .findByAppIdAndCategoryId(appId, categoryId)
                .stream()
                .map(ace -> ace.getEntry().getId())
                .toList();
    }

    public List<AppCategoryEntry> findAllSelectionsForApp(UUID appId) {
        return appCategoryEntryRepository.findAllByAppId(appId);
    }

    public Map<UUID, Long> getAppCountByEntry() {
        return appCategoryEntryRepository.countGroupedByEntryId()
                .stream()
                .collect(java.util.stream.Collectors.toMap(
                        row -> (UUID) row[0],
                        row -> (Long) row[1]
                ));
    }

    public Map<UUID, Long> countAppsPerEntry(UUID categoryId) {
        List<Object[]> rows = appCategoryEntryRepository.countAppsByEntryForCategory(categoryId);
        Map<UUID, Long> counts = new HashMap<>();
        for (Object[] row : rows) {
            counts.put((UUID) row[0], (Long) row[1]);
        }
        return counts;
    }

    @Transactional
    public CategoryEntry updateEntryName(UUID id, String name) {
        if (name == null || name.isBlank()) {
            throw new RuntimeException("Entry name cannot be blank");
        }
        CategoryEntry existing = findEntryById(id);
        existing.setName(name.trim());
        return categoryEntryRepository.save(existing);
    }

    /**
     * Merge one entry into another within the same category: moves any
     * app selections pointing at the source entry onto the target entry
     * (dropping duplicates where an app already picked the target), then
     * soft-deletes the now-empty source entry.
     */
    @Transactional
    public CategoryEntry mergeEntries(UUID sourceEntryId, UUID targetEntryId) {
        if (sourceEntryId.equals(targetEntryId)) {
            throw new RuntimeException("Cannot merge an entry into itself");
        }

        CategoryEntry source = findEntryById(sourceEntryId);
        CategoryEntry target = findEntryById(targetEntryId);

        if (!source.getCategory().getId().equals(target.getCategory().getId())) {
            throw new RuntimeException("Can only merge entries within the same category");
        }

        List<AppCategoryEntry> sourceSelections = appCategoryEntryRepository.findAllByEntryId(sourceEntryId);
        for (AppCategoryEntry selection : sourceSelections) {
            boolean alreadySelected = appCategoryEntryRepository
                    .existsByAppIdAndEntryId(selection.getApp().getId(), targetEntryId);
            if (alreadySelected) {
                appCategoryEntryRepository.delete(selection);
            } else {
                selection.setEntry(target);
                appCategoryEntryRepository.save(selection);
            }
        }

        deleteEntry(sourceEntryId);
        return target;
    }

    private String mangleSlug(String slug, UUID id) {
        String suffix = "-deleted-" + id;
        if (slug.length() + suffix.length() <= SLUG_MAX_LENGTH) {
            return slug + suffix;
        }
        int allowedSlugLength = Math.max(0, SLUG_MAX_LENGTH - suffix.length());
        return slug.substring(0, allowedSlugLength) + suffix;
    }
}
