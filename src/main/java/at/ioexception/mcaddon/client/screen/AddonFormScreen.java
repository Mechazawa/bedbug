package at.ioexception.mcaddon.client.screen;

import at.ioexception.mcaddon.bedrock.ui.ServerFormUi;
import at.ioexception.mcaddon.bedrock.ui.UiControl;
import at.ioexception.mcaddon.bedrock.ui.UiPlaced;
import at.ioexception.mcaddon.client.render.AddonClientAssets;
import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.network.Channels;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.platform.PlatformRender;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.resource.FormIcon;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The screen a Bedrock form becomes.
 *
 * Bedrock's forms are described by the server and drawn by the client, which Java has nothing like,
 * so this draws the description the server sent and sends back what the player chose. The answer is
 * in the order the inputs were declared, because that is the order a pack reads `formValues` in.
 *
 * A form stays on the screen while the server describes it again: a press on a button marked `stay`
 * and a change to an input marked `bound` are sent without closing it, and the description that
 * comes back is drawn in place. Every input keeps its value in its own element of the description,
 * so a redraw shows what the player last set and an answer is read straight out of the description.
 *
 * Everything is a button, a text box or a slider, and a label is a button that cannot be pressed.
 * A button whose text holds a newline is as tall as its lines, which are drawn over it, as Bedrock
 * draws a form button on two lines.
 *
 * The form sits on a framed panel the way Bedrock draws one, in the frame Java's own pop-ups use:
 * the title centred in a header, the column scrolling inside the panel, a button's icon in a square
 * to its left, a modal form's submit button last, and an NPC's portrait to the left of its words.
 */
public final class AddonFormScreen extends Screen {
    private static final int WIDGET_WIDTH = 240;
    private static final int ROW_HEIGHT = 24;
    private static final int BUTTON_HEIGHT = 20;

    /** A button Bedrock draws on several lines grows by this much a line. */
    private static final int BUTTON_LINE = 10;
    private static final int LABEL = 0xFFFFFFFF;
    private static final int LABEL_UNDER = 0xFFB8B8B8;
    private static final int LABEL_INACTIVE = 0xFFA0A0A0;

    /** A line of body text takes the height of the text, not the height of a button. */
    private static final int LINE_HEIGHT = 12;

    /** Room for the button's own border on each side of the text it holds. */
    private static final int TEXT_PADDING = 8;

    /** Between the panel and the edge of the screen, and between the panel's frame and what it holds. */
    private static final int MARGIN = 8;
    private static final int PADDING = 10;

    /** The band at the top of the panel the title is centred in. */
    private static final int HEADER = 24;

    /** The scroll bar's gap and width to the right of the column. */
    private static final int BAR_ROOM = 10;

    /** The square an icon takes to the left of its button, and the gap between the two. */
    private static final int ICON_GAP = 4;

    /** How far an icon moves its button right: its square, the button's height, and the gap. */
    public static final int ICON_SQUARE = BUTTON_HEIGHT + ICON_GAP;

    /** The box an NPC's portrait is drawn in, to the left of the column. */
    private static final int PORTRAIT_WIDTH = 72;
    private static final int PORTRAIT_HEIGHT = 104;
    /** The turn of a speaker in its portrait: 180 faces the viewer, and this is three quarters on. */
    private static final float PORTRAIT_TURN = 210F;

    private static final int WELL_FILL = 0xFF1E1E1E;
    private static final int PORTRAIT_FILL = 0xFF444444;

    private static final String VALUE = "value";
    private static final String SUBMIT = "submit";

    private final int formId;
    private JsonObject description;
    private final Map<Integer, AbstractWidget> widgets = new HashMap<>();
    private final ScrollingColumn column = new ScrollingColumn(ROW_HEIGHT);

    private boolean answered;
    private int columnWidth = WIDGET_WIDTH;
    /** Whether the column is taller than its window, which is when the scroll bar needs room beside it. */
    private boolean reserveBar;
    private ScreenRectangle panel = ScreenRectangle.empty();
    private ScreenRectangle portrait = ScreenRectangle.empty();
    private UiPlaced packLayout;
    private final List<AbstractWidget> packWidgets = new ArrayList<>();

    private AddonFormScreen(int formId, JsonObject description) {
        super(heading(description));
        this.formId = formId;
        this.description = description;
    }

    /**
     * Opens a form, closes the one showing on an empty description, or redraws the one showing when
     * the server describes it again. A description of a form that is no longer showing is dropped
     * rather than opened again, because the player closed it while it was on its way.
     */
    public static void receive(int formId, String description) {
        if (description.isEmpty()) {
            PlatformClient.setScreen(null);
            return;
        }

        JsonElement parsed = JsonParser.parseString(description);
        JsonObject body = parsed.isJsonObject() ? parsed.getAsJsonObject() : new JsonObject();
        if (body.remove("update") == null) {
            PlatformClient.setScreen(new AddonFormScreen(formId, body));
        } else if (PlatformClient.currentScreen() instanceof AddonFormScreen open && open.formId == formId) {
            open.update(body);
        }
    }

    public int formId() {
        return formId;
    }

    private static Component heading(JsonObject description) {
        String heading = Json.text(description, "title", "");
        return Component.literal(heading.isBlank() ? "Add-On" : heading);
    }

    private List<JsonObject> elements() {
        List<JsonObject> elements = new ArrayList<>();
        for (JsonElement element : Json.list(description, "elements")) {
            if (element.isJsonObject()) elements.add(element.getAsJsonObject());
        }
        return elements;
    }

    private static boolean input(JsonObject element) {
        return switch (Json.text(element, "type", "label")) {
            case "toggle", "dropdown", "slider", "textField" -> true;
            default -> false;
        };
    }

    /**
     * Draws a description the server sent for the form already showing, keeping the screen, what has
     * the focus and how far it is scrolled. A text field the player is typing in keeps what they
     * typed, because an update started before the last keystroke reached the server would otherwise
     * take it away again.
     */
    private void update(JsonObject next) {
        if (next.equals(description)) return;

        Integer focused = widgets.entrySet().stream()
            .filter(entry -> entry.getValue() == getFocused())
            .map(Map.Entry::getKey)
            .findFirst().orElse(null);
        if (focused != null && widgets.get(focused) instanceof EditBox typing) {
            Json.list(next, "elements").stream()
                .filter(JsonElement::isJsonObject)
                .map(JsonElement::getAsJsonObject)
                .filter(element -> (int) Json.numberWithoutReport(element, "id", -1) == focused)
                .forEach(element -> element.addProperty(VALUE, typing.getValue()));
        }

        // Rebuilding may hand the focus to the first widget and scroll to it, which is not where the
        // player was reading.
        int scrolled = column.scrolled();
        description = next;
        rebuildWidgets();
        if (focused != null && widgets.containsKey(focused)) setFocused(widgets.get(focused));
        column.scrollTo(scrolled);
    }

    @Override
    protected void init() {
        widgets.clear();
        column.clear();
        packWidgets.clear();
        ServerFormUi form = new ServerFormUi(PackUi.definitions(), description, font::width, font.lineHeight);
        packLayout = form.layout(width, height);
        if (packLayout != null) {
            packLayout.drawn().forEach(control -> drawPackControl(form, control));
            if (packLayout.drawn().noneMatch(control -> control.type().equals(UiControl.VANILLA_FORM))) return;
        }

        boolean npc = description.has("npc");
        int portrait = npc ? PORTRAIT_WIDTH + PADDING : 0;
        int barRoom = reserveBar ? BAR_ROOM : 0;
        int chrome = 2 * PADDING + barRoom + portrait;
        columnWidth = Math.min(WIDGET_WIDTH, width - 2 * MARGIN - chrome);
        int panelWidth = columnWidth + chrome;
        int panelLeft = (width - panelWidth) / 2;
        int left = panelLeft + PADDING + portrait;
        int row = 0;
        int buttonIndex = 0;

        // Drawn first so everything else lies on it, and placed once the column's height is known.
        PlatformRender.addRenderable(this, PlatformRender.renderable(painter -> drawPanel(painter, left)));

        // The heading is what a form is called and what an NPC scene names the speaker with, and a
        // screen draws nothing of its own title. It stays put while the rest scrolls under it.
        Component title = heading(description);
        int titleWidth = Math.min(font.width(title), panelWidth - 2 * PADDING);
        StringWidget heading = addRenderableWidget(new StringWidget(width / 2 - titleWidth / 2, 0, titleWidth,
            LINE_HEIGHT, title, font).setMaxWidth(titleWidth));
        PlatformRender.addRenderable(this, column.clip());

        // Bedrock draws a modal form's submit button under every input, wherever the pack added it.
        List<JsonObject> elements = new ArrayList<>(elements());
        elements.sort(java.util.Comparator.comparing(element -> Json.text(element, "type", "").equals(SUBMIT)));

        for (JsonObject widget : elements) {
            String type = Json.text(widget, "type", "label");
            String text = Json.text(widget, "text", "");
            AbstractWidget drawn;
            Runnable over = null;

            switch (type) {
                case "button", SUBMIT -> {
                    int index = buttonIndex++;
                    String iconPath = Json.text(widget, "icon", "");
                    int indent = iconPath.isEmpty() ? 0 : ICON_SQUARE;
                    List<String> lines = List.of(text.strip().split("\n"));
                    int height = lines.size() == 1 ? BUTTON_HEIGHT : BUTTON_LINE * (lines.size() + 1);
                    Button pressed = Button.builder(Component.literal(lines.size() == 1 ? text : ""),
                            button -> press(widget, index))
                        .bounds(left + indent, 0, columnWidth - indent, height).build();
                    FormIcon icon = FormIcon.tryFrom(iconPath, ActiveAddons.active());
                    if (icon != null) {
                        PlatformRender.addRenderable(this, PlatformRender.renderable(painter ->
                            drawIcon(painter, icon, left, pressed.getY() + (height - BUTTON_HEIGHT) / 2)));
                    }
                    if (lines.size() > 1) {
                        over = () -> PlatformRender.addRenderable(this,
                            PlatformRender.renderable(painter -> drawLines(painter, pressed, lines)));
                    }
                    drawn = pressed;
                }
                case "toggle" -> drawn = Button.builder(toggleLabel(widget), button -> {
                    widget.addProperty(VALUE, !Json.bool(widget, VALUE, false));
                    button.setMessage(toggleLabel(widget));
                    changed(widget);
                }).bounds(left, 0, columnWidth, BUTTON_HEIGHT).build();
                case "dropdown" -> {
                    List<String> options = new ArrayList<>();
                    for (JsonElement option : Json.list(widget, "options")) options.add(option.getAsString());
                    if (options.isEmpty()) options.add("");
                    widget.addProperty(VALUE,
                        Math.clamp((int) Json.numberWithoutReport(widget, VALUE, 0), 0, options.size() - 1));

                    drawn = Button.builder(Component.literal(text + ": " + options.get(widget.get(VALUE).getAsInt())),
                        button -> {
                            int chosen = (widget.get(VALUE).getAsInt() + 1) % options.size();
                            widget.addProperty(VALUE, chosen);
                            button.setMessage(Component.literal(text + ": " + options.get(chosen)));
                            button.setTooltip(tooltipOf(widget));
                            changed(widget);
                        }).bounds(left, 0, columnWidth, BUTTON_HEIGHT).build();
                }
                case "slider" -> {
                    double minimum = Json.numberWithoutReport(widget, "min", 0);
                    double maximum = Json.numberWithoutReport(widget, "max", 1);
                    drawn = new ValueSlider(left, 0, widget, minimum, maximum,
                        Json.numberWithoutReport(widget, VALUE, minimum));
                }
                case "textField" -> {
                    // A text box shows only what is typed in it, so its name stands over it, as in Bedrock.
                    addRenderableWidget(column.add(new StringWidget(left, 0, columnWidth, LINE_HEIGHT,
                        Component.literal(text), font), row));
                    row += LINE_HEIGHT;
                    EditBox field = new EditBox(font, left, 0, columnWidth, BUTTON_HEIGHT, Component.literal(text));
                    field.setValue(Json.text(widget, VALUE, ""));
                    field.setHint(Component.literal(Json.text(widget, "placeholder", "")));
                    field.setResponder(typed -> {
                        if (typed.equals(Json.text(widget, VALUE, ""))) return;
                        widget.addProperty(VALUE, typed);
                        changed(widget);
                    });
                    drawn = field;
                }
                case "divider", "spacer" -> {
                    row += ROW_HEIGHT / 2;
                    continue;
                }
                default -> {
                    // A form describes its text and not its layout, and a pack expects its newlines
                    // kept, which a button's one line of message would show as a missing glyph.
                    for (String line : ColumnScreen.wrap(font, text, columnWidth - TEXT_PADDING)) {
                        addRenderableWidget(column.add(new StringWidget(left, 0, columnWidth, LINE_HEIGHT,
                            Component.literal(line), font), row));
                        row += LINE_HEIGHT;
                    }
                    row += LINE_HEIGHT / 2;
                    continue;
                }
            }

            drawn.active = !Json.bool(widget, "disabled", false);
            drawn.setTooltip(tooltipOf(widget));
            addRenderableWidget(column.add(drawn, row));
            if (over != null) {
                over.run();
            }
            widgets.put((int) Json.numberWithoutReport(widget, "id", -1), drawn);
            row += ROW_HEIGHT + drawn.getHeight() - BUTTON_HEIGHT;
        }

        // A form with no button of its own still needs a way out that counts as an answer, which on a
        // modal form is Bedrock's submit button.
        if (buttonIndex == 0) {
            Component label = Json.text(description, "kind", "").equals("custom_form")
                ? Component.translatable("mcaddon.form.submit") : CommonComponents.GUI_DONE;
            addRenderableWidget(column.add(Button.builder(label, button -> answer(false, 0, null))
                .bounds(left, 0, columnWidth, BUTTON_HEIGHT).build(), row));
            row += ROW_HEIGHT;
        }
        row -= ROW_HEIGHT - BUTTON_HEIGHT;
        PlatformRender.addRenderable(this, column.unclip());

        int content = Math.max(row, npc ? PORTRAIT_HEIGHT : 0);
        int panelHeight = Math.min(height - 2 * MARGIN, HEADER + content + 2 * PADDING);
        int panelTop = (height - panelHeight) / 2;
        panel = new ScreenRectangle(panelLeft, panelTop, panelWidth, panelHeight);
        int top = panelTop + HEADER + PADDING;
        column.place(left, columnWidth, top, panelTop + panelHeight - PADDING, row);
        heading.setY(panelTop + (HEADER - font.lineHeight) / 2 + 1);

        boolean scrolls = HEADER + content + 2 * PADDING > height - 2 * MARGIN;
        if (scrolls != reserveBar) {
            reserveBar = scrolls;
            rebuildWidgets();
        }
    }

    /**
     * The panel the form is drawn on, in the frame of Java's pop-up sprite: a black edge, a light and
     * a grey bevel and a dark face, with a line under the header and a darker well under the column.
     * A scene's speaker stands in a box to the left of the column.
     */
    private void drawPanel(PlatformRender.Painter painter, int left) {
        int right = panel.right();
        int bottom = panel.bottom();
        Panels.framed(painter, panel.left(), panel.top(), right, bottom, Panels.FACE);

        int rule = panel.top() + HEADER;
        painter.fill(panel.left() + 5, rule - 1, right - 5, rule, Panels.DARK);
        painter.fill(panel.left() + 5, rule, right - 5, rule + 1, Panels.MIDDLE);

        int wellTop = rule + 1;
        int wellBottom = bottom - PADDING / 2;
        int wellRight = left + columnWidth + (reserveBar ? BAR_ROOM : 0) + PADDING / 2;
        painter.fill(left - PADDING / 2, wellTop, wellRight, wellBottom, WELL_FILL);

        if (!description.has("npc")) return;
        int boxLeft = panel.left() + PADDING;
        int boxTop = rule + PADDING;
        int boxBottom = Math.min(boxTop + PORTRAIT_HEIGHT, wellBottom);
        portrait = new ScreenRectangle(boxLeft, boxTop, PORTRAIT_WIDTH, boxBottom - boxTop);
        painter.fill(boxLeft, boxTop, boxLeft + PORTRAIT_WIDTH, boxBottom, Panels.DARK);
        painter.fill(boxLeft + 1, boxTop + 1, boxLeft + PORTRAIT_WIDTH - 1, boxBottom - 1, PORTRAIT_FILL);
        if (minecraft != null && minecraft.level != null
            && minecraft.level.getEntity((int) Json.numberWithoutReport(description, "npc", -1))
                instanceof LivingEntity speaker) {
            drawSpeaker(painter, speaker, boxLeft, boxTop, boxBottom);
        }
    }

    /**
     * The speaker turned to face the viewer three quarters on, at the largest size at which the larger
     * of its box and its model's visible box fits the portrait across and down. An add-on mob's renderer
     * reads the body's turn off the entity itself, so the entity is turned for the draw and put back.
     */
    private static void drawSpeaker(PlatformRender.Painter painter, LivingEntity speaker, int left, int top,
        int bottom) {
        float width = speaker.getBbWidth();
        float height = speaker.getBbHeight();
        AddonClientAssets.Binding binding = speaker instanceof AddonEntity addon && addon.definition() != null
            ? AddonClientAssets.of(addon.definition().identifier()) : null;
        AABB model = binding == null ? null : binding.models().visibleBounds(binding.definition());
        if (model != null) {
            width = (float) Math.max(width, Math.max(model.getXsize(), model.getZsize()));
            height = (float) Math.max(height, model.maxY);
        }
        int size = (int) Math.min((bottom - top - 2 * PADDING) / Math.max(0.5F, height),
            (PORTRAIT_WIDTH - 2 * PADDING) / Math.max(0.5F, width));

        float body = speaker.yBodyRot;
        float bodyBefore = speaker.yBodyRotO;
        float head = speaker.yHeadRot;
        float headBefore = speaker.yHeadRotO;
        speaker.yBodyRot = speaker.yBodyRotO = speaker.yHeadRot = speaker.yHeadRotO = PORTRAIT_TURN;
        painter.entity(speaker, left + 1, top + 1, left + PORTRAIT_WIDTH - 1, bottom - 1, size, 0, 0);
        speaker.yBodyRot = body;
        speaker.yBodyRotO = bodyBefore;
        speaker.yHeadRot = head;
        speaker.yHeadRotO = headBefore;
    }

    /**
     * The lines of a button Bedrock draws on several lines, centred in it: the first as a button's
     * label, the ones under it dimmer.
     */
    private void drawLines(PlatformRender.Painter painter, Button button, List<String> lines) {
        int top = button.getY() + (button.getHeight() - BUTTON_LINE * lines.size()) / 2 + 1;
        int room = button.getWidth() - TEXT_PADDING;
        for (int line = 0; line < lines.size(); line++) {
            String text = lines.get(line);
            String shown = font.width(text) <= room ? text
                : font.plainSubstrByWidth(text, room - font.width("...")) + "...";
            int colour = !button.active ? LABEL_INACTIVE : line == 0 ? LABEL : LABEL_UNDER;
            painter.text(shown, button.getX() + (button.getWidth() - font.width(shown)) / 2,
                top + line * BUTTON_LINE, colour);
        }
    }

    /** An icon in the square to the left of its button, an item's centred in it as a slot centres one. */
    private static void drawIcon(PlatformRender.Painter painter, FormIcon icon, int left, int top) {
        if (icon.texture() != null) {
            painter.image(icon.texture(), left, top, BUTTON_HEIGHT, BUTTON_HEIGHT);
        } else {
            painter.item(new ItemStack(icon.item()), left + 2, top + 2);
        }
    }

    /** Where an NPC's portrait box lies on the screen, frame included, or an empty rectangle for none. */
    public ScreenRectangle portrait() {
        return portrait;
    }

    /** Where the panel lies on the screen, frame included. */
    public ScreenRectangle panel() {
        return panel;
    }

    /** The window of the panel the form's column scrolls in. */
    public ScreenRectangle window() {
        return column.window();
    }

    /**
     * The layout a resource pack's `server_form.json` gave this form, or null where the form is drawn
     * as this mod's own.
     */
    public UiPlaced packLayout() {
        return packLayout;
    }

    /**
     * One control of a pack's layout. A button is pressed through an unseen Java button over its
     * rectangle, since what it looks like is the pack's own controls inside it, and answers with the
     * item of `form_buttons` it was made for.
     */
    private void drawPackControl(ServerFormUi form, UiPlaced control) {
        switch (control.type()) {
            case "label" -> {
                String text = control.text();
                int textWidth = font.width(text);
                addRenderableWidget(new StringWidget(control.textLeft(textWidth), control.y(), textWidth,
                    font.lineHeight,
                    Component.literal(text).withStyle(style -> style.withColor(control.colour())), font));
            }
            case "image" -> PlatformRender.addRenderable(this,
                PlatformRender.renderable(painter -> PackUi.drawImage(painter, control)));
            case "button" -> {
                JsonObject element = form.element(control.index());
                Button unseen = Button.builder(Component.empty(), button -> pressItem(element))
                    .bounds(control.x(), control.y(), control.width(), control.height()).build();
                unseen.setAlpha(0);
                packWidgets.add(addRenderableWidget(unseen));
            }
            case UiControl.VANILLA_BUTTON -> {
                JsonObject element = form.element(control.index());
                Object label = control.control().variable("$button_text");
                String text = label instanceof String binding && binding.startsWith("#")
                    ? String.valueOf(form.item(ServerFormUi.BUTTONS, control.index(), binding)) : String.valueOf(label);
                packWidgets.add(addRenderableWidget(Button.builder(Component.literal(text),
                    button -> pressItem(element))
                    .bounds(control.x(), control.y(), control.width(), control.height()).build()));
            }
            default -> {
            }
        }
    }

    /** A press lands on a pack's control wherever it is, since the pack's layout does not scroll. */
    private boolean overPack(double x, double y) {
        return packWidgets.stream().anyMatch(widget -> widget.isMouseOver(x, y));
    }

    /** A press on an item of `form_buttons`, answered as the button among the form's buttons it is. */
    private void pressItem(JsonObject element) {
        if (element == null || !Json.text(element, "type", "").equals("button")) return;
        List<JsonObject> buttons = elements().stream()
            .filter(candidate -> List.of("button", "submit").contains(Json.text(candidate, "type", "")))
            .toList();
        press(element, buttons.indexOf(element));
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
        return column.grab(event.x(), event.y())
            || (column.shows(event.y()) || overPack(event.x(), event.y())) && super.mouseClicked(event, doubleClick);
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
        return column.grab(x, y) || (column.shows(y) || overPack(x, y)) && super.mouseClicked(x, y, button);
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

    private void press(JsonObject button, int index) {
        if (Json.bool(button, "stay", false)) {
            JsonObject response = open();
            response.add("button", button.get("id"));
            Channels.sendFormResponse(formId, response.toString());
        } else {
            answer(false, index, button.get("id"));
        }
    }

    /** An input bound to an observable is written back as it changes, so the form can react to it. */
    private void changed(JsonObject input) {
        if (Json.bool(input, "bound", false)) Channels.sendFormResponse(formId, open().toString());
    }

    /** What a press or a change sends while the form stays on the screen. */
    private JsonObject open() {
        JsonObject response = new JsonObject();
        response.addProperty("open", true);
        response.add("values", values());
        return response;
    }

    /** Every input's value under the id the server gave it. */
    private JsonObject values() {
        JsonObject values = new JsonObject();
        elements().stream()
            .filter(AddonFormScreen::input)
            .filter(element -> element.has(VALUE))
            .forEach(element -> values.add(String.valueOf((int) Json.numberWithoutReport(element, "id", -1)),
                element.get(VALUE)));
        return values;
    }

    @Override
    public void onClose() {
        answer(true, null, null);
        super.onClose();
    }

    /** Sent once: a closed form and a submitted one are the same packet with a different flag. */
    private void answer(boolean cancelled, Integer selection, JsonElement button) {
        if (answered) return;
        answered = true;

        JsonObject response = new JsonObject();
        response.addProperty("canceled", cancelled);
        response.add("values", values());
        if (cancelled) {
            response.addProperty("cancelationReason", "UserClosed");
        } else {
            if (selection != null) response.addProperty("selection", selection);
            if (button != null) response.add("button", button);
            JsonArray formValues = new JsonArray();
            elements().stream()
                .filter(AddonFormScreen::input)
                .map(element -> element.has(VALUE) ? element.get(VALUE) : null)
                .forEach(formValues::add);
            response.add("formValues", formValues);
        }

        Channels.sendFormResponse(formId, response.toString());
        if (!cancelled) PlatformClient.setScreen(null);
    }

    /**
     * The hover text of an element: what its tooltip and description say, and for a dropdown the
     * description of the item it shows. Null where there is none, which leaves the widget bare.
     */
    private static Tooltip tooltipOf(JsonObject element) {
        List<String> lines = new ArrayList<>();
        lines.add(Json.text(element, "tooltip", ""));
        List<JsonElement> descriptions = Json.list(element, "descriptions");
        if (element.has(VALUE) && element.get(VALUE).isJsonPrimitive() && !descriptions.isEmpty()) {
            int chosen = Math.clamp(element.get(VALUE).getAsInt(), 0, descriptions.size() - 1);
            lines.add(descriptions.get(chosen).getAsString());
        }

        String hover = String.join("\n", lines.stream().filter(line -> !line.isEmpty()).toList());
        return hover.isEmpty() ? null : Tooltip.create(Component.literal(hover));
    }

    private static Component toggleLabel(JsonObject toggle) {
        return Component.translatable("options.generic_value", Json.text(toggle, "text", ""),
            Component.translatable(Json.bool(toggle, VALUE, false) ? "options.on" : "options.off"));
    }

    /**
     * A slider that reports the value rather than a fraction, which is what a pack asked for. It
     * writes into its element as it moves and sends nothing of its own, because a description coming
     * back mid-drag would redraw the slider out from under the mouse; the value travels with the next
     * press or change.
     */
    private final class ValueSlider extends AbstractSliderButton {
        private final JsonObject element;
        private final double minimum;
        private final double maximum;

        ValueSlider(int x, int y, JsonObject element, double minimum, double maximum, double initial) {
            super(x, y, columnWidth, BUTTON_HEIGHT, Component.literal(Json.text(element, "text", "")),
                maximum <= minimum ? 0 : (initial - minimum) / (maximum - minimum));
            this.element = element;
            this.minimum = minimum;
            this.maximum = maximum;
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.literal(Json.text(element, "text", "") + ": " + Math.round(current())));
        }

        @Override
        protected void applyValue() {
            element.addProperty(VALUE, current());
        }

        private double current() {
            return minimum + this.value * (maximum - minimum);
        }
    }
}
