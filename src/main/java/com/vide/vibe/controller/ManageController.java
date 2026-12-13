package com.vide.vibe.controller;

import com.vide.vibe.model.*;
import com.vide.vibe.repository.AppMediaRepository;
import com.vide.vibe.repository.AppRepository;
import com.vide.vibe.repository.PricingRepository;
import com.vide.vibe.repository.UserRepository;
import com.vide.vibe.security.AppSecurity;
import com.vide.vibe.service.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.*;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/apps/{appId}/manage")
@RequiredArgsConstructor
public class ManageController {

    private final AppService         appService;
    private final AppRepository      appRepository;
    private final CategoryService    categoryService;
    private final WorkflowService    workflowService;
    private final AppMediaRepository appMediaRepository;
    private final ReviewService      reviewService;
    private final ClaimService       claimService;
    private final AppSecurity        appSecurity;
    private final UserRepository userRepository;
    private final PricingRepository pricingRepository;

    // ─── The manage page is publicly accessible (guests can view + claim).
    //     We resolve canEdit ourselves instead of using @PreAuthorize so that
    //     non-editors still reach the page rather than getting a 403.
    @GetMapping
    public String manage(@PathVariable UUID appId,
                         @RequestParam(required = false) String claimed,
                         Model model) {

        App app = appService.findById(appId);

        Authentication auth   = SecurityContextHolder.getContext().getAuthentication();
        boolean        canEdit = appSecurity.canEdit(appId, auth);

        List<Category> categories = categoryService.findAllVisible();
        Map<Category, List<CategoryEntry>> categorySelections = new LinkedHashMap<>();
        Map<UUID, List<CategoryEntry>>     allEntries         = new LinkedHashMap<>();

        for (Category category : categories) {
            List<UUID>          selectedIds = categoryService.findSelectedEntryIds(appId, category.getId());
            List<CategoryEntry> entries     = categoryService.findVisibleEntriesByCategoryId(category.getId());
            allEntries.put(category.getId(), entries);
            categorySelections.put(category, entries.stream()
                    .filter(e -> selectedIds.contains(e.getId()))
                    .collect(Collectors.toList()));
        }

        List<Workflow>              workflows     = workflowService.findByAppId(appId);
        Map<UUID, List<WorkflowStep>> workflowSteps = new LinkedHashMap<>();
        for (Workflow wf : workflows) {
            workflowSteps.put(wf.getId(), workflowService.findStepsByWorkflowId(wf.getId()));
        }

        // ── Reviews: one averaged score per category across all guest/staff submissions ──
        List<CategoryScoreView> categoryAverages = reviewService.categoryAverages(appId);
        double certifiedAvg = app.getVerifiedScore() != null ? app.getVerifiedScore() : 0.0;

        // ownerUnverified is only meaningful to show the "verify email" banner to the actual owner
        boolean ownerUnverified = claimService.isOwnerUnverified(app);
        boolean justClaimed     = "1".equals(claimed);

        boolean isStaff = auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN") || a.getAuthority().equals("ROLE_MANAGER"));
        model.addAttribute("isStaff", isStaff);

        model.addAttribute("canEdit",          canEdit);
        model.addAttribute("certifiedAvg",     certifiedAvg);
        model.addAttribute("app",              app);
        model.addAttribute("listingWebsite", webAddress(app.getUrl()));
        model.addAttribute("pricingPlans", pricingRepository.findAllByAppIdAndDeletedAtIsNullOrderByAmountAsc(appId));
        model.addAttribute("categories",       categories);
        model.addAttribute("categorySelections", categorySelections);
        model.addAttribute("allEntries",       allEntries);
        model.addAttribute("workflows",        workflows);
        model.addAttribute("workflowSteps",    workflowSteps);
        model.addAttribute("media",            appMediaRepository.findAllByAppIdOrderByPositionAsc(appId));
        model.addAttribute("categoryAverages", categoryAverages);
        model.addAttribute("ownerUnverified",  ownerUnverified);
        model.addAttribute("justClaimed",      justClaimed);

        return "manage/index";
    }

    private static String webAddress(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            URI uri = URI.create(value.strip());
            if (uri.getHost() != null && uri.getUserInfo() == null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))) {
                return uri.toASCIIString();
            }
        } catch (IllegalArgumentException ignored) {
            // Older listings may contain an incomplete address.
        }
        return null;
    }

    // ─── All write endpoints remain protected — non-editors get 403 ──────────

    @PreAuthorize("@appSecurity.canEdit(#appId, authentication)")
    @PostMapping("/video")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> saveVideo(
            @PathVariable UUID appId,
            @RequestParam String url,
            @RequestParam(defaultValue = "0") int position) {
        try {
            appMediaRepository.findAllByAppIdAndTypeOrderByPositionAsc(appId, AppMedia.MediaType.VIDEO)
                    .forEach(appMediaRepository::delete);

            App app = appRepository.findById(appId)
                    .orElseThrow(() -> new RuntimeException("App not found"));

            AppMedia media = AppMedia.builder()
                    .app(app)
                    .type(AppMedia.MediaType.VIDEO)
                    .url(url)
                    .position(position)
                    .build();
            appMediaRepository.save(media);
            return ResponseEntity.ok(Map.of("ok", true, "url", url));
        } catch (Exception e) {
            return ResponseEntity.status(500)
                    .body(Map.of("error", e.getMessage() != null ? e.getMessage() : "Error"));
        }
    }

    @PreAuthorize("@appSecurity.canEdit(#appId, authentication)")
    @PostMapping("/info")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> updateInfo(
            @PathVariable UUID appId,
            @RequestParam(required = false) String name,
            @RequestParam(required = false) String description,
            @RequestParam(required = false) String url,
            @RequestParam(required = false) String githubUrl,
            @RequestParam(required = false) String verifiedScore,
            @RequestParam(required = false) String ownerEmail) {
        try {
            App app = appRepository.findById(appId)
                    .orElseThrow(() -> new RuntimeException("App not found: " + appId));
            if (name != null && !name.isBlank())  app.setName(name.trim());
            if (description != null)              app.setDescription(description.trim());
            if (url != null)                      app.setUrl(url.trim().isEmpty() ? null : url.trim());
            if (githubUrl != null)                app.setGithubUrl(githubUrl.trim().isEmpty() ? null : githubUrl.trim());

            Authentication auth    = SecurityContextHolder.getContext().getAuthentication();
            boolean        isStaff = auth != null && auth.getAuthorities().stream()
                    .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN")
                            || a.getAuthority().equals("ROLE_MANAGER"));

            if (verifiedScore != null) {
                if (!isStaff) {
                    return ResponseEntity.status(403)
                            .body(Map.of("error", "Only staff can set verified score"));
                }
                if (verifiedScore.isBlank()) {
                    app.setVerifiedScore(null);
                } else {
                    double score = Double.parseDouble(verifiedScore.trim());
                    if (score < 0 || score > 5) throw new IllegalArgumentException("Score must be 0–5");
                    app.setVerifiedScore(score);
                }
            }

            if (ownerEmail != null) {
                if (!isStaff) {
                    return ResponseEntity.status(403)
                            .body(Map.of("error", "Only staff can change the owner's email"));
                }
                String normalized = ownerEmail.trim().toLowerCase();
                if (normalized.isEmpty()) {
                    return ResponseEntity.badRequest().body(Map.of("error", "Email cannot be empty"));
                }
                if (!normalized.equals(app.getOwner().getEmail())) {
                    User newOwner = userRepository.findByEmail(normalized)
                            .orElseGet(() -> userRepository.save(
                                    User.builder()
                                            .email(normalized)
                                            .passwordHash(null)
                                            .role(User.Role.USER)
                                            .status(User.Status.PENDING)
                                            .authProvider(User.AuthProvider.LOCAL)
                                            .build()
                            ));
                    app.setOwner(newOwner);
                }
            }

            appRepository.save(app);
            return ResponseEntity.ok(Map.of("ok", true));
        } catch (NumberFormatException e) {
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid score value"));
        } catch (Exception e) {
            return ResponseEntity.status(500)
                    .body(Map.of("error", e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }
    }

    @PreAuthorize("@appSecurity.canEdit(#appId, authentication)")
    @PostMapping("/categories/{categoryId}/suggestions")
    @ResponseBody
    public List<String> suggestFeatures(@PathVariable UUID appId,
                                        @PathVariable UUID categoryId,
                                        @RequestParam(defaultValue = "") String description) {
        Category category = categoryService.findById(categoryId);
        if (category.isDeleted() || !Boolean.TRUE.equals(category.getVisibility())
                || !FeatureSuggestions.isFeatureCategory(category)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Feature category is unavailable.");
        }
        if (description.length() > 65_535) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The description is too long.");
        }
        return FeatureSuggestions.fromDescription(description, categoryService.findSelectableEntriesByCategoryId(categoryId));
    }

    @PreAuthorize("@appSecurity.canEdit(#appId, authentication)")
    @PostMapping("/categories/{categoryId}")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> updateCategorySelections(
            @PathVariable UUID appId,
            @PathVariable UUID categoryId,
            @RequestParam(required = false) List<UUID> entryIds,
            @RequestParam(required = false) String expectedEntryIds) {
        try {
            Set<UUID> expected = expectedEntryIds == null ? null : StringUtils.commaDelimitedListToSet(expectedEntryIds)
                    .stream().map(UUID::fromString).collect(Collectors.toSet());
            categoryService.saveAppSelections(appId, categoryId, entryIds != null ? entryIds : List.of(), expected);
            return ResponseEntity.ok(Map.of("ok", true));
        } catch (ConcurrentModificationException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(500)
                    .body(Map.of("error", e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }
    }

    @PreAuthorize("@appSecurity.canEdit(#appId, authentication)")
    @PostMapping("/workflows")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> addWorkflow(
            @PathVariable UUID appId,
            @RequestParam String title,
            @RequestParam(required = false) String description) {
        try {
            Workflow wf = new Workflow();
            wf.setTitle(title.trim());
            if (description != null) wf.setDescription(description);
            Workflow saved = workflowService.create(appId, wf);
            return ResponseEntity.ok(Map.of("id", saved.getId().toString(), "title", saved.getTitle()));
        } catch (Exception e) {
            return ResponseEntity.status(500)
                    .body(Map.of("error", e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }
    }

    @PreAuthorize("@appSecurity.canEdit(#appId, authentication)")
    @PostMapping("/workflows/{workflowId}/update")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> updateWorkflow(
            @PathVariable UUID appId,
            @PathVariable UUID workflowId,
            @RequestParam String title,
            @RequestParam(required = false) String description) {
        try {
            Workflow wf = workflowService.findById(workflowId);
            if (title != null && !title.isBlank()) wf.setTitle(title.trim());
            if (description != null) wf.setDescription(description);
            workflowService.saveDirectly(wf);
            return ResponseEntity.ok(Map.of("ok", true));
        } catch (Exception e) {
            return ResponseEntity.status(500)
                    .body(Map.of("error", e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }
    }

    @PreAuthorize("@appSecurity.canEdit(#appId, authentication)")
    @PostMapping("/workflows/{workflowId}/delete")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> deleteWorkflow(
            @PathVariable UUID appId,
            @PathVariable UUID workflowId) {
        try {
            workflowService.delete(workflowId);
            return ResponseEntity.ok(Map.of("ok", true));
        } catch (Exception e) {
            return ResponseEntity.status(500)
                    .body(Map.of("error", e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }
    }

    @PreAuthorize("@appSecurity.canEdit(#appId, authentication)")
    @PostMapping("/workflows/{workflowId}/steps")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> addStep(
            @PathVariable UUID appId,
            @PathVariable UUID workflowId,
            @RequestParam String text) {
        try {
            if (text.length() > 70)
                return ResponseEntity.badRequest().body(Map.of("error", "Max 70 characters"));
            WorkflowStep step = new WorkflowStep();
            step.setText(text.trim());
            WorkflowStep saved = workflowService.createStep(workflowId, step);
            return ResponseEntity.ok(Map.of(
                    "id",       saved.getId().toString(),
                    "text",     saved.getText(),
                    "position", saved.getPosition()
            ));
        } catch (Exception e) {
            return ResponseEntity.status(500)
                    .body(Map.of("error", e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }
    }

    @PreAuthorize("@appSecurity.canEdit(#appId, authentication)")
    @PostMapping("/workflows/{workflowId}/steps/{stepId}/update")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> updateStep(
            @PathVariable UUID appId,
            @PathVariable UUID workflowId,
            @PathVariable UUID stepId,
            @RequestParam String text) {
        try {
            if (text == null || text.isBlank())
                return ResponseEntity.badRequest().body(Map.of("error", "Text cannot be empty"));
            if (text.length() > 70)
                return ResponseEntity.badRequest().body(Map.of("error", "Max 70 characters"));
            WorkflowStep step = workflowService.findStepById(stepId);
            step.setText(text.trim());
            workflowService.saveStep(step);
            return ResponseEntity.ok(Map.of("ok", true, "text", step.getText()));
        } catch (Exception e) {
            return ResponseEntity.status(500)
                    .body(Map.of("error", e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }
    }

    @PreAuthorize("@appSecurity.canEdit(#appId, authentication)")
    @PostMapping("/workflows/{workflowId}/steps/{stepId}/delete")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> deleteStep(
            @PathVariable UUID appId,
            @PathVariable UUID workflowId,
            @PathVariable UUID stepId) {
        try {
            workflowService.deleteStep(stepId);
            return ResponseEntity.ok(Map.of("ok", true));
        } catch (Exception e) {
            return ResponseEntity.status(500)
                    .body(Map.of("error", e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }
    }
}
