package com.vide.vibe.service;

import com.vide.vibe.model.App;
import com.vide.vibe.model.AppMedia;
import com.vide.vibe.model.RankingConfig;
import com.vide.vibe.repository.AppRankingView;
import com.vide.vibe.repository.AppRepository;
import com.vide.vibe.repository.CategoryEntryRepository;
import com.vide.vibe.repository.RankingConfigRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RankingService {

    private static final UUID NO_ENTRY = new UUID(0, 0);

    private final RankingConfigRepository rankingConfigRepository;
    private final AppRepository appRepository;
    private final CategoryEntryRepository categoryEntryRepository;

    public record ExplorePage(List<App> apps, boolean hasMore) {}

    private record RankedApp(UUID id, int score) {}

    @Transactional
    public RankingConfig getConfig() {
        return rankingConfigRepository.findById(RankingConfig.SINGLETON_ID)
                .orElseGet(() -> rankingConfigRepository.save(RankingConfig.defaults()));
    }

    @Transactional
    public RankingConfig updateConfig(RankingConfig updated) {
        RankingConfig existing = getConfig();
        existing.copyEditableFieldsFrom(updated);
        return rankingConfigRepository.save(existing);
    }

    @Transactional
    public ExplorePage explorePage(List<UUID> entryIds, String search, int offset, int pageSize) {
        List<UUID> filters = entryIds == null || entryIds.isEmpty() ? List.of(NO_ENTRY) : entryIds;
        long categoryCount = entryIds == null || entryIds.isEmpty()
                ? 0 : categoryEntryRepository.countCategoriesForEntries(filters);
        String query = search.toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_");
        RankingConfig cfg = getConfig();

        List<AppRankingView> candidates = appRepository.findExploreRankings(App.Status.REJECTED,
                AppMedia.MediaType.VIDEO, AppMedia.MediaType.SCREENSHOT,
                query.isEmpty(), "%" + query + "%", categoryCount, filters);
        List<UUID> pageIds = candidates.stream()
                .map(app -> new RankedApp(app.getId(), computeScore(app, cfg)))
                .sorted(Comparator.comparingInt(RankedApp::score).reversed().thenComparing(RankedApp::id))
                .skip(offset).limit(pageSize).map(RankedApp::id).toList();
        Map<UUID, App> pageApps = appRepository.findAllById(pageIds).stream()
                .collect(Collectors.toMap(App::getId, Function.identity()));
        return new ExplorePage(pageIds.stream().map(pageApps::get).toList(),
                candidates.size() - offset > pageSize);
    }

    private static int computeScore(AppRankingView app, RankingConfig cfg) {
        int score = 0;

        if (app.getDescription() != null && app.getDescription().length() > cfg.getMinDescriptionLength()) {
            score += cfg.getDescriptionLengthPoints();
        }

        if (app.getIconUrl() != null && !app.getIconUrl().isBlank()) {
            score += cfg.getFavIconPoints();
        }

        if (app.getVideoCount() > 0) {
            score += cfg.getVideoPoints();
        }

        long workflowCount = app.getWorkflowCount();
        if (workflowCount > 0) {
            score += cfg.getWorkflowPoints();
            score += (int) (cfg.getAdditionalWorkflowPoints() * (workflowCount - 1));
        }

        long imageCount = app.getImageCount();
        if (imageCount > 0) {
            score += cfg.getImagePoints();
            score += (int) (cfg.getAdditionalImagePoints() * (imageCount - 1));
        }

        if (app.getGithubUrl() != null && !app.getGithubUrl().isBlank()) {
            score += cfg.getGithubListingPoints();
        }

        if (app.getTagCount() >= cfg.getMinTagsForBonus()) {
            score += cfg.getTagsPoints();
        }

        if (app.getClaimedAt() != null) {
            score += cfg.getClaimedPoints();
        }

        if (app.getVerifiedScore() != null) {
            score += cfg.getVerifiedPoints();
        }

        if (app.getUserRatingAvg() != null && app.getUserRatingAvg() > cfg.getMinRatingForBonus()
                && app.getUserRatingCount() != null && app.getUserRatingCount() >= cfg.getMinRatersForBonus()) {
            score += cfg.getHighRatingPoints();
        }

        return score;
    }
}
