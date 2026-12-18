package com.screenshotjournal.gui;

import com.screenshotjournal.ScreenshotJournalClient;
import com.screenshotjournal.compat.ClientCompat;
import com.screenshotjournal.gui.theme.JournalTheme;
import com.screenshotjournal.metadata.ScreenshotEntry;
import com.screenshotjournal.metadata.ScreenshotEntry.UserMetadata;
import com.screenshotjournal.metadata.ScreenshotEntry.WorldMetadata;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Photo window with big buttons. It does not pause the game. */
public final class ScreenshotDetailScreen extends Screen {
    private static final DateTimeFormatter FULL_DATE =
            DateTimeFormatter.ofPattern("MMMM d, yyyy HH:mm", Locale.ENGLISH).withZone(ZoneId.systemDefault());

    private static final int PAD = 8;
    private static final int GAP = 4;
    private static final int PANEL_BG = 0xCC101620;
    private static final double ZOOM_STEP = 1.25;
    private static final double MAX_ZOOM = 8.0;

    private final Screen parent;
    private final List<ScreenshotEntry> entries;
    private int currentIndex;
    private final ThumbnailTextureManager textureManager;

    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;
    private int picX;
    private int picY;
    private int picW;
    private int picH;
    private int infoY;

    private EditBox noteBox;
    private Button favoriteButton;

    private double zoom = 1.0;
    private double panX = 0;
    private double panY = 0;
    private boolean dragging = false;

    private String statusText = "";
    private boolean statusGood = true;
    private long statusUntil = 0L;

    public ScreenshotDetailScreen(Screen parent, List<ScreenshotEntry> entries, int initialIndex,
                                  ThumbnailTextureManager textureManager) {
        super(Component.translatable("gui.screenshotjournal.detail.title"));
        this.parent = parent;
        this.entries = new ArrayList<>(entries);
        this.currentIndex = Math.max(0, Math.min(entries.size() - 1, initialIndex));
        this.textureManager = textureManager;
    }

    private ScreenshotEntry current() {
        return entries.get(currentIndex);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        // No dim and no blur: the game stays visible behind the window
    }

    @Override
    protected void init() {
        saveNote();
        clearWidgets();
        ScreenshotEntry entry = current();

        panelW = Math.min(this.width - 16, 520);
        panelH = Math.min(this.height - 16, 320);
        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        addRenderableWidget(tip(Button.builder(Component.literal("< Back"), b -> onClose())
                .bounds(panelX + PAD, panelY + 5, 56, 16).build(), "Go back to all photos"));

        // Bottom up: status line, buttons, note box, info lines, picture
        int statusRowH = 14;
        int btnH = 18;
        int minBtnW = 96;
        int perRow = Math.max(1, (panelW - 2 * PAD + GAP) / (minBtnW + GAP));
        int rows = (5 + perRow - 1) / perRow;
        int btnW = (panelW - 2 * PAD - GAP * (perRow - 1)) / perRow;
        int buttonsTop = panelY + panelH - statusRowH - rows * (btnH + GAP);

        addButtonAt(0, perRow, buttonsTop, btnW, btnH, "Copy picture",
                "Copy this photo. Then paste it in Discord, Paint and more.", b -> copyPicture());
        addButtonAt(1, perRow, buttonsTop, btnW, btnH, "Copy coordinates",
                "Copy the X Y Z numbers of the place where the photo was taken.", b -> copyCoordinates());
        addButtonAt(2, perRow, buttonsTop, btnW, btnH, "Copy teleport command",
                "Copy a /tp command. Paste it in the chat to go back to this spot. Needs cheats.",
                b -> copyTeleport());
        favoriteButton = addButtonAt(3, perRow, buttonsTop, btnW, btnH, favoriteLabel(entry),
                "Add this photo to your favorites, or take it out again.", b -> toggleFavorite());
        addButtonAt(4, perRow, buttonsTop, btnW, btnH, "Show in folder",
                "Open the folder where this photo is saved.", b -> showInFolder());

        int noteY = buttonsTop - 22;
        noteBox = new EditBox(this.font, panelX + PAD + 34, noteY, panelW - 2 * PAD - 34, 18,
                Component.literal("Note"));
        noteBox.setMaxLength(200);
        noteBox.setHint(Component.literal("Write a note here. It saves by itself."));
        noteBox.setValue(entry.user().description());
        addRenderableWidget(noteBox);

        infoY = noteY - 34;
        picY = panelY + 24;
        picH = Math.max(40, infoY - 4 - picY);
        boolean several = entries.size() > 1;
        picX = panelX + PAD + (several ? 18 : 0);
        picW = panelW - 2 * PAD - (several ? 36 : 0);

        if (several) {
            int arrowY = picY + picH / 2 - 10;
            addRenderableWidget(tip(Button.builder(Component.literal("<"), b -> go(-1))
                    .bounds(panelX + PAD, arrowY, 14, 20).build(), "Previous photo"));
            addRenderableWidget(tip(Button.builder(Component.literal(">"), b -> go(1))
                    .bounds(panelX + panelW - PAD - 14, arrowY, 14, 20).build(), "Next photo"));
        }

        int zx = picX + picW - 4;
        zx -= 28;
        addRenderableWidget(tip(Button.builder(Component.literal("Fit"), b -> resetZoom())
                .bounds(zx, picY + 4, 28, 14).build(), "Show the whole photo"));
        zx -= 18;
        addRenderableWidget(tip(Button.builder(Component.literal("+"), b -> zoomBy(ZOOM_STEP))
                .bounds(zx, picY + 4, 16, 14).build(), "Zoom in. Drag the photo to move it."));
        zx -= 18;
        addRenderableWidget(tip(Button.builder(Component.literal("-"), b -> zoomBy(1.0 / ZOOM_STEP))
                .bounds(zx, picY + 4, 16, 14).build(), "Zoom out"));

        updateButtonStates();
    }

    private Button addButtonAt(int index, int perRow, int top, int w, int h, String label, String tip,
                               Button.OnPress action) {
        int row = index / perRow;
        int col = index % perRow;
        Button button = Button.builder(Component.literal(label), action)
                .bounds(panelX + PAD + col * (w + GAP), top + row * (h + GAP), w, h).build();
        button.setTooltip(Tooltip.create(Component.literal(tip)));
        addRenderableWidget(button);
        return button;
    }

    private static Button tip(Button button, String text) {
        button.setTooltip(Tooltip.create(Component.literal(text)));
        return button;
    }

    private void updateButtonStates() {
        // Buttons stay clickable. Each action explains what is missing, so nothing looks broken.
    }

    private static String favoriteLabel(ScreenshotEntry entry) {
        return entry.user().favorite() ? "Remove from favorites" : "Add to favorites";
    }

    private Path originalFile() {
        return ScreenshotJournalClient.journalRepository().resolveOriginalFile(current().file());
    }

    private void setStatus(String text, boolean good) {
        this.statusText = text;
        this.statusGood = good;
        this.statusUntil = System.currentTimeMillis() + 4000L;
    }

    private void copyPicture() {
        Path file = originalFile();
        if (current().file().missing() || file == null) {
            setStatus("The original file is missing, so it cannot be copied.", false);
            return;
        }
        setStatus("Copying picture...", true);
        SystemActions.copyImage(file, this::setStatus);
    }

    private void copyCoordinates() {
        WorldMetadata world = current().world();
        if (!world.hasCoordinates()) {
            setStatus("No coordinates were saved for this photo.", false);
            return;
        }
        String text = world.x() + " " + world.y() + " " + world.z();
        if (this.minecraft != null) {
            this.minecraft.keyboardHandler.setClipboard(text);
        }
        setStatus("Copied coordinates: " + text, true);
    }

    private void copyTeleport() {
        WorldMetadata world = current().world();
        if (!world.hasCoordinates()) {
            setStatus("No coordinates were saved for this photo.", false);
            return;
        }
        String command = teleportCommand(world);
        if (this.minecraft != null) {
            this.minecraft.keyboardHandler.setClipboard(command);
        }
        setStatus("Copied! Paste it in the chat.", true);
    }

    static String teleportCommand(WorldMetadata world) {
        String pos = String.format(Locale.ROOT, "%.1f %d %.1f", world.x() + 0.5, world.y(), world.z() + 0.5);
        if (world.yaw() != null && world.pitch() != null) {
            pos += String.format(Locale.ROOT, " %.1f %.1f", world.yaw(), world.pitch());
        }
        String dimension = world.dimension();
        boolean knownDimension = dimension != null && dimension.contains(":") && !dimension.contains(" ");
        if (knownDimension) {
            return "/execute in " + dimension + " run tp @s " + pos;
        }
        return "/tp @s " + pos;
    }

    private void toggleFavorite() {
        ScreenshotEntry entry = current();
        UserMetadata user = entry.user();
        UserMetadata updated = new UserMetadata(
                user.description(), user.tags(), !user.favorite(), user.customLocationName(), user.privateEntry());
        persist(entry.withUserMetadata(updated));
        favoriteButton.setMessage(Component.literal(favoriteLabel(current())));
        setStatus(updated.favorite() ? "Added to favorites." : "Removed from favorites.", true);
    }

    private void showInFolder() {
        Path file = originalFile();
        if (current().file().missing() || file == null) {
            setStatus("The original file is missing.", false);
            return;
        }
        SystemActions.openFolder(file, this::setStatus);
    }

    private void persist(ScreenshotEntry updated) {
        entries.set(currentIndex, updated);
        ScreenshotJournalClient.ioExecutor().execute(() -> ScreenshotJournalClient.journalRepository().upsert(updated));
    }

    private void saveNote() {
        if (noteBox == null) {
            return;
        }
        ScreenshotEntry entry = current();
        String text = noteBox.getValue();
        if (text.equals(entry.user().description())) {
            return;
        }
        UserMetadata user = entry.user();
        persist(entry.withUserMetadata(new UserMetadata(
                text, user.tags(), user.favorite(), user.customLocationName(), user.privateEntry())));
    }

    private void go(int delta) {
        saveNote();
        noteBox = null;
        textureManager.release("full_" + current().id());
        currentIndex = (currentIndex + delta + entries.size()) % entries.size();
        resetZoom();
        init();
    }

    private void zoomBy(double factor) {
        zoom = Math.max(1.0, Math.min(MAX_ZOOM, zoom * factor));
        if (zoom <= 1.0001) {
            panX = 0;
            panY = 0;
        }
    }

    private void resetZoom() {
        zoom = 1.0;
        panX = 0;
        panY = 0;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        textureManager.processUploads();

        graphics.fill(panelX, panelY, panelX + panelW, panelY + panelH, PANEL_BG);
        border(graphics, panelX, panelY, panelX + panelW, panelY + panelH, JournalTheme.BORDER_SUBTLE);

        String title = "Photo " + (currentIndex + 1) + " of " + entries.size();
        graphics.centeredText(this.font, title, panelX + panelW / 2, panelY + 9, JournalTheme.TEXT_PRIMARY);

        drawPicture(graphics);
        drawInfo(graphics);
        graphics.text(this.font, "Note:", panelX + PAD, noteBox.getY() + 5, JournalTheme.TEXT_SECONDARY);

        // Zoom text sits next to the zoom buttons, on a dark strip so it is easy to read
        String zoomText = "Zoom " + Math.round(zoom * 100) + "%";
        int stripRight = picX + picW - 4 - 28 - 18 - 18;
        int textW = this.font.width(zoomText);
        graphics.fill(stripRight - textW - 8, picY + 4, stripRight - 2, picY + 18, 0xAA000000);
        graphics.text(this.font, zoomText, stripRight - textW - 4, picY + 8, JournalTheme.TEXT_PRIMARY);

        super.extractRenderState(graphics, mouseX, mouseY, delta);

        if (System.currentTimeMillis() < statusUntil) {
            graphics.text(this.font, trim(statusText, panelW - 2 * PAD), panelX + PAD, panelY + panelH - 12,
                    statusGood ? 0xFF4ADE80 : JournalTheme.ACCENT_DANGER);
        } else {
            graphics.text(this.font, "Tip: use the mouse wheel to zoom.", panelX + PAD, panelY + panelH - 12,
                    JournalTheme.TEXT_MUTED);
        }
    }

    private void drawPicture(GuiGraphicsExtractor graphics) {
        graphics.fill(picX, picY, picX + picW, picY + picH, 0xFF0B0F16);
        ScreenshotEntry entry = current();
        Path original = originalFile();
        if (entry.file().missing() || original == null) {
            graphics.centeredText(this.font, "The original file was moved or deleted.",
                    picX + picW / 2, picY + picH / 2 - 4, JournalTheme.ACCENT_DANGER);
            return;
        }
        String key = "full_" + entry.id();
        ThumbnailTextureManager.LoadedTexture tex = textureManager.getOrRequest(key, original, false, entry.id());
        if (tex == null) {
            String label = textureManager.isFailed(key) ? "This picture could not be loaded." : "Loading...";
            graphics.centeredText(this.font, label, picX + picW / 2, picY + picH / 2 - 4,
                    JournalTheme.TEXT_SECONDARY);
            return;
        }
        double fit = Math.min((double) picW / tex.width(), (double) picH / tex.height());
        double drawW = tex.width() * fit * zoom;
        double drawH = tex.height() * fit * zoom;
        double maxPanX = Math.max(0, (drawW - picW) / 2);
        double maxPanY = Math.max(0, (drawH - picH) / 2);
        panX = Math.max(-maxPanX, Math.min(maxPanX, panX));
        panY = Math.max(-maxPanY, Math.min(maxPanY, panY));
        int x0 = (int) Math.round(picX + (picW - drawW) / 2 + panX);
        int y0 = (int) Math.round(picY + (picH - drawH) / 2 + panY);

        graphics.enableScissor(picX, picY, picX + picW, picY + picH);
        graphics.blit(tex.id(), x0, y0, x0 + (int) Math.round(drawW), y0 + (int) Math.round(drawH),
                0.0f, 1.0f, 0.0f, 1.0f);
        graphics.disableScissor();
    }

    private void drawInfo(GuiGraphicsExtractor graphics) {
        ScreenshotEntry entry = current();
        WorldMetadata world = entry.world();
        int maxW = panelW - 2 * PAD;

        graphics.text(this.font, trim("Taken: " + FULL_DATE.format(entry.capturedAt()), maxW),
                panelX + PAD, infoY, JournalTheme.TEXT_PRIMARY);

        List<String> place = new ArrayList<>();
        if (isKnown(world.readableBiome())) {
            place.add(world.readableBiome());
        }
        if (isKnown(world.worldName())) {
            place.add(world.worldName());
        }
        String placeText = place.isEmpty() ? "not saved" : String.join(", ", place);
        graphics.text(this.font, trim("Place: " + placeText, maxW), panelX + PAD, infoY + 11,
                JournalTheme.TEXT_SECONDARY);

        String coords = world.hasCoordinates() ? world.formattedCoordinates() : "not saved";
        graphics.text(this.font, trim("Coordinates: " + coords, maxW), panelX + PAD, infoY + 22,
                JournalTheme.TEXT_SECONDARY);
    }

    private static boolean isKnown(String value) {
        return value != null && !value.isBlank() && !"UNKNOWN".equalsIgnoreCase(value);
    }

    private static void border(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, int color) {
        graphics.fill(x0, y0, x1, y0 + 1, color);
        graphics.fill(x0, y1 - 1, x1, y1, color);
        graphics.fill(x0, y0, x0 + 1, y1, color);
        graphics.fill(x1 - 1, y0, x1, y1, color);
    }

    private boolean insidePicture(double mx, double my) {
        return mx >= picX && mx < picX + picW && my >= picY && my < picY + picH;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        if (event.button() == 0 && insidePicture(event.x(), event.y())) {
            dragging = true;
            if (doubleClick) {
                if (zoom > 1.0001) {
                    resetZoom();
                } else {
                    zoomBy(2.0);
                }
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (dragging && event.button() == 0 && zoom > 1.0001) {
            panX += dragX;
            panY += dragY;
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        dragging = false;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (insidePicture(mouseX, mouseY) && scrollY != 0) {
            zoomBy(scrollY > 0 ? ZOOM_STEP : 1.0 / ZOOM_STEP);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void onClose() {
        saveNote();
        textureManager.release("full_" + current().id());
        if (parent instanceof JournalScreen journal) {
            journal.refreshAfterPendingWrites();
        }
        if (this.minecraft != null) {
            ClientCompat.setScreen(this.minecraft, parent);
        }
    }

    private String trim(String text, int maxW) {
        if (text == null) {
            return "";
        }
        if (this.font.width(text) <= maxW) {
            return text;
        }
        return this.font.plainSubstrByWidth(text, Math.max(8, maxW - 8)) + "...";
    }
}
