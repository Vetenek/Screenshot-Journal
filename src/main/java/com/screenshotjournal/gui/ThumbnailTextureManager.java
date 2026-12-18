package com.screenshotjournal.gui;

import com.mojang.blaze3d.platform.NativeImage;
import com.screenshotjournal.ScreenshotJournalClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

public final class ThumbnailTextureManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("screenshotjournal");
    private static final int MAX_UPLOADS_PER_FRAME = 3;
    private static final int MAX_TEXTURES = 300;

    public record LoadedTexture(Identifier id, int width, int height) {
    }

    private record ReadyImage(String key, NativeImage image) {
    }

    // Access order, so the eldest entry is the one that was drawn longest ago
    private final Map<String, LoadedTexture> textures = new LinkedHashMap<>(64, 0.75f, true);
    private final Set<String> pendingKeys = ConcurrentHashMap.newKeySet();
    private final Set<String> failedKeys = ConcurrentHashMap.newKeySet();
    private final ConcurrentLinkedQueue<ReadyImage> uploadQueue = new ConcurrentLinkedQueue<>();

    /** Returns the texture when ready. Returns null while loading or after a failed load (see isFailed). */
    public LoadedTexture getOrRequest(String key, Path imagePath, boolean generateThumbnailIfNeeded, String entryId) {
        LoadedTexture existing = textures.get(key);
        if (existing != null) {
            return existing;
        }
        if (failedKeys.contains(key)) {
            return null;
        }
        if (pendingKeys.add(key)) {
            if (generateThumbnailIfNeeded) {
                var cfg = ScreenshotJournalClient.configManager().get();
                ScreenshotJournalClient.thumbnailCache()
                        .getOrCreateAsync(entryId, imagePath, cfg.thumbnailSize, cfg.maxThumbnailCacheMb)
                        .thenAccept(thumbPath -> decodeOffThread(key, thumbPath))
                        .exceptionally(ex -> {
                            markFailed(key, "thumbnail generation failed for " + imagePath, ex);
                            return null;
                        });
            } else {
                ScreenshotJournalClient.ioExecutor().execute(() -> decodeOffThread(key, imagePath));
            }
        }
        return null;
    }

    public boolean isFailed(String key) {
        return failedKeys.contains(key);
    }

    private void markFailed(String key, String reason, Throwable error) {
        failedKeys.add(key);
        pendingKeys.remove(key);
        LOGGER.warn("Preview unavailable ({})", reason, error);
    }

    private void decodeOffThread(String key, Path file) {
        try {
            if (file == null || !Files.isRegularFile(file)) {
                markFailed(key, "file not found: " + file, null);
                return;
            }
            try (InputStream in = Files.newInputStream(file)) {
                NativeImage image = NativeImage.read(in);
                uploadQueue.add(new ReadyImage(key, image));
            }
        } catch (Exception ex) {
            markFailed(key, "could not decode " + file, ex);
        }
    }

    /** Call on the render thread, once per frame. */
    public void processUploads() {
        int uploaded = 0;
        ReadyImage ready;
        while (uploaded < MAX_UPLOADS_PER_FRAME && (ready = uploadQueue.poll()) != null) {
            pendingKeys.remove(ready.key());
            try {
                Identifier id = Identifier.fromNamespaceAndPath(
                        ScreenshotJournalClient.MOD_ID,
                        "dynamic/" + sanitizeId(ready.key())
                );
                String texName = "screenshotjournal_" + ready.key();
                int w = ready.image().getWidth();
                int h = ready.image().getHeight();
                DynamicTexture dynTex = new DynamicTexture(() -> texName, ready.image());
                Minecraft.getInstance().getTextureManager().register(id, dynTex);
                textures.put(ready.key(), new LoadedTexture(id, w, h));
                uploaded++;
            } catch (Exception ex) {
                ready.image().close();
                markFailed(ready.key(), "texture upload failed", ex);
            }
        }
        evictOverflow();
    }

    private void evictOverflow() {
        if (textures.size() <= MAX_TEXTURES) {
            return;
        }
        Iterator<Map.Entry<String, LoadedTexture>> it = textures.entrySet().iterator();
        while (textures.size() > MAX_TEXTURES && it.hasNext()) {
            Map.Entry<String, LoadedTexture> eldest = it.next();
            Minecraft.getInstance().getTextureManager().release(eldest.getValue().id());
            it.remove();
        }
    }

    /** Frees one texture (for example a full size image that is no longer shown). */
    public void release(String key) {
        LoadedTexture tex = textures.remove(key);
        if (tex != null) {
            Minecraft.getInstance().getTextureManager().release(tex.id());
        }
        failedKeys.remove(key);
    }

    public void clear() {
        ReadyImage ready;
        while ((ready = uploadQueue.poll()) != null) {
            ready.image().close();
        }
        for (LoadedTexture tex : textures.values()) {
            Minecraft.getInstance().getTextureManager().release(tex.id());
        }
        textures.clear();
        pendingKeys.clear();
        failedKeys.clear();
    }

    private static String sanitizeId(String raw) {
        return raw.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_\\-]", "_");
    }
}
