<p align="center"><img src="docs/icon.svg" width="120" alt=""></p>
<h1 align="center">PSNova Recomp for Android (arm64)</h1>
<p align="center">Phantasy Star Nova as a native Android app. Bring your own copy of the game.</p>

PSNova Recomp is a static recompilation of Phantasy Star Nova (PCSG00351) for Android. The app reads the game from your own dump, turns its code into a program for your device, and runs it. It is made for one game only.

**This is a free, unofficial fan project.** It has no game files, no firmware and no keys for your games inside. It is not linked to SEGA or Sony. You need your own copy of the game.

**Status:** the game runs and is being tested on one device, an Odin 2 Portal. You can download the APK from the [Releases page](https://github.com/stiben7/PSNova-Android-Recomp/releases/latest). It needs a 64 bit ARM (arm64) Android device. You can also build it yourself with the steps below.

## What you get

* 30, 60 and 120 fps. 30 is the original. 60 runs at the right speed. 120 is experimental.
* Internal resolution from x1 (960 x 544) up.
* Screen shape for 4:3, 3:2 and 16:10 screens, or Auto to match your device. The sides are trimmed and the HUD moves in, so nothing is stretched.
* Shadow filter, anti aliasing, anisotropic filtering, sharpening and bloom.
* A floating blue settings menu that opens over the game.
* A settings cog that you can move, resize, restyle, lock or turn off. Start + Select always opens the menu.
* Native touch with low delay. The game gets your finger as soon as Android does.
* Button mapping for every Vita button. You can also swap A and B in the app's menus only.
* On screen controls for phones. They hide by themselves when the device has a controller.
* A picture of the scene for each save, shown in the save list.
* Save backup, restore, import and export.
* Custom GPU drivers for Adreno.

## What you need

* An arm64 device with Android 13 or newer and Vulkan. A Snapdragon 8 Gen 2 is a good target.
* About 6.5 GB of free storage for the setup. With an SD card, the game files (about 3.5 GB) go there and the setup needs about 2.5 GB of internal storage.
* Your own decrypted dump of Phantasy Star Nova, title PCSG00351, version 1.05. It must have `eboot.bin` and `sce_sys/param.sfo`. The `eboot.bin` must be decrypted, or a decrypted copy must sit next to it as `eboot.bin.elf`.
* An `eboot.bin` without fps or camera patches. The app has its own.

## Install and first run

1. Download `psnova-recomp-android-arm64.apk` from the [Releases page](https://github.com/stiben7/PSNova-Android-Recomp/releases/latest) and install it. It needs a 64 bit ARM (arm64) Android device.
2. Open the app. Under **Your game**, choose the folder or ZIP of your dump. The app checks the title, the version and the encryption.
3. Under **PS Vita system files**, tap **Download**. The app gets firmware 3.74 from PlayStation's own server. You can also choose a `PSVUPDAT.PUP` that you have.
4. Tap **Set up game** and wait. This takes a while, but you only do it once. Keep the device charged.
5. Tap **Play**.

## In the game

| To do this | Do this |
|---|---|
| Open the settings | Start + Select, tap the cog, or swipe in from the right edge |
| Open the pause panel | Back button, or swipe in from the left edge |
| Move the cog | Drag it |
| Change the buttons | Settings, then Controls |

## Where a save can come from

Open **Saves** on the first screen. You can import a save ZIP made by this app or by Vita Native, or a save folder from Vita3K. Your current save is backed up first.

## Build it yourself

You need JDK 17, the Android SDK (platform 36, build tools 36.0.0), and the toolchain made by `engine/runtime/platform/android/setup-toolchain.sh`.

```bash
engine/build_android.sh <toolchain> <output>
```

```bash
python3 tools/build_apk.py --jdk <jdk> --platform <platform> --build-tools <build-tools> --engine <output>/split --runtime <runtime> --toolkit <toolkit>
```

`<toolkit>` is the Python and compiler that run on the device, packed by `tools/package_android_builder.py`. `<runtime>` holds the GPU driver loader and the licence texts. Both are the same parts that Vita Native uses.

## Credits

* [Vita Native](https://github.com/EyitoCODE/vita-native) by EyitoCODE. This app started from it.
* Project Nativ, the recompiler and runtime under both apps.
* [Vita3K](https://github.com/Vita3K/Vita3K), the reference for how the game should look and run.
* SDL, Dear ImGui, FFmpeg, Zig, Capstone, LibAtrac9, AdrenoTools and the others in [engine/THIRD_PARTY.md](engine/THIRD_PARTY.md).

This app was made with AI assisted coding.

## Licence

GNU General Public License version 2. See [LICENSE](LICENSE). Phantasy Star is a trademark of SEGA. PlayStation and PS Vita are trademarks of Sony Interactive Entertainment.
