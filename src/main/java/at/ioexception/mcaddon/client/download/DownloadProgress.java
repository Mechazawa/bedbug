package at.ioexception.mcaddon.client.download;

import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * Where one download stands: its phase, the bytes held of the bytes it fetches, the speed smoothed
 * over a few seconds, and the reason it failed.
 *
 * @param sampledBytes the bytes held at the last speed sample
 * @param sampledAt    the time of that sample, in nanoseconds
 */
public record DownloadProgress(Phase phase, long held, long total, double bytesPerSecond, Component reason,
    long sampledBytes, long sampledAt) {
    /** How long a change of speed takes to show two thirds of itself, in seconds. */
    static final double SMOOTHING_SECONDS = 3;
    /** The shortest time between two speed samples, in seconds. */
    static final double SAMPLE_SECONDS = 0.25;
    private static final double MEGABYTE = 1_000_000;

    public enum Phase { OFF, CHECKING, DOWNLOADING, CONVERTING, DONE, FAILED }

    public static DownloadProgress of(Phase phase) {
        return new DownloadProgress(phase, 0, 0, 0, null, 0, 0);
    }

    public static DownloadProgress failed(Component reason) {
        return new DownloadProgress(Phase.FAILED, 0, 0, 0, reason, 0, 0);
    }

    /** A download starting with `held` of `total` bytes already in the cache. */
    public static DownloadProgress started(long held, long total, long now) {
        return new DownloadProgress(Phase.DOWNLOADING, held, total, 0, null, held, now);
    }

    /** The same download holding `bytes` at the time `now`, in nanoseconds. */
    public DownloadProgress advanced(long bytes, long now) {
        double seconds = (now - sampledAt) / 1e9;
        if (seconds < SAMPLE_SECONDS) {
            return new DownloadProgress(phase, bytes, total, bytesPerSecond, reason, sampledBytes, sampledAt);
        }
        double rate = (bytes - sampledBytes) / seconds;
        double smoothed = bytesPerSecond == 0 ? rate
            : bytesPerSecond + (rate - bytesPerSecond) * (1 - Math.exp(-seconds / SMOOTHING_SECONDS));
        return new DownloadProgress(phase, bytes, total, smoothed, reason, bytes, now);
    }

    /** The share held, in whole percent, held under 100 until every byte is in and being converted or done. */
    public int percent() {
        if (phase == Phase.DONE || phase == Phase.CONVERTING) return 100;
        return total <= 0 ? 0 : (int) Math.min(99, held * 100 / total);
    }

    /** `42.1 of 170.0 MB, 8.3 MB/s, 25 %`, as the arguments of the line that shows it. */
    public Object[] shown() {
        return new Object[] {megabytes(held), megabytes(total), megabytes(Math.round(bytesPerSecond)), percent()};
    }

    /** The seconds left at the speed now, or -1 while no speed is known. */
    public long secondsLeft() {
        if (phase != Phase.DOWNLOADING || bytesPerSecond <= 0 || total <= held) return -1;
        return Math.round((total - held) / bytesPerSecond);
    }

    /** Megabytes with two decimals under one, one decimal from one up, so 0.24 and 169.3. */
    public static String megabytes(long bytes) {
        return String.format(Locale.ROOT, bytes < MEGABYTE ? "%.2f" : "%.1f", bytes / MEGABYTE);
    }

    /**
     * A size as a player reads it before a download: whole megabytes rounded up from ten up, so a sum
     * never reads less than its parts, and 0.24 under one.
     */
    public static String size(long bytes) {
        return bytes >= 10 * MEGABYTE ? String.valueOf((long) Math.ceil(bytes / MEGABYTE)) : megabytes(bytes);
    }
}
