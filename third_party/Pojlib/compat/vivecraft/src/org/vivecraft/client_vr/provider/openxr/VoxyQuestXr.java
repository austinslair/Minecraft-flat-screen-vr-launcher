package org.vivecraft.client_vr.provider.openxr;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.FloatBuffer;
import org.lwjgl.openxr.FBDisplayRefreshRate;
import org.lwjgl.PointerBuffer;
import org.lwjgl.openxr.EXTPerformanceSettings;
import org.lwjgl.openxr.KHRVisibilityMask;
import org.lwjgl.openxr.XR10;
import org.lwjgl.openxr.XrExtensionProperties;
import org.lwjgl.openxr.XrSession;
import org.lwjgl.system.CustomBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/**
 * Added to Vivecraft's OpenXR provider by the VoxyQuest launcher; see
 * pojlib.util.VivecraftRefreshRateFix.patchPerformance.
 *
 * Vivecraft never asks Horizon OS for performance levels, so Minecraft ran at the clocks the
 * OS picks for an app that states no needs. This enables XR_EXT_performance_settings when the
 * runtime offers it and requests sustained high CPU and GPU levels once the session exists.
 * Both steps are best effort: any failure leaves Vivecraft's own behaviour unchanged.
 * It also enables XR_KHR_visibility_mask, which VoxyQuestStencil reads the lens-hidden area from.
 */
public final class VoxyQuestXr {
    // The legacy provider polls and submits on the same render thread. Minecraft can
    // render extra loading screens without another poll during a world transition.
    private static XrSession pendingFrame;
    private static boolean reportedExtraEnd;

    public static int beginFrame(XrSession session, org.lwjgl.openxr.XrFrameBeginInfo info) {
        int result = XR10.xrBeginFrame(session, info);
        // XR_FRAME_DISCARDED also starts a new frame.
        if (result >= 0) pendingFrame = session;
        return result;
    }

    public static int endFrame(XrSession session, org.lwjgl.openxr.XrFrameEndInfo info) {
        if (pendingFrame != session) {
            if (!reportedExtraEnd) {
                System.out.println("VoxyQuest OpenXR skipped an unmatched frame end");
                reportedExtraEnd = true;
            }
            return XR10.XR_SUCCESS;
        }
        pendingFrame = null;
        return XR10.xrEndFrame(session, info);
    }

    private VoxyQuestXr() {}

    /** Replaces the flip() that finishes Vivecraft's list of enabled instance extensions. */
    public static CustomBuffer flipExtensions(PointerBuffer names) {
        for (String name : new String[]{FBDisplayRefreshRate.XR_FB_DISPLAY_REFRESH_RATE_EXTENSION_NAME,
                EXTPerformanceSettings.XR_EXT_PERFORMANCE_SETTINGS_EXTENSION_NAME,
                KHRVisibilityMask.XR_KHR_VISIBILITY_MASK_EXTENSION_NAME}) {
            try {
                if (names.remaining() > 0 && !enabled(names, name) && runtimeOffers(name)) {
                    // Lives as long as the instance; one small allocation per launch.
                    names.put(MemoryUtil.memAddress(MemoryUtil.memUTF8(name)));
                }
            } catch (Throwable ignored) {
                // Keep Vivecraft's list as it was.
            }
        }
        return names.flip();
    }

    /** Called with Vivecraft's session just before it picks the display refresh rate. */
    public static void raisePerformance(XrSession session) {
        request120(session);
        try {
            if (session == null || !session.getCapabilities().XR_EXT_performance_settings) return;
            int cpu = EXTPerformanceSettings.xrPerfSettingsSetPerformanceLevelEXT(session,
                    EXTPerformanceSettings.XR_PERF_SETTINGS_DOMAIN_CPU_EXT,
                    EXTPerformanceSettings.XR_PERF_SETTINGS_LEVEL_SUSTAINED_HIGH_EXT);
            int gpu = EXTPerformanceSettings.xrPerfSettingsSetPerformanceLevelEXT(session,
                    EXTPerformanceSettings.XR_PERF_SETTINGS_DOMAIN_GPU_EXT,
                    EXTPerformanceSettings.XR_PERF_SETTINGS_LEVEL_SUSTAINED_HIGH_EXT);
            System.out.println("VoxyQuest: requested sustained high CPU (" + cpu + ") and GPU (" + gpu + ") levels");
        } catch (Throwable ignored) {
            // The runtime keeps its default levels.
        }
    }

    private static boolean enabled(PointerBuffer names, String extension) {
        for (int i = 0; i < names.position(); i++)
            if (extension.equals(MemoryUtil.memUTF8(names.get(i)))) return true;
        return false;
    }

    // A single display request applies to the stereo session. Never force a rate
    // outside the runtime's list or use a rounded value in the native call.
    public static void request120(XrSession session) {
        if (session == null) return;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            if (!session.getCapabilities().XR_FB_display_refresh_rate) {
                System.out.println("VoxyQuest refresh: extension unavailable");
                return;
            }
            IntBuffer count = stack.callocInt(1);
            int rc = FBDisplayRefreshRate.xrEnumerateDisplayRefreshRatesFB(session, count, (FloatBuffer) null);
            if (rc < 0 || count.get(0) < 1 || count.get(0) > 128) {
                System.out.println("VoxyQuest refresh: enumeration failed " + rc);
                return;
            }
            FloatBuffer rates = stack.callocFloat(count.get(0));
            rc = FBDisplayRefreshRate.xrEnumerateDisplayRefreshRatesFB(session, count, rates);
            if (rc < 0) {
                System.out.println("VoxyQuest refresh: rate list failed " + rc);
                return;
            }
            float target = 0;
            StringBuilder offered = new StringBuilder();
            for (int i = 0; i < count.get(0); i++) {
                float hz = rates.get(i);
                offered.append(hz).append(' ');
                if (Math.abs(hz - 120f) < 0.1f) target = hz;
            }
            FloatBuffer current = stack.callocFloat(1);
            boolean known = FBDisplayRefreshRate.xrGetDisplayRefreshRateFB(session, current) >= 0;
            String result = "120 Hz unavailable";
            if (target > 0) {
                result = known && Math.abs(current.get(0) - target) < 0.1f ? "already at 120 Hz" :
                    "120 Hz request result=" + FBDisplayRefreshRate.xrRequestDisplayRefreshRateFB(session, target);
            }
            System.out.println("VoxyQuest refresh: offered " + offered + "initial=" +
                    (known ? Float.toString(current.get(0)) : "unknown") + " " + result);
        } catch (Throwable error) {
            System.out.println("VoxyQuest refresh: " + error.getClass().getSimpleName());
        }
    }

    private static boolean runtimeOffers(String extension) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer count = stack.callocInt(1);
            if (XR10.xrEnumerateInstanceExtensionProperties((ByteBuffer) null, count, null) < 0) return false;
            XrExtensionProperties.Buffer properties = XrExtensionProperties.calloc(count.get(0), stack);
            for (int i = 0; i < properties.capacity(); i++) properties.get(i).type$Default();
            if (XR10.xrEnumerateInstanceExtensionProperties((ByteBuffer) null, count, properties) < 0) return false;
            for (int i = 0; i < properties.capacity(); i++) {
                if (extension.equals(properties.get(i).extensionNameString())) return true;
            }
            return false;
        }
    }
}
