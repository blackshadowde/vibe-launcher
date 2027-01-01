<h1 align="center">Foldo</h1>
<p align="center">A file manager for Android phones and tablets.</p>

Colours come from your own pictures, panels are glass, and folders show what is in them. No ads and no account. Nothing leaves your device unless you send it.

## What it does

**Browse.** Phone, SD cards and USB drives, or all photos, videos, music, documents, archives and apps at once. Tiles, a list, a compact list, and columns on tablets, in three sizes, grouped by date, type, size, letter or tag. Tabs, two folders side by side on tablets, everything below a folder in one list, and a filter by name.

**Change.** Copy and move with progress, pause and a queue, which goes on while another app is open. Rename many files at once and see the names before. Sort into folders, change dates, edit what music files say about themselves. Colour tags, stars and comments, a shelf to collect files on, checksums. Undo, redo and a list of what was done. A trash that keeps things for 30 days.

**Open.** Word, Excel, PowerPoint, LibreOffice, e-books, web pages, Markdown and notebooks. PDF with dark paper and two pages side by side, comics, letters and mailboxes, calendars, contacts, SQLite databases, JSON, YAML, TOML and XML as a tree, 3D models, fonts, colour palettes, Photoshop, GIMP, Krita and raw photos, app packages, torrents, certificates and programs. An editor for text and tables, and any file as its bytes.

**Photos, films and songs.** Cut, straighten, brighten and draw on a photo. Its colours, camera and place, a magnifier that picks colours, two photos beside each other, slide shows, and many photos converted at once. A player with subtitles, speed and single pictures, which saves a part without loss, only its sound, or as a GIF.

**Archives.** Zip, 7z, rar, tar and more than twenty other kinds open like folders. Pack zip, 7z and tar with a password or in parts, change what is in them, convert and test them.

**Send nearby.** Devices around show up by themselves, also without a common Wi-Fi. Tap one, carry the files onto it, or knock both together. Works with Closeby, Quick Share and LocalSend, and with any browser through a link and a QR code. A transfer that breaks off goes on where it was. Files are only taken after a yes, into a folder of your choice.

**Connect.** Windows shares, SFTP, FTP and WebDAV as folders.

**Find and tidy.** Names, or words inside documents, with filters such as `ext:pdf`, `size:>10mb` and `modified:<7d`. A map of what takes the room, duplicates, large files, empty folders, and two folders compared and brought in step.

Needs Android 11 or newer, on a 64-bit device.

## Good to know

- Tags, stars and comments are kept by the app, because Android's storage has no place for them. They move along with files that are moved in Foldo.
- A part of a film begins at the last whole picture before the chosen moment, because it isn't packed anew.
- The page for browsers and plain FTP aren't encrypted. Use them in networks you trust.
- Others can only send to this device while the page *Nearby* is open, unless you switch on receiving while Foldo is closed.
- Up to Android 12, the system asks for the location before devices nearby can be found. Foldo doesn't use it.
- Passwords of servers are locked with a key that stays in the phone.

## Building

Actions, *Build Foldo*, *Run workflow*. `release` makes the app, `check` runs the tests and draws a picture of every screen, `device` uses the app on a virtual phone, `engine` only builds and tests the engine. On a computer: JDK 17, Rust and the Android NDK, then `engine/build-android.sh` and `./gradlew :app:assembleRelease`.

| Folder | |
|---|---|
| `app` | The app, in Kotlin with Jetpack Compose |
| `engine/bridge` | What the app calls in the engine |
| `engine/obsidra-core` | The engine: files, archives, search, documents, sharing |
| `share` | Finding devices nearby and the transfer, the same as in Closeby |
| `scripts` | The trial on a virtual phone |

## Licence

Foldo is free software under the [GNU General Public License, version 3 or later](LICENSE).

`engine/obsidra-core` comes from [Obsidra](https://github.com/maremon7415/obsidra) by maremon7415, version 0.3.1, under the [MIT licence](licenses/obsidra-MIT.txt), with small changes for Android that are marked with "Foldo:". `share` comes from Closeby and in it from [Bada](https://github.com/kyujin-cho/Bada), copyright 2026 Bada contributors, under the GNU General Public License, version 3 or later, changed by blackshadowde since December 2026. The typeface is Google Sans Flex under the [SIL Open Font License](licenses/google-sans-flex-OFL.txt). The libraries of the app are listed in [licenses/app-libraries.md](licenses/app-libraries.md).
