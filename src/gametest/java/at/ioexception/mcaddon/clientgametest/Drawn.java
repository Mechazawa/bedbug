package at.ioexception.mcaddon.clientgametest;

import net.minecraft.resources.Identifier;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * How many times the client has drawn each sprite, each image and a mob into the display, counted
 * from the first frame, the colour of the last rectangle filled over the whole screen, and every line of text drawn
 * since it was cleared.
 */
public final class Drawn {
    private static final Map<String, Long> SPRITES = new ConcurrentHashMap<>();
    private static final java.util.Set<String> TEXTS = ConcurrentHashMap.newKeySet();
    private static final java.util.concurrent.atomic.AtomicLong ENTITIES = new java.util.concurrent.atomic.AtomicLong();
    private static final Map<String, String> SIZES = new ConcurrentHashMap<>();
    private static volatile int screenFill;

    private Drawn() {
    }

    public static void record(Identifier sprite) {
        SPRITES.merge(sprite.toString(), 1L, Long::sum);
    }

    /** An image drawn from a texture of its own rather than from an atlas, at the size it was drawn. */
    public static void recordImage(Identifier texture, int width, int height) {
        record(texture);
        SIZES.put(texture.toString(), width + "x" + height);
    }

    /** The size, as `<width>x<height>`, the image was last drawn at, or null where it was never drawn. */
    public static String lastSize(String texture) {
        return SIZES.get(texture);
    }

    /** The name an item's icon is counted under, which no sprite shares. */
    public static Identifier item(Identifier item) {
        return Identifier.fromNamespaceAndPath("item", item.getNamespace() + "/" + item.getPath());
    }

    public static long times(String sprite) {
        return SPRITES.getOrDefault(sprite, 0L);
    }

    public static void recordPiece(String piece) {
        SPRITES.merge("piece:" + piece, 1L, Long::sum);
    }

    /** How many frames handed a piece drawn through an overlay of its own, such as `chat`, to be drawn. */
    public static long piece(String piece) {
        return times("piece:" + piece);
    }

    public static void recordEntity() {
        ENTITIES.incrementAndGet();
    }

    /** How many times a mob was drawn into the display, the way the inventory and the paper doll draw one. */
    public static long entities() {
        return ENTITIES.get();
    }

    public static void recordScreenFill(int argb) {
        screenFill = argb;
    }

    /** The colour, opacity included, of the last rectangle filled over the whole screen. */
    public static int lastScreenFill() {
        return screenFill;
    }

    public static void recordText(String line) {
        TEXTS.add(line);
    }

    /** Whether a line holding this was drawn since the texts were last cleared. */
    public static boolean drewText(String part) {
        return TEXTS.stream().anyMatch(line -> line.contains(part));
    }

    public static void clearTexts() {
        TEXTS.clear();
    }
}
