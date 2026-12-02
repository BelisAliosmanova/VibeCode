package com.vide.vibe.service;

import com.vide.vibe.model.Category;
import com.vide.vibe.model.CategoryEntry;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

public final class FeatureSuggestions {

    private static final Pattern CALLS_THROUGH_VIDEO = Pattern.compile(
            "\\b(?:calls?|calling|meetings?) (?:through|though|via|over|by|using|with) (?:live )?video\\b");
    private static final Pattern EXCLUSION = Pattern.compile("\\b(?:no|not|never|without|avoid|exclude|disable)\\b"
            + "|\\b(?:don|doesn|didn|isn|aren|won|wouldn|can|shouldn) t\\b");

    private static final Map<String, List<String>> ALIASES = Map.ofEntries(
            Map.entry("messaging", List.of("chat", "send messages", "direct messages", "dms")),
            Map.entry("collaboration", List.of("work together", "real time editing", "team workspace")),
            Map.entry("calendar", List.of("calendars", "events calendar")),
            Map.entry("scheduling", List.of("schedule appointments", "book appointments", "booking")),
            Map.entry("reminders", List.of("remind users", "reminder", "due date alerts")),
            Map.entry("task management", List.of("manage tasks", "to do lists", "track tasks")),
            Map.entry("project management", List.of("manage projects", "plan projects", "track projects")),
            Map.entry("video calls", List.of("video call", "video meetings", "video conferencing")),
            Map.entry("voice calls", List.of("voice call", "audio calls", "audio calling")),
            Map.entry("screen sharing", List.of("share your screen", "share a screen", "screen share")),
            Map.entry("file sharing", List.of("share files", "shared files", "send files")),
            Map.entry("cloud storage", List.of("cloud backup", "sync files", "store files online")),
            Map.entry("backups", List.of("back up files", "back up photos", "automatic backups")),
            Map.entry("note taking", List.of("take notes", "write notes", "capture notes")),
            Map.entry("offline access", List.of("works offline", "offline mode", "without internet")),
            Map.entry("payments", List.of("accept payments", "billing", "checkout")),
            Map.entry("analytics", List.of("dashboards", "reports", "metrics")),
            Map.entry("text analysis", List.of("analyze text", "analyse text", "analyzes text", "analyses text",
                    "analyze the text", "analyse the text", "analyzes the text", "analyses the text",
                    "analyzing text", "analysing text", "analyze user input", "analyse user input")),
            Map.entry("html generation", List.of("generate html", "generates html", "generate an html page",
                    "generate a html page", "generates an html page", "generates a html page",
                    "create html pages", "create an html page", "turn text into html")),
            Map.entry("automation", List.of("automate workflows", "automated workflows", "automate tasks")),
            Map.entry("captions", List.of("subtitles", "captioning")),
            Map.entry("transcription", List.of("transcribe meetings", "meeting transcripts", "speech to text")),
            Map.entry("forms", List.of("surveys", "questionnaires")),
            Map.entry("invoicing", List.of("send invoices", "issue invoices", "create invoices")),
            Map.entry("inventory management", List.of("manage inventory", "track inventory", "stock levels")),
            Map.entry("habit tracking", List.of("track habits", "habit tracker", "track streaks")),
            Map.entry("fitness tracking", List.of("track workouts", "log workouts", "track activity")),
            Map.entry("e commerce", List.of("online store", "online shop"))
    );

    private record Match<T>(T value, String name, int score) {}

    private FeatureSuggestions() {}

    public static boolean isFeatureCategory(Category category) {
        return "features".equalsIgnoreCase(category.getSlug()) || "features".equalsIgnoreCase(category.getName());
    }

    public static List<String> fromDescription(String description, List<CategoryEntry> entries) {
        return match(description, entries, CategoryEntry::getName).stream()
                .map(entry -> entry.getId().toString()).toList();
    }

    public static List<String> matchNames(String description, List<String> names) {
        return match(description, names, Function.identity());
    }

    static boolean requestsCallsThroughVideo(String description) {
        return hasCallsThroughVideo(normalize(description));
    }

    private static boolean hasCallsThroughVideo(String text) {
        return CALLS_THROUGH_VIDEO.matcher(text).find() && !EXCLUSION.matcher(text).find();
    }

    private static <T> List<T> match(String description, List<T> candidates, Function<T, String> getName) {
        if (description == null || description.isBlank()) return List.of();
        String text = " " + normalize(description) + " ";
        return candidates.stream()
                .map(candidate -> {
                    String name = getName.apply(candidate);
                    return new Match<>(candidate, name, score(text, normalize(name)));
                })
                .filter(match -> match.score() > 0)
                .sorted(Comparator.<Match<T>>comparingInt(Match::score).reversed().thenComparing(Match::name))
                .map(Match::value)
                .toList();
    }

    private static int score(String text, String name) {
        if (name.isEmpty()) return 0;
        if (text.contains(" " + name + " ")) return 2;
        if ("video calls".equals(name) && hasCallsThroughVideo(text)) return 1;
        return ALIASES.getOrDefault(name, List.of()).stream()
                .anyMatch(alias -> text.contains(" " + alias + " ")) ? 1 : 0;
    }

    private static String normalize(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }
}
