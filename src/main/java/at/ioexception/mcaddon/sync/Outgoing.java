package at.ioexception.mcaddon.sync;

import at.ioexception.mcaddon.McAddon;

import at.ioexception.mcaddon.util.LangText;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.network.chat.Component;

/**
 * One client's transfer of the server's add-ons, as the server sees it.
 *
 * The server sends the archives a client asks for in pieces, at most `Transfer.WINDOW` of them ahead
 * of the client's acknowledgements, and serves each archive at most once per connection and only
 * when its manifest lists it. The pieces are read on a thread of their own, never on the network
 * thread that heard the acknowledgement. A client that goes quiet for a minute while the archives
 * are on their way, or takes more than ten minutes in all, is disconnected. Once it holds every
 * archive it asked for it only converts and activates them, which sends nothing however long it
 * takes. A client that stops answering then is dropped by the connection's own read timeout, which
 * the login's heartbeat and the configuration phase's keep-alive hold off for one that answers.
 */
public final class Outgoing {
    private static final long QUIET_MILLIS = 60_000;
    private static final long WHOLE_MILLIS = 600_000;
    private static final ExecutorService READER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Bedrock add-on sender");
        thread.setDaemon(true);
        return thread;
    });

    /** How the transfer reaches the connection it belongs to. */
    public interface Link {
        void send(Transfer.Piece piece);

        /** Ends the connection with a message the player reads. */
        void refuse(Component reason);

        /** Lets the join go on. */
        void done();
    }

    private final AddonManifest manifest;
    private final Link link;
    private final Deque<Transfer.Wanted> queue = new ArrayDeque<>();
    private final Set<String> served = new HashSet<>();
    private final long started = System.currentTimeMillis();
    private long heard = started;
    private Transfer.Wanted current;
    private long size;
    private int inFlight;
    private boolean requested;
    private boolean finished;
    /** What the link is told once the lock is let go, set by the change that ended the transfer. */
    private Runnable verdict;

    public Outgoing(AddonManifest manifest, Link link) {
        this.manifest = manifest;
        this.link = link;
    }

    public void request(List<Transfer.Wanted> wanted) {
        locked(() -> {
            heard = System.currentTimeMillis();
            requested = true;
            for (Transfer.Wanted one : wanted) {
                if (manifest.entries().stream().noneMatch(entry -> entry.sha256().equals(one.sha256()))
                    || ServedArchives.file(one.sha256()) == null || !served.add(one.sha256())) {
                    refuse("unasked");
                    return;
                }
                queue.add(one);
            }
            pump();
        });
    }

    public void acknowledged() {
        locked(() -> {
            heard = System.currentTimeMillis();
            inFlight = Math.max(0, inFlight - 1);
            pump();
        });
    }

    public void ready(Transfer.Ready ready) {
        locked(() -> {
            if (ready.ok()) {
                finish(null);
            } else if (ready.reason().isBlank()) {
                refuse("not_loaded");
            } else {
                finish(Component.literal(ready.reason()));
            }
        });
    }

    /** Ends the transfer for a client that cannot take part in it, with what it reads. */
    public void turnAway(Component reason) {
        locked(() -> finish(reason));
    }

    /** Disconnects a client that stopped making progress, and answers whether this transfer is over. */
    public boolean expire(long now) {
        locked(() -> {
            boolean sending = !requested || inFlight > 0 || !queue.isEmpty()
                || current != null && current.offset() < size;
            if (sending && now - heard > QUIET_MILLIS || now - started > WHOLE_MILLIS) {
                refuse("stalled");
            }
        });
        synchronized (this) {
            return finished;
        }
    }

    /**
     * Makes a change under the lock and tells the link how the transfer ended only once the lock is
     * let go. Ending a connection waits on the server thread, and the server thread takes this lock
     * every tick in `expire`, so a link told under the lock never returns.
     */
    private void locked(Runnable change) {
        Runnable told;
        synchronized (this) {
            change.run();
            told = verdict;
            verdict = null;
        }
        if (told != null) told.run();
    }

    private void refuse(String why) {
        finish(LangText.of("mcaddon.join.server." + why).component());
    }

    /** Ends the transfer, with why the client is turned away or null when its join goes on. */
    private void finish(Component refusal) {
        if (finished) return;
        finished = true;
        verdict = refusal == null ? link::done : () -> link.refuse(refusal);
    }

    private void pump() {
        while (!finished && inFlight < Transfer.WINDOW) {
            if (current == null || current.offset() >= size) {
                current = queue.poll();
                if (current == null) return;
                size = manifest.entries().stream().filter(entry -> entry.sha256().equals(current.sha256()))
                    .findFirst().orElseThrow().size();
                if (current.offset() >= size) continue;
            }
            Transfer.Wanted piece = current;
            int length = (int) Math.min(Transfer.PIECE, size - piece.offset());
            current = new Transfer.Wanted(piece.sha256(), piece.offset() + length);
            inFlight++;
            Path file = ServedArchives.file(piece.sha256());
            READER.execute(() -> send(file, piece, length));
        }
    }

    private void send(Path file, Transfer.Wanted piece, int length) {
        byte[] data = new byte[length];
        try (RandomAccessFile in = new RandomAccessFile(file.toFile(), "r")) {
            in.seek(piece.offset());
            in.readFully(data);
        } catch (IOException failure) {
            McAddon.LOGGER.error("Could not read {} to send it.", file, failure);
            locked(() -> refuse("unreadable"));
            return;
        }
        link.send(new Transfer.Piece(piece.sha256(), piece.offset(), data));
    }
}
