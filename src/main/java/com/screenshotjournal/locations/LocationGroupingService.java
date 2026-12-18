package com.screenshotjournal.locations;

import com.screenshotjournal.metadata.ScreenshotEntry;
import com.screenshotjournal.metadata.ScreenshotEntry.WorldMetadata;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class LocationGroupingService {

    public List<LocationCluster> cluster(List<ScreenshotEntry> entries, int radiusBlocks) {
        double maxDistSq = (double) radiusBlocks * radiusBlocks;
        List<MutableCluster> clusters = new ArrayList<>();

        List<ScreenshotEntry> sorted = new ArrayList<>(entries);
        sorted.sort(Comparator.comparing(ScreenshotEntry::capturedAt).reversed());

        for (ScreenshotEntry entry : sorted) {
            WorldMetadata w = entry.world();
            if (!w.hasCoordinates()) {
                continue;
            }

            MutableCluster matched = null;
            for (MutableCluster candidate : clusters) {
                if (!sameRegion(candidate, w)) {
                    continue;
                }
                double dx = candidate.avgX() - w.x();
                double dy = candidate.avgY() - w.y();
                double dz = candidate.avgZ() - w.z();
                if ((dx * dx + dy * dy + dz * dz) <= maxDistSq) {
                    matched = candidate;
                    break;
                }
            }

            if (matched == null) {
                matched = new MutableCluster(w.worldName(), w.dimension(), w.readableBiome());
                clusters.add(matched);
            }
            matched.add(entry);
        }

        List<LocationCluster> result = new ArrayList<>(clusters.size());
        for (int i = 0; i < clusters.size(); i++) {
            result.add(clusters.get(i).toImmutable("loc_" + i));
        }
        result.sort(Comparator.comparing(LocationCluster::mostRecentVisit).reversed());
        return List.copyOf(result);
    }

    private static boolean sameRegion(MutableCluster cluster, WorldMetadata w) {
        return safeEquals(cluster.worldName, w.worldName())
                && safeEquals(cluster.dimension, w.dimension())
                && safeEquals(cluster.biome, w.readableBiome());
    }

    private static boolean safeEquals(String a, String b) {
        if (a == null && b == null) return true;
        if (a == null || b == null) return false;
        return a.equalsIgnoreCase(b);
    }

    private static final class MutableCluster {
        private final String worldName;
        private final String dimension;
        private final String biome;
        private final List<ScreenshotEntry> items = new ArrayList<>();
        private long sumX;
        private long sumY;
        private long sumZ;
        private String customName;

        private MutableCluster(String worldName, String dimension, String biome) {
            this.worldName = worldName;
            this.dimension = dimension;
            this.biome = biome;
        }

        private void add(ScreenshotEntry entry) {
            items.add(entry);
            sumX += entry.world().x();
            sumY += entry.world().y();
            sumZ += entry.world().z();
            if (customName == null && entry.user().customLocationName() != null) {
                customName = entry.user().customLocationName();
            }
        }

        private double avgX() {
            return (double) sumX / items.size();
        }

        private double avgY() {
            return (double) sumY / items.size();
        }

        private double avgZ() {
            return (double) sumZ / items.size();
        }

        private LocationCluster toImmutable(String id) {
            int cx = (int) Math.round(avgX());
            int cy = (int) Math.round(avgY());
            int cz = (int) Math.round(avgZ());
            ScreenshotEntry latest = items.get(0);
            Instant recent = latest.capturedAt();
            String title = customName != null ? customName : (biome + " (" + cx + ", " + cz + ")");
            return new LocationCluster(
                    id,
                    title,
                    worldName,
                    dimension,
                    biome,
                    cx,
                    cy,
                    cz,
                    recent,
                    latest,
                    List.copyOf(items)
            );
        }
    }
}
