package dev.voxyquest.bridge;

import java.io.*;
import java.nio.file.Files;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class LaunchReviewTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private static final String START = "VoxyQuest launch: game activity created (vr)\n";
    private static final String ABORT = "FORTIFY: pthread_mutex_lock called on a destroyed mutex\n#  SIGABRT\n";
    private File log(String data) throws IOException {
        File file = temp.newFile();
        Files.write(file.toPath(), data.getBytes("UTF-8"));
        return file;
    }
    @Test public void distinguishShutdownFromCrash() throws IOException {
        assertNull(LaunchReview.review(log(START + "[03:51:34] [Render thread/INFO]: Stopping!\n" + ABORT)));
        assertNull(LaunchReview.review(log(START + "incomplete log")));
        assertNotNull(LaunchReview.review(log(START + ABORT)));
        assertNull(LaunchReview.review(log(START + ABORT + START)));
    }
    @Test public void vrReportKeepsTimingAndErrors() throws IOException {
        String report = LaunchReview.diagnostics(log(START + "VoxyQuest refresh: offered 72 120 initial=72\nCouldn't compile program for pipeline vivecraft:vrtransparency/0\nxrEndFrame errored: XR_ERROR_CALL_ORDER_INVALID\nI/VrApi : FPS=47/72\n"));
        assertTrue(report.startsWith("VoxyQuest VR"));
        assertTrue(report.contains("shader failed to link"));
        assertTrue(report.contains("offered 72 120"));
        assertTrue(report.contains("FPS=47/72"));
        assertTrue(report.contains("XR_ERROR_CALL_ORDER_INVALID"));
    }
}
