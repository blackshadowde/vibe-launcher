<h1 align="center">Foldo</h1>
<p align="center">A file manager for Android phones and tablets.</p>

Colours come from your own pictures, panels are glass, and folders show what is in them. No ads, no account, and no access to the internet.

## What it does

- Browse the phone, SD cards and USB drives, or all photos, videos, music, documents, archives and apps at once
- Copy and move with progress, pause and a queue. It goes on while another app is open
- Look into zip, 7z, rar, tar and many other archives, take things out, and pack zip and 7z
- Search names, or words inside documents. `ext:pdf`, `size:>10mb` and `modified:<7d` narrow it down
- Find duplicates, large files and empty folders
- A trash that keeps things for 30 days
- A layout of its own for tablets

Needs Android 11 or newer, on a 64-bit device.

## Building

Actions, *Build Foldo*, *Run workflow*. `release` makes the app, `check` runs the tests and draws a picture of every screen, `engine` only builds and tests the engine. On a computer: JDK 17, Rust and the Android NDK, then `engine/build-android.sh` and `./gradlew :app:assembleRelease`.

| Folder | |
|---|---|
| `app` | The app, in Kotlin with Jetpack Compose |
| `engine/bridge` | What the app calls in the engine |
| `engine/obsidra-core` | The engine: copying, archives, search, duplicates |

## Licence

Foldo is free software under the [GNU General Public License, version 3 or later](LICENSE).

`engine/obsidra-core` comes from [Obsidra](https://github.com/maremon7415/obsidra) by maremon7415, version 0.3.1, under the [MIT licence](licenses/obsidra-MIT.txt), with small changes for Android that are marked with "Foldo:". The typeface is Google Sans Flex under the [SIL Open Font License](licenses/google-sans-flex-OFL.txt).
