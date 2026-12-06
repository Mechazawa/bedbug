package at.ioexception.mcaddon.gametest;

import java.lang.reflect.Field;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestTicker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Ends a game test server that has stopped ticking, with a thread dump, instead of letting it hold
 * a build until somebody cancels it.
 *
 * It runs only where `mcaddon.serverHangMinutes` is set, which `runGameTest` alone does. The clock
 * starts at the first tick, so the game's startup is not measured.
 */
public final class ServerHangWatchdog {
    private static final Logger LOGGER = LoggerFactory.getLogger("Game test watchdog");
    private static final Duration POLL = Duration.ofSeconds(5);
    private static final String PROPERTY = "mcaddon.serverHangMinutes";

    private final AtomicLong ticks = new AtomicLong();
    private final Duration limit;

    private ServerHangWatchdog(Duration limit) {
        this.limit = limit;
    }

    public static Optional<ServerHangWatchdog> fromProperty() {
        return Optional.ofNullable(System.getProperty(PROPERTY))
            .map(minutes -> new ServerHangWatchdog(Duration.ofMillis((long) (Double.parseDouble(minutes) * 60_000))));
    }

    public void start() {
        ServerTickEvents.END_SERVER_TICK.register(server -> ticks.incrementAndGet());
        Thread watcher = new Thread(this::watch, "Game test watchdog");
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
            long now = ticks.get();
            if (now != seen || now == 0) {
                seen = now;
                stillSince = System.nanoTime();
            } else if (Duration.ofNanos(System.nanoTime() - stillSince).compareTo(limit) >= 0) {
                HangDump dump = HangDump.take();
                String onStack = dump.classOnStack(getClass().getPackageName(), "GameTests").orElse("no test class");
                dump.halt(LOGGER, "GAME TEST", "with " + onStack + " on a stack and running " + running()
                    + ", no tick for " + limit.toSeconds() + " seconds", "Server thread");
            }
        }
    }

    /**
     * The tests started and not finished, read off the ticker's private list from this thread, so a
     * list changed meanwhile is answered by what went wrong reading it.
     */
    private static String running() {
        try {
            Field field = Arrays.stream(GameTestTicker.class.getDeclaredFields())
                .filter(candidate -> Collection.class.isAssignableFrom(candidate.getType()))
                .findFirst()
                .orElseThrow();
            field.setAccessible(true);
            List<?> tests = List.copyOf((Collection<?>) field.get(GameTestTicker.SINGLETON));
            return tests.stream()
                .map(GameTestInfo.class::cast)
                .filter(test -> test.hasStarted() && !test.isDone())
                .map(GameTestInfo::toString)
                .collect(Collectors.joining(", ", "[", "]"));
        } catch (ReflectiveOperationException | RuntimeException unread) {
            return "tests that could not be read (" + unread + ")";
        }
    }
}
