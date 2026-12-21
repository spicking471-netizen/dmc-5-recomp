# Native Android ports (Re:3 Recom runtime)

Osiris can run a game as a **native Android port**, with no Wine or Box64: the Win64 runtime, the Cranelift ARM64 JIT and
DXVK-Native come from the Re:3 Recom project (vendored in `app/src/main/cpp/re3`, see `LICENSE-Re3-Recom` and
`THIRD_PARTY_NOTICES.md` there). The first port is Resident Evil 3 (DirectX 11, non-RT). You supply your own copy.

Open **Add a game → Native Android games**.

## Where the files go (the layout of Re:3 Recom)

| What | Path |
| --- | --- |
| Game data, imported from a `.zip` | `Android/data/com.osiris.emu/files/native/<id>/game` (the volume with the most free space; SD cards included) |
| Runtime files, JIT cache, logs | `Android/data/com.osiris.emu/files/native/<id>/user` |
| Saves | `Android/media/com.osiris.emu/saves/<id>` (+ `.nomedia` in `Android/media/com.osiris.emu`) |
| Saves when there is no media directory | `Android/data/com.osiris.emu/files/native/<id>/user/steam_saves` |

For Resident Evil 3 `<id>` is `re3`. The saves live in `Android/media`, so a file manager reaches them and clearing Osiris's
data does not delete them. Removing the game in the app deletes only the `game` folder.

The zip may hold the game at its top or inside one folder; the folder holding `re3.exe` is taken as the root and
`re_chunk_000.pak` must be beside it. Redistributables (`_CommonRedist`, `DirectX`, `redist`) are skipped. Files already
unpacked at the right size are kept, so a cancelled import carries on where it stopped. Nothing is written outside the game's folder.

## Any PC game (not only Resident Evil 3)

*Add a game → Native Android games → Any PC game → Import a game from zip* takes the zip of any PC game:

| What | Path |
| --- | --- |
| Game files | `Android/data/com.osiris.emu/files/games/<zip name>` (volume with the most free space is not chosen here: the primary volume and SD cards are scanned, the import goes to the one with most room) |
| Saves and save backups | `Android/media/com.osiris.emu/saves/...` |

If everything in the zip is inside one folder, that folder is the root. After the import, **Add to the library** opens the
folder in Osiris's usual *Add a game* browser; pick the exe and the game runs through Wine like any other. Osiris's own save
backups (Wine games) now put their second copy in `Android/media/com.osiris.emu/saves/backups` by default, which needs no
storage permission (a folder chosen by the player still wins). Resident Evil 3 additionally has the native runtime below.

## Code map

- `com.osiris.emu.nativeport.NativePort`: a port's profile and its paths (the one place that knows the layout above).
- `NativePortImporter`: reads a zip/ZIP64 in place through its file descriptor and unpacks it.
- `NativePortActivity`: the SDL3 activity (process `:native`); sets `W64_SAVEDIR` to the saves folder and the other `W64_*` / `RE2_*` variables.
- `PadView`, `HudOverlay`, `Glyph`, `PlayStats`: touch pad, HUD and play-time bookkeeping from Re:3 Recom.
- `org.libsdl.app.*`: SDL3's Java side (needed by name for SDL's JNI).
- `ui/NativePortsScreen.kt`: the screen. `Screen.NativePorts` is its address.
- `app/src/main/cpp/re3`: the native runtime. Its `CMakeLists.txt` builds `libre3main.so` and is skipped (with a message)
  when the pieces below are missing, so Osiris still builds without them.

## Building the runtime in

```sh
cd app/src/main/cpp/re3
sh tools/fetch_deps.sh                 # third_party/: SDL3 3.2.12, libadrenotools, Turnip, stb_vorbis
sh tools/build_dxvk.sh android         # build/dxvk-src (prepared DXVK-native 1.9.2b); needs python3, glslang
(cd jit && cargo build --release --target aarch64-linux-android)   # jit/target/.../libre2jit.a
cp third_party/turnip/libvulkan_turnip.so ../../jniLibs/arm64-v8a/ # optional bundled Turnip driver
```

Then build Osiris as usual. Without these the app still builds; the screen says the runtime is not in the build, and the
import still works.

## Known limits

- This change was written without an Android SDK, Kotlin compiler or NDK available, so it has **not been compiled or run**. Expect to fix small build errors on the first build.
- The runtime was built for `minSdk 29` in Re:3 Recom; Osiris's `minSdk` is 28. The screen disables Play below Android 10, and the native build may need `ANDROID_PLATFORM` 29 for that module if the linker complains.
- `libadrenotools`: the runtime reuses Osiris's own `adrenotools` target when there is one, otherwise `third_party/libadrenotools`. The two must expose `adrenotools/driver.h`.
- Android 11+ hides `Android/data` from file managers; the game files can still be placed by the import. `Android/media` stays reachable.
- Steam save import (SteamID tie of RE Engine saves) from Re:3 Recom's launcher is not in this screen; `W64_STEAMID` is read from the `steam_id64` preference when set.
