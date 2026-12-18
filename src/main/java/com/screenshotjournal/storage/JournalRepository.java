package com.screenshotjournal.storage;

import com.screenshotjournal.metadata.MetadataSerializer;
import com.screenshotjournal.metadata.ScreenshotEntry;
import com.screenshotjournal.metadata.ScreenshotEntry.FileMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantReadWriteLock;

public final class JournalRepository {
    private static final Logger LOGGER = LoggerFactory.getLogger("screenshotjournal");

    private final Path journalPath;
    private final Path backupPath;
    private final Path gameDirectory;
    private final MetadataSerializer serializer;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final Map<String, ScreenshotEntry> entriesById = new LinkedHashMap<>();
    private final Map<String, String> idByRelativePath = new LinkedHashMap<>();

    public JournalRepository(Path configDirectory, Path gameDirectory) {
        this.gameDirectory = gameDirectory.toAbsolutePath().normalize();
        this.journalPath = configDirectory.resolve("journal.json");
        this.backupPath = configDirectory.resolve("journal.json.bak");
        this.serializer = new MetadataSerializer();
    }

    public void load() {
        lock.writeLock().lock();
        try {
            Files.createDirectories(journalPath.getParent());
            entriesById.clear();
            idByRelativePath.clear();

            if (!Files.exists(journalPath)) {
                saveLocked();
                return;
            }

            String content = Files.readString(journalPath, StandardCharsets.UTF_8);
            List<ScreenshotEntry> loaded = serializer.fromJson(content);
            for (ScreenshotEntry entry : loaded) {
                indexEntryLocked(entry);
            }
        } catch (Exception ex) {
            LOGGER.error("Failed to load screenshot journal, trying backup", ex);
            restoreFromBackupLocked();
        } finally {
            lock.writeLock().unlock();
        }
    }

    public void save() {
        lock.writeLock().lock();
        try {
            saveLocked();
        } catch (IOException ex) {
            LOGGER.error("Failed to save screenshot journal", ex);
        } finally {
            lock.writeLock().unlock();
        }
    }

    public void upsert(ScreenshotEntry entry) {
        lock.writeLock().lock();
        try {
            indexEntryLocked(entry);
            saveLocked();
        } catch (IOException ex) {
            LOGGER.error("Failed to save journal entry {}", entry.id(), ex);
        } finally {
            lock.writeLock().unlock();
        }
    }

    public boolean removeEntryOnly(String entryId) {
        lock.writeLock().lock();
        try {
            ScreenshotEntry removed = entriesById.remove(entryId);
            if (removed == null) {
                return false;
            }
            idByRelativePath.remove(normalizePath(removed.file().relativePath()));
            saveLocked();
            return true;
        } catch (IOException ex) {
            LOGGER.error("Failed to save after removing journal entry {}", entryId, ex);
            return false;
        } finally {
            lock.writeLock().unlock();
        }
    }

    public Optional<ScreenshotEntry> findById(String entryId) {
        lock.readLock().lock();
        try {
            return Optional.ofNullable(entriesById.get(entryId));
        } finally {
            lock.readLock().unlock();
        }
    }

    public Optional<ScreenshotEntry> findByRelativePath(String relativePath) {
        lock.readLock().lock();
        try {
            String id = idByRelativePath.get(normalizePath(relativePath));
            return id != null ? Optional.ofNullable(entriesById.get(id)) : Optional.empty();
        } finally {
            lock.readLock().unlock();
        }
    }

    public boolean existsByRelativePath(String relativePath) {
        lock.readLock().lock();
        try {
            return idByRelativePath.containsKey(normalizePath(relativePath));
        } finally {
            lock.readLock().unlock();
        }
    }

    public List<ScreenshotEntry> getAllNewestFirst() {
        lock.readLock().lock();
        try {
            List<ScreenshotEntry> list = new ArrayList<>(entriesById.values());
            list.sort(Comparator.comparing(ScreenshotEntry::capturedAt).reversed());
            return List.copyOf(list);
        } finally {
            lock.readLock().unlock();
        }
    }

    public int refreshMissingFlags() {
        lock.writeLock().lock();
        try {
            int changed = 0;
            List<ScreenshotEntry> current = new ArrayList<>(entriesById.values());
            entriesById.clear();
            idByRelativePath.clear();

            for (ScreenshotEntry entry : current) {
                Path target = resolveOriginalFile(entry.file());
                boolean isMissing = target == null || !Files.isRegularFile(target);
                ScreenshotEntry updated = entry.file().missing() != isMissing
                        ? entry.withFileMetadata(entry.file().withMissing(isMissing))
                        : entry;
                if (updated != entry) {
                    changed++;
                }
                indexEntryLocked(updated);
            }

            if (changed > 0) {
                saveLocked();
            }
            return changed;
        } catch (IOException ex) {
            LOGGER.error("Failed to persist missing-file check", ex);
            return 0;
        } finally {
            lock.writeLock().unlock();
        }
    }

    public String toRelativePath(Path absoluteFile) {
        Path normalized = absoluteFile.toAbsolutePath().normalize();
        if (normalized.startsWith(gameDirectory)) {
            return gameDirectory.relativize(normalized).toString().replace('\\', '/');
        }
        return normalized.toString().replace('\\', '/');
    }

    public Path resolveOriginalFile(FileMetadata file) {
        if (file == null || file.relativePath() == null || "UNKNOWN".equals(file.relativePath())) {
            return null;
        }
        return gameDirectory.resolve(Path.of(file.relativePath())).normalize();
    }

    public void exportTo(Path targetFile) throws IOException {
        lock.readLock().lock();
        String json;
        try {
            json = serializer.toJson(new ArrayList<>(entriesById.values()));
        } finally {
            lock.readLock().unlock();
        }
        if (targetFile.getParent() != null) {
            Files.createDirectories(targetFile.getParent());
        }
        Files.writeString(targetFile, json, StandardCharsets.UTF_8);
    }

    public int importFrom(Path sourceFile, boolean overwriteExisting) throws IOException {
        String content = Files.readString(sourceFile, StandardCharsets.UTF_8);
        List<ScreenshotEntry> imported = serializer.fromJson(content);

        lock.writeLock().lock();
        try {
            int count = 0;
            for (ScreenshotEntry entry : imported) {
                String normPath = normalizePath(entry.file().relativePath());
                String existingId = idByRelativePath.get(normPath);
                if (existingId != null && !overwriteExisting) {
                    continue;
                }
                ScreenshotEntry toStore = (existingId != null)
                        ? new ScreenshotEntry(existingId, entry.file(), entry.capturedAt(), entry.source(), entry.world(), entry.user())
                        : entry;
                indexEntryLocked(toStore);
                count++;
            }
            if (count > 0) {
                saveLocked();
            }
            return count;
        } finally {
            lock.writeLock().unlock();
        }
    }

    private void indexEntryLocked(ScreenshotEntry entry) {
        entriesById.put(entry.id(), entry);
        idByRelativePath.put(normalizePath(entry.file().relativePath()), entry.id());
    }

    private void restoreFromBackupLocked() {
        if (!Files.isRegularFile(backupPath)) {
            return;
        }
        try {
            String backupContent = Files.readString(backupPath, StandardCharsets.UTF_8);
            List<ScreenshotEntry> restored = serializer.fromJson(backupContent);
            entriesById.clear();
            idByRelativePath.clear();
            for (ScreenshotEntry entry : restored) {
                indexEntryLocked(entry);
            }
            saveLocked();
        } catch (Exception ex) {
            LOGGER.error("Failed to restore journal from backup", ex);
        }
    }

    private void saveLocked() throws IOException {
        Files.createDirectories(journalPath.getParent());
        if (Files.isRegularFile(journalPath)) {
            Files.copy(journalPath, backupPath, StandardCopyOption.REPLACE_EXISTING);
        }

        Path tempFile = journalPath.getParent().resolve("journal.json.tmp");
        String json = serializer.toJson(new ArrayList<>(entriesById.values()));
        Files.writeString(tempFile, json, StandardCharsets.UTF_8);

        try {
            Files.move(tempFile, journalPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(tempFile, journalPath, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public static String normalizePath(String rawPath) {
        if (rawPath == null) {
            return "";
        }
        return rawPath.replace('\\', '/').toLowerCase(Locale.ROOT);
    }
}
