package com.vide.vibe.service;

import com.vide.vibe.model.Pricing;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

final class CatalogData {

    record Listing(String name, String slug, String url, String iconUrl,
                   String description, List<String> features, boolean fdroid) {}

    record Price(Pricing.PricingType type, BigDecimal amount, String currency, Pricing.BillingCycle cycle,
                 String description, String sourceUrl) {
        static Price fdroid(String url) {
            return new Price(Pricing.PricingType.FREE, null, null, null,
                    "Free Android download from F-Droid. Other stores or connected services may charge separately.", url);
        }
    }

    private CatalogData() {}

    static List<Listing> listings() throws IOException {
        List<Listing> listings = new ArrayList<>(rows("starter-apps.txt", 4, CatalogData::vendorListing));
        listings.addAll(rows("featured-apps.txt", 4, CatalogData::vendorListing));
        listings.addAll(rows("fdroid-apps.txt", 5, fields ->
                new Listing(fields[1], "catalog-fdroid-" + slugify(fields[0]),
                        "https://f-droid.org/packages/" + fields[0] + "/", blankToNull(fields[2]), fields[3],
                        features(fields[4]), true)));
        return listings;
    }

    static Map<String, Price> prices() throws IOException {
        return rows("starter-pricing.txt", 7, fields -> Map.entry(key(fields[0]),
                new Price(Pricing.PricingType.valueOf(fields[1]), fields[2].isBlank() ? null : new BigDecimal(fields[2]),
                        blankToNull(fields[3]), fields[4].isBlank() ? null : Pricing.BillingCycle.valueOf(fields[4]),
                        fields[5], fields[6]))).stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private static Listing vendorListing(String[] fields) {
        String domain = fields[1].split("/", 2)[0];
        return new Listing(fields[0], "catalog-" + slugify(fields[0]), "https://" + fields[1],
                "https://www.google.com/s2/favicons?sz=128&domain=" + domain,
                fields[2], features(fields[3]), false);
    }

    private static List<String> features(String text) {
        return Arrays.stream(text.split(",")).map(String::strip).filter(name -> !name.isEmpty())
                .distinct().toList();
    }

    private static <T> List<T> rows(String file, int fieldCount, Function<String[], T> parse) throws IOException {
        return new ClassPathResource("catalog/" + file).getContentAsString(StandardCharsets.UTF_8).lines()
                .filter(line -> !line.isBlank() && !line.startsWith("#"))
                .map(line -> {
                    String[] fields = line.split("\\|", -1);
                    if (fields.length != fieldCount) {
                        throw new IllegalArgumentException("Invalid field count in catalog resource " + file);
                    }
                    return parse.apply(fields);
                }).toList();
    }

    static String slugify(String value) {
        return key(value).replaceAll("[^a-z0-9]+", "-").replaceAll("-+$", "");
    }

    static String key(String value) {
        return value.strip().toLowerCase(Locale.ROOT);
    }

    static String websiteKey(String website) {
        if (website == null || website.isBlank()) return "";
        String url = website.strip();
        try {
            URI uri = URI.create(url.contains("://") ? url : "https://" + url);
            if (uri.getHost() == null) return "";
            String host = key(uri.getHost()).replaceFirst("^www\\.", "");
            String port = uri.getPort() < 0 ? "" : ":" + uri.getPort();
            String path = uri.normalize().getRawPath().replaceAll("/+$", "");
            return host + port + path + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
        } catch (IllegalArgumentException ex) {
            return "";
        }
    }

    private static String blankToNull(String value) {
        return value.isBlank() ? null : value;
    }
}
