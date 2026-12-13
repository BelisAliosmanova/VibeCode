package com.vide.vibe.controller;

import com.vide.vibe.model.*;
import com.vide.vibe.repository.AppMediaRepository;
import com.vide.vibe.repository.WorkflowRepository;
import com.vide.vibe.service.CategoryService;
import com.vide.vibe.service.RankingService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.*;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/explore")
@RequiredArgsConstructor
public class ExploreController {

    private static final int PAGE_SIZE = 50;
    private static final String MADE_WITH_CATEGORY = "Made with";

    private final CategoryService categoryService;
    private final AppMediaRepository appMediaRepository;
    private final WorkflowRepository workflowRepository;
    private final RankingService rankingService;

    @GetMapping
    public String explore(
            @RequestParam(required = false) List<UUID> entries,
            @RequestParam(defaultValue = "") String search,
            Model model) {

        List<Category> filterCategories = orderCategoriesMadeWithLast(categoryService.findAllFilterVisible());
        Map<UUID, Long> entryAppCounts = categoryService.getAppCountByEntry();

        Map<Category, List<CategoryEntry>> filterEntries = new LinkedHashMap<>();
        Map<UUID, Long> categoryAppCounts = new LinkedHashMap<>();
        for (Category cat : filterCategories) {
            List<CategoryEntry> catEntries = categoryService.findVisibleEntriesByCategoryId(cat.getId())
                    .stream()
                    .filter(e -> entryAppCounts.getOrDefault(e.getId(), 0L) > 0)
                    .sorted(Comparator.comparingLong(
                            (CategoryEntry e) -> entryAppCounts.getOrDefault(e.getId(), 0L)).reversed())
                    .collect(Collectors.toList());

            if (!catEntries.isEmpty()) {
                long sum = catEntries.stream()
                        .mapToLong(e -> entryAppCounts.getOrDefault(e.getId(), 0L))
                        .sum();
                filterEntries.put(cat, catEntries);
                categoryAppCounts.put(cat.getId(), sum);
            }
        }

        List<String> selectedIdStrings = (entries != null ? entries : List.<UUID>of()).stream()
                .map(UUID::toString)
                .collect(Collectors.toList());

        search = normalizeSearch(search);
        RankingService.ExplorePage page = rankingService.explorePage(entries, search, 0, PAGE_SIZE);
        List<App> pageApps = page.apps();

        Set<UUID> visibleAppIds = pageApps.stream()
                .map(App::getId)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        Set<UUID> appsWithVideo = appMediaRepository.findAppIdsWithMediaType(visibleAppIds, AppMedia.MediaType.VIDEO);
        Set<UUID> appsWithImages = appMediaRepository.findAppIdsWithMediaType(visibleAppIds, AppMedia.MediaType.SCREENSHOT);
        Set<UUID> appsWithWorkflows = workflowRepository.findAppIdsWithWorkflows(visibleAppIds);

        // ── Model ──────────────────────────────────────────────────────────────
        model.addAttribute("filterEntries", filterEntries);
        model.addAttribute("selectedEntryIds", selectedIdStrings);
        model.addAttribute("search", search);
        model.addAttribute("apps", pageApps);
        model.addAttribute("hasMore", page.hasMore());

        model.addAttribute("entryAppCounts", entryAppCounts);
        model.addAttribute("categoryAppCounts", categoryAppCounts);

        model.addAttribute("appsWithVideo", appsWithVideo);
        model.addAttribute("appsWithImages", appsWithImages);
        model.addAttribute("appsWithWorkflows", appsWithWorkflows);

        return "explore";
    }

    @GetMapping("/more")
    public String more(
            @RequestParam(required = false) List<UUID> entries,
            @RequestParam(defaultValue = "") String search,
            @RequestParam(defaultValue = "0") int offset,
            Model model,
            HttpServletResponse response) {

        int safeOffset = Math.max(offset, 0);
        RankingService.ExplorePage page =
                rankingService.explorePage(entries, normalizeSearch(search), safeOffset, PAGE_SIZE);
        List<App> batch = page.apps();

        response.setHeader("X-Has-More", Boolean.toString(page.hasMore()));
        response.setHeader("X-Next-Offset", Long.toString((long) safeOffset + PAGE_SIZE));

        Set<UUID> visibleAppIds = batch.stream()
                .map(App::getId)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        Set<UUID> appsWithVideo = appMediaRepository.findAppIdsWithMediaType(visibleAppIds, AppMedia.MediaType.VIDEO);
        Set<UUID> appsWithImages = appMediaRepository.findAppIdsWithMediaType(visibleAppIds, AppMedia.MediaType.SCREENSHOT);
        Set<UUID> appsWithWorkflows = workflowRepository.findAppIdsWithWorkflows(visibleAppIds);

        model.addAttribute("apps", batch);
        model.addAttribute("appsWithVideo", appsWithVideo);
        model.addAttribute("appsWithImages", appsWithImages);
        model.addAttribute("appsWithWorkflows", appsWithWorkflows);

        return "fragments/app-cards :: cards(apps=${apps},appsWithVideo=${appsWithVideo},appsWithImages=${appsWithImages},appsWithWorkflows=${appsWithWorkflows})";
    }

    private static String normalizeSearch(String search) {
        String query = search.strip();
        return query.length() <= 120 ? query : query.substring(0, 120);
    }

    /**
     * The "Made with" filter category is always pushed to the bottom of the
     * sidebar, after every other filter card. Everything else keeps whatever
     * order categoryService.findAllFilterVisible() already returns.
     */
    private List<Category> orderCategoriesMadeWithLast(List<Category> categories) {
        List<Category> ordered = new ArrayList<>();
        List<Category> madeWith = new ArrayList<>();
        for (Category c : categories) {
            if (MADE_WITH_CATEGORY.equalsIgnoreCase(c.getName())) {
                madeWith.add(c);
            } else {
                ordered.add(c);
            }
        }
        ordered.addAll(madeWith);
        return ordered;
    }

}
