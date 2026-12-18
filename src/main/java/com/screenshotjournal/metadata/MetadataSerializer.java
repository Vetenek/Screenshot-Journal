package com.screenshotjournal.metadata;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.screenshotjournal.capture.WorldSnapshot;
import com.screenshotjournal.metadata.ScreenshotEntry.CaptureSource;
import com.screenshotjournal.metadata.ScreenshotEntry.FileMetadata;
import com.screenshotjournal.metadata.ScreenshotEntry.UserMetadata;
import com.screenshotjournal.metadata.ScreenshotEntry.WorldMetadata;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class MetadataSerializer {
    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    public String toJson(List<ScreenshotEntry> entries) {
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", ScreenshotEntry.CURRENT_SCHEMA_VERSION);

        JsonArray array = new JsonArray();
        for (ScreenshotEntry entry : entries) {
            array.add(writeEntry(entry));
        }
        root.add("entries", array);
        return GSON.toJson(root);
    }

    public List<ScreenshotEntry> fromJson(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }

        JsonElement parsed = JsonParser.parseString(json);
        if (!parsed.isJsonObject()) {
            throw new JsonParseException("Journal root must be a JSON object");
        }

        JsonObject root = parsed.getAsJsonObject();
        int version = getInt(root, "schemaVersion", ScreenshotEntry.CURRENT_SCHEMA_VERSION);
        if (version > ScreenshotEntry.CURRENT_SCHEMA_VERSION) {
            throw new JsonParseException("Unsupported journal schema version: " + version);
        }

        List<ScreenshotEntry> result = new ArrayList<>();
        if (root.has("entries") && root.get("entries").isJsonArray()) {
            for (JsonElement element : root.getAsJsonArray("entries")) {
                if (element.isJsonObject()) {
                    result.add(readEntry(element.getAsJsonObject()));
                }
            }
        }
        return List.copyOf(result);
    }

    private JsonObject writeEntry(ScreenshotEntry entry) {
        JsonObject obj = new JsonObject();
        obj.addProperty("id", entry.id());
        obj.addProperty("capturedAt", entry.capturedAt().toString());
        obj.addProperty("source", entry.source().name());

        FileMetadata f = entry.file();
        JsonObject fileObj = new JsonObject();
        fileObj.addProperty("fileName", f.fileName());
        fileObj.addProperty("relativePath", f.relativePath());
        fileObj.addProperty("width", f.width());
        fileObj.addProperty("height", f.height());
        fileObj.addProperty("format", f.format());
        fileObj.addProperty("sizeBytes", f.sizeBytes());
        fileObj.addProperty("missing", f.missing());
        obj.add("file", fileObj);

        WorldMetadata w = entry.world();
        JsonObject worldObj = new JsonObject();
        worldObj.addProperty("gameVersion", w.gameVersion());
        worldObj.addProperty("kind", w.kind());
        worldObj.addProperty("worldName", w.worldName());
        worldObj.addProperty("dimension", w.dimension());
        worldObj.addProperty("biome", w.biome());
        worldObj.addProperty("readableBiome", w.readableBiome());
        writeNullableInt(worldObj, "x", w.x());
        writeNullableInt(worldObj, "y", w.y());
        writeNullableInt(worldObj, "z", w.z());
        writeNullableFloat(worldObj, "yaw", w.yaw());
        writeNullableFloat(worldObj, "pitch", w.pitch());
        writeNullableLong(worldObj, "gameTime", w.gameTime());
        worldObj.addProperty("weather", w.weather());
        worldObj.addProperty("playerName", w.playerName());
        writeNullableString(worldObj, "serverName", w.serverName());
        writeNullableString(worldObj, "serverPrivacyId", w.serverPrivacyId());
        writeNullableString(worldObj, "rawServerAddress", w.rawServerAddress());
        obj.add("world", worldObj);

        UserMetadata u = entry.user();
        JsonObject userObj = new JsonObject();
        userObj.addProperty("description", u.description());
        JsonArray tagsArray = new JsonArray();
        for (String tag : u.tags()) {
            tagsArray.add(tag);
        }
        userObj.add("tags", tagsArray);
        userObj.addProperty("favorite", u.favorite());
        writeNullableString(userObj, "customLocationName", u.customLocationName());
        userObj.addProperty("privateEntry", u.privateEntry());
        obj.add("user", userObj);

        return obj;
    }

    private ScreenshotEntry readEntry(JsonObject obj) {
        String id = getString(obj, "id", UUID.randomUUID().toString());
        Instant capturedAt = parseInstant(getString(obj, "capturedAt", Instant.now().toString()));
        CaptureSource source = parseSource(getString(obj, "source", CaptureSource.LIVE_CAPTURE.name()));

        JsonObject fileObj = getObject(obj, "file");
        String fileName = getString(fileObj, "fileName", "UNKNOWN");
        String relativePath = getString(fileObj, "relativePath", fileName);
        FileMetadata file = new FileMetadata(
                fileName,
                relativePath,
                getInt(fileObj, "width", -1),
                getInt(fileObj, "height", -1),
                getString(fileObj, "format", "UNKNOWN"),
                getLong(fileObj, "sizeBytes", -1L),
                getBoolean(fileObj, "missing", false)
        );

        JsonObject worldObj = getObject(obj, "world");
        String biomeId = getString(worldObj, "biome", "UNKNOWN");
        String readableBiome = getString(worldObj, "readableBiome", WorldMetadata.formatBiomeName(biomeId));
        WorldMetadata world = new WorldMetadata(
                getString(worldObj, "gameVersion", "UNKNOWN"),
                getString(worldObj, "kind", WorldSnapshot.Kind.UNKNOWN.name()),
                getString(worldObj, "worldName", "UNKNOWN"),
                getString(worldObj, "dimension", "UNKNOWN"),
                biomeId,
                readableBiome,
                getNullableInt(worldObj, "x"),
                getNullableInt(worldObj, "y"),
                getNullableInt(worldObj, "z"),
                getNullableFloat(worldObj, "yaw"),
                getNullableFloat(worldObj, "pitch"),
                getNullableLong(worldObj, "gameTime"),
                getString(worldObj, "weather", "UNKNOWN"),
                getString(worldObj, "playerName", "UNKNOWN"),
                getNullableString(worldObj, "serverName"),
                getNullableString(worldObj, "serverPrivacyId"),
                getNullableString(worldObj, "rawServerAddress")
        );

        JsonObject userObj = getObject(obj, "user");
        List<String> tags = new ArrayList<>();
        if (userObj.has("tags") && userObj.get("tags").isJsonArray()) {
            for (JsonElement tagEl : userObj.getAsJsonArray("tags")) {
                if (tagEl.isJsonPrimitive()) {
                    String tag = tagEl.getAsString().trim();
                    if (!tag.isEmpty() && !tags.contains(tag)) {
                        tags.add(tag);
                    }
                }
            }
        }

        UserMetadata user = new UserMetadata(
                getString(userObj, "description", ""),
                tags,
                getBoolean(userObj, "favorite", false),
                getNullableString(userObj, "customLocationName"),
                getBoolean(userObj, "privateEntry", false)
        );

        return new ScreenshotEntry(id, file, capturedAt, source, world, user);
    }

    private static JsonObject getObject(JsonObject parent, String key) {
        if (parent.has(key) && parent.get(key).isJsonObject()) {
            return parent.getAsJsonObject(key);
        }
        return new JsonObject();
    }

    private static Instant parseInstant(String raw) {
        try {
            return Instant.parse(raw);
        } catch (Exception ex) {
            return Instant.EPOCH;
        }
    }

    private static CaptureSource parseSource(String raw) {
        try {
            return CaptureSource.valueOf(raw);
        } catch (Exception ex) {
            return CaptureSource.LIVE_CAPTURE;
        }
    }

    private static void writeNullableString(JsonObject obj, String key, String value) {
        if (value == null) {
            obj.add(key, JsonNull.INSTANCE);
        } else {
            obj.addProperty(key, value);
        }
    }

    private static void writeNullableInt(JsonObject obj, String key, Integer value) {
        if (value == null) {
            obj.add(key, JsonNull.INSTANCE);
        } else {
            obj.addProperty(key, value);
        }
    }

    private static void writeNullableFloat(JsonObject obj, String key, Float value) {
        if (value == null) {
            obj.add(key, JsonNull.INSTANCE);
        } else {
            obj.addProperty(key, value);
        }
    }

    private static void writeNullableLong(JsonObject obj, String key, Long value) {
        if (value == null) {
            obj.add(key, JsonNull.INSTANCE);
        } else {
            obj.addProperty(key, value);
        }
    }

    private static String getString(JsonObject obj, String key, String fallback) {
        if (obj.has(key) && obj.get(key).isJsonPrimitive()) {
            return obj.get(key).getAsString();
        }
        return fallback;
    }

    private static String getNullableString(JsonObject obj, String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return null;
        }
        String value = obj.get(key).getAsString();
        return value.isBlank() ? null : value;
    }

    private static int getInt(JsonObject obj, String key, int fallback) {
        if (obj.has(key) && obj.get(key).isJsonPrimitive()) {
            try {
                return obj.get(key).getAsInt();
            } catch (Exception ignored) {
            }
        }
        return fallback;
    }

    private static Integer getNullableInt(JsonObject obj, String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return null;
        }
        try {
            return obj.get(key).getAsInt();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Float getNullableFloat(JsonObject obj, String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return null;
        }
        try {
            return obj.get(key).getAsFloat();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static long getLong(JsonObject obj, String key, long fallback) {
        if (obj.has(key) && obj.get(key).isJsonPrimitive()) {
            try {
                return obj.get(key).getAsLong();
            } catch (Exception ignored) {
            }
        }
        return fallback;
    }

    private static Long getNullableLong(JsonObject obj, String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
            return null;
        }
        try {
            return obj.get(key).getAsLong();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static boolean getBoolean(JsonObject obj, String key, boolean fallback) {
        if (obj.has(key) && obj.get(key).isJsonPrimitive()) {
            try {
                return obj.get(key).getAsBoolean();
            } catch (Exception ignored) {
            }
        }
        return fallback;
    }
}
