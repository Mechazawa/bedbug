package at.ioexception.mcaddon.gametest;

import java.io.IOException;
import java.lang.management.LockInfo;
import java.lang.management.ManagementFactory;
import java.lang.management.MonitorInfo;
import java.lang.management.ThreadInfo;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;

/**
 * Every thread of a game test run that has stopped moving, with the monitors and locks each holds,
 * written to `hang-<timestamp>.txt` in the game directory before the process is halted.
 */
public record HangDump(ThreadInfo[] threads) {
    private static final int EXIT_CODE = 124;

    public static HangDump take() {
        return new HangDump(ManagementFactory.getThreadMXBean().dumpAllThreads(true, true));
    }

    /** Writes the dump, logs `<kind> HANG: <file> <detail>` and the named threads at error, and halts. */
    public void halt(Logger logger, String kind, String detail, String... shownThreads) {
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path file = FabricLoader.getInstance().getGameDir().resolve("hang-" + stamp + ".txt").toAbsolutePath();
        String line = kind + " HANG: " + file + " " + detail;
        try {
            Files.writeString(file, line + "\n\n" + Arrays.stream(threads)
                .map(HangDump::describe)
                .collect(Collectors.joining("\n")));
        } catch (IOException unwritten) {
            logger.error("The hang dump could not be written to {}", file, unwritten);
        }
        logger.error(line);
        Arrays.stream(threads)
            .filter(thread -> Arrays.asList(shownThreads).contains(thread.getThreadName()))
            .flatMap(thread -> Stream.concat(Stream.of(thread), ownerOf(thread).stream()))
            .forEach(thread -> logger.error("\n{}", describe(thread)));
        System.out.flush();
        System.err.flush();
        // Shutdown hooks can wait on the threads that hang, and halting runs none of them.
        Runtime.getRuntime().halt(EXIT_CODE);
    }

    /** The first class on any thread's stack in the given package whose simple name ends so. */
    public Optional<String> classOnStack(String packageName, String suffix) {
        return Arrays.stream(threads)
            .flatMap(thread -> Arrays.stream(thread.getStackTrace()))
            .map(frame -> frame.getClassName().split("\\$")[0])
            .filter(name -> name.startsWith(packageName + ".") && name.endsWith(suffix))
            .findFirst()
            .map(name -> name.substring(packageName.length() + 1));
    }

    private Optional<ThreadInfo> ownerOf(ThreadInfo waiting) {
        return Arrays.stream(threads).filter(thread -> thread.getThreadId() == waiting.getLockOwnerId()).findFirst();
    }

    /** {@link ThreadInfo#toString} stops after eight frames, which hides where a deadlock starts. */
    private static String describe(ThreadInfo thread) {
        StringBuilder text = new StringBuilder()
            .append('"').append(thread.getThreadName()).append("\" #").append(thread.getThreadId())
            .append(thread.isDaemon() ? " daemon" : "").append(' ').append(thread.getThreadState());
        Optional.ofNullable(thread.getLockInfo()).ifPresent(lock -> text.append(" on ").append(lock));
        Optional.ofNullable(thread.getLockOwnerName())
            .ifPresent(owner -> text.append(" owned by \"").append(owner).append("\" #")
                .append(thread.getLockOwnerId()));
        text.append('\n');
        StackTraceElement[] frames = thread.getStackTrace();
        for (int depth = 0; depth < frames.length; depth++) {
            text.append("\tat ").append(frames[depth]).append('\n');
            int frameDepth = depth;
            Arrays.stream(thread.getLockedMonitors())
                .filter(monitor -> monitor.getLockedStackDepth() == frameDepth)
                .map(MonitorInfo::toString)
                .forEach(monitor -> text.append("\t- locked ").append(monitor).append('\n'));
        }
        Stream.of(thread.getLockedSynchronizers())
            .map(LockInfo::toString)
            .forEach(lock -> text.append("\t- holds ").append(lock).append('\n'));
        return text.toString();
    }
}
