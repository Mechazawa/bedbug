package at.ioexception.mcaddon.resource;

import net.minecraft.network.chat.Component;

import java.io.EOFException;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.util.Objects;
import java.util.stream.Stream;
import java.util.zip.ZipException;

/** A download that failed for a known reason, carrying the plain sentence the player reads. */
public final class DownloadFailure extends IOException {
    private static final long serialVersionUID = 1L;

    private final transient Component reason;

    private DownloadFailure(Component reason, String detail, Throwable cause) {
        super(detail, cause);
        this.reason = reason;
    }

    public static DownloadFailure connection(String host, Throwable cause) {
        return at("connection", host, "Could not connect to " + host, cause);
    }

    public static DownloadFailure slow(String host, Throwable cause) {
        return at("slow", host, host + " did not answer in time", cause);
    }

    public static DownloadFailure lost(String host, Throwable cause) {
        return at("lost", host, "The connection to " + host + " broke", cause);
    }

    public static DownloadFailure status(String host, int status) {
        return new DownloadFailure(Component.translatable("mcaddon.download.error.status", named(host), status),
            host + " answered HTTP " + status, null);
    }

    public static DownloadFailure checksum(String path) {
        return of("checksum", path + " does not match its listed SHA-256", null);
    }

    public static DownloadFailure archive(String detail) {
        return of("archive", detail, null);
    }

    private static DownloadFailure at(String key, String host, String detail, Throwable cause) {
        return new DownloadFailure(Component.translatable("mcaddon.download.error." + key, named(host)), detail, cause);
    }

    /** GitHub for any of its hosts, else the host as written, such as a development run's own source. */
    private static String named(String host) {
        return host != null && (host.equals("github.com") || host.endsWith(".github.com")
            || host.endsWith(".githubusercontent.com")) ? "GitHub" : String.valueOf(host);
    }

    private static DownloadFailure of(String key, String detail, Throwable cause) {
        return new DownloadFailure(Component.translatable("mcaddon.download.error." + key), detail, cause);
    }

    /** The sentence for whatever ended a download, or one pointing at the log where the reason is unknown. */
    public static Component describe(Throwable failure) {
        return Stream.iterate(failure, Objects::nonNull, Throwable::getCause)
            .map(DownloadFailure::known)
            .filter(Objects::nonNull)
            .findFirst()
            .orElseGet(() -> Component.translatable("mcaddon.download.error.other"));
    }

    private static Component known(Throwable cause) {
        if (cause instanceof DownloadFailure failure) return failure.reason;
        if (cause instanceof ZipException || cause instanceof EOFException) {
            return Component.translatable("mcaddon.download.error.archive");
        }
        if (cause instanceof AccessDeniedException) return Component.translatable("mcaddon.download.error.denied");
        // A full disk ends a write in a plain IOException with the system's message.
        boolean full = cause.getMessage() != null && cause.getMessage().contains("No space left");
        return full ? Component.translatable("mcaddon.download.error.disk") : null;
    }
}
