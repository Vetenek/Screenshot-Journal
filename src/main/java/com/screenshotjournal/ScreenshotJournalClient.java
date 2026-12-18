package com.screenshotjournal;

import com.screenshotjournal.capture.ScreenshotCaptureService;
import com.screenshotjournal.config.ConfigManager;
import com.screenshotjournal.config.JournalConfig;
import com.screenshotjournal.gallery.LegacyScreenshotImporter;
import com.screenshotjournal.compat.ClientCompat;
import com.screenshotjournal.gui.JournalScreen;
import com.screenshotjournal.metadata.ScreenshotEntry;
import com.screenshotjournal.metadata.ScreenshotEntry.CaptureSource;
import com.screenshotjournal.metadata.ScreenshotEntry.FileMetadata;
import com.screenshotjournal.metadata.ScreenshotEntry.UserMetadata;
import com.screenshotjournal.metadata.ScreenshotEntry.WorldMetadata;
import com.screenshotjournal.storage.JournalRepository;
import com.screenshotjournal.thumbnail.ThumbnailCache;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ScreenshotJournalClient implements ClientModInitializer {
    public static final String MOD_ID = "screenshotjournal";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static ConfigManager configManager;
    private static JournalRepository journalRepository;
    private static ThumbnailCache thumbnailCache;
    private static LegacyScreenshotImporter legacyImporter;
    private static ScreenshotCaptureService captureService;
    private static ExecutorService ioExecutor;
    private static KeyMapping openJournalKey;

    public static ConfigManager configManager() {
        return configManager;
    }

    public static JournalRepository journalRepository() {
        return journalRepository;
    }

    public static ThumbnailCache thumbnailCache() {
        return thumbnailCache;
    }

    public static LegacyScreenshotImporter legacyImporter() {
        return legacyImporter;
    }

    public static ScreenshotCaptureService captureService() {
        return captureService;
    }

    public static ExecutorService ioExecutor() {
        return ioExecutor;
    }

    @Override
    public void onInitializeClient() {
        Path configDir = FabricLoader.getInstance().getConfigDir().resolve(MOD_ID);
        Path gameDir = FabricLoader.getInstance().getGameDir();

        configManager = new ConfigManager(configDir);
        configManager.load();

        journalRepository = new JournalRepository(configDir, gameDir);
        thumbnailCache = new ThumbnailCache(configDir);
        legacyImporter = new LegacyScreenshotImporter(journalRepository, thumbnailCache.generator());
        ioExecutor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "screenshotjournal-io");
            thread.setDaemon(true);
            return thread;
        });

        ioExecutor.execute(() -> {
            journalRepository.load();
            journalRepository.refreshMissingFlags();
            if (configManager.get().autoIndexExisting) {
                legacyImporter.scanAndImport(gameDir.resolve("screenshots"));
            }
        });

        captureService = ScreenshotCaptureService.init(configManager);
        captureService.addListener(this::handleCapturedScreenshot);

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            captureService.shutdown();
            thumbnailCache.shutdown();
            ioExecutor.shutdownNow();
        });

        ClientCompat.logStatus();
        if (!ClientCompat.isScreenApiAvailable()) {
            LOGGER.error("Screen API could not be resolved, the journal UI cannot be opened");
        }

        KeyMapping.Category category =
                KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
        openJournalKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key." + MOD_ID + ".open",
                ClientCompat.keyboardKeyType(),
                ClientCompat.defaultOpenKeyCode(),
                category));
        LOGGER.info("Registered key mapping {} (default key code {})",
                openJournalKey.getName(), ClientCompat.defaultOpenKeyCode());

        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
        LOGGER.info("Screenshot Journal loaded");
    }

    private void handleCapturedScreenshot(ScreenshotCaptureService.CapturedScreenshot shot) {
        JournalConfig cfg = configManager.get();
        if (!cfg.trackingEnabled || isExcluded(shot, cfg)) {
            return;
        }

        String gameVersion = detectGameVersion();
        ioExecutor.execute(() -> {
            String relativePath = journalRepository.toRelativePath(shot.file());
            if (journalRepository.existsByRelativePath(relativePath)) {
                return;
            }

            FileMetadata fileMeta = thumbnailCache.generator().inspectFile(shot.file(), relativePath);
            WorldMetadata worldMeta = WorldMetadata.fromSnapshot(shot.world(), gameVersion);
            String id = UUID.randomUUID().toString();

            ScreenshotEntry entry = new ScreenshotEntry(
                    id,
                    fileMeta,
                    shot.world().capturedAt(),
                    CaptureSource.LIVE_CAPTURE,
                    worldMeta,
                    UserMetadata.empty()
            );

            journalRepository.upsert(entry);

            thumbnailCache.getOrCreateAsync(id, shot.file(), cfg.thumbnailSize, cfg.maxThumbnailCacheMb)
                    .exceptionally(ex -> {
                        LOGGER.warn("Could not generate thumbnail for {}", fileMeta.fileName(), ex);
                        return null;
                    });

            if (cfg.showCaptureToast) {
                Minecraft.getInstance().execute(() -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.player != null) {
                        ClientCompat.setOverlayMessage(mc,
                                Component.translatable("message." + MOD_ID + ".saved", fileMeta.fileName()), true);
                    }
                });
            }
        });
    }

    private static boolean isExcluded(ScreenshotCaptureService.CapturedScreenshot shot, JournalConfig cfg) {
        String worldName = shot.world().worldName();
        if (worldName != null) {
            for (String excluded : cfg.excludedWorlds) {
                if (excluded != null && excluded.equalsIgnoreCase(worldName)) {
                    return true;
                }
            }
        }
        String serverName = shot.world().serverName();
        if (serverName != null) {
            String lower = serverName.toLowerCase(Locale.ROOT);
            for (String excluded : cfg.excludedServers) {
                if (excluded != null && lower.contains(excluded.toLowerCase(Locale.ROOT))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String detectGameVersion() {
        try {
            return SharedConstants.getCurrentVersion().name();
        } catch (Throwable ignored) {
            return "UNKNOWN";
        }
    }

    private void onClientTick(Minecraft client) {
        while (openJournalKey.consumeClick()) {
            try {
                openJournal(client);
            } catch (RuntimeException e) {
                LOGGER.error("Could not open the journal", e);
            }
        }
    }

    private static void openJournal(Minecraft client) {
        Screen current = ClientCompat.getScreen(client);
        if (current != null) {
            LOGGER.info("Journal key pressed, ignored because {} is open", current.getClass().getSimpleName());
            return;
        }
        LOGGER.info("Journal key pressed, opening JournalScreen");
        if (!ClientCompat.setScreen(client, new JournalScreen())) {
            return;
        }
        Screen opened = ClientCompat.getScreen(client);
        if (opened instanceof JournalScreen) {
            LOGGER.info("JournalScreen opened");
        } else {
            LOGGER.error("JournalScreen was set but the current screen is {}",
                    opened == null ? "null" : opened.getClass().getName());
        }
    }
}
