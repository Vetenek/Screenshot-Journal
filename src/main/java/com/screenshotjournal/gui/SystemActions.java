package com.screenshotjournal.gui;

import com.screenshotjournal.ScreenshotJournalClient;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.Desktop;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.BiConsumer;

/** Clipboard and folder actions. Slow work runs on the io thread, results come back on the game thread. */
final class SystemActions {
    private static final Logger LOGGER = LoggerFactory.getLogger("screenshotjournal");

    private SystemActions() {
    }

    /** Callback receives (message, success). */
    static void copyImage(Path file, BiConsumer<String, Boolean> done) {
        ScreenshotJournalClient.ioExecutor().execute(() -> {
            String error = tryCopyImage(file);
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> {
                if (error == null) {
                    done.accept("Picture copied. You can paste it now.", true);
                } else {
                    mc.keyboardHandler.setClipboard(file.toString());
                    done.accept(error + " Copied the file path instead.", false);
                }
            });
        });
    }

    static void openFolder(Path file, BiConsumer<String, Boolean> done) {
        ScreenshotJournalClient.ioExecutor().execute(() -> {
            boolean ok = false;
            try {
                if (!GraphicsEnvironment.isHeadless() && Desktop.isDesktopSupported() && file.getParent() != null) {
                    Desktop.getDesktop().open(file.getParent().toFile());
                    ok = true;
                }
            } catch (Exception | LinkageError ex) {
                LOGGER.warn("Could not open the screenshots folder", ex);
            }
            boolean success = ok;
            Minecraft.getInstance().execute(() -> done.accept(
                    success ? "Opened the folder." : "Could not open the folder on this computer.", success));
        });
    }

    private static String tryCopyImage(Path file) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("mac")) {
            return "Copying pictures is not supported on macOS.";
        }
        if (GraphicsEnvironment.isHeadless()) {
            return "Copying pictures does not work on this computer.";
        }
        try {
            BufferedImage image = ImageIO.read(file.toFile());
            if (image == null) {
                return "Could not read the picture.";
            }
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new ImageTransferable(image), null);
            return null;
        } catch (Throwable t) {
            LOGGER.warn("Could not copy the picture to the clipboard", t);
            return "Could not copy the picture.";
        }
    }

    private record ImageTransferable(BufferedImage image) implements Transferable {
        @Override
        public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[]{DataFlavor.imageFlavor};
        }

        @Override
        public boolean isDataFlavorSupported(DataFlavor flavor) {
            return DataFlavor.imageFlavor.equals(flavor);
        }

        @Override
        public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
            if (!isDataFlavorSupported(flavor)) {
                throw new UnsupportedFlavorException(flavor);
            }
            return image;
        }
    }
}
