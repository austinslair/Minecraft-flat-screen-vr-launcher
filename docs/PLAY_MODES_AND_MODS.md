# Play modes, installations, and mods

In Manage, select a Minecraft version, loader, loader build and instance name, then Install.

For an existing instance, select its tile under Manage, choose a build below the list and
press **Apply build**. Auto checks the official catalog at launch once a day after a
successful check. Existing instances default to Auto. A numbered selection pins that
loader. NeoForge also offers the exact build packaged with this APK. Neither mode changes
Minecraft versions or switches between Fabric and NeoForge. Fabric shows numbered builds
from 0.14 onward. Auto uses the stable flag. NeoForge Auto excludes beta releases.

Loader updates reuse the existing instance and its mods. A new loader can be incompatible
with a mod. If this happens, pin the previous build under Manage. An unavailable catalog or
failed automatic download leaves the saved loader selection intact. Installation needs
internet. A NeoForge build must match the bundled Minecraft line and support the launcher’s
bootstrap format. The installer checksum and profile are checked before use.
The catalog contains the Minecraft versions with bundled Vivecraft/runtime mod entries;
it is not an unrestricted list of every Minecraft release. Downloads run off the UI thread.
Use Repair / resume selected to rerun installation for an existing instance with the same
version. Use a separate instance for a different Minecraft version.

Fabric instances go up to Minecraft 1.21.11, using the Quest OpenXR Vivecraft builds that
QuestCraft publishes for 1.21.8, 1.21.10 and 1.21.11. NeoForge instances go up to 1.21.8. CI
builds that Vivecraft from the fork's `OpenXR-1.21.8` branch, whose NeoForge support is not
otherwise released, and bundles the newest NeoForge 21.8 release. NeoForge 21.9 and later no
longer start through ModLauncher, which the launcher's NeoForge support relies on. Minecraft
26.x has no Quest Vivecraft build yet. None of the new versions have been tested on a headset.

Like QuestCraft, the APK no longer carries game files it can fetch. Each NeoForge version
used to ship a processed Minecraft client and NeoForge's patched client, about 50 MB per
version. Now the APK keeps only each version's NeoForge profile and Vivecraft build. Installing
or repairing a NeoForge instance runs NeoForge's official installer on the headset, in a
separate background process. It downloads Minecraft and NeoForge and prepares them, which
takes a few minutes and needs internet. This happens once per NeoForge version, and existing
installs keep the files they already have. The installer's log is in the `neoforge-installers`
folder next to the instances. CI also strips leftover debug symbols from the bundled native
libraries.

Instances can be selected, renamed, removed with confirmation, or repaired. The play mode
selector chooses Virtual reality or Flatscreen for the next launch. Home's Quick Info and
Play tooltip reflect that choice. Sign in and finish installing before pressing Play.
Each instance remembers its play mode. For VR, the launcher shows live output in a panel
until Vivecraft asks for the immersive Android activity. The handoff can still take time
before the first eye frame. Startup no longer applies the performance-defaults migration
to graphics or simulation preferences. Previous changes are not reversed.

## Switching from flat screen to VR

Launch a Vivecraft instance in Flat screen. At the title screen, use Vivecraft's VR toggle.
In a world, open the pause menu to release the pointer, then select **VR On** in the
upper right. The shortcut is available on supported Quest Vivecraft builds. A server can
disallow live switching. In that case, return to the title screen before enabling VR.
The headset still needs time to initialize tracking and the eye buffers.

The switch keeps the same JVM and world. It does not change the launch preference for
next time. To return to flat screen, save and exit, then launch in Flat screen again.

The library searches instance names, Minecraft versions, loaders and builds locally.
Use Add favorite to pin an instance to the Favorites filter. Recent orders entries by
the time the launcher accepted each launch request.

In Mods, select Add mod JAR, choose a Fabric JAR with Android's file picker, then refresh
when you return. Import validates archive metadata, limits file/metadata size, rejects
existing filenames and duplicate mod IDs, and leaves managed files untouched. Use mods
for the selected Minecraft version and install their dependencies. The importer refuses
writes during installs or gameplay. Mod removal and enable/disable controls are not
available yet.

The Android launcher also searches Modrinth for mods filtered to the selected instance's
loader and Minecraft version. Results only include mods that have a build for both, because
Modrinth's filters match a mod's versions separately. Choose a result and Install selected. The
bridge selects a compatible version, resolves required Modrinth dependencies, checks SHA-512
hashes and mod metadata, and refuses to overwrite installed files.

A dependency pinned to a build for another Minecraft version is replaced by the newest
compatible build of the same mod. A dependency that has no build for the instance, or is
hosted outside Modrinth, no longer stops the install. The result message lists it, and
dependencies already in the mods folder are left out of that list. Unusual characters in
filenames are replaced. NeoForge library JARs that have no `neoforge.mods.toml` are accepted. Search and downloads
run off the UI thread. Network access is required; desktop previews cannot download
mods. Local JAR imports still require you to provide dependencies separately.

Validation required on a headset: install a catalog version, interrupt and resume a
transfer, rename the instance, import a compatible mod, sign in, and launch each mode.
Confirm VR tracking, flat mouse capture/release, keyboard movement, sound, and return to
launcher. Headless UI tests cannot verify these device behaviors.

## Performance defaults

Each launch sets vsync on for Flatscreen, which stops Android from rendering frames it
throws away, and off for VR, where OpenXR paces frames. The first launch of an instance
after this update also turns off GL debug output, moves nearby chunk rebuilds off the render
thread, fixes an out-of-range simulation distance, and switches the VR menu world to the
panorama. A later update turns off Vivecraft's desktop mirror, which nobody sees on a
headset. The mirror still cost a full-window copy every frame, and a whole extra world render
in its first- and third-person modes. The same update lowers the simulation distance to 8
if it was higher. Java gets only 3 CPU threads on the Quest, and they are shared by rendering,
the built-in server and chunk building. Render distance is not changed. New instances get
these defaults on their second launch, once Minecraft has written its settings.

For chunk loading, a later update gives Sodium two chunk-building threads instead of the one
it picks for three CPU threads. They run below the render thread's priority, so frames still
come first. The same update lowers biome blending to 3x3 if it was higher, because blending
runs for every vertex while chunks are built. A thread count you set in Sodium's own settings
is kept. Later
changes you make in-game are kept. Repair no longer overwrites
`options.txt`, mod configs or the server list. The JVM now honors thread priorities, and
Minecraft's render thread starts with display priority.

## Renderer

Settings → Renderer chooses the OpenGL translation layer for VR and Flatscreen launches.
The default is MobileGlues (`flat_screen/renderer/`, built by CI as `libmobileglues.so`).
It keeps translated shaders in a persistent cache under the app's private `mobileglues/`
directory, which you can tune in `config.json` there. It also enables the TGS Quest
upload patches, which reduce the stalls heavy mod packs cause while streaming chunks and
textures. In VR, the OpenXR runtime's swapchain textures reach MobileGlues as names it did
not create. It passes them straight to the driver and starts tracking them on first use.
LightThinWrapper, the renderer VoxyQuest used before, is still available. Switch to it if a
mod renders incorrectly or VR fails to start. The launch log records which renderer ran.
MobileGlues has not yet been measured on a headset.

## Frame rate

Minecraft's frame cap defaults to Unlimited. Existing instances get this once, and a cap
you set yourself afterwards is kept. Frames are still paced to the display:
- **VR:** Vivecraft asks the headset for its highest refresh rate (120 Hz on Quest 3).
  If the request fails, VR keeps the headset's default instead of failing to start.
  Instances patched by earlier builds are restored from `voxyquest-backups` and patched again.
- **Flatscreen:** the game window asks Android for the display's fastest mode, and vsync
  follows it. The launch log records the rate you got.

In VR, Vivecraft never told Horizon OS how much performance it needs, so the headset ran
Minecraft at the clocks it picks for an app that states nothing. The launcher now adds a small
class to Vivecraft. It enables the OpenXR `XR_EXT_performance_settings` extension and asks
for sustained high CPU and GPU levels once the VR session starts. The headset may run warmer
and use more battery. The launch log line `VoxyQuest: requested sustained high CPU ... and
GPU ... levels` shows the result codes, where 0 means accepted. If the runtime refuses, or a
Vivecraft build looks different, VR starts exactly as before.

The JVM heap can now grow to 3 GiB, but never past half of the memory free at launch.
Higher render distances need that headroom, and a full heap costs frames in collector work.
Whether a given mod pack and render distance reach 100 fps still depends on the headset,
the mods and the world. Minecraft's F3 screen shows the frame rate you actually get.

## Loading time

- **No bytecode verification** for game and mod classes, which a modded game loads by the
  tens of thousands.
- **MobileGlues shader cache:** the first launch translates every shader. Later launches
  reuse the cache.

Any of these flags that an older Java runtime does not recognise is ignored. Class Data
Sharing would help too, but the bundled Java 22 runtime ships without the base archive it needs.
The launch log timestamps each stage, so Settings → Export log shows where the time goes.

## Desktop mirror

VR launches turn Vivecraft's desktop mirror off, since the Quest has no desktop to show it on.
Vivecraft still drew to the whole window-sized target (2960x1440 on Quest 3) every frame: older
builds post a "Mirror is OFF" notice that clears it and draws text into it, and the builds for
1.21.8 and later post a translated notice or clear it to black. That used memory bandwidth the eye
images need on every frame. VR launches remove the notice and the clear in the mirror-off branch,
on Fabric and NeoForge alike; the other mirror modes are unchanged.

## Lens-hidden area

The Quest's lenses hide the corners of each eye image, but Vivecraft's OpenXR renderer never
asked the headset for that area, so Minecraft shaded every pixel of both eyes. VR launches now
enable `XR_KHR_visibility_mask`, read the hidden-area mesh for each eye and give it to
Vivecraft, which masks it before the world is drawn so those pixels are never shaded. Nothing
visible changes. The launch log reports the share of each eye that is skipped
(`VoxyQuest: skipping the lens-hidden area, …`). A mesh that is missing, covers the centre of
the view or more than 35% of it is ignored, and the full image is drawn as before.

## Vivecraft with Sodium

Vivecraft draws the VR arms by copying parts of the player skin between model faces. It only
knows older Sodium model layouts, so with Sodium 0.8 the arms showed the wrong part of the skin
(the log said "VR hands will probably look wrong"). VR launches add a small class to
Vivecraft.jar that copies the faces in Sodium 0.8's layout; with any other Sodium, or without
Sodium, Vivecraft's own code runs as before. The untouched JAR is kept in `voxyquest-backups`.

## Mod checks

Before each launch the launcher reads the enabled mods the way the loader will, including mods
bundled inside other mods. On the Quest a loader that finds a problem cannot show its error
window, so these are fixed first:

- Two copies of the same mod: the older file is renamed to `.jar.disabled` (the launcher's
  Vivecraft is always the copy kept). It shows as disabled on the Mods page.
- Required mods that are missing are downloaded from Modrinth: the dependencies Modrinth lists
  for the installed files first, then a project whose slug matches the missing mod ID. A
  download that turns out not to provide a missing mod is removed again.
- Anything that cannot be fixed is written to the launch log as
  `missing required mods: <id> (needed by <file>)`.

The check is skipped while the mods folder is unchanged since the last clean check. Mods added
with "Add mod" get the same dependency download right away. Installing a mod from Modrinth search
that is already installed updates it, keeping the old file in
`voxyquest-backups/replaced-mods`. Server-only mods are refused, since they do nothing in the game.

## Modpacks

Modrinth modpacks install as a new instance that uses the pack's Minecraft version and loader
(Fabric or NeoForge on a version the launcher supports). There are two ways in, both on the Mods
page:

- Search for the pack by name in the Modrinth search; packs show "(Modpack)" after their title.
  Search lists packs made for the selected instance's version and loader.
- Use "Add mod" and pick a downloaded `.mrpack` file.

Every pack gets the launcher's Quest Vivecraft. A pack without Vivecraft has it added; a pack
that ships Vivecraft has that copy (a desktop build, which cannot start on the Quest) replaced.
Mods the launcher already installs keep the launcher's copy. Files the pack marks as not for
clients are skipped, and every download is checked against the pack's hashes. CurseForge packs
are not supported; download their Modrinth version instead.

## NeoForge versions

NeoForge 1.21.1 instances run NeoForge 21.1.228, which Create 6's Sable dependency requires.
An instance installed with an older bundled NeoForge is moved to the bundled build the next
time you press Play. That launch downloads the new NeoForge libraries, so it needs network
access and takes longer. Worlds, mods and configs are kept.

If a NeoForge install fails, the message names the step and the actual error (for example a
host that could not be reached), and the launcher log (Settings, export log) holds the full error
plus the end of NeoForge's installer log.

## Mods with native libraries

Some mods ship native code built only for desktop computers. The Quest cannot load it, so
the launcher carries Android builds for these mods:

- **Distance Horizons (Fabric and NeoForge):** DH compresses its LOD data with zstd and
  stops the game at startup if the library does not load. The Android build is used
  automatically.
- **Sable, which Create 6 needs:** Sable unpacks its physics library into the game folder on
  shared storage and crashes when a world loads. Android does not allow loading native code
  from there. On launch, VoxyQuest patches Sable's loader to use the Android build. It keeps
  the original JAR in `voxyquest-backups`. Only Sable 2.0.5 is supported, because each Sable
  release changes the library's interface. The launch log says when another version is found.

Distance Horizons in VR has not been tested on a headset. It renders its LODs once per eye,
so expect a larger frame-rate cost than on a flat screen.

## Create Aeronautics in VR

Create Aeronautics' physics assembler lever, throttle lever and steering wheel move while
you hold use and move the mouse, and let go when you release the button. Vivecraft provides
neither, so in VR the assembler lever could not be pulled. On VR launches, VoxyQuest adds a
small class to Simulated, the library Aeronautics is built on, and calls it every tick.
Hold the trigger on the control and tilt the main-hand controller instead:
- **Levers:** tilt the controller up to pull the lever up.
- **Steering wheel:** turn the controller left or right.

The movement uses the same scale as mouse look, so about 40° of tilt pulls the assembler lever
all the way. Letting go of the trigger releases the control, which is when the assembler
builds the contraption. The original JAR is kept in `voxyquest-backups`. A Simulated release
whose code looks different is left unpatched, and the launch log says so.

## Updating the launcher

When the launcher starts it checks the latest GitHub release. If that release is newer than the
installed version (release `v0.1.0-alpha.N` is Android version code N), a dialog offers it. Update
downloads the APK and checks it against the release's SHA-256 file, the launcher's package name,
a higher version code and the installed signing key, then hands it to Android's installer, which
asks you to confirm. The first time, Android asks you to allow VoxyQuest to install apps. Later
skips that release for a day. Worlds, instances and settings are kept, as with any app update.
