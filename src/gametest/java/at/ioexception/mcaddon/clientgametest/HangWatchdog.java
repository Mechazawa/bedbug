package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.gametest.HangDump;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Ends a client game test run that has stopped moving, with a thread dump, instead of letting it
 * hold its window and its `minecraft-client` slot forever.
 *
 * Progress is a tick of the client or of any server in the process. Fabric's test thread lets the
 * client tick only from `waitTick`, so every wait a test makes ticks, and the longest of them is a
 * minute. The limit is `mcaddon.clientHangMinutes`, three minutes by default, counted from the
 * first tick so the game's startup is not measured.
 */
public final class HangWatchdog implements ClientModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("Client game test watchdog");
    private static final Duration POLL = Duration.ofSeconds(5);
    private static final String TEST_PACKAGE = HangWatchdog.class.getPackageName();

    private final AtomicLong ticks = new AtomicLong();
    private final Duration limit = Duration.ofMillis(
        (long) (Double.parseDouble(System.getProperty("mcaddon.clientHangMinutes", "3")) * 60_000));
    private String lastTest = "no test had started";

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> ticks.incrementAndGet());
        ServerTickEvents.END_SERVER_TICK.register(server -> ticks.incrementAndGet());
        Thread watcher = new Thread(this::watch, "Client game test watchdog");
        watcher.setDaemon(true);
        watcher.start();
    }

    private void watch() {
        long seen = 0;
        long stillSince = System.nanoTime();
        while (true) {
            try {
                Thread.sleep(POLL);
            } catch (InterruptedException interrupted) {
                return;
            }
            HangDump.take().classOnStack(TEST_PACKAGE, "ClientGameTest").ifPresent(test -> lastTest = test);
            long now = ticks.get();
            if (now != seen || now == 0) {
                seen = now;
                stillSince = System.nanoTime();
            } else if (Duration.ofNanos(System.nanoTime() - stillSince).compareTo(limit) >= 0) {
                HangDump.take().halt(LOGGER, "CLIENT GAME TEST", "during " + lastTest
                    + ", no tick for " + limit.toSeconds() + " seconds");
            }
        }
    }
}
