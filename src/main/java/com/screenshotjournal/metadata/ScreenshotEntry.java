package com.screenshotjournal.metadata;

import com.screenshotjournal.capture.WorldSnapshot;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public record ScreenshotEntry(
        String id,
        FileMetadata file,
        Instant capturedAt,
        CaptureSource source,
        WorldMetadata world,
        UserMetadata user
) {
    public static final int CURRENT_SCHEMA_VERSION = 1;

    public ScreenshotEntry {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(capturedAt, "capturedAt");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(user, "user");
    }

    public ScreenshotEntry withFileMetadata(FileMetadata updatedFile) {
        return new ScreenshotEntry(id, updatedFile, capturedAt, source, world, user);
    }

    public ScreenshotEntry withWorldMetadata(WorldMetadata updatedWorld) {
        return new ScreenshotEntry(id, file, capturedAt, source, updatedWorld, user);
    }

    public ScreenshotEntry withUserMetadata(UserMetadata updatedUser) {
        return new ScreenshotEntry(id, file, capturedAt, source, world, updatedUser);
    }

    public enum CaptureSource {
        LIVE_CAPTURE,
        IMPORTED
    }

    public record FileMetadata(
            String fileName,
            String relativePath,
            int width,
            int height,
            String format,
            long sizeBytes,
            boolean missing
    ) {
        public static FileMetadata unknown(String fileName, String relativePath, boolean missing) {
            return new FileMetadata(
                    fileName != null ? fileName : "UNKNOWN",
                    relativePath != null ? relativePath : "UNKNOWN",
                    -1,
                    -1,
                    "UNKNOWN",
                    -1L,
                    missing
            );
        }

        public FileMetadata withMissing(boolean isMissing) {
            return new FileMetadata(fileName, relativePath, width, height, format, sizeBytes, isMissing);
        }
    }

    public record WorldMetadata(
            String gameVersion,
            String kind,
            String worldName,
            String dimension,
            String biome,
            String readableBiome,
            Integer x,
            Integer y,
            Integer z,
            Float yaw,
            Float pitch,
            Long gameTime,
            String weather,
            String playerName,
            String serverName,
            String serverPrivacyId,
            String rawServerAddress
    ) {
        public static WorldMetadata fromSnapshot(WorldSnapshot snapshot, String gameVersion) {
            String version = (gameVersion != null && !gameVersion.isBlank()) ? gameVersion : "UNKNOWN";
            if (snapshot == null) {
                return unknown(version);
            }
            String biomeId = normalizeText(snapshot.biome());
            return new WorldMetadata(
                    version,
                    snapshot.kind() != null ? snapshot.kind().name() : WorldSnapshot.Kind.UNKNOWN.name(),
                    normalizeText(snapshot.worldName()),
                    normalizeText(snapshot.dimension()),
                    biomeId,
                    formatBiomeName(biomeId),
                    snapshot.x(),
                    snapshot.y(),
                    snapshot.z(),
                    snapshot.yaw(),
                    snapshot.pitch(),
                    snapshot.gameTime(),
                    normalizeText(snapshot.weather()),
                    normalizeText(snapshot.playerName()),
                    snapshot.serverName(),
                    snapshot.serverPrivacyId(),
                    snapshot.rawServerAddress()
            );
        }

        public static WorldMetadata unknown(String gameVersion) {
            return new WorldMetadata(
                    (gameVersion != null && !gameVersion.isBlank()) ? gameVersion : "UNKNOWN",
                    WorldSnapshot.Kind.UNAVAILABLE.name(),
                    "UNKNOWN",
                    "UNKNOWN",
                    "UNKNOWN",
                    "UNKNOWN",
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    "UNKNOWN",
                    "UNKNOWN",
                    null,
                    null,
                    null
            );
        }

        public boolean hasCoordinates() {
            return x != null && y != null && z != null;
        }

        public String formattedCoordinates() {
            if (!hasCoordinates()) {
                return "Unknown";
            }
            return x + ", " + y + ", " + z;
        }

        public static String formatBiomeName(String biomeId) {
            if (biomeId == null || biomeId.isBlank() || "UNKNOWN".equalsIgnoreCase(biomeId)) {
                return "UNKNOWN";
            }
            String path = biomeId.contains(":") ? biomeId.substring(biomeId.indexOf(':') + 1) : biomeId;
            String[] parts = path.split("[_/]");
            StringBuilder out = new StringBuilder();
            for (String part : parts) {
                if (part.isEmpty()) {
                    continue;
                }
                if (!out.isEmpty()) {
                    out.append(' ');
                }
                out.append(part.substring(0, 1).toUpperCase(Locale.ROOT));
                if (part.length() > 1) {
                    out.append(part.substring(1).toLowerCase(Locale.ROOT));
                }
            }
            return out.isEmpty() ? "UNKNOWN" : out.toString();
        }

        private static String normalizeText(String value) {
            return (value == null || value.isBlank()) ? "UNKNOWN" : value;
        }
    }

    public record UserMetadata(
            String description,
            List<String> tags,
            boolean favorite,
            String customLocationName,
            boolean privateEntry
    ) {
        public UserMetadata {
            description = description != null ? description : "";
            tags = tags != null ? List.copyOf(tags) : List.of();
            customLocationName = (customLocationName != null && !customLocationName.isBlank())
                    ? customLocationName.trim()
                    : null;
        }

        public static UserMetadata empty() {
            return new UserMetadata("", List.of(), false, null, false);
        }
    }
}
