package at.ioexception.mcaddon.client.screen;

import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.PackManifest;
import at.ioexception.mcaddon.pack.PackRole;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.report.Compatibility;
import at.ioexception.mcaddon.report.Verdict;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * One add-on as a row of the add-on list: its icon, its name and version over one line of its
 * description, whether it is on, and room on the right for the buttons the screen puts over it: an
 * On/Off switch where the add-on can be switched, then settings and report. Under the name go why the
 * add-on works only in part, in red, and a warning about turning it off. A click on the row opens it
 * to the full descriptions, the authors and both packs, with room under them for a Remove button the
 * screen puts there, and another closes it.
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
    private static final int ON = 0xFF55FF55;
    /** Where the line under the name begins, from the row's top. */
    private static final int BODY_TOP = 22;

    private final Font font;
    private final Identifier icon;
    private final boolean on;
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
    private final int textRight;

    /**
     * @param switchable whether the screen puts an On/Off switch over the row, in place of the state
     * @param removable  whether an open row keeps room for a Remove button
     * @param warnings   shown under the name, each in its own colour
     */
    AddonRow(int left, int width, Font font, AddonEntry addon, Identifier icon, boolean expanded, boolean switchable,
        boolean removable, List<Card.Line> warnings, Runnable toggle) {
        super(left, 0, width, HEADER, Component.empty());
        this.font = font;
        this.icon = icon;
        this.on = addon.active();
        this.expanded = expanded;
        this.switchable = switchable;
        this.room = expanded && removable ? ColumnScreen.BUTTON_HEIGHT + PAD : 0;
        this.warnings = List.copyOf(warnings);
        this.toggle = toggle;
        this.title = addon.converted().displayName() + " " + addon.converted().pack().manifest().version();
        this.state = Component.translatable(on ? "mcaddon.addons.state.on" : "mcaddon.addons.state.off").getString();
        this.textRight = controlsLeft() - PAD - (switchable ? 0 : font.width(state) + PAD);
        this.summary = addon.descriptions().stream().findFirst()
            .map(description -> shortened(description.split("\\r?\\n", 2)[0], textRight - textLeft()))
            .orElse("");
        Verdict verdict = Compatibility.of(addon.converted(),
            net.minecraft.client.Minecraft.getInstance().getSingleplayerServer()).verdict();
        boolean troubled = verdict.level() == Verdict.Level.MOSTLY || verdict.level() == Verdict.Level.BROKEN;
        this.trouble = troubled ? shortened(verdict.sentence().component().getString(), width - textLeft() - PAD) : "";
        this.troubleColour = verdict.level().colour();
        warnings.forEach(line -> font.split(line.text(), width - textLeft() - PAD).forEach(part -> {
            warningLines.add(part);
            warningColours.add(line.colour());
        }));
        this.details = expanded ? details(addon, textRight - textLeft(), width - textLeft() - PAD) : List.of();
        setMessage(Component.literal(title));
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

    /** `On` or `Off`. */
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
        addon.converted().packs().forEach(pack -> {
            lines.add(packLine(pack, addon.active()));
            pack.manifest().modules().forEach(module -> lines.addAll(moduleLines(module, under - PAD)));
        });
        return lines;
    }

    private List<String> moduleLines(PackManifest.Module module, int width) {
        List<String> lines = new ArrayList<>();
        String type = module.type().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        String version = module.version() == null ? "" : module.version().toString();
        lines.add("  " + Component.translatable("mcaddon.addons.module", type, version).getString().stripTrailing());
        if (module.description() != null && !module.description().isBlank()) {
            ColumnScreen.wrap(font, module.description(), width).forEach(line -> lines.add("    " + line));
        }
        return lines;
    }

    private static String packLine(BedrockPack pack, boolean active) {
        String kind = pack.role() == PackRole.RESOURCE
            ? "mcaddon.addons.pack.resources" : "mcaddon.addons.pack.behaviour";
        String state = active ? "mcaddon.addons.pack.active" : "mcaddon.addons.pack.inactive";
        return Component.translatable(state, Component.translatable(kind, pack.displayName())).getString();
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
        Platform.paint(graphics, painter -> {
            painter.fill(left, top, left + width, top + height, BACKGROUND);
            if (isHovered() || isFocused()) {
                painter.fill(left, top, left + width, top + 1, OUTLINE);
                painter.fill(left, top + height - 1, left + width, top + height, OUTLINE);
                painter.fill(left, top, left + 1, top + height, OUTLINE);
                painter.fill(left + width - 1, top, left + width, top + height, OUTLINE);
            }
            painter.image(icon, left + PAD, top + (HEADER - ICON) / 2, ICON, ICON);
            painter.text(shortened(title, textRight - textLeft()), left + textLeft(), top + 10, NAME);
            List<String> body = expanded ? details : List.of(summary);
            int line = top + BODY_TOP;
            for (String text : body) {
                painter.text(text, left + textLeft(), line, QUIET);
                line += LINE;
            }
            if (!switchable) {
                painter.text(state, left + textRight + PAD, top + (HEADER - font.lineHeight) / 2, on ? ON : QUIET);
            }
            if (!trouble.isEmpty()) {
                painter.text(trouble, left + textLeft(), line, troubleColour);
                line += LINE;
            }
            for (int i = 0; i < warningLines.size(); i++) {
                painter.text(warningLines.get(i), left + textLeft(), line + i * LINE, warningColours.get(i));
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
