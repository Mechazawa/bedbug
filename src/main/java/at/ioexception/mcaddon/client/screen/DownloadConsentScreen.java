package at.ioexception.mcaddon.client.screen;

import at.ioexception.mcaddon.client.download.DownloadConsent;
import at.ioexception.mcaddon.client.download.DownloadProgress;
import at.ioexception.mcaddon.client.download.MojangDownload;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/**
 * The question {@link DownloadConsent} asks, on the mod's framed panel: why Mojang's files are needed
 * and where they come from, the two downloads with their sizes, and three answers that each say what
 * they get. Escape is Not now.
 */
public final class DownloadConsentScreen extends Screen {
    public static final String DOWNLOAD = "mcaddon.download.all";
    public static final String VISUALS_ONLY = "mcaddon.download.visualsOnly";
    public static final String NOT_NOW = "mcaddon.download.notNow";

    private static final int MAX_WIDTH = 320;
    private static final int MARGIN = 10;
    private static final int PADDING = 10;
    private static final int HEADER = 20;
    private static final int LINE = 10;
    private static final int GAP = 6;
    private static final int BUTTON_HEIGHT = 20;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int GREY = 0xFFA0A0A0;

    private final Screen parent;
    private final List<Row> rows = new ArrayList<>();
    private int panelLeft;
    private int panelTop;
    private int panelRight;
    private int panelBottom;

    /** One line drawn on the panel: text at the left, and a size at the right where it has one. */
    private record Row(FormattedCharSequence text, FormattedCharSequence right, int top, int colour) {
    }

    public DownloadConsentScreen(Screen parent) {
        super(Component.translatable("mcaddon.download.ask.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        rows.clear();
        int panelWidth = Math.min(MAX_WIDTH, width - 2 * MARGIN);
        int inner = panelWidth - 2 * PADDING;
        panelLeft = (width - panelWidth) / 2;
        int left = panelLeft + PADDING;

        List<Row> body = new ArrayList<>();
        int row = 0;
        for (FormattedCharSequence line : font.split(Component.translatable("mcaddon.download.ask.body"), inner)) {
            body.add(new Row(line, null, row, TEXT));
            row += LINE;
        }
        row += GAP;
        row = download(body, row, inner, MojangDownload.VISUALS, "mcaddon.download.ask.visualsHolds");
        row = download(body, row, inner, MojangDownload.MATERIALS, "mcaddon.download.ask.materialsHolds");
        row += GAP - 2;
        int buttons = row;
        row += 3 * BUTTON_HEIGHT + 2 * GAP + GAP;
        for (FormattedCharSequence line : font.split(Component.translatable("mcaddon.download.ask.later"), inner)) {
            body.add(new Row(line, null, row, GREY));
            row += LINE;
        }

        int panelHeight = HEADER + 2 * PADDING + row - 2;
        panelTop = Math.max(MARGIN, (height - panelHeight) / 2);
        panelRight = panelLeft + panelWidth;
        panelBottom = panelTop + panelHeight;
        int top = panelTop + HEADER + PADDING;
        body.forEach(line -> rows.add(new Row(line.text(), line.right(), top + line.top(), line.colour())));

        PlatformRender.addRenderable(this, PlatformRender.renderable(this::draw));
        int buttonTop = top + buttons;
        String all = DownloadProgress.size(MojangDownload.VISUALS.size() + MojangDownload.MATERIALS.size());
        String visualsOnly = DownloadProgress.size(MojangDownload.VISUALS.size());
        addRenderableWidget(Button.builder(Component.translatable(DOWNLOAD, all), button -> answer(true, true))
            .bounds(left, buttonTop, inner, BUTTON_HEIGHT).build());
        addRenderableWidget(Button.builder(Component.translatable(VISUALS_ONLY, visualsOnly),
            button -> answer(true, false))
            .bounds(left, buttonTop + BUTTON_HEIGHT + GAP, inner, BUTTON_HEIGHT).build());
        addRenderableWidget(Button.builder(Component.translatable(NOT_NOW), button -> answer(false, false))
            .bounds(left, buttonTop + 2 * (BUTTON_HEIGHT + GAP), inner, BUTTON_HEIGHT).build());
    }

    /** A download's name in white with its size at the right edge, and what it holds in grey under them. */
    private int download(List<Row> body, int row, int inner, MojangDownload download, String holds) {
        FormattedCharSequence size = Component.translatable("mcaddon.download.megabytes",
            DownloadProgress.size(download.size())).getVisualOrderText();
        body.add(new Row(download.title().getVisualOrderText(), size, row, TEXT));
        row += LINE;
        for (FormattedCharSequence line : font.split(Component.translatable(holds), inner)) {
            body.add(new Row(line, null, row, GREY));
            row += LINE;
        }
        return row + 4;
    }

    private void draw(PlatformRender.Painter painter) {
        Panels.framed(painter, panelLeft, panelTop, panelRight, panelBottom, Panels.FACE);
        int rule = panelTop + HEADER;
        painter.fill(panelLeft + Panels.BORDER, rule - 1, panelRight - Panels.BORDER, rule, Panels.DARK);
        painter.fill(panelLeft + Panels.BORDER, rule, panelRight - Panels.BORDER, rule + 1, Panels.MIDDLE);
        FormattedCharSequence heading = title.getVisualOrderText();
        painter.text(heading, (panelLeft + panelRight - font.width(heading)) / 2,
            panelTop + (HEADER - font.lineHeight) / 2 + 1, TEXT);
        rows.forEach(row -> {
            painter.text(row.text(), panelLeft + PADDING, row.top(), row.colour());
            if (row.right() != null) {
                painter.text(row.right(), panelRight - PADDING - font.width(row.right()), row.top(), row.colour());
            }
        });
    }

    @Override
    public void onClose() {
        answer(false, false);
    }

    /** Records the answer first, so the screen shown next does not ask again, then shows the downloads. */
    private void answer(boolean visuals, boolean materials) {
        DownloadConsent.answer(visuals, materials);
        PlatformClient.setScreen(visuals || materials ? new DownloadProgressScreen(parent) : parent);
    }
}
