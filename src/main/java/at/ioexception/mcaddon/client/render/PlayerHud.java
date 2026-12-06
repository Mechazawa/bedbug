package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.hud.HudElement;
import at.ioexception.mcaddon.bedrock.ui.HudPiece;

import java.util.Set;

/**
 * The pieces of this client's heads-up display the server or the active packs have hidden, which
 * `HudMixin` leaves undrawn. Everything else is drawn as the player's own settings say.
 */
public final class PlayerHud {
    private static Set<HudElement> hidden = Set.of();

    private PlayerHud() {
    }

    public static void accept(int bits) {
        hidden = HudElement.fromBits(bits);
    }

    public static void clear() {
        hidden = Set.of();
    }

    /** Whether the server hid the piece, or the active packs' `hud_screen.json` hides it. */
    public static boolean hides(HudElement element) {
        HudPiece piece = HudPiece.of(element);
        return hidden.contains(element) || piece != null && PackHudText.hides(piece);
    }
}
