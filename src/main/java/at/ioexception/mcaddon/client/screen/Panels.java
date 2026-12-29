package at.ioexception.mcaddon.client.screen;

import at.ioexception.mcaddon.platform.PlatformRender;

/** The frame of Java's pop-up sprite, drawn with fills: a black edge, a light and a grey bevel and a dark face. */
final class Panels {
    static final int DARK = 0xFF000000;
    static final int LIGHT = 0xFFC6C6C6;
    static final int MIDDLE = 0xFF555555;
    static final int FACE = 0xFF303030;
    /** How far the frame reaches in from each edge before the face begins. */
    static final int BORDER = 5;

    private Panels() {
    }

    static void framed(PlatformRender.Painter painter, int left, int top, int right, int bottom, int face) {
        painter.fill(left, top, right, bottom, DARK);
        painter.fill(left + 1, top + 1, right - 1, bottom - 1, LIGHT);
        painter.fill(left + 2, top + 2, right - 1, bottom - 1, MIDDLE);
        painter.fill(left + 4, top + 4, right - 4, bottom - 4, DARK);
        painter.fill(left + BORDER, top + BORDER, right - BORDER, bottom - BORDER, face);
    }
}
