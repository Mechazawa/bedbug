package at.ioexception.mcaddon.client.screen;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A framed box of text in a column: an optional icon on the left, lines of text beside it, each in
 * a colour of its own, and room under the text for buttons the screen lays over the box.
 *
 * The box takes no clicks, so a button over it takes its own.
 */
public final class Card extends AbstractWidget {
    public static final int WHITE = 0xFFFFFFFF;
    public static final int GREY = 0xFFAAAAAA;
    public static final int GREEN = 0xFF55FF55;
    public static final int YELLOW = 0xFFFFFF55;
    public static final int RED = 0xFFFF5555;
    static final int INSET = Panels.BORDER + 5;
    private static final int ICON = 32;
    private static final int ICON_GAP = 6;
    private static final int LINE = 12;
    private static final int ROOM_GAP = 4;
    private static final int PARAGRAPH_GAP = 4;
    private static final int ALERT_FACE = 0xFF3C1C1C;

    /**
     * A line of the card before it is wrapped, drawn in `colour` where its own style names none.
     *
     * @param apart whether a little room separates it from the line before it, as a new paragraph
     */
    public record Line(Component text, int colour, boolean apart) {
        public Line(Component text, int colour) {
            this(text, colour, false);
        }
    }

    /** A wrapped line, `top` pixels under the first. */
    private record Drawn(FormattedCharSequence text, int colour, int top) {
    }

    private final Identifier icon;
    private final List<Line> lines;
    private final List<Drawn> drawn = new ArrayList<>();
    private final int face;
    private final int textHeight;

    /**
     * @param icon  drawn left of the text, or null for text across the whole card
     * @param room  the height of the buttons the screen lays under the text, or 0
     * @param alert whether the card is tinted red, for things that went wrong
     */
    Card(int left, int width, Font font, Identifier icon, List<Line> lines, int room, boolean alert) {
        super(left, 0, width, 0, Component.literal(lines.stream().map(line -> line.text().getString())
            .collect(Collectors.joining(" "))));
        this.icon = icon;
        this.lines = List.copyOf(lines);
        this.face = alert ? ALERT_FACE : Panels.FACE;
        int top = 0;
        for (Line line : lines) {
            if (line.apart() && !drawn.isEmpty()) top += PARAGRAPH_GAP;
            for (FormattedCharSequence part : wrapped(font, line.text(), width - textLeft() - INSET)) {
                drawn.add(new Drawn(part, line.colour(), top));
                top += LINE;
            }
        }
        this.textHeight = top;
        this.active = false;
        setHeight(roomTop() + (room > 0 ? room : -ROOM_GAP) + INSET);
    }

    /**
     * A line in one style is broken as {@link ColumnScreen#wrap} breaks text, so a path breaks between
     * its folders. A line mixing styles is broken by the game's own splitter, at spaces.
     */
    private static List<FormattedCharSequence> wrapped(Font font, Component text, int width) {
        if (!text.getSiblings().isEmpty()) return font.split(text, width);
        return ColumnScreen.wrap(font, text.getString(), width).stream()
            .map(part -> Component.literal(part).withStyle(text.getStyle()).getVisualOrderText())
            .toList();
    }

    /** The colour of the first line holding `fragment`, or 0 where none does. */
    public int colourOf(String fragment) {
        return lines.stream().filter(line -> line.text().getString().contains(fragment)).findFirst()
            .map(Line::colour).orElse(0);
    }

    /** How far under the card's top the room for buttons begins. */
    int roomTop() {
        return INSET + Math.max(icon == null ? 0 : ICON, textHeight - 2) + ROOM_GAP;
    }

    /** Where a button laid in the card's room begins, from the card's left, and how wide it is. */
    int roomLeft() {
        return textLeft();
    }

    int roomWidth() {
        return getWidth() - textLeft() - INSET;
    }

    private int textLeft() {
        return icon == null ? INSET : INSET + ICON + ICON_GAP;
    }

    @Override
    //? if >=26.4 {
    /*protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
    *///?} else {
    protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY,
        float partialTick) {
    //?}
        int left = getX();
        int top = getY();
        Painter.paint(graphics, painter -> {
            Panels.framed(painter, left, top, left + width, top + height, face);
            if (icon != null) painter.image(icon, left + INSET, top + INSET, ICON, ICON);
            int textTop = top + INSET + (icon != null && textHeight < ICON ? (ICON - textHeight) / 2 : 0);
            drawn.forEach(line -> painter.text(line.text(), left + textLeft(), textTop + line.top(), line.colour()));
        });
    }

    @Override
    public boolean isMouseOver(double x, double y) {
        return false;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
