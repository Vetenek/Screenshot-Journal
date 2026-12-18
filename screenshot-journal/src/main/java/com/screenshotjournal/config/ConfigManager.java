package com.screenshotjournal.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Loads and saves the config as UTF-8 JSON. Saves are atomic. */
public final class ConfigManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("screenshotjournal");
    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private final Path configDir;
    private final Path configFile;
    private JournalConfig config = new JournalConfig();

    public ConfigManager() {
        this(FabricLoader.getInstance().getConfigDir().resolve("screenshotjournal"));
    }

    public ConfigManager(Path configDir) {
        this.configDir = configDir;
        this.configFile = configDir.resolve("config.json");
    }

    public JournalConfig get() {
        return config;
    }

    public Path getConfigFile() {
        return configFile;
    }

    /** Load the config. Writes defaults if the file is missing or broken. */
    public void load() {
        if (!Files.isRegularFile(configFile)) {
            config = new JournalConfig();
            save();
            return;
        }

        try (BufferedReader reader = Files.newBufferedReader(configFile, StandardCharsets.UTF_8)) {
            JournalConfig loaded = GSON.fromJson(reader, JournalConfig.class);
            if (loaded == null) {
                throw new JsonParseException("Config file is empty");
            }
            loaded.sanitize();
            config = loaded;
            // Rewrite so new fields appear in the file
            save();
        } catch (IOException | JsonParseException e) {
            LOGGER.error("Could not read config, using defaults", e);
            backupBrokenFile();
            config = new JournalConfig();
            save();
        }
    }

    /** Save the config: write a temp file first, then move it over the real file. */
    public void save() {
        Path tempFile = configDir.resolve("config.json.tmp");
        try {
            Files.createDirectories(configDir);
            try (BufferedWriter writer = Files.newBufferedWriter(tempFile, StandardCharsets.UTF_8)) {
                GSON.toJson(config, writer);
            }
            try {
                Files.move(tempFile, configFile,
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tempFile, configFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            LOGGER.error("Could not save config", e);
            try {
                Files.deleteIfExists(tempFile);
            } catch (IOException ignored) {
                // Nothing more to do
            }
        }
    }

    private void backupBrokenFile() {
        try {
            Files.move(configFile, configDir.resolve("config.json.broken"),
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOGGER.warn("Could not back up the broken config", e);
        }
    }
}
