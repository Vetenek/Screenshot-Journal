package com.screenshotjournal.timeline;

import com.screenshotjournal.metadata.ScreenshotEntry;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class TimelineGroupingService {

    public enum GroupMode {
        DAY,
        MONTH,
        YEAR,
        WORLD
    }

    public record TimelineSection(
            String key,
            String title,
            List<ScreenshotEntry> entries
    ) {
    }

    public List<TimelineSection> group(List<ScreenshotEntry> entries, GroupMode mode, ZoneId zoneId) {
        List<ScreenshotEntry> sorted = new ArrayList<>(entries);
        sorted.sort(Comparator.comparing(ScreenshotEntry::capturedAt).reversed());

        Map<String, List<ScreenshotEntry>> buckets = new LinkedHashMap<>();
        Map<String, String> titles = new LinkedHashMap<>();

        for (ScreenshotEntry entry : sorted) {
            LocalDate date = entry.capturedAt().atZone(zoneId).toLocalDate();
            String key;
            String title;

            switch (mode) {
                case MONTH -> {
                    YearMonth ym = YearMonth.from(date);
                    key = ym.toString();
                    title = ym.getMonth().name().charAt(0)
                            + ym.getMonth().name().substring(1).toLowerCase()
                            + " " + ym.getYear();
                }
                case YEAR -> {
                    key = Integer.toString(date.getYear());
                    title = key;
                }
                case WORLD -> {
                    String world = entry.world().worldName();
                    key = world != null ? world : "UNKNOWN";
                    title = key;
                }
                case DAY -> {
                    key = date.toString();
                    title = date.toString();
                }
                default -> throw new IllegalStateException("Unexpected group mode: " + mode);
            }

            buckets.computeIfAbsent(key, k -> new ArrayList<>()).add(entry);
            titles.putIfAbsent(key, title);
        }

        List<TimelineSection> sections = new ArrayList<>(buckets.size());
        for (Map.Entry<String, List<ScreenshotEntry>> bucket : buckets.entrySet()) {
            sections.add(new TimelineSection(
                    bucket.getKey(),
                    titles.get(bucket.getKey()),
                    List.copyOf(bucket.getValue())
            ));
        }
        return List.copyOf(sections);
    }
}
