<div align="center">

# VoxyQuest

**Minecraft: Java Edition on your Meta Quest. No PC needed.**

Play in a window or in full VR, with mods, modpacks and your own worlds.

[![Download](https://img.shields.io/badge/Download-VoxyQuest.apk-1fd760?style=for-the-badge&logo=android&logoColor=white)](https://github.com/austinslair/Minecraft-flat-screen-vr-launcher/releases/latest)

[What's new](https://github.com/austinslair/Minecraft-flat-screen-vr-launcher/releases/latest) · [Install](#install) · [Features](#features) · [Report a problem](https://github.com/austinslair/Minecraft-flat-screen-vr-launcher/issues)

<img src="docs/library.webp" alt="The VoxyQuest library with a Minecraft instance ready to play" width="820">

</div>

## Features

- **Window or VR.** Pick one before you press Play. VR uses [Vivecraft](https://www.vivecraft.org/), which is set up for you.
- **17 Minecraft versions,** from 1.18.2 to 26.4.1, each with Fabric. 26.4.1 plays in a window until Vivecraft supports it.
- **Mods, modpacks and resource packs** from Modrinth, inside the launcher. Update all mods with one tap.
- **Straight into your world.** Continue the last one from the launcher, back it up or copy a whole instance.
- **Servers, screenshots and resource packs** are managed from the launcher too. After a crash it tells you which mod likely did it.
- **Bring your own.** Import worlds, `.mrpack` files, and Prism or MultiMC instances.
- **Its own renderer.** Voxy GLES draws Java Edition directly on the headset's graphics chip.
- **Your look.** 12 themes, or mix your own color.
- **Mouse, keyboard and voice chat** support.

<table>
<tr>
<td width="50%"><img src="docs/discover.webp" alt="Browsing mods"><br><div align="center"><b>Find mods</b></div></td>
<td width="50%"><img src="docs/customize.webp" alt="Choosing a theme and color"><br><div align="center"><b>Change the look</b></div></td>
</tr>
<tr>
<td><img src="docs/window.webp" alt="Minecraft in a window"><br><div align="center"><b>Play in a window</b></div></td>
<td><img src="docs/vr.webp" alt="Minecraft in VR, one picture for each eye"><br><div align="center"><b>Play in VR</b> (both eyes shown)</div></td>
</tr>
</table>

## Install

1. Open the **[newest release](https://github.com/austinslair/Minecraft-flat-screen-vr-launcher/releases/latest)** and download the **VoxyQuest** `.apk` under **Assets**.
2. Install it on your Quest, for example with [SideQuest](https://sidequestvr.com/).
3. Open VoxyQuest and sign in with the Microsoft account that owns Minecraft: Java Edition. No account? Try **Play demo**.
4. Choose **Window** or **VR** and press **Play**. The first start downloads the game, so it takes longer.

To update, install the new APK over the old one. Your worlds and sign-in stay.

> [!NOTE]
> The older `v0.1.0-alpha` builds are a separate app. This one installs beside them and does not copy their worlds or accounts. Removing an app also removes its worlds, so save them first.

## Good to know

- VoxyQuest is an **alpha**. It is mostly tested on a Quest 3S, and you may run into bugs.
- Mods are for one mod loader. Every version here has **Fabric**. Minecraft 1.18.2 to 1.21.5 also have **Forge**, and from 1.20.1 on **NeoForge**: pick one with the buttons above an instance's mods. Each loader keeps mods of its own, and the worlds stay. A world with blocks from a mod needs that mod wherever you open it.
- Iris shaders and, from Minecraft 1.21.8 on, the Physics Mod do not work here.
- **Sodium** rests on 1.21.8 and newer, because Voxy GLES draws the world faster. You can switch in the instance's mod list, except on 26.1.2 and newer, where Sodium and mods that need it always rest for now.
- For more FPS in a window, turn VSync off and raise Max Framerate in Minecraft's video settings. VR follows the headset's refresh rate.
- Found a problem? Use **Settings > Export log** right after playing and attach the file to an [issue](https://github.com/austinslair/Minecraft-flat-screen-vr-launcher/issues).

<details>
<summary><b>Build it yourself</b></summary>

<br>

Run the **VoxyQuest Alpha** workflow. The `VoxyQuest-Alpha` artifact is the Quest APK, and an x86 emulator tests the launcher and the game.

- `launcher/` holds the Android launcher.
- `renderer/` holds the Java runtimes, mod loader adapters, graphics backend, OpenXR session and build scripts.

No Minecraft client JAR is included. Game files are downloaded from their own providers on first launch.

**Signing.** Set the repository secrets `VQ_KEYSTORE_B64` (a keystore with one key) and `VQ_STORE_PASSWORD` (the password of the key and the store). Every build must use the same key to update an installed copy. Without them the workflow uses a temporary test key. Keep signing keys out of source control.

**Sign-in.** Microsoft device authorization uses the project's public client registration. A different one must support personal accounts and device authorization, and be approved for Minecraft services. The app encrypts the refresh token with Android Keystore and passes the short-lived game token to the private game process.

The app installs as `dev.voxyquest.voxygles`.

</details>

---

<sub>Unofficial project, not approved by or associated with Mojang or Microsoft. Minecraft belongs to Mojang and Microsoft. Licenses of the included components are in the APK under <code>assets/voxyclient/licenses</code>.</sub>
