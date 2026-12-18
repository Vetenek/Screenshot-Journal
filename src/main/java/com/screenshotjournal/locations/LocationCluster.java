package com.screenshotjournal.locations;

import com.screenshotjournal.metadata.ScreenshotEntry;

import java.time.Instant;
import java.util.List;

public record LocationCluster(
        String clusterId,
        String displayName,
        String worldName,
        String dimension,
        String biome,
        int centerX,
        int centerY,
        int centerZ,
        Instant mostRecentVisit,
        ScreenshotEntry previewEntry,
        List<ScreenshotEntry> entries
) {
    public String formattedCoordinates() {
        return centerX + ", " + centerY + ", " + centerZ;
    }
}
