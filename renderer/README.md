# Native stereo renderer

This standalone C++17 library owns frame timing and eye submission for a running
OpenXR session. It has no Minecraft, QuestCraft, MobileGlues or LTW dependencies.
The launcher still uses its existing backend. Do not run two frame loops on one session.

## Host contract

Link the arm64 archive with GLESv3, the OpenXR loader and the C++ runtime.
Use a dedicated GLES context on the session thread. Supply an opaque stereo
session, reference space and a single-sample two-layer color swapchain with
color attachment usage. Pass the enumerated GL texture names to attach in runtime
order. Destroy the renderer before destroying the swapchain or context.

Call frame once per iteration while running. Stop on session loss or any failure.
The host handles events, session start/stop and context recreation. The draw callback
receives one located view per eye at the same predicted display time. Configure
the program, blend, depth, cull and texture state needed by each pass. The renderer
binds the target, sets the viewport and clears color, depth and stencil. Returning
false cancels the entire pair. No frame-loop allocation, readback or glFinish is
required by the renderer.

## Verification

Run bash renderer/test.sh with g++, EGL, Mesa GLES and OpenXR headers installed.
The test uses simulated OpenXR calls with a real GLES context and checks blended
pixel values in both layers. The readbacks are test-only. This test does not
measure headset frame rate.

## Remaining integration

The next gate is an on-device test scene with a native session host and measured
CPU and GPU times. At 120 Hz each frame interval is 8.33 ms. Record missed frames
and p95/p99 timings after warmup. Minecraft desktop GL translation, world rendering,
controller input and mod compatibility still require separate integration.

## Test on a Quest

Download the VoxyQuest-Stereo-Test artifact from Native stereo renderer in
GitHub Actions. Extract the ZIP and install VoxyQuest-Stereo-Test.apk on an
authorized developer headset. The other artifact is a static library for developers.

    adb install VoxyQuest-Stereo-Test.apk
    adb shell am start -n dev.voxyquest.stereotest/android.app.NativeActivity
    adb logcat -s VoxyStereo

Look forward at the stationary red, yellow and teal spheres above the tiled floor.
The nearest sphere is on the left. Check that all three objects appear in each eye
and stay fixed in the room as you gently turn your head. Use the Quest menu to quit.
Stop if an eye goes dark or the views disagree. This test uses the runtime's current
refresh rate and reports submitted stereo pairs every five seconds. It does not
launch Minecraft or measure Minecraft FPS.

The debug key is temporary per build. To replace a previous test signed by a
different key, remove only dev.voxyquest.stereotest first. Keep your launcher installed.
