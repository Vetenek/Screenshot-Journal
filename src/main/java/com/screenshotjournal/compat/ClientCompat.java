package com.screenshotjournal.compat;

import com.mojang.blaze3d.platform.InputConstants;
import com.screenshotjournal.ScreenshotJournalClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;

/**
 * One jar for Minecraft 26.1 - 26.3.
 *
 * <pre>
 * 26.1      : Minecraft.screen / Minecraft.setScreen / Gui.setOverlayMessage, InputConstants.Type.KEYSYM
 * 26.2+     : Minecraft.gui.screen() / Minecraft.gui.setScreen() / Minecraft.gui.hud.setOverlayMessage
 * 26.3+     : InputConstants.Type.KEYBOARD (KEYSYM renamed), key codes are SDL based
 * </pre>
 *
 * Every access is resolved once, at class load, into a handle with a fixed shape that takes
 * {@link Minecraft} as the first argument. A handle that cannot be resolved is logged as an error.
 */
public final class ClientCompat {
    private static final Logger LOGGER = ScreenshotJournalClient.LOGGER;
    private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

    /** (Minecraft) -> Screen */
    private static final MethodHandle GET_SCREEN = resolveGetScreen();
    /** (Minecraft, Screen) -> void */
    private static final MethodHandle SET_SCREEN = resolveSetScreen();
    /** (Minecraft, Component, boolean) -> void, may be null */
    private static final MethodHandle OVERLAY_MESSAGE = resolveOverlayMessage();

    private static final InputConstants.Type KEY_TYPE = resolveKeyType();
    private static final int KEY_G = resolveKeyCode("KEY_G", 71);

    private static volatile boolean overlayFailureLogged = false;

    private ClientCompat() {
    }

    /** Logs what was resolved. Call once from the mod initializer. */
    public static void logStatus() {
        LOGGER.info("ClientCompat: getScreen={}, setScreen={}, overlayMessage={}, keyType={}, keyG={}",
                GET_SCREEN != null, SET_SCREEN != null, OVERLAY_MESSAGE != null, KEY_TYPE, KEY_G);
    }

    public static boolean isScreenApiAvailable() {
        return GET_SCREEN != null && SET_SCREEN != null;
    }

    public static InputConstants.Type keyboardKeyType() {
        return KEY_TYPE;
    }

    /** Runtime value of InputConstants.KEY_G (javac would inline a compile-time value). */
    public static int defaultOpenKeyCode() {
        return KEY_G;
    }

    /** Returns the current screen, or null when there is none or the API is unavailable. */
    public static Screen getScreen(Minecraft client) {
        if (client == null || GET_SCREEN == null) {
            return null;
        }
        try {
            return (Screen) GET_SCREEN.invokeExact(client);
        } catch (Throwable t) {
            LOGGER.error("ClientCompat: getScreen failed", t);
            return null;
        }
    }

    /** Sets the current screen. Returns false (and logs an error) when it fails. */
    public static boolean setScreen(Minecraft client, Screen screen) {
        if (client == null) {
            LOGGER.error("ClientCompat: setScreen called without a Minecraft instance");
            return false;
        }
        if (SET_SCREEN == null) {
            LOGGER.error("ClientCompat: setScreen is not available on this Minecraft version");
            return false;
        }
        try {
            SET_SCREEN.invokeExact(client, screen);
            return true;
        } catch (Throwable t) {
            LOGGER.error("ClientCompat: setScreen failed for {}",
                    screen == null ? "null" : screen.getClass().getName(), t);
            return false;
        }
    }

    public static void setOverlayMessage(Minecraft client, Component message, boolean animate) {
        if (client == null || OVERLAY_MESSAGE == null) {
            if (!overlayFailureLogged) {
                overlayFailureLogged = true;
                LOGGER.warn("ClientCompat: overlay message API is not available, capture toast is skipped");
            }
            return;
        }
        try {
            OVERLAY_MESSAGE.invokeExact(client, message, animate);
        } catch (Throwable t) {
            if (!overlayFailureLogged) {
                overlayFailureLogged = true;
                LOGGER.error("ClientCompat: setOverlayMessage failed", t);
            }
        }
    }

    private static MethodHandle resolveGetScreen() {
        try {
            MethodHandle guiGetter = guiGetter();
            Method modern = findPublic(Gui.class, "screen");
            if (modern != null) {
                return MethodHandles.filterArguments(LOOKUP.unreflect(modern), 0, guiGetter)
                        .asType(MethodType.methodType(Screen.class, Minecraft.class));
            }
            return LOOKUP.findGetter(Minecraft.class, "screen", Screen.class)
                    .asType(MethodType.methodType(Screen.class, Minecraft.class));
        } catch (Throwable t) {
            LOGGER.error("ClientCompat: could not resolve getScreen (tried Gui.screen() and Minecraft.screen)", t);
            return null;
        }
    }

    private static MethodHandle resolveSetScreen() {
        MethodType shape = MethodType.methodType(void.class, Minecraft.class, Screen.class);
        try {
            MethodHandle guiGetter = guiGetter();
            Method modern = findPublic(Gui.class, "setScreen", Screen.class);
            if (modern != null) {
                return MethodHandles.filterArguments(LOOKUP.unreflect(modern), 0, guiGetter).asType(shape);
            }
            Method legacy = Minecraft.class.getMethod("setScreen", Screen.class);
            return LOOKUP.unreflect(legacy).asType(shape);
        } catch (Throwable t) {
            LOGGER.error("ClientCompat: could not resolve setScreen (tried Gui.setScreen and Minecraft.setScreen)", t);
            return null;
        }
    }

    private static MethodHandle resolveOverlayMessage() {
        MethodType shape = MethodType.methodType(void.class, Minecraft.class, Component.class, boolean.class);
        try {
            MethodHandle guiGetter = guiGetter();

            // 26.2+: Gui.hud.setOverlayMessage(Component, boolean)
            try {
                Class<?> hudType = Gui.class.getField("hud").getType();
                Method onHud = findPublic(hudType, "setOverlayMessage", Component.class, boolean.class);
                if (onHud != null) {
                    MethodHandle hudGetter = LOOKUP.findGetter(Gui.class, "hud", hudType);
                    MethodHandle fromMinecraft = MethodHandles.filterReturnValue(guiGetter, hudGetter);
                    return MethodHandles.filterArguments(LOOKUP.unreflect(onHud), 0, fromMinecraft).asType(shape);
                }
            } catch (NoSuchFieldException ignoredNoHud) {
                // 26.1 has no Gui.hud, use the Gui method below
            }

            // 26.1: Gui.setOverlayMessage(Component, boolean)
            Method onGui = findPublic(Gui.class, "setOverlayMessage", Component.class, boolean.class);
            if (onGui != null) {
                return MethodHandles.filterArguments(LOOKUP.unreflect(onGui), 0, guiGetter).asType(shape);
            }
            LOGGER.warn("ClientCompat: no setOverlayMessage found on Gui or Gui.hud");
            return null;
        } catch (Throwable t) {
            LOGGER.error("ClientCompat: could not resolve setOverlayMessage", t);
            return null;
        }
    }

    private static InputConstants.Type resolveKeyType() {
        for (String name : new String[]{"KEYBOARD", "KEYSYM"}) {
            for (InputConstants.Type type : InputConstants.Type.values()) {
                if (type.name().equals(name)) {
                    return type;
                }
            }
        }
        LOGGER.error("ClientCompat: no KEYBOARD or KEYSYM in InputConstants.Type, using {}",
                InputConstants.Type.values()[0]);
        return InputConstants.Type.values()[0];
    }

    private static int resolveKeyCode(String fieldName, int fallback) {
        try {
            return InputConstants.class.getField(fieldName).getInt(null);
        } catch (ReflectiveOperationException e) {
            LOGGER.error("ClientCompat: InputConstants.{} not found, using fallback {}", fieldName, fallback, e);
            return fallback;
        }
    }

    private static MethodHandle guiGetter() throws ReflectiveOperationException {
        return LOOKUP.findGetter(Minecraft.class, "gui", Gui.class);
    }

    private static Method findPublic(Class<?> owner, String name, Class<?>... params) {
        try {
            return owner.getMethod(name, params);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }
}
