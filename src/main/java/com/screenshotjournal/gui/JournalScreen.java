package com.screenshotjournal.gui;

import com.screenshotjournal.ScreenshotJournalClient;
import com.screenshotjournal.compat.ClientCompat;
import com.screenshotjournal.config.JournalConfig;
import com.screenshotjournal.config.JournalConfig.SortOrder;
import com.screenshotjournal.gallery.GalleryQuery;
import com.screenshotjournal.gui.theme.JournalTheme;
import com.screenshotjournal.metadata.ScreenshotEntry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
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
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Small floating window. It does not pause the game. */
public final class JournalScreen extends Screen {
    private static final DateTimeFormatter CARD_DATE =
            DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.ENGLISH).withZone(ZoneId.systemDefault());

    private static final int PAD = 8;
    private static final int GAP = 6;
    private static final int SCROLL_W = 16;
    private static final int PANEL_BG = 0xCC101620;
    private static final int TAB_W = 84;
    private static final int TAB_STEP = 88;

    private enum Tab {
        PHOTOS("Photos"),
        FAVORITES("Favorites"),
        SETTINGS("Settings");

        private final String label;

        Tab(String label) {
            this.label = label;
        }
    }

    private final ThumbnailTextureManager textureManager = new ThumbnailTextureManager();

    private Tab activeTab = Tab.PHOTOS;
    private boolean newestFirst;
    private String searchQuery = "";

    private List<ScreenshotEntry> allEntries = List.of();
    private List<ScreenshotEntry> shownEntries = List.of();

    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;
    private int contentX;
    private int contentY;
    private int contentW;
    private int contentH;
    private int cols = 2;
    private int cardW = 80;
    private int thumbH = 45;
    private int cardH = 59;
    private int scroll = 0;
    private int maxScroll = 0;
    private int hoveredIndex = -1;

    private String statusText = "";
    private boolean statusGood = true;
    private long statusUntil = 0L;

    public JournalScreen() {
        super(Component.translatable("gui.screenshotjournal.title"));
        this.newestFirst = ScreenshotJournalClient.configManager().get().sortOrder != SortOrder.OLDEST_FIRST;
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
        clearWidgets();
        refreshData();

        panelW = Math.min(this.width - 20, 440);
        panelH = Math.min(this.height - 20, 290);
        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        addRenderableWidget(withTip(Button.builder(Component.literal("Close"), b -> onClose())
                .bounds(panelX + panelW - PAD - 50, panelY + 5, 50, 16).build(), "Close the journal"));

        int tabX = panelX + PAD;
        for (Tab tab : Tab.values()) {
            Tab target = tab;
            String label = (tab == activeTab) ? "[ " + tab.label + " ]" : tab.label;
            addRenderableWidget(Button.builder(Component.literal(label), b -> switchTab(target))
                    .bounds(tabX, panelY + 26, TAB_W, 18).build());
            tabX += TAB_STEP;
        }

        int bottom = panelY + panelH - 22;
        contentX = panelX + PAD;

        if (activeTab == Tab.SETTINGS) {
            contentY = panelY + 68;
            contentW = panelW - 2 * PAD;
            contentH = bottom - contentY;
            buildSettings();
            return;
        }

        int rowY = panelY + 50;
        int sortW = 96;
        searchBox(rowY, sortW);
        addRenderableWidget(withTip(Button.builder(
                        Component.literal(newestFirst ? "Newest first" : "Oldest first"), b -> toggleSort())
                .bounds(panelX + panelW - PAD - sortW, rowY, sortW, 18).build(), "Change the order of your photos"));

        contentY = panelY + 74;
        contentW = panelW - 2 * PAD - SCROLL_W - 4;
        contentH = bottom - contentY;

        int scrollX = panelX + panelW - PAD - SCROLL_W;
        addRenderableWidget(withTip(Button.builder(Component.literal("^"), b -> scrollBy(-(cardH + GAP)))
                .bounds(scrollX, contentY, SCROLL_W, 16).build(), "Scroll up"));
        addRenderableWidget(withTip(Button.builder(Component.literal("v"), b -> scrollBy(cardH + GAP))
                .bounds(scrollX, contentY + contentH - 16, SCROLL_W, 16).build(), "Scroll down"));

        computeGrid();
    }

    private void searchBox(int rowY, int sortW) {
        EditBox box = new EditBox(this.font, panelX + PAD, rowY, panelW - 2 * PAD - sortW - 4, 18,
                Component.literal("Search"));
        box.setHint(Component.literal("Type here to find a photo..."));
        box.setValue(searchQuery);
        box.setResponder(text -> {
            searchQuery = text;
            scroll = 0;
            recomputeViews();
        });
        addRenderableWidget(box);
    }

    private static Button withTip(Button button, String tip) {
        button.setTooltip(Tooltip.create(Component.literal(tip)));
        return button;
    }

    private void buildSettings() {
        JournalConfig cfg = ScreenshotJournalClient.configManager().get();
        int y = contentY + 2;
        int w = contentW;

        y = addToggle(y, w, "Add new screenshots to the journal", () -> cfg.trackingEnabled,
                v -> cfg.trackingEnabled = v, "When ON, every new screenshot is saved in this journal.");
        y = addToggle(y, w, "Remember where the photo was taken", () -> cfg.saveCoordinates,
                v -> cfg.saveCoordinates = v, "When ON, the X Y Z coordinates are saved with each photo.");
        y = addToggle(y, w, "Show a message when a photo is saved", () -> cfg.showCaptureToast,
                v -> cfg.showCaptureToast = v, "When ON, you see a small message after taking a screenshot.");

        addRenderableWidget(withTip(Button.builder(Component.literal("Add my old screenshots"), b -> {
            setStatus("Looking for old screenshots...", true);
            ScreenshotJournalClient.ioExecutor().execute(() -> {
                int imported = ScreenshotJournalClient.legacyImporter().scanAndImport(
                        FabricLoader.getInstance().getGameDir().resolve("screenshots"));
                Minecraft.getInstance().execute(() -> {
                    refreshData();
                    setStatus("Added " + imported + " old screenshots.", true);
                });
            });
        }).bounds(contentX, y, w, 20).build(), "Look in your screenshots folder and add the old photos here."));
    }

    private int addToggle(int y, int w, String label, BooleanSupplier getter, Consumer<Boolean> setter, String tip) {
        String text = label + ": " + (getter.getAsBoolean() ? "ON" : "OFF");
        addRenderableWidget(withTip(Button.builder(Component.literal(text), b -> {
            setter.accept(!getter.getAsBoolean());
            ScreenshotJournalClient.configManager().save();
            init();
        }).bounds(contentX, y, w, 20).build(), tip));
        return y + 26;
    }

    private void switchTab(Tab tab) {
        this.activeTab = tab;
        this.scroll = 0;
        init();
    }

    private void toggleSort() {
        newestFirst = !newestFirst;
        JournalConfig cfg = ScreenshotJournalClient.configManager().get();
        cfg.sortOrder = newestFirst ? SortOrder.NEWEST_FIRST : SortOrder.OLDEST_FIRST;
        ScreenshotJournalClient.configManager().save();
        scroll = 0;
        init();
    }

    private void refreshData() {
        this.allEntries = ScreenshotJournalClient.journalRepository().getAllNewestFirst();
        recomputeViews();
    }

    /** Reloads the list after queued writes (for example edits made in the photo window). */
    public void refreshAfterPendingWrites() {
        ScreenshotJournalClient.ioExecutor().execute(() -> Minecraft.getInstance().execute(this::refreshData));
    }

    private void recomputeViews() {
        GalleryQuery query = new GalleryQuery(
                searchQuery, null, null, null, null, null,
                activeTab == Tab.FAVORITES, true,
                newestFirst ? SortOrder.NEWEST_FIRST : SortOrder.OLDEST_FIRST);
        this.shownEntries = query.apply(allEntries);
        computeGrid();
    }

    private void computeGrid() {
        cols = Math.max(2, contentW / 120);
        cardW = Math.max(40, (contentW - GAP * (cols - 1)) / cols);
        thumbH = cardW * 9 / 16;
        cardH = thumbH + 14;
        int rows = (shownEntries.size() + cols - 1) / cols;
        int totalH = rows == 0 ? 0 : rows * (cardH + GAP) - GAP;
        maxScroll = Math.max(0, totalH - contentH);
        scroll = Math.max(0, Math.min(scroll, maxScroll));
    }

    private void scrollBy(int delta) {
        scroll = Math.max(0, Math.min(maxScroll, scroll + delta));
    }

    private void setStatus(String text, boolean good) {
        this.statusText = text;
        this.statusGood = good;
        this.statusUntil = System.currentTimeMillis() + 4000L;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        textureManager.processUploads();

        graphics.fill(panelX, panelY, panelX + panelW, panelY + panelH, PANEL_BG);
        border(graphics, panelX, panelY, panelX + panelW, panelY + panelH, JournalTheme.BORDER_SUBTLE);
        graphics.text(this.font, "Screenshot Journal", panelX + PAD, panelY + 9, JournalTheme.TEXT_PRIMARY);

        hoveredIndex = -1;
        if (activeTab == Tab.SETTINGS) {
            graphics.text(this.font, "Pick what the journal should do:", contentX, panelY + 53,
                    JournalTheme.TEXT_SECONDARY);
        } else {
            drawGrid(graphics, mouseX, mouseY);
        }

        super.extractRenderState(graphics, mouseX, mouseY, delta);

        int underlineX = panelX + PAD + activeTab.ordinal() * TAB_STEP;
        graphics.fill(underlineX, panelY + 45, underlineX + TAB_W, panelY + 47, JournalTheme.ACCENT_GOLD);

        drawHintBar(graphics);
    }

    private void drawGrid(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        if (shownEntries.isEmpty()) {
            int cx = contentX + contentW / 2;
            int cy = contentY + contentH / 2 - 12;
            String first;
            String second;
            if (!searchQuery.isEmpty()) {
                first = "No photos match your search.";
                second = "Try a different word.";
            } else if (activeTab == Tab.FAVORITES) {
                first = "No favorites yet.";
                second = "Open a photo and press \"Add to favorites\".";
            } else {
                first = "No photos yet.";
                second = "Press F2 in the game to take a screenshot.";
            }
            graphics.centeredText(this.font, first, cx, cy, JournalTheme.TEXT_PRIMARY);
            graphics.centeredText(this.font, second, cx, cy + 14, JournalTheme.TEXT_SECONDARY);
            return;
        }

        graphics.enableScissor(contentX, contentY, contentX + contentW, contentY + contentH);
        for (int i = 0; i < shownEntries.size(); i++) {
            int col = i % cols;
            int row = i / cols;
            int x = contentX + col * (cardW + GAP);
            int y = contentY + row * (cardH + GAP) - scroll;
            if (y + cardH < contentY || y > contentY + contentH) {
                continue;
            }
            ScreenshotEntry entry = shownEntries.get(i);
            boolean hovered = mouseX >= x && mouseX < x + cardW
                    && mouseY >= Math.max(y, contentY) && mouseY < Math.min(y + cardH, contentY + contentH);
            if (hovered) {
                hoveredIndex = i;
            }
            graphics.fill(x, y, x + cardW, y + cardH,
                    hovered ? JournalTheme.BG_CARD_HOVER : JournalTheme.BG_CARD);
            drawThumbnail(graphics, entry, x, y, cardW, thumbH);
            graphics.text(this.font, CARD_DATE.format(entry.capturedAt()), x + 3, y + thumbH + 3,
                    JournalTheme.TEXT_SECONDARY);
            if (entry.user().favorite()) {
                graphics.text(this.font, "\u2605", x + cardW - 11, y + thumbH + 3, JournalTheme.ACCENT_GOLD);
            }
            if (hovered) {
                border(graphics, x, y, x + cardW, y + cardH, JournalTheme.ACCENT_BLUE);
            }
        }
        graphics.disableScissor();

        if (maxScroll > 0) {
            int trackX = panelX + panelW - PAD - SCROLL_W / 2 - 1;
            int trackTop = contentY + 20;
            int trackBottom = contentY + contentH - 20;
            int trackH = Math.max(10, trackBottom - trackTop);
            graphics.fill(trackX, trackTop, trackX + 3, trackBottom, JournalTheme.BG_INPUT);
            int thumb = Math.max(10, trackH * contentH / (contentH + maxScroll));
            int thumbY = trackTop + (trackH - thumb) * scroll / maxScroll;
            graphics.fill(trackX, thumbY, trackX + 3, thumbY + thumb, JournalTheme.ACCENT_BLUE);
        }
    }

    private void drawThumbnail(GuiGraphicsExtractor graphics, ScreenshotEntry entry, int x, int y, int w, int h) {
        if (entry.file().missing()) {
            graphics.fill(x, y, x + w, y + h, 0xFF2A181D);
            graphics.centeredText(this.font, "File missing", x + w / 2, y + h / 2 - 4, JournalTheme.ACCENT_DANGER);
            return;
        }
        Path original = ScreenshotJournalClient.journalRepository().resolveOriginalFile(entry.file());
        if (original == null) {
            graphics.fill(x, y, x + w, y + h, JournalTheme.BG_INPUT);
            return;
        }
        String key = "thumb_" + entry.id();
        ThumbnailTextureManager.LoadedTexture tex = textureManager.getOrRequest(key, original, true, entry.id());
        if (tex == null) {
            graphics.fill(x, y, x + w, y + h, JournalTheme.BG_INPUT);
            String label = textureManager.isFailed(key) ? "No preview" : "Loading...";
            graphics.centeredText(this.font, label, x + w / 2, y + h / 2 - 4, JournalTheme.TEXT_MUTED);
            return;
        }
        double scale = Math.max((double) w / tex.width(), (double) h / tex.height());
        double visibleW = Math.min(1.0, (w / scale) / tex.width());
        double visibleH = Math.min(1.0, (h / scale) / tex.height());
        float u0 = (float) ((1.0 - visibleW) / 2.0);
        float v0 = (float) ((1.0 - visibleH) / 2.0);
        graphics.blit(tex.id(), x, y, x + w, y + h, u0, 1.0f - u0, v0, 1.0f - v0);
    }

    private void drawHintBar(GuiGraphicsExtractor graphics) {
        int y = panelY + panelH - 14;
        int maxW = panelW - 2 * PAD - 70;
        if (System.currentTimeMillis() < statusUntil) {
            graphics.text(this.font, trim(statusText, maxW), panelX + PAD, y,
                    statusGood ? 0xFF4ADE80 : JournalTheme.ACCENT_DANGER);
        } else if (hoveredIndex >= 0 && hoveredIndex < shownEntries.size()) {
            ScreenshotEntry e = shownEntries.get(hoveredIndex);
            graphics.text(this.font, trim("Click to open: " + e.file().fileName(), maxW), panelX + PAD, y,
                    JournalTheme.TEXT_PRIMARY);
        } else {
            String hint = (activeTab == Tab.SETTINGS)
                    ? "Click a button to switch it ON or OFF."
                    : "Click a photo to open it.";
            graphics.text(this.font, hint, panelX + PAD, y, JournalTheme.TEXT_SECONDARY);
        }
        if (activeTab != Tab.SETTINGS) {
            String count = shownEntries.size() + (shownEntries.size() == 1 ? " photo" : " photos");
            graphics.text(this.font, count, panelX + panelW - PAD - this.font.width(count), y,
                    JournalTheme.TEXT_MUTED);
        }
    }

    private static void border(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, int color) {
        graphics.fill(x0, y0, x1, y0 + 1, color);
        graphics.fill(x0, y1 - 1, x1, y1, color);
        graphics.fill(x0, y0, x0 + 1, y1, color);
        graphics.fill(x1 - 1, y0, x1, y1, color);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        if (activeTab == Tab.SETTINGS || (event.button() != 0 && event.button() != 1)) {
            return false;
        }
        int index = cardAt(event.x(), event.y());
        if (index >= 0) {
            openPhoto(index);
            return true;
        }
        return false;
    }

    private int cardAt(double mouseX, double mouseY) {
        if (mouseX < contentX || mouseX >= contentX + contentW || mouseY < contentY || mouseY >= contentY + contentH) {
            return -1;
        }
        int relX = (int) mouseX - contentX;
        int relY = (int) mouseY - contentY + scroll;
        int col = relX / (cardW + GAP);
        int row = relY / (cardH + GAP);
        int inX = relX % (cardW + GAP);
        int inY = relY % (cardH + GAP);
        int index = row * cols + col;
        if (col < cols && inX < cardW && inY < cardH && index >= 0 && index < shownEntries.size()) {
            return index;
        }
        return -1;
    }

    private void openPhoto(int index) {
        if (this.minecraft == null) {
            return;
        }
        ClientCompat.setScreen(this.minecraft, new ScreenshotDetailScreen(this, shownEntries, index, textureManager));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (activeTab != Tab.SETTINGS && maxScroll > 0) {
            scrollBy((int) (-scrollY * (cardH / 2 + GAP)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void onClose() {
        textureManager.clear();
        if (this.minecraft != null) {
            ClientCompat.setScreen(this.minecraft, null);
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
