package com.screenshotjournal.config;

/** Config model. Gson fills the fields; missing fields keep these defaults. */
public final class JournalConfig {
    public static final int CURRENT_VERSION = 1;

    public int configVersion = CURRENT_VERSION;

    // Metadata saved with each screenshot entry
    public boolean saveWorldName = true;
    public boolean saveDimension = true;
    public boolean saveBiome = true;
    public boolean saveCoordinates = true;
    public boolean saveGameTime = true;

    // Journal list
    public SortOrder sortOrder = SortOrder.NEWEST_FIRST;
    public int thumbnailSize = 128;

    public enum SortOrder {
        NEWEST_FIRST,
        OLDEST_FIRST
    }

    public static final int MIN_THUMBNAIL_SIZE = 64;
    public static final int MAX_THUMBNAIL_SIZE = 512;

    /** Fix invalid values after loading. */
    public void sanitize() {
        if (sortOrder == null) {
            sortOrder = SortOrder.NEWEST_FIRST;
        }
        thumbnailSize = Math.max(MIN_THUMBNAIL_SIZE, Math.min(MAX_THUMBNAIL_SIZE, thumbnailSize));
        configVersion = CURRENT_VERSION;
    }
}
