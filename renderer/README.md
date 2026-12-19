# Native stereo renderer

This standalone C++17 library owns frame timing and eye submission for a running
OpenXR session. It has no Minecraft, QuestCraft, MobileGlues or LTW dependencies.
The launcher still uses its existing backend. Do not run two frame loops on one session.

## Host contract

Link the arm64 archive with EGL, GLESv3, the OpenXR loader and the C++ runtime.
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

## Direct multiview world pass

Use Stereo::attach with singlePass=true on a GLES context with
GL_OVR_multiview2. Fail initialization if unavailable. Supply World::draw
and a World pointer to Stereo::frame. One callback receives both predicted
poses and asymmetric fields of view. The shader selects a camera by view ID
and writes to two layers, each with independent depth. No game framebuffer
is used by this pass.

World::init borrows a block atlas for its lifetime. Upload solid and cutout BLOCK
quads (32 bytes per vertex, four vertices per face) by section ID on the
render thread outside the frame loop. Supply section origins in meters
relative to the reference space, one meter per block. Replace changed
sections and remove unloaded IDs. Vertex buffers stay resident across frames.
Bounds include vertex overhang. Only sections outside both eyes are skipped.
Solid and cutout faces share a draw with alpha testing and an approximate light curve. Other render layers,
entities, UI and continuous on-device client updates remain open.

Stream::offer copies versioned mesh updates from worker threads. Use a
monotonic revision for each edit and zero bytes for removal. The caller
must handle rejection by scheduling a rebuild when needed. Destroy the
stream and world together at a dimension change. Before frame acquisition,
call Stream::drain with the player section, then World::locate with player
coordinates in blocks. Drain prioritizes nearby updates, retaining a radius
of five sections. Its default target is eight updates or 1 MiB per call
with one larger mesh allowed for progress. This is a transfer budget,
not a wall-clock guarantee.

Desktop CI forwards section compiler results to the stream. An isolated
GLES context samples the player position while standing and moving with
a fixed downward tilt and simulated eye offsets. It saves stereo-spawn.png
and stereo-moved.png and checks for distinct eyes and changing output.
This observer cannot request rebuilds from the game. It can miss sections
compiled outside the working set. No game data ships with the native library. The Quest
chunk demo below is separate and does not exercise the live Java bridge.

## Verification

Run bash renderer/test.sh with g++, EGL, Mesa GLES and OpenXR headers installed.
The test uses simulated OpenXR calls with a real GLES context and checks blended
pixel values in both layers. The readbacks are test-only. This test does not
measure headset frame rate.

## Quest OpenGL compatibility test

Download the VoxyQuest-Chunk-Test artifact from the Native stereo renderer
workflow and extract the ZIP. Install VoxyQuest-Chunk-Test.apk with the same
sideloading method as the sphere test. This APK has a separate package name
and no Minecraft or account dependencies.

    adb install VoxyQuest-Chunk-Test.apk
    adb shell am start -n dev.voxyquest.chunktest/dev.voxyquest.bridge.BridgeActivity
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
has a signature conflict, uninstall only dev.voxyquest.chunktest.

## Stability checks

Launch VoxyQuest Chunk Test and leave it running for three minutes.
This build keeps the screen awake and processes the Android input queue on
the UI looper. Frame stalls of 100 ms or more, session transitions, renderer
errors and two-second performance samples are saved in private storage.
Retrieve the log from an authorized developer computer after the test exits.

    adb exec-out run-as dev.voxyquest.chunktest cat files/valley.log > valley.txt
    adb shell dumpsys activity exit-info dev.voxyquest.chunktest

If the app was started again, substitute previous.log for valley.log.
Android may terminate the process without an in-app diagnostic. The exit
history helps distinguish a native crash, unresponsive app and memory pressure.

Run VALLEY_SOAK=1 bash renderer/test.sh to simulate 14,400 stereo pairs
at 120 Hz with real software GLES drawing on small framebuffers. This is
a lifecycle test, not a hardware performance measurement.

## Desktop GL compatibility milestone

The GL Test runs the original Valley workload with desktop GLSL 330 source
translated to ES 300 at program creation. The adapter accepts the shared
subset of GLSL 150 and 330 vertex/fragment syntax. It handles packed BGRA
bytes with row padding and indexes four-vertex block faces as two triangles.
It does not expose a complete OpenGL driver, LWJGL bindings or a Minecraft runtime.

Both eyes keep fixed image dimensions. Texture layer IDs use flat integer
interpolation. The atlas blends between mip levels using explicit gradients.
The terrain stress loop recycles the same positions so distant blocks stay in place.
GAP is the largest interval in milliseconds between successful stereo submissions
during the two-second window. At 120 Hz the target interval is 8.33 ms.
It cannot measure compositor or video recording quality.

The software parity test draws both views of one scene with desktop GL and
GLES into identical color and depth formats. It fails if more than one percent
of pixels differ by over three levels in any RGB channel.

## Minecraft vertex bridge milestone

The Chunk Test sends a procedurally generated 16 × 16 × 16 lighthouse
island section from Android Java to the native renderer once during startup.
Look for a red and white tower with a gold light, green trees and a rocky
underside. Check the edges and light as the island turns. The geometry stays
resident while the surrounding valley continues to recycle terrain.

The Minecraft bridge workflow compares every vertex field except padding
with a section created by the signed Java Edition 1.21.11 BufferBuilder.
The native pixel check renders the client-built mesh from two positions and
checks the colors and horizontal displacement of the lamp. The existing
24-byte textured-quad test uses the client's own vertex and fragment shaders.
The section uses an original shader with directional shading, packed normals
and a simplified sky and block light model.

No Minecraft code or game assets are packaged in the APK. The test covers
one static section and does not yet run Minecraft, load saves or measure
performance in a full game world.

## Vanilla title integration (desktop CI)

The Minecraft bridge job starts the official 1.21.11 demo client with an
isolated, silent English profile on Xvfb. A test-only Java agent waits for
the real TitleScreen to remain active without an overlay for three seconds.
The probe borrows the live Minecraft texture on the render thread six times.
It checks that the panorama changes and both outputs agree after accounting
for the simulated eye positions. Only the test reads back the output pixels.
Desktop GL still renders Minecraft. The Android test APK remains the chunk scene.

## Android menu rendering

The arm64 archive now includes Menu. Initialize it once on the session GLES
context. Pass a Menu::Frame containing a resolved GL_TEXTURE_2D and its pixel
dimensions to Stereo::frame with Menu::draw. Keep the texture alive and
unchanged through the entire pair. The host owns the texture, context, and
GL state. On shared contexts the host must synchronize producer and consumer.
The menu is a flat plane two metres in front of the reference origin.
This path has no CPU texture staging or readback and does not render a world.

## Android runtime check 0.3

Install VoxyQuest-Runtime-Check.apk separately and choose Run check.
Remove only a previous diagnostic first because each build uses a temporary
signing key. The first run needs internet for the official 1.21.11 client
and 50 Java libraries. Four download workers verify each file against the
build manifest before installation. All files stay in this package's private
storage. The check does not read the launcher's accounts, mods or worlds.

On its own Android process and native thread the check starts OpenJDK 21,
draws a test quad using the client shaders and verifies both simulated views.
It calls the official version detector and Minecraft's Bootstrap.bootStrap,
then iterates the real block registry. The pinned vanilla build must return
1,166 blocks. Minecraft and TitleScreen are linked without initialization.
This is the common startup phase. It does not invoke Main.main, open a
game window, load a world or measure in-headset performance.

The ARM64 package and x86_64 emulator use pinned OpenJDK archives from
https://github.com/ZalithLauncher/ZalithLauncher2/tree/51ad6fb6981445d9af6f782fcb96cae70f48bc89/ZalithLauncher/src/main/assets/runtimes/jre-21
with the diagnostic's ARM64 pointer-tagging compatibility setting.
If the runtime exits, the UI reports the last native stage and available
Android or HotSpot exit details. Uninstalling the diagnostic removes its data.

### 0.4 Overworld preview

Choose Generate terrain. The embedded client runs its 1.21.11 vanilla
world preset and chunk generator on seed 12345. Sparse probes choose a
region, then getBaseColumn supplies the top non-air height and water flag
of every column in a 48 by 48 patch. No save is created. The viewer reads
the results from private storage and displays them on a GLES surface.
Drag to orbit and use the bottom buttons to zoom or close.

This is base noise terrain. Biome surfaces, features, entities, lighting
and gameplay are absent. The viewer assigns preview grass, sand, stone and
water materials using the verified installation at runtime. The desktop
title capture is a separate GitHub Actions artifact. It is never drawn in
place of live content on Android.

## Gameplay frame pacing

The Minecraft bridge workflow launches the official Java 1.21.11 demo in a
fresh temporary directory, opens Play Demo World and waits for both a level
and player without an active screen. The test records 12 seconds standing
and 15 seconds of forward input with jumping. It checks horizontal displacement
and compares the panel images at spawn and after movement.

The test Java agent instruments LWJGL's GLFW swap return in the disposable
desktop process. Each sampled swap draws the client's existing main color
texture onto a flat virtual panel in two 256×256 test targets. The native
probe reuses the shader, sampler and targets. Readbacks and screenshots
are outside the timed sections. The test assumes a fixed window and game
target during each timed section. This checks presentation of a monoscopic
image. It does not render separate world cameras.

The Minecraft-desktop-gameplay artifact includes PNGs, raw interval CSVs
in nanoseconds and a timing summary. Mesa runs on a shared CPU runner.
These measurements cannot predict headset performance. For real hardware,
the native OpenXR test records actual successful submission gaps. Each
two-second window reports p95 and p99 over up to 512 recent gaps, the full
window maximum and the number over 50 ms. A pause between sessions resets
the sample history. Only color is needed after each eye draw, so GLES can
discard the private depth and stencil data. No resolution or settings change
is involved. Submission times alone cannot establish compositor frame rate.

## Standalone Overworld VR explorer

The Android Java runtime workflow builds VoxyQuest-Overworld-VR.apk in
its own package, dev.voxyquest.explorer. It requires Wi-Fi on first launch.
Generate terrain once, then choose Enter VR. On subsequent launches the
app uses the private column cache. Left stick moves relative to the head.
Right stick moves vertically or snap turns by 30 degrees. The system
menu exits the activity. The app requests 120 Hz when supported and logs
submission intervals under VoxyStereo.

The embedded Java 21 process generates 48 × 48 columns of 384 cells using
Minecraft 1.21.11 and exits before the VR session. Only exposed faces
are meshed. The preview material palette comes from the verified client
at runtime. The asymmetric eye projections come from OpenXR. The APK
has no flat-screen fallback, account access or permissions to edit saves.
Its world is read-only. It does not run a live player, game ticks, entities,
the complete biome and lighting passes, or the desktop test agent.

CI exercises the generated volume through the multiview pipeline with
a test texture, synthetic poses and stick samples. Hardware acceptance
still requires checking both eyes, movement, focus recovery, comfort
and sustained frame timing on a Quest. Preserve the existing launcher
until the full on-device client and these checks are working.
