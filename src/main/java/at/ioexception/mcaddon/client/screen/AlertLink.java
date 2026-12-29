package at.ioexception.mcaddon.client.screen;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

/**
 * A red strip of one line that says something went wrong, with a white `link` at its right end; a click
 * anywhere on it runs `action`, such as scrolling the column to where the problem is told in full.
 */
final class AlertLink extends AbstractButton {
    static final int HEIGHT = 18;
    private static final int PAD = 6;
    private static final int FACE = 0xFF3C1C1C;
    private static final int EDGE = 0xFFFF5555;
    private static final int HOVERED_EDGE = 0xFFFFFFFF;

    private final Component text;
    private final Component link;
    private final Runnable action;

    AlertLink(int left, int width, Component text, Component link, Runnable action) {
        super(left, 0, width, HEIGHT, Component.empty().append(text).append(" ").append(link));
        this.text = text;
        this.link = link.copy().withStyle(ChatFormatting.UNDERLINE);
        this.action = action;
    }

    @Override
    public void onPress(InputWithModifiers input) {
        action.run();
    }

    @Override
    //? if >=26.4 {
    /*protected void extractContents(GuiGraphicsExtractor graphics) {
    *///?} else {
    protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
    //?}
        Font font = Minecraft.getInstance().font;
        int left = getX();
        int top = getY();
        int right = left + width;
        int bottom = top + height;
        int textTop = top + (HEIGHT - font.lineHeight) / 2 + 1;
        Painter.paint(graphics, painter -> {
            painter.fill(left, top, right, bottom, isHovered() || isFocused() ? HOVERED_EDGE : EDGE);
            painter.fill(left + 1, top + 1, right - 1, bottom - 1, FACE);
            painter.text(text.getVisualOrderText(), left + PAD, textTop, Card.RED);
            painter.text(link.getVisualOrderText(), right - PAD - font.width(link), textTop, Card.WHITE);
        });
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
