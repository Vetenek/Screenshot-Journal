package com.screenshotjournal.thumbnail;

import com.screenshotjournal.metadata.ScreenshotEntry.FileMetadata;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.Locale;

public final class ThumbnailGenerator {

    public FileMetadata inspectFile(Path imageFile, String relativePath) {
        String fileName = imageFile.getFileName() != null ? imageFile.getFileName().toString() : "UNKNOWN";
        if (!Files.isRegularFile(imageFile)) {
            return FileMetadata.unknown(fileName, relativePath, true);
        }

        long sizeBytes = -1L;
        try {
            sizeBytes = Files.size(imageFile);
        } catch (IOException ignored) {
        }

        int width = -1;
        int height = -1;
        String format = detectFormatFromExtension(fileName);

        try (ImageInputStream input = ImageIO.createImageInputStream(imageFile.toFile())) {
            if (input != null) {
                Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
                if (readers.hasNext()) {
                    ImageReader reader = readers.next();
                    try {
                        reader.setInput(input, true, true);
                        width = reader.getWidth(0);
                        height = reader.getHeight(0);
                        String detected = reader.getFormatName();
                        if (detected != null && !detected.isBlank()) {
                            format = detected.toUpperCase(Locale.ROOT);
                        }
                    } finally {
                        reader.dispose();
                    }
                }
            }
        } catch (IOException ignored) {
        }

        return new FileMetadata(fileName, relativePath, width, height, format, sizeBytes, false);
    }

    public void generateThumbnail(Path sourceImage, Path targetThumbnail, int maxDimension) throws IOException {
        BufferedImage source = ImageIO.read(sourceImage.toFile());
        if (source == null) {
            throw new IOException("Unsupported or unreadable image: " + sourceImage);
        }

        int srcW = source.getWidth();
        int srcH = source.getHeight();
        if (srcW <= 0 || srcH <= 0) {
            throw new IOException("Invalid image dimensions: " + srcW + "x" + srcH);
        }

        double scale = Math.min(1.0, (double) maxDimension / Math.max(srcW, srcH));
        int targetW = Math.max(1, (int) Math.round(srcW * scale));
        int targetH = Math.max(1, (int) Math.round(srcH * scale));

        BufferedImage scaled = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2d = scaled.createGraphics();
        try {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2d.drawImage(source, 0, 0, targetW, targetH, null);
        } finally {
            g2d.dispose();
        }

        if (targetThumbnail.getParent() != null) {
            Files.createDirectories(targetThumbnail.getParent());
        }
        Path tempFile = targetThumbnail.getParent().resolve(targetThumbnail.getFileName() + ".tmp");
        if (!ImageIO.write(scaled, "png", tempFile.toFile())) {
            Files.deleteIfExists(tempFile);
            throw new IOException("No PNG writer available");
        }
        Files.move(tempFile, targetThumbnail, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private static String detectFormatFromExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot > 0 && dot < fileName.length() - 1) {
            return fileName.substring(dot + 1).toUpperCase(Locale.ROOT);
        }
        return "UNKNOWN";
    }
}
