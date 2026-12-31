# Notes for working on Foldo

- Commits are by blackshadowde only, in English, without any tool or AI credits.
- Builds are started by the owner or when he asks for one: `gh workflow run build.yml --ref main -f type=release`. `check` draws every screen onto the branch `screens`; look at them after changing one.
- Changelogs describe what is there, without comparing with other apps. No words from seafaring in the app.
- Look: glass over a wall made from a photo, small folder icons, thin straight progress bars, a thin ring when something is made small, and the melting shape while something is looked for. No wavy bars.
- `engine/obsidra-core` is a copy of Obsidra's core at commit 53491af. Changes in it are small and marked with "Foldo:". Android ends an app that makes a system call it doesn't allow (`copy_file_range`, `ioprio_set`).
- Everything in the engine goes through `Native.call(id, name, json)`. Long work has a number, by which the app asks how far it is.
- The trash is Foldo's own (`.Foldo/Trash` on each drive), because the one of the engine is that of Linux desktops.
- Next: sending to devices nearby with the engine of Closeby, built in.
