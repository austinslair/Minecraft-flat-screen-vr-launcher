# VoxyQuest Alpha

Standalone Android launcher for Minecraft Java Edition on Quest. Voxy GLES renders desktop Minecraft and OpenXR stereo views with official Vivecraft 1.3.19 and Fabric Loader 0.18.1.

## Play

Choose Minecraft 1.21.11, 1.21.10, 1.21.8, 1.21.5, 1.21.4, 1.21.3, 1.21.1, 1.20.6, 1.20.4, 1.20.1, 1.19.4, 1.19.2 or 1.18.2. Each version has a separate game folder. Select desktop or VR, sign in with a Microsoft account that owns Java Edition, or play the separate demo. Use Back or Menu for VR controls and exit. Game files are downloaded from their respective providers on first launch.

Desktop FPS follows Minecraft's own video settings. With VSync on it matches the headset refresh rate. Turn VSync off and set Max Framerate to Unlimited to uncap it. VR always runs at the headset refresh rate. Settings > Export log includes VR frame timing and whether Meta Super Resolution is on.

This build installs as `dev.voxyquest.voxygles`. Older test builds (`dev.voxyquest.launcher`, `dev.voxyquest.fresh` and `dev.voxyquest.meadow`) stay installed beside it. It does not import their accounts, mods or worlds. Uninstalling clears an app's private data.

## Build

Run the VoxyQuest Alpha workflow. The ARM64 artifact is the Quest APK. An x86 emulator exercises demo startup and world entry. The native launcher lives in `launcher/`. The Java 21 runtime, Fabric adapter, graphics backend, OpenXR session and build scripts live in `renderer/`. No Minecraft client JAR is included.

Set repository secrets `VQ_KEYSTORE_B64` (single-key keystore) and `VQ_STORE_PASSWORD` (matching key and store password) before distributing updateable builds. Every build must use the same key to update an installed copy. Without these the workflow uses a temporary test key and the APK cannot update an installed copy. Keep signing keys outside source control.

Microsoft device authorization uses the project's public client registration. A different registration must support personal accounts and device authorization and be approved for Minecraft services. The app encrypts the refresh token with Android Keystore and passes the short-lived game token to the private game process.

Unofficial project. Minecraft belongs to Mojang and Microsoft. Native dependency notices are packaged under assets/voxyclient/licenses.
