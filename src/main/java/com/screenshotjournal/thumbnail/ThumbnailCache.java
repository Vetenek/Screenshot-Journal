package com.screenshotjournal.thumbnail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

public final class ThumbnailCache {
    private static final Logger LOGGER = LoggerFactory.getLogger("screenshotjournal");

    private final Path cacheDir;
    private final ThumbnailGenerator generator;
    private final ExecutorService worker;

    public ThumbnailCache(Path configDirectory) {
        this.cacheDir = configDirectory.resolve("thumbnails");
        this.generator = new ThumbnailGenerator();
        this.worker = Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "screenshotjournal-thumbnails");
            thread.setDaemon(true);
            return thread;
        });
    }

    public ThumbnailGenerator generator() {
        return generator;
    }

    public Path getCacheDir() {
        return cacheDir;
    }

    public Optional<Path> getCachedThumbnail(String entryId, int maxDimension) {
        Path file = resolveCacheFile(entryId, maxDimension);
        return Files.isRegularFile(file) ? Optional.of(file) : Optional.empty();
    }

    public CompletableFuture<Path> getOrCreateAsync(String entryId, Path originalImage, int maxDimension, int maxCacheMb) {
        Path target = resolveCacheFile(entryId, maxDimension);
        if (Files.isRegularFile(target)) {
            return CompletableFuture.completedFuture(target);
        }

        return CompletableFuture.supplyAsync(() -> {
            try {
                if (!Files.isRegularFile(originalImage)) {
                    throw new IOException("Original screenshot does not exist: " + originalImage);
                }
                if (!Files.isRegularFile(target)) {
                    generator.generateThumbnail(originalImage, target, maxDimension);
                    enforceSizeLimit(maxCacheMb);
                }
                return target;
            } catch (IOException ex) {
                throw new RuntimeException(ex);
            }
        }, worker);
    }

    public void deleteThumbnail(String entryId) {
        if (!Files.isDirectory(cacheDir)) {
            return;
        }
        String prefix = hashKey(entryId) + "_";
        try (Stream<Path> files = Files.list(cacheDir)) {
            files.filter(path -> path.getFileName().toString().startsWith(prefix))
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                        }
                    });
        } catch (IOException ex) {
            LOGGER.warn("Failed to remove cached thumbnails for {}", entryId, ex);
        }
    }

    public void clearAll() {
        if (!Files.isDirectory(cacheDir)) {
            return;
        }
        try (Stream<Path> files = Files.list(cacheDir)) {
            files.filter(Files::isRegularFile).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ex) {
            LOGGER.warn("Failed to clear thumbnail cache", ex);
        }
    }

    public void enforceSizeLimit(int maxCacheMb) {
        if (!Files.isDirectory(cacheDir)) {
            return;
        }
        long maxBytes = Math.max(1L, maxCacheMb) * 1024L * 1024L;

        try (Stream<Path> stream = Files.list(cacheDir)) {
            List<CachedFile> files = new ArrayList<>();
            long totalSize = 0L;

            for (Path path : stream.filter(Files::isRegularFile).toList()) {
                try {
                    long size = Files.size(path);
                    long modified = Files.getLastModifiedTime(path).toMillis();
                    files.add(new CachedFile(path, size, modified));
                    totalSize += size;
                } catch (IOException ignored) {
                }
            }

            if (totalSize <= maxBytes) {
                return;
            }

            files.sort(Comparator.comparingLong(CachedFile::lastModified));
            for (CachedFile file : files) {
                if (totalSize <= maxBytes) {
                    break;
                }
                try {
                    if (Files.deleteIfExists(file.path())) {
                        totalSize -= file.size();
                    }
                } catch (IOException ignored) {
                }
            }
        } catch (IOException ex) {
            LOGGER.warn("Failed to enforce thumbnail cache limit", ex);
        }
    }

    public void shutdown() {
        worker.shutdownNow();
    }

    private Path resolveCacheFile(String entryId, int maxDimension) {
        return cacheDir.resolve(hashKey(entryId) + "_" + maxDimension + ".png");
    }

    private static String hashKey(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 16);
        } catch (NoSuchAlgorithmException ex) {
            return Integer.toHexString(input.hashCode());
        }
    }

    private record CachedFile(Path path, long size, long lastModified) {
    }
}
