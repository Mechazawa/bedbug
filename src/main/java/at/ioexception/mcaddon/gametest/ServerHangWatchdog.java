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
 * Ends a game test run that has stopped moving, with a thread dump, instead of letting it hold a
 * build until somebody cancels it.
 *
 * Moving is a server tick ending and the set of unfinished tests changing. A server can tick on
 * while a test never ends: Mojang's test waits for its chunks' entities to load before it starts,
 * with no timeout, so a test whose chunks were let go of waits for good.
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
        long seenTicks = 0;
        long tickedAt = System.nanoTime();
        List<GameTestInfo> seenTests = List.of();
        long testsMovedAt = System.nanoTime();
        while (true) {
            try {
                Thread.sleep(POLL);
            } catch (InterruptedException interrupted) {
                return;
            }
            long now = ticks.get();
            if (now != seenTicks || now == 0) {
                seenTicks = now;
                tickedAt = System.nanoTime();
            }
            List<GameTestInfo> tests = unfinished().orElse(seenTests);
            if (!tests.equals(seenTests) || tests.isEmpty() || now == 0) {
                seenTests = tests;
                testsMovedAt = System.nanoTime();
            }
            if (stillFor(tickedAt)) halt("no tick", tests);
            if (stillFor(testsMovedAt)) halt("no test finished", tests);
        }
    }

    private boolean stillFor(long since) {
        return Duration.ofNanos(System.nanoTime() - since).compareTo(limit) >= 0;
    }

    private void halt(String stopped, List<GameTestInfo> tests) {
        HangDump dump = HangDump.take();
        String onStack = dump.classOnStack(getClass().getPackageName(), "GameTests").orElse("no test class");
        dump.halt(LOGGER, "GAME TEST", "with " + onStack + " on a stack, running " + named(tests, true)
            + " and waiting to start " + named(tests, false) + ", " + stopped + " for "
            + limit.toSeconds() + " seconds", "Server thread");
    }

    private static String named(List<GameTestInfo> tests, boolean started) {
        return tests.stream()
            .filter(test -> test.hasStarted() == started)
            .map(GameTestInfo::toString)
            .collect(Collectors.joining(", ", "[", "]"));
    }

    /**
     * The tests not finished, read off the ticker's private list from this thread, or nothing when
     * the list changed while it was read.
     */
    private static Optional<List<GameTestInfo>> unfinished() {
        try {
            Field field = Arrays.stream(GameTestTicker.class.getDeclaredFields())
                .filter(candidate -> Collection.class.isAssignableFrom(candidate.getType()))
                .findFirst()
                .orElseThrow();
            field.setAccessible(true);
            return Optional.of(List.copyOf((Collection<?>) field.get(GameTestTicker.SINGLETON)).stream()
                .map(GameTestInfo.class::cast)
                .filter(test -> !test.isDone())
                .toList());
        } catch (ReflectiveOperationException | RuntimeException unread) {
            return Optional.empty();
        }
    }
}
