package at.ioexception.mcaddon.client.screen;

import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * A screen of this mod's own: a heading, a column of text and widgets that scrolls when it is taller
 * than the window, and a Done button under it that goes back to the screen it was opened from.
 */
abstract class ColumnScreen extends Screen {
    static final int WIDTH = 310;
    static final int ROW_HEIGHT = 24;
    static final int BUTTON_HEIGHT = 20;
    private static final int LINE_HEIGHT = 12;
    private static final int TEXT_PADDING = 8;
    private static final int TOP_MARGIN = 32;
    static final int HEADING_GAP = 6;
    private static final int FOOTER = 32;
    private static final int DONE_WIDTH = 200;
    private static final int FOOTER_GAP = 8;
    private static final int CARD_GAP = 6;
    /** The room above the column's first line, inside the dark band behind it. */
    private static final int TOP_PAD = 4;
    /** The most spaces a wrapped line is indented by, which keeps the room left for its text wide. */
    private static final int MAX_INDENT = 16;
    /** How far the dark band behind the column reaches past it on each side, the scroll bar included. */
    private static final int BACKING_PAD = 12;
    /** Dark enough that grey, red and yellow text read over a bright sky in the world behind the screen. */
    private static final int BACKING = 0x90000000;

    final Screen parent;
    private final ScrollingColumn column = new ScrollingColumn(ROW_HEIGHT);
    /** The buttons under the column, which alone take a click there: the column's widgets scroll behind them. */
    private List<Button> footerButtons = List.of();
    private int row;
    /** Where the next build scrolls the column to, or -1 to keep where it was. */
    private int scrollAfterBuild = -1;

    ColumnScreen(Component title, Screen parent) {
        super(title);
        this.parent = parent;
    }

    /** Adds the column's content, top to bottom, through {@link #text} and {@link #widget}. */
    protected abstract void fill();

    int left() {
        return width / 2 - WIDTH / 2;
    }

    @Override
    protected final void init() {
        int scrolled = column.scrolled();
        column.clear();
        row = TOP_PAD;

        // A title longer than the column, such as an add-on's long name, is cut with an ellipsis.
        StringWidget heading = addRenderableWidget(new StringWidget(title, font).setMaxWidth(Math.min(width, WIDTH)));
        int backingLeft = left() - BACKING_PAD;
        int backingRight = left() + WIDTH + BACKING_PAD;
        int backingBottom = height - FOOTER;
        PlatformRender.addRenderable(this, Painter.renderable(painter ->
            painter.fill(backingLeft, TOP_MARGIN - BACKING_PAD / 2, backingRight, backingBottom, BACKING)));
        PlatformRender.addRenderable(this, column.clip());
        fill();
        PlatformRender.addRenderable(this, column.unclip());

        column.place(left(), WIDTH, TOP_MARGIN, height - FOOTER, row);
        column.scrollTo(scrollAfterBuild >= 0 ? scrollAfterBuild : scrolled);
        scrollAfterBuild = -1;
        heading.setX(width / 2 - heading.getWidth() / 2);
        heading.setY(TOP_MARGIN - LINE_HEIGHT - HEADING_GAP);
        footerButtons = footer();
        List<Button> buttons = footerButtons;
        int each = buttons.size() == 1 ? DONE_WIDTH : (WIDTH - FOOTER_GAP * (buttons.size() - 1)) / buttons.size();
        int x = width / 2 - (each * buttons.size() + FOOTER_GAP * (buttons.size() - 1)) / 2;
        for (Button button : buttons) {
            button.setRectangle(each, BUTTON_HEIGHT, x, height - FOOTER + (FOOTER - BUTTON_HEIGHT) / 2);
            addRenderableWidget(button);
            x += each + FOOTER_GAP;
        }
    }

    /** The buttons under the column, side by side: Done, unless a screen asks for others. */
    List<Button> footer() {
        return List.of(Button.builder(CommonComponents.GUI_DONE, button -> onClose()).build());
    }

    /**
     * Text in as many lines as it needs at the column's width. Java draws a widget's message on one
     * line, so the breaks a pack wrote are taken here and a line too wide is broken at a space.
     */
    void text(String text) {
        text(text, 0xFFFFFFFF);
    }

    /**
     * Text as {@link #text(String)} puts it, in a colour given as ARGB. Text starting with spaces is an
     * entry of a list: a line of it wrapped onto the next starts two spaces further in than the first.
     */
    void text(String text, int colour) {
        int leading = Math.min(text.length() - text.stripLeading().length(), MAX_INDENT);
        String indent = leading == 0 ? "" : " ".repeat(leading + 2);
        List<String> lines = wrap(font, text, WIDTH - TEXT_PADDING - font.width(indent));
        for (int i = 0; i < lines.size(); i++) {
            String line = i == 0 ? lines.get(i) : indent + lines.get(i);
            addRenderableWidget(column.add(new StringWidget(left(), 0, WIDTH, LINE_HEIGHT,
                Component.literal(line).withColor(colour & 0xFFFFFF), font), row));
            row += LINE_HEIGHT;
        }
    }

    /** A heading over the lines that follow it, in bold, with a little room above it below the column's top. */
    void heading(String text) {
        if (row > TOP_PAD) row += HEADING_GAP;
        wrap(font, text, WIDTH - TEXT_PADDING).forEach(line -> {
            addRenderableWidget(column.add(new StringWidget(left(), 0, WIDTH, LINE_HEIGHT,
                Component.literal(line).withStyle(ChatFormatting.BOLD), font), row));
            row += LINE_HEIGHT;
        });
    }

    /** Text as one item of a list: a dash before its first line, and its other lines in line with the text. */
    void bullet(String text, int colour) {
        String dash = "- ";
        String indent = " ".repeat(Math.max(1, Math.round((float) font.width(dash) / font.width(" "))));
        List<String> lines = wrap(font, text, WIDTH - TEXT_PADDING - font.width(dash));
        for (int i = 0; i < lines.size(); i++) {
            addRenderableWidget(column.add(new StringWidget(left(), 0, WIDTH, LINE_HEIGHT,
                Component.literal((i == 0 ? dash : indent) + lines.get(i)).withColor(colour & 0xFFFFFF), font), row));
            row += LINE_HEIGHT;
        }
    }

    /** A widget on a row of its own, or beside the ones before it on the same row. */
    <T extends AbstractWidget> T widget(T widget) {
        addRenderableWidget(column.add(widget, row));
        return widget;
    }

    /** A widget `below` pixels under the top of the row being filled, drawn over what was added before it. */
    <T extends AbstractWidget> T widgetBelow(T widget, int below) {
        addRenderableWidget(column.add(widget, row + below));
        return widget;
    }

    /** How far down the column the next widget or line goes. */
    int row() {
        return row;
    }

    /** Builds the widgets again, with the column scrolled so that `offset` from its top is at the top. */
    void rebuildScrolledTo(int offset) {
        scrollAfterBuild = offset;
        rebuildWidgets();
    }

    /** Moves the next widget or line down by `pixels`. */
    void skip(int pixels) {
        row += pixels;
    }

    /** Ends a row of widgets. */
    void nextRow() {
        row += ROW_HEIGHT;
    }

    /** Half a row of space, which keeps two groups from reading as one. */
    void gap() {
        row += ROW_HEIGHT / 2;
    }

    /**
     * Text broken at its own line breaks, and wherever a line is wider than `width` at the last space
     * or after the last `/` that fits, so a path breaks between its folders. A word with neither is cut
     * where it has to be.
     */
    static List<String> wrap(net.minecraft.client.gui.Font font, String text, int width) {
        List<String> lines = new ArrayList<>();
        for (String paragraph : text.split("\\r?\\n", -1)) {
            String rest = paragraph;
            while (font.width(rest) > width) {
                int cut = cut(font, rest, width);
                lines.add(rest.substring(0, cut).stripTrailing());
                rest = rest.substring(cut).stripLeading();
            }
            lines.add(rest);
        }
        return lines;
    }

    private static int cut(net.minecraft.client.gui.Font font, String line, int width) {
        int fits = Math.max(1, font.plainSubstrByWidth(line, width).length());
        for (int at = fits; at > 0; at--) {
            if (at < line.length() && line.charAt(at) == ' ' || line.charAt(at - 1) == '/') return at;
        }
        return fits;
    }

    /** A framed card of `lines` beside `icon`, or across the card where it is null, with `buttons` in it. */
    Card card(net.minecraft.resources.Identifier icon, List<Card.Line> lines, boolean alert, List<Button> buttons) {
        int room = buttons.isEmpty() ? 0 : buttons.size() * ROW_HEIGHT - (ROW_HEIGHT - BUTTON_HEIGHT);
        Card card = widget(new Card(left(), WIDTH, font, icon, lines, room, alert));
        for (int i = 0; i < buttons.size(); i++) {
            Button button = widgetBelow(buttons.get(i), card.roomTop() + i * ROW_HEIGHT);
            button.setRectangle(card.roomWidth(), BUTTON_HEIGHT, left() + card.roomLeft(), button.getY());
        }
        row += card.getHeight() + CARD_GAP;
        return card;
    }

    @Override
    public void onClose() {
        PlatformClient.setScreen(parent);
    }

    /** Tab and the arrow keys move the focus to a widget the column may have scrolled out of sight. */
    @Override
    protected void changeFocus(ComponentPath path) {
        super.changeFocus(path);
        column.reveal();
    }

    //? if >=26 {
    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        if (event.y() >= height - FOOTER) {
            return footerButtons.stream().anyMatch(button -> button.mouseClicked(event, doubleClick));
        }
        return column.grab(event.x(), event.y()) || column.shows(event.y()) && super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(net.minecraft.client.input.MouseButtonEvent event, double dragX, double dragY) {
        return column.drag(event.y()) || super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(net.minecraft.client.input.MouseButtonEvent event) {
        column.release();
        return super.mouseReleased(event);
    }
    //?} else {
    /*@Override
    public boolean mouseClicked(double x, double y, int button) {
        if (y >= height - FOOTER) return footerButtons.stream().anyMatch(one -> one.mouseClicked(x, y, button));
        return column.grab(x, y) || column.shows(y) && super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dragX, double dragY) {
        return column.drag(y) || super.mouseDragged(x, y, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        column.release();
        return super.mouseReleased(x, y, button);
    }
    *///?}

    //? if >=1.20.2 {
    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        return column.wheel(scrollY) || super.mouseScrolled(x, y, scrollX, scrollY);
    }
    //?} else {
    /*@Override
    public boolean mouseScrolled(double x, double y, double scrollY) {
        return column.wheel(scrollY) || super.mouseScrolled(x, y, scrollY);
    }
    *///?}
}
