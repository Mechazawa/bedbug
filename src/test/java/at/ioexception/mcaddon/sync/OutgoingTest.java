package at.ioexception.mcaddon.sync;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * When the server gives up on a client it is handing add-ons to.
 *
 * A client that holds every archive it asked for sends nothing while it converts and activates
 * them, so silence then is no reason to drop it. Silence before it has asked is.
 */
class OutgoingTest {
    private static final long MINUTE = 60_000;

    private final List<Component> refused = new ArrayList<>();
    private final Outgoing outgoing = new Outgoing(new AddonManifest("1", 1, List.of()), new Outgoing.Link() {
        @Override
        public void send(Transfer.Piece piece) {
        }

        @Override
        public void refuse(Component reason) {
            refused.add(reason);
        }

        @Override
        public void done() {
        }
    });

    @Test
    void dropsAClientThatNeverAsks() {
        assertTrue(outgoing.expire(System.currentTimeMillis() + MINUTE + 1000));
        assertEquals(1, refused.size());
    }

    @Test
    void waitsOnAClientActivatingWhatItHolds() {
        outgoing.request(List.of());
        assertFalse(outgoing.expire(System.currentTimeMillis() + 5 * MINUTE));
        assertTrue(refused.isEmpty());
    }

    /**
     * Ending a connection waits on the server thread, which takes the transfer's lock every tick, so
     * a link told under that lock deadlocks the server.
     */
    @Test
    void tellsTheLinkHowItEndedWithoutHoldingTheLock() {
        List<Boolean> held = new ArrayList<>();
        Outgoing[] transfers = new Outgoing[2];
        for (int i = 0; i < transfers.length; i++) {
            int index = i;
            transfers[i] = new Outgoing(new AddonManifest("1", 1, List.of()), new Outgoing.Link() {
                @Override
                public void send(Transfer.Piece piece) {
                }

                @Override
                public void refuse(Component reason) {
                    held.add(Thread.holdsLock(transfers[index]));
                }

                @Override
                public void done() {
                    held.add(Thread.holdsLock(transfers[index]));
                }
            });
        }
        transfers[0].ready(new Transfer.Ready(false, "Refused."));
        transfers[1].expire(System.currentTimeMillis() + 11 * MINUTE);
        assertEquals(List.of(false, false), held);
    }

    @Test
    void dropsAClientPastTenMinutesWhateverItIsDoing() {
        outgoing.request(List.of());
        assertTrue(outgoing.expire(System.currentTimeMillis() + 11 * MINUTE));
    }
}
