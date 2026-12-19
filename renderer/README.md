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

## Quest Valley Test

Download the VoxyQuest-Valley-Test artifact from the Native stereo renderer
workflow and extract the ZIP. Install VoxyQuest-Valley-Test.apk with the same
sideloading method as the sphere test. This APK has a separate package name
and no Minecraft or account dependencies.

    adb install VoxyQuest-Valley-Test.apk
    adb shell am start -n dev.voxyquest.valleystability/android.app.NativeActivity
    adb logcat -s VoxyStereo

Face forward and allow the scene to warm up. Check the glass on your left,
river, leaf cutouts, baked directional shadows and drifting sparks in both
eyes. Gently look around for at least 30 seconds. An outer 8-by-8 chunk is
replaced every half second to test mesh generation and buffer uploads. This
is a fixed viewpoint with head tracking. No artificial locomotion is applied.

The board on your right updates every two seconds. HZ is the current OpenXR
display rate. The test requests 120 Hz if supported. FPS counts stereo pairs
submitted per second, not compositor presentation. CPU and GPU are mean draw
times in milliseconds for both eyes combined. CPU measures the rendering
thread's CPU time from the first eye callback to the end of the second. GPU
uses asynchronous timer queries over the same span, excluding compositor work.
The GPU average can lag behind CPU measurements. Dashes indicate unavailable
data. A 120 Hz display has 8.33 ms per frame. This simple scene does not predict
Minecraft performance. No Minecraft settings or mod files are touched.

Use the Quest menu to exit. Debug builds use temporary keys. If a later build
has a signature conflict, uninstall only dev.voxyquest.valleystability.

## Stability test

Launch VoxyQuest Valley Stability and leave it running for three minutes.
This build keeps the screen awake and processes the Android input queue on
the UI looper. Frame stalls of 100 ms or more, session transitions, renderer
errors and two-second performance samples are saved in private storage.
Retrieve the log from an authorized developer computer after the test exits.

    adb exec-out run-as dev.voxyquest.valleystability cat files/valley.log > valley.txt
    adb shell dumpsys activity exit-info dev.voxyquest.valleystability

If the app was started again, substitute previous.log for valley.log.
Android may terminate the process without an in-app diagnostic. The exit
history helps distinguish a native crash, unresponsive app and memory pressure.

Run VALLEY_SOAK=1 bash renderer/test.sh to simulate 14,400 stereo pairs
at 120 Hz with real software GLES drawing on small framebuffers. This is
a lifecycle test, not a hardware performance measurement.
