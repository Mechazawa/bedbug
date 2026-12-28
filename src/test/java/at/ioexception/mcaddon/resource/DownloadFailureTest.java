package at.ioexception.mcaddon.resource;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.NoSuchFileException;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DownloadFailureTest {
    private static String key(Throwable failure) {
        Component sentence = DownloadFailure.describe(failure);
        return ((TranslatableContents) sentence.getContents()).getKey();
    }

    @Test
    void findsTheKnownReasonUnderItsWrappers() {
        assertEquals("mcaddon.download.error.checksum",
            key(new UncheckedIOException(DownloadFailure.checksum("a.json"))));
        assertEquals("mcaddon.download.error.denied", key(new IOException(new AccessDeniedException("folder"))));
        assertEquals("mcaddon.download.error.other", key(new NoSuchFileException("folder")));
        assertEquals("mcaddon.download.error.disk", key(new IOException("No space left on device")));
        assertEquals("mcaddon.download.error.other", key(new IllegalStateException("surprise")));
    }

    @Test
    void namesGitHubForItsHostsAndAnyOtherSourceByItsHost() {
        assertEquals("GitHub", place(DownloadFailure.connection("codeload.github.com", null)));
        assertEquals("GitHub", place(DownloadFailure.status("raw.githubusercontent.com", 404)));
        assertEquals("127.0.0.1", place(DownloadFailure.connection("127.0.0.1", null)));
    }

    private static Object place(DownloadFailure failure) {
        return ((TranslatableContents) DownloadFailure.describe(failure).getContents()).getArgs()[0];
    }
}
