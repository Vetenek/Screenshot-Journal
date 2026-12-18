package com.screenshotjournal.config;

import java.util.ArrayList;
import java.util.List;

public final class JournalConfig {
    public static final int CURRENT_VERSION = 1;

    public int configVersion = CURRENT_VERSION;

    // General
    public boolean trackingEnabled = true;
    public boolean showCaptureToast = true;
    public boolean autoIndexExisting = true;

    // Metadata
    public boolean saveWorldName = true;
    public boolean saveDimension = true;
    public boolean saveBiome = true;
    public boolean saveCoordinates = true;
    public boolean saveRotation = true;
    public boolean saveGameTime = true;
    public boolean saveWeather = true;
    public boolean savePlayerName = true;
    public boolean saveServerInfo = true;

    // Privacy
    public boolean storeRawServerAddress = false;
    public List<String> excludedWorlds = new ArrayList<>();
    public List<String> excludedServers = new ArrayList<>();

    // Gallery & Locations
    public SortOrder sortOrder = SortOrder.NEWEST_FIRST;
    public ViewMode defaultViewMode = ViewMode.GRID;
    public int thumbnailSize = 256;
    public int gridSpacing = 8;
    public boolean showCardMetadata = true;
    public int locationClusterRadius = 96;

    // Storage
    public int maxThumbnailCacheMb = 256;

    public enum SortOrder {
        NEWEST_FIRST,
        OLDEST_FIRST,
        FILENAME
    }

    public enum ViewMode {
        GRID,
        LIST
    }

    public static final int MIN_THUMBNAIL_SIZE = 64;
    public static final int MAX_THUMBNAIL_SIZE = 512;
    public static final int MIN_GRID_SPACING = 4;
    public static final int MAX_GRID_SPACING = 24;
    public static final int MIN_CACHE_MB = 32;
    public static final int MAX_CACHE_MB = 2048;
    public static final int MIN_LOCATION_RADIUS = 16;
    public static final int MAX_LOCATION_RADIUS = 1024;

    public void sanitize() {
        if (sortOrder == null) {
            sortOrder = SortOrder.NEWEST_FIRST;
        }
        if (defaultViewMode == null) {
            defaultViewMode = ViewMode.GRID;
        }
        if (excludedWorlds == null) {
            excludedWorlds = new ArrayList<>();
        }
        if (excludedServers == null) {
            excludedServers = new ArrayList<>();
        }
        thumbnailSize = Math.max(MIN_THUMBNAIL_SIZE, Math.min(MAX_THUMBNAIL_SIZE, thumbnailSize));
        gridSpacing = Math.max(MIN_GRID_SPACING, Math.min(MAX_GRID_SPACING, gridSpacing));
        maxThumbnailCacheMb = Math.max(MIN_CACHE_MB, Math.min(MAX_CACHE_MB, maxThumbnailCacheMb));
        locationClusterRadius = Math.max(MIN_LOCATION_RADIUS, Math.min(MAX_LOCATION_RADIUS, locationClusterRadius));
        configVersion = CURRENT_VERSION;
    }
}
