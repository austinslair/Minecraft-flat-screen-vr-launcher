package dev.voxyquest.bridge;

import java.io.*;
import java.nio.file.Files;
import java.util.*;

final class LaunchReview {
    private static final String START = "VoxyQuest launch: game activity created";

    private static void keep(Deque<String> lines, String line) {
        if (lines.size() >= 24) lines.removeFirst();
        lines.addLast(line.substring(0, Math.min(240, line.length())));
    }

    // Null means no popup. Reports remain available in Settings even after teardown errors.
    static List<String> review(File log) throws IOException {
        Deque<String> details = new ArrayDeque<>();
        boolean active = false;
        boolean fatal = false;
        try (BufferedReader reader = Files.newBufferedReader(log.toPath())) {
            for (String line; (line = reader.readLine()) != null;) {
                if (line.startsWith(START)) {
                    active = true;
                    fatal = false;
                    details.clear();
                }
                if (!active) continue;
                if (line.contains("VoxyQuest launch: Java VM returned") ||
                    line.contains("VoxyQuest launch failure:") ||
                    line.endsWith("[Render thread/INFO]: Stopping!")) {
                    active = false;
                    continue;
                }
                boolean crash = line.contains("A fatal error has been detected by the Java Runtime Environment") ||
                    line.startsWith("#  SIG") || line.startsWith("FORTIFY:") ||
                    line.contains("---- Minecraft Crash Report ----") ||
                    line.contains("This crash report has been saved to:");
                fatal |= crash;
                if (crash || line.startsWith("VoxyQuest launch:") || line.contains("Java Exit code"))
                    keep(details, line);
            }
        }
        return fatal ? new ArrayList<>(details) : null;
    }

    static String diagnostics(File log) throws IOException {
        Deque<String> input = new ArrayDeque<>(), frames = new ArrayDeque<>(), errors = new ArrayDeque<>();
        boolean vr = false;
        int count = 0;
        String[] tags = {"VoxyQuest refresh:", "VoxyQuest stereo:"};
        String refresh = "", stereo = "";
        try (BufferedReader reader = Files.newBufferedReader(log.toPath())) {
            for (String line; (line = reader.readLine()) != null;) {
                if (line.startsWith(START)) {
                    vr = line.contains("(vr)");
                    count = 0;
                    refresh = stereo = "";
                    frames.clear();
                    errors.clear();
                    input.clear();
                }
                for (String tag : tags) {
                    int index = line.indexOf(tag);
                    if (index < 0) continue;
                    String info = line.substring(index, Math.min(line.length(), index + 220)) + "\n";
                    if (tag.contains("refresh")) refresh = info;
                    else stereo = info;
                }
                if (line.contains("Vivecraft: OpenXR initialized & VR connected")) vr = true;
                if (line.contains("VoxyQuest VR render loop:") || line.startsWith("I/VrApi") && line.contains("FPS="))
                    keep(frames, line);
                if (line.contains("glGetSync returned more than one value")) {
                    if (!errors.contains("GPU fence status query failed during rendering."))
                        keep(errors, "GPU fence status query failed during rendering.");
                }
                if (line.contains("Couldn't compile program for pipeline vivecraft:vrtransparency")) {
                    keep(errors, "Vivecraft VR transparency shader failed to link.");
                }
                if (line.contains("XR_ERROR_") && line.contains("errored:")) {
                    count++;
                    if (errors.size() < 4) keep(errors, line);
                }
                if (line.startsWith("VoxyQuest launch:")) {
                    String lower = line.toLowerCase(Locale.ROOT);
                    if (lower.contains("input") || lower.contains("controller") || lower.contains("mouse")) keep(input, line);
                }
            }
        }
        if (vr) return "VoxyQuest VR frame report\n" + refresh + stereo + "OpenXR errors recorded: " + count + "\n" +
                String.join("\n", errors) + "\n" + String.join("\n", frames);
        return "VoxyQuest flatscreen input report\n" + (input.isEmpty() ?
                "No Android input events were recorded in the latest launch." : String.join("\n", input));
    }
}
