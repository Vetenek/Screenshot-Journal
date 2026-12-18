package com.screenshotjournal;

import com.screenshotjournal.capture.WorldSnapshot;
import com.screenshotjournal.gallery.GalleryQuery;
import com.screenshotjournal.locations.LocationCluster;
import com.screenshotjournal.locations.LocationGroupingService;
import com.screenshotjournal.metadata.MetadataSerializer;
import com.screenshotjournal.metadata.ScreenshotEntry;
import com.screenshotjournal.metadata.ScreenshotEntry.CaptureSource;
import com.screenshotjournal.metadata.ScreenshotEntry.FileMetadata;
import com.screenshotjournal.metadata.ScreenshotEntry.UserMetadata;
import com.screenshotjournal.metadata.ScreenshotEntry.WorldMetadata;
import com.screenshotjournal.storage.JournalRepository;
import com.screenshotjournal.timeline.TimelineGroupingService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MetadataAndStorageTest {

    @Test
    void roundTripUtf8Metadata(@TempDir Path tempDir) throws Exception {
        Path configDir = tempDir.resolve("config");
        Path gameDir = tempDir.resolve("game");
        Path shotsDir = gameDir.resolve("screenshots");
        Files.createDirectories(shotsDir);
        Path shotFile = shotsDir.resolve("2026-12-11_15.40.12.png");
        Files.write(shotFile, new byte[]{1, 2, 3, 4});

        JournalRepository repo = new JournalRepository(configDir, gameDir);
        repo.load();

        WorldSnapshot snapshot = new WorldSnapshot(
                Instant.parse("2026-12-11T14:40:12Z"),
                WorldSnapshot.Kind.SINGLEPLAYER,
                "Survival Świat Żółć",
                "minecraft:overworld",
                "minecraft:cherry_grove",
                120, 72, -340,
                45.5f, -10.0f,
                6400L, "CLEAR", "Steve",
                null, null, null
        );

        ScreenshotEntry entry = new ScreenshotEntry(
                "entry-1",
                new FileMetadata("2026-12-11_15.40.12.png", "screenshots/2026-12-11_15.40.12.png",
                        1920, 1080, "PNG", 4L, false),
                snapshot.capturedAt(),
                CaptureSource.LIVE_CAPTURE,
                WorldMetadata.fromSnapshot(snapshot, "26.4"),
                new UserMetadata("Cherry blossom valley — żółć", List.of("cherry", "base"), true, "Cherry Base", false)
        );

        repo.upsert(entry);

        JournalRepository reloaded = new JournalRepository(configDir, gameDir);
        reloaded.load();
        List<ScreenshotEntry> entries = reloaded.getAllNewestFirst();

        assertEquals(1, entries.size());
        assertEquals("Survival Świat Żółć", entries.get(0).world().worldName());
        assertEquals("Cherry Grove", entries.get(0).world().readableBiome());
        assertEquals("Cherry blossom valley — żółć", entries.get(0).user().description());
        assertTrue(entries.get(0).user().favorite());
    }

    @Test
    void galleryTimelineAndLocationGrouping() {
        Instant t1 = Instant.parse("2026-12-11T14:00:00Z");
        Instant t2 = Instant.parse("2026-12-11T15:00:00Z");

        ScreenshotEntry e1 = sampleEntry("1", t1, 100, 70, 100, true, List.of("mountain"));
        ScreenshotEntry e2 = sampleEntry("2", t2, 120, 72, 110, false, List.of("sunset"));

        GalleryQuery favQuery = new GalleryQuery("", null, null, null, null, null, true, true,
                com.screenshotjournal.config.JournalConfig.SortOrder.NEWEST_FIRST);
        assertEquals(1, favQuery.apply(List.of(e1, e2)).size());

        TimelineGroupingService timeline = new TimelineGroupingService();
        assertEquals(1, timeline.group(List.of(e1, e2), TimelineGroupingService.GroupMode.DAY, ZoneOffset.UTC).size());

        LocationGroupingService locations = new LocationGroupingService();
        List<LocationCluster> clusters = locations.cluster(List.of(e1, e2), 64);
        assertEquals(1, clusters.size());
        assertEquals(2, clusters.get(0).entries().size());
    }

    private static ScreenshotEntry sampleEntry(String id, Instant time, int x, int y, int z,
                                               boolean fav, List<String> tags) {
        return new ScreenshotEntry(
                id,
                new FileMetadata(id + ".png", "screenshots/" + id + ".png", 1280, 720, "PNG", 100L, false),
                time,
                CaptureSource.LIVE_CAPTURE,
                new WorldMetadata("26.4", "SINGLEPLAYER", "Main World", "minecraft:overworld",
                        "minecraft:plains", "Plains", x, y, z, 0f, 0f, 1000L, "CLEAR", "Alex",
                        null, null, null),
                new UserMetadata("Note " + id, tags, fav, null, false)
        );
    }
}
