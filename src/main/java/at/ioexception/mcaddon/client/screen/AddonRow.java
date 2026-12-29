package at.ioexception.mcaddon.client.screen;

import at.ioexception.mcaddon.report.Verdict;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * One add-on as a row of the add-on list: its icon, its name and version over one line of its
 * description with the state the screen gives it framed at its end, and room on the right for the buttons the
 * screen puts over it: an On/Off switch where the add-on can be switched, then settings and report.
 * Under the name go why the add-on works only in part, in red, and a warning about turning it off. A
 * click on the row opens it to the full descriptions, the authors and the kinds of pack it holds, with
 * room under them for a Remove button the screen puts there, and another closes it.
 */
public final class AddonRow extends AbstractWidget {
    static final int HEADER = 40;
    static final int GAP = 4;
    static final int CONTROLS_TOP = (HEADER - IconButton.SIZE) / 2;
    static final int SWITCH = 36;
    static final int REMOVE_WIDTH = 80;
    private static final int PAD = 6;
    private static final int ICON = 32;
    private static final int LINE = 12;
    private static final int ELLIPSIS_MARGIN = 2;
    private static final int BACKGROUND = 0x70000000;
    private static final int OUTLINE = 0xFFFFFFFF;
    private static final int NAME = 0xFFFFFFFF;
    private static final int QUIET = 0xFFAAAAAA;
    /** A pointer passing over the list shows no tooltip over the rows and buttons it crosses. */
    private static final Duration TOOLTIP_DELAY = Duration.ofMillis(700);
    /** Where the line under the name begins, from the row's top. */
    private static final int BODY_TOP = 22;
    /** The room round the state's text inside its frame, which sets it apart from the description. */
    private static final int BADGE_PAD = 3;
    private static final int BADGE_FACE = 0xC0000000;
    /** The dark band under the warnings, which keeps them readable over a bright world behind the screen. */
    private static final int WARNING_FACE = 0xD0000000;
    private static final int WARNING_BAR = 2;

    private final Font font;
    private final Identifier icon;
    private final boolean expanded;
    private final boolean switchable;
    /** The height under the details of an open row kept for the Remove button, or 0. */
    private final int room;
    private final List<Card.Line> warnings;
    private final String trouble;
    private final int troubleColour;
    private final List<net.minecraft.util.FormattedCharSequence> warningLines = new ArrayList<>();
    private final List<Integer> warningColours = new ArrayList<>();
    private final Runnable toggle;
    private final String title;
    private final String summary;
    private final List<String> details;
    private final String state;
    private final int stateColour;
    /** Where the line under the name ends, left of the state shown at its end. */
    private final int textRight;

    /**
     * @param state     shown beside the buttons in its colour, or null where the screen puts an On/Off
     *                  switch over the row
     * @param removable whether an open row keeps room for a Remove button
     * @param warnings  shown under the name, each in its own colour
     */
    AddonRow(int left, int width, Font font, AddonEntry addon, Identifier icon, boolean expanded, Card.Line state,
        boolean removable, List<Card.Line> warnings, Runnable toggle) {
        super(left, 0, width, HEADER, Component.empty());
        this.font = font;
        this.icon = icon;
        this.expanded = expanded;
        this.switchable = state == null;
        this.room = expanded && removable ? ColumnScreen.BUTTON_HEIGHT + PAD : 0;
        this.warnings = List.copyOf(warnings);
        this.toggle = toggle;
        this.title = addon.converted().displayName() + " " + addon.converted().pack().manifest().version();
        this.state = switchable ? Component.translatable(addon.active() ? "mcaddon.addons.state.on"
            : "mcaddon.addons.state.off").getString() : state.text().getString();
        this.stateColour = switchable ? QUIET : state.colour();
        this.textRight = controlsLeft() - PAD - (switchable ? 0 : font.width(this.state) + 2 * BADGE_PAD + PAD);
        this.summary = addon.descriptions().stream().findFirst()
            .map(description -> shortened(description.split("\\r?\\n", 2)[0], textRight - textLeft()))
            .orElse("");
        Verdict verdict = addon.report().verdict();
        boolean troubled = verdict.level() == Verdict.Level.MOSTLY || verdict.level() == Verdict.Level.BROKEN;
        this.trouble = troubled ? shortened(verdict.sentence().component().getString(), width - textLeft() - PAD) : "";
        this.troubleColour = verdict.level().colour();
        warnings.forEach(line -> font.split(line.text(), width - textLeft() - PAD).forEach(part -> {
            warningLines.add(part);
            warningColours.add(line.colour());
        }));
        this.details = expanded ? details(addon, textRight - textLeft(), width - textLeft() - PAD) : List.of();
        setMessage(Component.literal(title));
        if (!expanded) {
            setTooltip(Tooltip.create(Component.translatable("mcaddon.addons.row.more")));
            setTooltipDelay(TOOLTIP_DELAY);
        }
        setHeight(Math.max(HEADER, BODY_TOP + bodyLines() * LINE + PAD) + room);
    }

    public String title() {
        return title;
    }

    /** The one line of description shown under the name, cut short with an ellipsis when it is too wide. */
    public String summary() {
        return summary;
    }

    /** The lines shown when the row is open: empty while it is closed. */
    public List<String> details() {
        return details;
    }

    /** The state shown beside the buttons, or the label of the switch over the row. */
    public String state() {
        return state;
    }

    /** Why the add-on works only in part or not at all, shown in red under the name, or empty. */
    public String trouble() {
        return trouble;
    }

    /** What turning the add-on off may cost, every warning one after another, or empty. */
    public String warning() {
        return warnings.stream().map(line -> line.text().getString()).collect(Collectors.joining(" "));
    }

    /** The lines under the name: the summary, or the details of an open row, then trouble and warnings. */
    private int bodyLines() {
        return (expanded ? details.size() : 1) + (trouble.isEmpty() ? 0 : 1) + warningLines.size();
    }

    public boolean expanded() {
        return expanded;
    }

    public Identifier icon() {
        return icon;
    }

    /** Where the settings and report buttons the screen puts over the row begin, from the row's left. */
    int iconsLeft() {
        return getWidth() - PAD - 2 * IconButton.SIZE - 2;
    }

    /** Where the first button the screen puts over the row begins, from the row's left. */
    int controlsLeft() {
        return iconsLeft() - (switchable ? SWITCH + 2 : 0);
    }

    /** Where the Remove button goes, from the row's top. */
    int removeTop() {
        return getHeight() - room;
    }

    /** Where the Remove button goes, from the row's left. */
    int removeLeft() {
        return getWidth() - PAD - REMOVE_WIDTH;
    }

    private int textLeft() {
        return PAD + ICON + PAD;
    }

    private String shortened(String text, int width) {
        if (font.width(text) <= width) return text;
        String ellipsis = "...";
        return font.plainSubstrByWidth(text, width - font.width(ellipsis) - ELLIPSIS_MARGIN).stripTrailing()
            + ellipsis;
    }

    /**
     * The open row's lines: the first beside the buttons in the row's header, `beside` wide, and the
     * rest under them, `under` wide.
     */
    private List<String> details(AddonEntry addon, int beside, int under) {
        List<String> lines = new ArrayList<>();
        addon.descriptions().forEach(description -> {
            if (!lines.isEmpty()) {
                lines.addAll(ColumnScreen.wrap(font, description, under));
                return;
            }
            String first = ColumnScreen.wrap(font, description, beside).getFirst();
            lines.add(first);
            String rest = description.substring(first.length()).stripLeading();
            if (!rest.isEmpty()) lines.addAll(ColumnScreen.wrap(font, rest, under));
        });
        if (!addon.authors().isEmpty()) {
            lines.add(Component.translatable("mcaddon.addons.by", String.join(", ", addon.authors())).getString());
        }
        lines.add(AddonDropScreen.contents(addon.converted().packs()).getString());
        return lines;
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
            painter.fill(left, top, left + width, top + height, BACKGROUND);
            if (isHovered() || isFocused()) {
                painter.fill(left, top, left + width, top + 1, OUTLINE);
                painter.fill(left, top + height - 1, left + width, top + height, OUTLINE);
                painter.fill(left, top, left + 1, top + height, OUTLINE);
                painter.fill(left + width - 1, top, left + width, top + height, OUTLINE);
            }
            painter.image(icon, left + PAD, top + (HEADER - ICON) / 2, ICON, ICON);
            painter.text(shortened(title, controlsLeft() - PAD - textLeft()), left + textLeft(), top + 10, NAME);
            List<String> body = expanded ? details : List.of(summary);
            int line = top + BODY_TOP;
            for (String text : body) {
                painter.text(text, left + textLeft(), line, QUIET);
                line += LINE;
            }
            if (!switchable) {
                int badgeLeft = left + textRight + PAD;
                int badgeRight = left + controlsLeft() - PAD;
                painter.fill(badgeLeft, top + BODY_TOP - BADGE_PAD, badgeRight, top + BODY_TOP + LINE - 1,
                    stateColour);
                painter.fill(badgeLeft + 1, top + BODY_TOP - BADGE_PAD + 1, badgeRight - 1,
                    top + BODY_TOP + LINE - 2, BADGE_FACE);
                painter.text(state, badgeLeft + BADGE_PAD, top + BODY_TOP, stateColour);
            }
            if (!trouble.isEmpty()) {
                painter.text(trouble, left + textLeft(), line, troubleColour);
                line += LINE;
            }
            int bandBottom = line + warningLines.size() * LINE - 1;
            if (!warningLines.isEmpty()) {
                painter.fill(left + textLeft() - PAD, line - 3, left + width - PAD + 2, bandBottom, WARNING_FACE);
            }
            for (int i = 0; i < warningLines.size(); i++) {
                int y = line + i * LINE;
                int barBottom = i == warningLines.size() - 1 ? bandBottom : y + LINE - 3;
                painter.fill(left + textLeft() - PAD, y - 3, left + textLeft() - PAD + WARNING_BAR, barBottom,
                    warningColours.get(i));
                painter.text(warningLines.get(i), left + textLeft(), y, warningColours.get(i));
            }
        });
    }

    /**
     * A screen hands a click only to the first of its children under the pointer, and the row comes
     * before the buttons laid over it, so the row leaves their places to them.
     */
    @Override
    public boolean isMouseOver(double x, double y) {
        boolean controls = y < getY() + HEADER && x >= getX() + controlsLeft();
        boolean remove = room > 0 && y >= getY() + removeTop() && x >= getX() + removeLeft();
        return super.isMouseOver(x, y) && !controls && !remove;
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean doubleClick) {
        toggle.run();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (!isFocused() || !event.isSelection()) return super.keyPressed(event);
        toggle.run();
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
