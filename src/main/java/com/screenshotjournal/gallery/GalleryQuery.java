package com.screenshotjournal.gallery;

import com.screenshotjournal.config.JournalConfig.SortOrder;
import com.screenshotjournal.metadata.ScreenshotEntry;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public record GalleryQuery(
        String searchText,
        String worldFilter,
        String dimensionFilter,
        String biomeFilter,
        String tagFilter,
        LocalDate dateFilter,
        boolean favoritesOnly,
        boolean includePrivate,
        SortOrder sortOrder
) {
    public static GalleryQuery defaults(SortOrder sortOrder) {
        return new GalleryQuery("", null, null, null, null, null, false, true,
                sortOrder != null ? sortOrder : SortOrder.NEWEST_FIRST);
    }

    public List<ScreenshotEntry> apply(List<ScreenshotEntry> entries) {
        String query = searchText == null ? "" : searchText.trim().toLowerCase(Locale.ROOT);
        List<ScreenshotEntry> filtered = new ArrayList<>();

        for (ScreenshotEntry entry : entries) {
            if (!includePrivate && entry.user().privateEntry()) {
                continue;
            }
            if (favoritesOnly && !entry.user().favorite()) {
                continue;
            }
            if (worldFilter != null && !worldFilter.isBlank()
                    && !worldFilter.equalsIgnoreCase(entry.world().worldName())) {
                continue;
            }
            if (dimensionFilter != null && !dimensionFilter.isBlank()
                    && !dimensionFilter.equalsIgnoreCase(entry.world().dimension())) {
                continue;
            }
            if (biomeFilter != null && !biomeFilter.isBlank()
                    && !biomeFilter.equalsIgnoreCase(entry.world().readableBiome())
                    && !biomeFilter.equalsIgnoreCase(entry.world().biome())) {
                continue;
            }
            if (tagFilter != null && !tagFilter.isBlank()) {
                boolean hasTag = entry.user().tags().stream()
                        .anyMatch(t -> t.equalsIgnoreCase(tagFilter));
                if (!hasTag) {
                    continue;
                }
            }
            if (dateFilter != null) {
                LocalDate entryDate = entry.capturedAt().atZone(ZoneId.systemDefault()).toLocalDate();
                if (!dateFilter.equals(entryDate)) {
                    continue;
                }
            }
            if (!query.isEmpty() && !matchesSearch(entry, query)) {
                continue;
            }
            filtered.add(entry);
        }

        Comparator<ScreenshotEntry> comparator = switch (sortOrder) {
            case OLDEST_FIRST -> Comparator.comparing(ScreenshotEntry::capturedAt);
            case FILENAME -> Comparator.comparing(e -> e.file().fileName().toLowerCase(Locale.ROOT));
            case NEWEST_FIRST -> Comparator.comparing(ScreenshotEntry::capturedAt).reversed();
        };
        filtered.sort(comparator);
        return List.copyOf(filtered);
    }

    private static boolean matchesSearch(ScreenshotEntry entry, String query) {
        if (containsIgnoreCase(entry.file().fileName(), query)) return true;
        if (containsIgnoreCase(entry.user().description(), query)) return true;
        if (containsIgnoreCase(entry.user().customLocationName(), query)) return true;
        if (containsIgnoreCase(entry.world().worldName(), query)) return true;
        if (containsIgnoreCase(entry.world().dimension(), query)) return true;
        if (containsIgnoreCase(entry.world().biome(), query)) return true;
        if (containsIgnoreCase(entry.world().readableBiome(), query)) return true;
        for (String tag : entry.user().tags()) {
            if (containsIgnoreCase(tag, query)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsIgnoreCase(String value, String lowerQuery) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerQuery);
    }

    public static List<String> distinctWorlds(List<ScreenshotEntry> entries) {
        Set<String> set = new LinkedHashSet<>();
        for (ScreenshotEntry e : entries) {
            if (e.world().worldName() != null && !"UNKNOWN".equalsIgnoreCase(e.world().worldName())) {
                set.add(e.world().worldName());
            }
        }
        return List.copyOf(set);
    }

    public static List<String> distinctDimensions(List<ScreenshotEntry> entries) {
        Set<String> set = new LinkedHashSet<>();
        for (ScreenshotEntry e : entries) {
            if (e.world().dimension() != null && !"UNKNOWN".equalsIgnoreCase(e.world().dimension())) {
                set.add(e.world().dimension());
            }
        }
        return List.copyOf(set);
    }

    public static List<String> distinctBiomes(List<ScreenshotEntry> entries) {
        Set<String> set = new LinkedHashSet<>();
        for (ScreenshotEntry e : entries) {
            if (e.world().readableBiome() != null && !"UNKNOWN".equalsIgnoreCase(e.world().readableBiome())) {
                set.add(e.world().readableBiome());
            }
        }
        return List.copyOf(set);
    }

    public static List<String> distinctTags(List<ScreenshotEntry> entries) {
        Set<String> set = new LinkedHashSet<>();
        for (ScreenshotEntry e : entries) {
            set.addAll(e.user().tags());
        }
        return List.copyOf(set);
    }
}
