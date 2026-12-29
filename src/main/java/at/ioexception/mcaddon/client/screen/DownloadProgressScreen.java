package at.ioexception.mcaddon.client.screen;

import at.ioexception.mcaddon.client.download.DownloadProgress;
import at.ioexception.mcaddon.client.download.MojangDownload;
import at.ioexception.mcaddon.client.render.GraphicsMode;
import at.ioexception.mcaddon.client.render.VibrantPack;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.Arrays;
import java.util.List;

/**
 * The downloads the player agreed to, as they run: a row per download with its name, a bar and where
 * it stands. While one runs, Play While It Downloads leaves them to the toasts and Cancel stops them.
 * Once all are done, Done puts what they fetched to use. While Graphics Mode is Classic, a button beside
 * it turns Vibrant Visuals on too, or without Iris a line says Vibrant Visuals needs it. After a failure,
 * Retry starts the failed ones again. Escape leaves running ones to run and puts finished ones to use.
 */
public final class DownloadProgressScreen extends Screen {
    public static final String PLAY = "mcaddon.download.play";
    public static final String CANCEL = "mcaddon.download.cancel";
    public static final String DONE = "mcaddon.download.close";
    public static final String RETRY = "mcaddon.download.retry";
    public static final String VIBRANT = "mcaddon.download.turnOnVibrant";
    public static final String NOT_NOW = "mcaddon.download.notNow";

    private static final int MAX_WIDTH = 320;
    private static final int MARGIN = 10;
    private static final int PADDING = 10;
    private static final int HEADER = 20;
    private static final int LINE = 10;
    private static final int BAR = 8;
    private static final int ROW = LINE + BAR + 4 + LINE + 8;
    private static final int GAP = 6;
    private static final int BUTTON_HEIGHT = 20;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int GREY = 0xFFA0A0A0;
    private static final int RED = 0xFFFF5555;
    private static final int BAR_FILL = 0xFF55AA55;
    private static final int BAR_EDGE = 0xFFA0A0A0;
    private static final int GREEN = 0xFF55FF55;

    /** What the screen offers: what is left to do decides the buttons. */
    enum Stage { RUNNING, DONE, FAILED }

    private final Screen parent;
    private List<MojangDownload> shown = List.of();
    private Stage stage;
    private Component heading;
    /** Text over the buttons: why Vibrant Visuals needs Iris, or what Not now does after a failure. */
    private List<FormattedCharSequence> footnote = List.of();
    private int footnoteColour = TEXT;
    private int panelLeft;
    private int panelTop;
    private int panelRight;
    private int panelBottom;

    public DownloadProgressScreen(Screen parent) {
        super(Component.translatable("mcaddon.download.progressTitle"));
        this.parent = parent;
    }

    /** Starts the failed downloads again and shows them, with `parent` to return to. */
    public static void retryFailed(Screen parent) {
        Arrays.stream(MojangDownload.values()).filter(MojangDownload::failed).forEach(MojangDownload::start);
        PlatformClient.setScreen(new DownloadProgressScreen(parent));
    }

    /** The downloads the screen shows: the ones the player turned on. */
    public List<MojangDownload> shown() {
        return shown;
    }

    /** Each shown download's name and the line under its bar, as the screen draws them. */
    public List<String> lines() {
        return shown.stream().map(download -> download.title().getString() + ": " + download.state().getString())
            .toList();
    }

    @Override
    protected void init() {
        shown = Arrays.stream(MojangDownload.values()).filter(download -> download.option.get()).toList();
        stage = stageNow();
        heading = Component.translatable(switch (stage) {
            case DONE -> "mcaddon.download.ready";
            case FAILED -> "mcaddon.download.stopped";
            default -> "mcaddon.download.progressTitle";
        });
        int panelWidth = Math.min(MAX_WIDTH, width - 2 * MARGIN);
        int inner = panelWidth - 2 * PADDING;
        panelLeft = (width - panelWidth) / 2;
        String note = switch (stage) {
            case DONE -> !VibrantPack.irisLoaded() && !GraphicsMode.vibrant() ? "mcaddon.download.needsIris" : null;
            case FAILED -> "mcaddon.download.notNowHint";
            default -> null;
        };
        footnote = note == null ? List.of() : font.split(Component.translatable(note), inner);
        footnoteColour = stage == Stage.FAILED ? GREY : TEXT;
        int panelHeight = HEADER + 2 * PADDING + shown.size() * ROW + footnote.size() * LINE + BUTTON_HEIGHT;
        panelTop = Math.max(MARGIN, (height - panelHeight) / 2);
        panelRight = panelLeft + panelWidth;
        panelBottom = panelTop + panelHeight;

        PlatformRender.addRenderable(this, PlatformRender.renderable(this::draw));
        int buttonTop = panelBottom - PADDING - BUTTON_HEIGHT;
        int half = (inner - GAP) / 2;
        int left = panelLeft + PADDING;
        switch (stage) {
            case RUNNING -> {
                addRenderableWidget(Button.builder(Component.translatable(PLAY), button -> onClose())
                    .bounds(left, buttonTop, half, BUTTON_HEIGHT).build());
                addRenderableWidget(Button.builder(Component.translatable(CANCEL), button -> cancel())
                    .bounds(left + half + GAP, buttonTop, half, BUTTON_HEIGHT).build());
            }
            case DONE -> {
                boolean offer = !GraphicsMode.vibrant() && VibrantPack.irisLoaded();
                if (offer) {
                    addRenderableWidget(Button.builder(Component.translatable(VIBRANT), button -> turnOnVibrant())
                        .bounds(left, buttonTop, half, BUTTON_HEIGHT).build());
                }
                addRenderableWidget(Button.builder(Component.translatable(DONE), button -> finish())
                    .bounds(offer ? left + half + GAP : left, buttonTop, offer ? half : inner, BUTTON_HEIGHT).build());
            }
            default -> {
                addRenderableWidget(Button.builder(Component.translatable(RETRY), button -> retryFailed(parent))
                    .bounds(left, buttonTop, half, BUTTON_HEIGHT).build());
                addRenderableWidget(Button.builder(Component.translatable(NOT_NOW), button -> onClose())
                    .bounds(left + half + GAP, buttonTop, half, BUTTON_HEIGHT).build());
            }
        }
    }

    private Stage stageNow() {
        if (shown.stream().anyMatch(MojangDownload::running)) return Stage.RUNNING;
        return shown.stream().anyMatch(MojangDownload::failed) ? Stage.FAILED : Stage.DONE;
    }

    @Override
    public void tick() {
        if (stageNow() != stage) rebuildWidgets();
    }

    private void draw(PlatformRender.Painter painter) {
        Panels.framed(painter, panelLeft, panelTop, panelRight, panelBottom, Panels.FACE);
        int rule = panelTop + HEADER;
        painter.fill(panelLeft + Panels.BORDER, rule - 1, panelRight - Panels.BORDER, rule, Panels.DARK);
        painter.fill(panelLeft + Panels.BORDER, rule, panelRight - Panels.BORDER, rule + 1, Panels.MIDDLE);
        painter.text(heading.getVisualOrderText(), (panelLeft + panelRight - font.width(heading)) / 2,
            panelTop + (HEADER - font.lineHeight) / 2 + 1, TEXT);

        int left = panelLeft + PADDING;
        int right = panelRight - PADDING;
        int top = rule + PADDING;
        for (MojangDownload download : shown) {
            DownloadProgress progress = download.progress();
            painter.text(download.title().getVisualOrderText(), left, top, TEXT);
            int barTop = top + LINE;
            painter.fill(left, barTop, right, barTop + BAR, BAR_EDGE);
            painter.fill(left + 1, barTop + 1, right - 1, barTop + BAR - 1, Panels.DARK);
            int filled = (right - left - 4) * progress.percent() / 100;
            painter.fill(left + 2, barTop + 2, left + 2 + filled, barTop + BAR - 2, BAR_FILL);
            int colour = download.failed() ? RED : progress.phase() == DownloadProgress.Phase.DONE ? GREEN : GREY;
            String line = font.plainSubstrByWidth(download.state().getString(), right - left);
            painter.text(line, left, barTop + BAR + 4, colour);
            top += ROW;
        }
        for (FormattedCharSequence line : footnote) {
            painter.text(line, left, top, footnoteColour);
            top += LINE;
        }
    }

    private void cancel() {
        shown.forEach(MojangDownload::decline);
        Minecraft.getInstance().options.save();
        PlatformClient.setScreen(parent);
    }

    private void turnOnVibrant() {
        // Left first: switching the shader pack may ask, and returns to whichever screen is open then.
        finish();
        GraphicsMode.OPTION.set(GraphicsMode.VIBRANT_VISUALS);
        Minecraft.getInstance().options.save();
    }

    private void finish() {
        PlatformClient.setScreen(parent);
        shown.forEach(download -> download.apply(Minecraft.getInstance()));
    }

    /** Escape leaves running downloads to run, and puts finished ones to use as Done does. */
    @Override
    public void onClose() {
        if (stage == Stage.DONE) {
            finish();
        } else {
            PlatformClient.setScreen(parent);
        }
    }
}
