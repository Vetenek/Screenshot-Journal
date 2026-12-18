package com.screenshotjournal.capture;

import com.screenshotjournal.config.JournalConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;

public record WorldSnapshot(
        Instant capturedAt,
        Kind kind,
        String worldName,
        String dimension,
        String biome,
        Integer x,
        Integer y,
        Integer z,
        Float yaw,
        Float pitch,
        Long gameTime,
        String weather,
        String playerName,
        String serverName,
        String serverPrivacyId,
        String rawServerAddress
) {
    private static final int MAX_TEXT_LENGTH = 128;

    public enum Kind {
        UNAVAILABLE,
        SINGLEPLAYER,
        MULTIPLAYER,
        REALM,
        UNKNOWN
    }

    public static WorldSnapshot unavailable(Instant capturedAt) {
        return new WorldSnapshot(
                capturedAt, Kind.UNAVAILABLE,
                null, null, null,
                null, null, null, null, null,
                null, null, null,
                null, null, null
        );
    }

    public static WorldSnapshot capture(Minecraft client, JournalConfig config) {
        Instant now = Instant.now();
        try {
            ClientLevel level = client.level;
            LocalPlayer player = client.player;
            if (level == null || player == null) {
                return unavailable(now);
            }

            Kind kind = detectKind(client);

            String worldName = null;
            if (config.saveWorldName && kind == Kind.SINGLEPLAYER) {
                IntegratedServer server = client.getSingleplayerServer();
                if (server != null) {
                    worldName = clean(server.getWorldData().getLevelName());
                }
            }

            String serverName = null;
            String serverPrivacyId = null;
            String rawServerAddress = null;
            if (config.saveServerInfo && (kind == Kind.MULTIPLAYER || kind == Kind.REALM)) {
                ServerData server = client.getCurrentServer();
                if (server != null) {
                    serverName = clean(server.name);
                    String ip = clean(server.ip);
                    if (ip != null) {
                        serverPrivacyId = hashServerAddress(ip);
                        if (config.storeRawServerAddress) {
                            rawServerAddress = ip;
                        }
                    }
                    if (worldName == null) {
                        worldName = serverName;
                    }
                }
            }

            String dimension = config.saveDimension
                    ? level.dimension().identifier().toString()
                    : null;

            BlockPos pos = player.blockPosition();
            String biome = null;
            if (config.saveBiome) {
                biome = level.getBiome(pos).unwrapKey()
                        .map(key -> key.identifier().toString())
                        .orElse(null);
            }

            Integer x = config.saveCoordinates ? pos.getX() : null;
            Integer y = config.saveCoordinates ? pos.getY() : null;
            Integer z = config.saveCoordinates ? pos.getZ() : null;

            Float yaw = config.saveRotation ? player.getYRot() : null;
            Float pitch = config.saveRotation ? player.getXRot() : null;

            Long gameTime = config.saveGameTime ? level.getGameTime() : null;

            String weather = null;
            if (config.saveWeather) {
                if (level.isThundering()) {
                    weather = "THUNDER";
                } else if (level.isRaining()) {
                    weather = "RAIN";
                } else {
                    weather = "CLEAR";
                }
            }

            String playerName = config.savePlayerName
                    ? clean(player.getName().getString())
                    : null;

            return new WorldSnapshot(
                    now, kind, worldName, dimension, biome,
                    x, y, z, yaw, pitch,
                    gameTime, weather, playerName,
                    serverName, serverPrivacyId, rawServerAddress
            );
        } catch (RuntimeException e) {
            return unavailable(now);
        }
    }

    public static String hashServerAddress(String address) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(("screenshotjournal:" + address.toLowerCase(Locale.ROOT))
                    .getBytes(StandardCharsets.UTF_8));
            return "srv_" + HexFormat.of().formatHex(hash, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            return "srv_" + Integer.toHexString(address.toLowerCase(Locale.ROOT).hashCode());
        }
    }

    private static Kind detectKind(Minecraft client) {
        if (client.getSingleplayerServer() != null) {
            return Kind.SINGLEPLAYER;
        }
        ServerData server = client.getCurrentServer();
        if (server != null) {
            return server.isRealm() ? Kind.REALM : Kind.MULTIPLAYER;
        }
        return Kind.UNKNOWN;
    }

    private static String clean(String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > MAX_TEXT_LENGTH ? trimmed.substring(0, MAX_TEXT_LENGTH) : trimmed;
    }
}
