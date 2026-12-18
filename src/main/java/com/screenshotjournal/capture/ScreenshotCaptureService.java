package com.screenshotjournal.capture;

import com.screenshotjournal.config.ConfigManager;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/**
 * Detects new vanilla screenshots. The mixin wraps the message consumer of Screenshot.grab.
 * The world snapshot is taken when the key is pressed. The file is found after vanilla reports a result.
 */
public final class ScreenshotCaptureService {
    private static final Logger LOGGER = LoggerFactory.getLogger("screenshotjournal");

    private static final int MAX_KNOWN_FILES = 512;
    private static final int MAX_ATTEMPTS = 5;
    private static final long RETRY_DELAY_MS = 150;
    private static final long TIME_SLACK_MS = 2000;
    private static final int MIN_PNG_SIZE = 20;

    private static final byte[] PNG_START = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] PNG_END = {'I', 'E', 'N', 'D', (byte) 0xAE, 0x42, 0x60, (byte) 0x82};

    private static volatile ScreenshotCaptureService instance;

    private final ConfigManager configManager;
    private final Path screenshotsDir;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Set<Path> knownFiles = new LinkedHashSet<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "screenshotjournal-capture");
        thread.setDaemon(true);
        return thread;
    });
    private volatile boolean hookLogged;

    /** A screenshot file that is fully written, with the world details from the moment of capture. */
    public record CapturedScreenshot(Path file, WorldSnapshot world) {
    }

    /** Called on the client thread. */
    public interface Listener {
        void onScreenshotCaptured(CapturedScreenshot screenshot);
    }

    private ScreenshotCaptureService(ConfigManager configManager) {
        this.configManager = configManager;
        this.screenshotsDir = FabricLoader.getInstance().getGameDir().resolve("screenshots")
                .toAbsolutePath().normalize();
    }

    public static ScreenshotCaptureService init(ConfigManager configManager) {
        ScreenshotCaptureService service = new ScreenshotCaptureService(configManager);
        instance = service;
        return service;
    }

    /** Returns null before init. The mixin must handle that. */
    public static ScreenshotCaptureService get() {
        return instance;
    }

    public void addListener(Listener listener) {
        listeners.add(listener);
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    /** Called by the mixin on the client thread. Returns a consumer that also tracks the screenshot. */
    public Consumer<Component> wrap(Consumer<Component> original) {
        if (original instanceof CapturingConsumer) {
            return original;
        }
        Minecraft client = Minecraft.getInstance();
        WorldSnapshot snapshot;
        if (client.isSameThread()) {
            snapshot = WorldSnapshot.capture(client, configManager.get());
        } else {
            snapshot = WorldSnapshot.unavailable(Instant.now());
        }
        return new CapturingConsumer(original, snapshot);
    }

    private final class CapturingConsumer implements Consumer<Component> {
        private final Consumer<Component> delegate;
        private final WorldSnapshot snapshot;

        private CapturingConsumer(Consumer<Component> delegate, WorldSnapshot snapshot) {
            this.delegate = delegate;
            this.snapshot = snapshot;
        }

        @Override
        public void accept(Component message) {
            if (delegate != null) {
                delegate.accept(message);
            }
            try {
                onGrabFinished(snapshot);
            } catch (RuntimeException e) {
                LOGGER.warn("Screenshot tracking failed", e);
            }
        }
    }

    private void onGrabFinished(WorldSnapshot snapshot) {
        if (!hookLogged) {
            hookLogged = true;
            LOGGER.info("Screenshot hook is active");
        }
        try {
            executor.execute(() -> resolveAndPublish(snapshot));
        } catch (RejectedExecutionException e) {
            // The game is closing
        }
    }

    private void resolveAndPublish(WorldSnapshot snapshot) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            Path file = findNewFile(snapshot.capturedAt());
            if (file != null) {
                if (markKnown(file)) {
                    publish(new CapturedScreenshot(file, snapshot));
                }
                return;
            }
            if (attempt < MAX_ATTEMPTS) {
                try {
                    Thread.sleep(RETRY_DELAY_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
        LOGGER.debug("No new screenshot file found; the screenshot may have failed");
    }

    /** Finds the oldest unregistered PNG that was written after the capture time. */
    private Path findNewFile(Instant capturedAt) {
        if (!Files.isDirectory(screenshotsDir)) {
            return null;
        }
        long minTime = capturedAt.toEpochMilli() - TIME_SLACK_MS;
        Path best = null;
        long bestTime = Long.MAX_VALUE;

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(screenshotsDir, "*.png")) {
            for (Path path : stream) {
                try {
                    if (!Files.isRegularFile(path)) {
                        continue;
                    }
                    long modified = Files.getLastModifiedTime(path).toMillis();
                    if (modified < minTime || modified >= bestTime) {
                        continue;
                    }
                    Path normalized = path.toAbsolutePath().normalize();
                    if (isKnown(normalized) || !isCompletePng(normalized)) {
                        continue;
                    }
                    best = normalized;
                    bestTime = modified;
                } catch (IOException e) {
                    // Skip files that cannot be read right now
                }
            }
        } catch (IOException e) {
            LOGGER.warn("Could not scan the screenshots folder", e);
        }
        return best;
    }

    private static boolean isCompletePng(Path path) throws IOException {
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            long size = channel.size();
            if (size < MIN_PNG_SIZE) {
                return false;
            }
            return Arrays.equals(readBytes(channel, 0, PNG_START.length), PNG_START)
                    && Arrays.equals(readBytes(channel, size - PNG_END.length, PNG_END.length), PNG_END);
        }
    }

    private static byte[] readBytes(FileChannel channel, long position, int length) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(length);
        long offset = position;
        while (buffer.hasRemaining()) {
            int read = channel.read(buffer, offset);
            if (read < 0) {
                break;
            }
            offset += read;
        }
        return buffer.array();
    }

    private synchronized boolean isKnown(Path path) {
        return knownFiles.contains(path);
    }

    /** Returns false if the file was already registered. */
    private synchronized boolean markKnown(Path path) {
        if (!knownFiles.add(path)) {
            return false;
        }
        if (knownFiles.size() > MAX_KNOWN_FILES) {
            Iterator<Path> iterator = knownFiles.iterator();
            iterator.next();
            iterator.remove();
        }
        return true;
    }

    private void publish(CapturedScreenshot screenshot) {
        Minecraft.getInstance().execute(() -> {
            for (Listener listener : listeners) {
                try {
                    listener.onScreenshotCaptured(screenshot);
                } catch (RuntimeException e) {
                    LOGGER.warn("A screenshot listener failed", e);
                }
            }
        });
    }
}
