package at.ioexception.mcaddon.server;

/**
 * Where what became of a command a pack ran is counted.
 *
 * The first two are gaps in this mod. The third is the game answering a question it understood,
 * such as a selector that matched nothing, and is kept apart so it never reads as one.
 */
public interface CommandReport {
    /** A part of the line this mod has no Java form for, named the way a function file's is. */
    void untranslatable(String what);

    /** A translated line Java's parser would not read. */
    void unreadable(String command, String reason);

    /** A line the game read and then declined. */
    void declined(String command, String reason);

    /** Lines no add-on wrote, such as a WebSocket server's, whose gaps say nothing about an add-on. */
    CommandReport NONE = new CommandReport() {
        @Override
        public void untranslatable(String what) {
        }

        @Override
        public void unreadable(String command, String reason) {
        }

        @Override
        public void declined(String command, String reason) {
        }
    };
}
