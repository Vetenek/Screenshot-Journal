package com.screenshotjournal.gallery;

import com.screenshotjournal.metadata.ScreenshotEntry;
import com.screenshotjournal.metadata.ScreenshotEntry.CaptureSource;
import com.screenshotjournal.metadata.ScreenshotEntry.FileMetadata;
import com.screenshotjournal.metadata.ScreenshotEntry.UserMetadata;
import com.screenshotjournal.metadata.ScreenshotEntry.WorldMetadata;
import com.screenshotjournal.storage.JournalRepository;
import com.screenshotjournal.thumbnail.ThumbnailGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class LegacyScreenshotImporter {
    private static final Logger LOGGER = LoggerFactory.getLogger("screenshotjournal");
    private static final Set<String> SUPPORTED_EXTENSIONS = Set.of(".png", ".jpg", ".jpeg", ".webp");
    private static final Pattern VANILLA_FILENAME_PATTERN =
            Pattern.compile("^(\\d{4}-\\d{2}-\\d{2}_\\d{2}\\.\\d{2}\\.\\d{2})");
    private static final DateTimeFormatter VANILLA_DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss", Locale.ROOT);

    private final JournalRepository repository;
    private final ThumbnailGenerator inspector;

    public LegacyScreenshotImporter(JournalRepository repository, ThumbnailGenerator inspector) {
        this.repository = repository;
        this.inspector = inspector;
    }

    public int scanAndImport(Path screenshotsDir) {
        if (!Files.isDirectory(screenshotsDir)) {
            return 0;
        }

        int importedCount = 0;
        try (Stream<Path> stream = Files.walk(screenshotsDir, 3)) {
            List<Path> candidates = stream
                    .filter(Files::isRegularFile)
                    .filter(LegacyScreenshotImporter::isSupportedImage)
                    .toList();

            for (Path imagePath : candidates) {
                String relativePath = repository.toRelativePath(imagePath);
                if (repository.existsByRelativePath(relativePath)) {
                    continue;
                }

                FileMetadata fileMeta = inspector.inspectFile(imagePath, relativePath);
                if (fileMeta.missing() || fileMeta.width() <= 0 || fileMeta.height() <= 0) {
                    continue;
                }

                Instant timestamp = resolveTimestamp(imagePath, fileMeta.fileName());
                ScreenshotEntry entry = new ScreenshotEntry(
                        UUID.randomUUID().toString(),
                        fileMeta,
                        timestamp,
                        CaptureSource.IMPORTED,
                        WorldMetadata.unknown("UNKNOWN"),
                        UserMetadata.empty()
                );
                repository.upsert(entry);
                importedCount++;
            }
        } catch (IOException ex) {
            LOGGER.warn("Failed to scan existing screenshots in {}", screenshotsDir, ex);
        }

        if (importedCount > 0) {
            LOGGER.info("Indexed {} existing screenshots", importedCount);
        }
        return importedCount;
    }

    private static boolean isSupportedImage(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        for (String ext : SUPPORTED_EXTENSIONS) {
            if (name.endsWith(ext)) {
                return true;
            }
        }
        return false;
    }

    private static Instant resolveTimestamp(Path imagePath, String fileName) {
        Matcher matcher = VANILLA_FILENAME_PATTERN.matcher(fileName);
        if (matcher.find()) {
            try {
                LocalDateTime parsed = LocalDateTime.parse(matcher.group(1), VANILLA_DATE_FORMAT);
                return parsed.atZone(ZoneId.systemDefault()).toInstant();
            } catch (Exception ignored) {
            }
        }
        try {
            return Files.getLastModifiedTime(imagePath).toInstant();
        } catch (IOException ignored) {
            return Instant.now();
        }
    }
}
