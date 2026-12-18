package com.screenshotjournal;

import com.mojang.blaze3d.platform.InputConstants;
import com.screenshotjournal.config.ConfigManager;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ScreenshotJournalClient implements ClientModInitializer {
    public static final String MOD_ID = "screenshotjournal";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static ConfigManager configManager;
    private static KeyMapping openJournalKey;

    public static ConfigManager configManager() {
        return configManager;
    }

    @Override
    public void onInitializeClient() {
        configManager = new ConfigManager();
        configManager.load();

        KeyMapping.Category category =
                KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
        openJournalKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key." + MOD_ID + ".open",
                InputConstants.Type.KEYSYM,
                InputConstants.KEY_G,
                category));

        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
        LOGGER.info("Screenshot Journal loaded");
    }

    private void onClientTick(Minecraft client) {
        while (openJournalKey.consumeClick()) {
            // The journal screen comes in a later step
            if (client.player != null) {
                client.player.displayClientMessage(
                        Component.translatable("message." + MOD_ID + ".coming_soon"), true);
            }
        }
    }
}
