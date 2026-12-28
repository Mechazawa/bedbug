package at.ioexception.mcaddon.client.download;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A download's progress counts megabytes and a speed smoothed over a few seconds. */
class DownloadProgressTest {
    private static final long SECOND = 1_000_000_000L;

    @Test
    void theLineShowsMegabytesTheSpeedAndTheShare() {
        DownloadProgress progress = DownloadProgress.started(0, 170_000_000, 0).advanced(42_100_000, 5 * SECOND);

        assertArrayEquals(new Object[] {"42.1", "170.0", "8.4", 24}, progress.shown());
    }

    @Test
    void aSuddenChangeOfSpeedShowsGradually() {
        DownloadProgress steady = DownloadProgress.started(0, 100_000_000, 0);
        for (int second = 1; second <= 10; second++) {
            steady = steady.advanced(second * 1_000_000L, second * SECOND);
        }
        DownloadProgress faster = steady.advanced(20_000_000, 11 * SECOND);

        assertEquals(1_000_000, steady.bytesPerSecond(), 1);
        assertTrue(faster.bytesPerSecond() > 1_000_000 && faster.bytesPerSecond() < 10_000_000,
            "the speed jumped to " + faster.bytesPerSecond());
    }

    @Test
    void samplesCloserThanAQuarterSecondKeepTheSpeed() {
        DownloadProgress progress = DownloadProgress.started(0, 1000, 0).advanced(500, SECOND)
            .advanced(900, SECOND + SECOND / 10);

        assertEquals(500, progress.bytesPerSecond(), 1e-6);
        assertEquals(900, progress.held());
    }

    @Test
    void theShareStaysUnderAHundredWhileBytesAreStillComing() {
        assertEquals(99, DownloadProgress.started(1000, 1000, 0).percent());
        assertEquals(100, DownloadProgress.of(DownloadProgress.Phase.DONE).percent());
        assertEquals(100, DownloadProgress.of(DownloadProgress.Phase.CONVERTING).percent());
    }
}
