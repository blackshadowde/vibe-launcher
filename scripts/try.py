#!/usr/bin/env python3
# Copyright 2027 blackshadowde
# SPDX-License-Identifier: GPL-3.0-or-later
"""Uses the app on a virtual phone like a person would, and takes pictures. The files are checked afterwards."""
import glob, os, re, subprocess, sys, time, zipfile

APP = "com.blackshadowde.foldo"
ROOT = "/sdcard"
os.makedirs("seen", exist_ok=True)
wrong = []


def adb(*args, check=False):
    return subprocess.run(["adb", *args], capture_output=True, text=True, check=check, timeout=120).stdout


def sh(line):
    return adb("shell", line)


def nodes():
    for _ in range(4):
        sh("uiautomator dump /data/local/tmp/ui.xml")
        text = sh("cat /data/local/tmp/ui.xml")
        if "<node" in text:
            return re.findall(r'<node [^>]*?text="([^"]*)"[^>]*?content-desc="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', text)
        time.sleep(1)
    return []


def find(word, exact=True):
    for text, desc, *box in nodes():
        if word in (text, desc) or (not exact and (word in text or word in desc)):
            a, b, c, d = map(int, box)
            return (a + c) // 2, (b + d) // 2


def tap(word, long=False, exact=True, up=0):
    for _ in range(6):
        at = find(word, exact)
        if at:
            x, y = at[0], at[1] - up
            sh(f"input swipe {x} {y} {x} {y} 900" if long else f"input tap {x} {y}")
            time.sleep(1.8)
            return True
        time.sleep(1.5)
    wrong.append(f"'{word}' isn't on the screen")
    shot("missing-" + re.sub(r"\W", "", word))
    return False


def shot(name):
    with open(f"seen/{name}.png", "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)


def there(path, yes=True):
    ok = ("yes" in sh(f"[ -e '{path}' ] && echo yes")) == yes
    if not ok:
        wrong.append(f"{path} {'is missing' if yes else 'is still there'}")
    return ok


def back():
    sh("input keyevent BACK")
    time.sleep(1.5)


# ---- files to work with
for f in glob.glob("app/src/test/resources/photos/*.jpg"):
    sh(f"mkdir -p '{ROOT}/Pictures/Mountain trip'")
    adb("push", f, f"{ROOT}/Pictures/Mountain trip/")
adb("push", "app/src/test/resources/photos/dusk.jpg", f"{ROOT}/Download/copy of dusk.jpg")
with zipfile.ZipFile("/tmp/Letters.zip", "w", zipfile.ZIP_DEFLATED) as z:
    z.writestr("Letters/first.txt", "Dear friend, the invoice is enclosed.")
    z.writestr("Letters/deep/second.txt", "More words")
adb("push", "/tmp/Letters.zip", f"{ROOT}/Download/")
sh(f"mkdir -p {ROOT}/Documents/Bills; echo 'The invoice for March' > {ROOT}/Documents/Bills/march.txt")
sh(f"dd if=/dev/urandom of={ROOT}/Movies/large.bin bs=1048576 count=300 2>/dev/null")
sh(f"am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://{ROOT}/Pictures; content call --uri content://media --method scan_volume --arg external_primary")

print(adb("install", "-r", sys.argv[1]))
adb("logcat", "-c")
sh(f"am start -W -n {APP}/.MainActivity")
time.sleep(3)
shot("01-welcome")
sh(f"appops set --uid {APP} MANAGE_EXTERNAL_STORAGE allow; pm grant {APP} android.permission.POST_NOTIFICATIONS")
sh(f"am force-stop {APP}; am start -W -n {APP}/.MainActivity")
time.sleep(6)
shot("02-home")

# ---- a folder, a photo
tap("Pictures")
tap("Mountain trip")
time.sleep(2)
shot("03-folder")
w, h = map(int, re.search(r"(\d+)x(\d+)", sh("wm size")).groups())
sh(f"input tap {w // 2} {int(h * .55)}")
time.sleep(3)
shot("04-photo")
back()

# ---- choosing and copying
sh(f"input swipe {w // 6} {int(h * .5)} {w // 6} {int(h * .5)} 900")
time.sleep(1.5)
shot("05-chosen")
nodes()
open("seen/ui.xml", "w").write(sh("cat /data/local/tmp/ui.xml"))
sh(f"input tap {int(w * .115)} {int(h * .895)}")
time.sleep(2)
shot("06a-after-copy")
back(), back()
shot("06-held")
tap("Documents")
tap("Put here")
time.sleep(2)
shot("07-copied")
print(sh(f"ls -R {ROOT}/Documents"))
if "jpg" not in sh(f"ls {ROOT}/Documents"):
    wrong.append("The photo wasn't copied")
back()

# ---- the archive
tap("Download")
shot("08-download")
tap("Letters.zip", up=60)
time.sleep(1)
shot("09-archive")
tap("Extract all")
time.sleep(3)
shot("10-extracted")
there(f"{ROOT}/Download/Letters/deep/second.txt")
back(), back()

# ---- searching inside files
tap("Search")
tap("Inside files")
sh(f"input tap {w // 2} {int(h * .1)}")
time.sleep(1)
sh("input text invoice")
time.sleep(5)
shot("11-search")
if not find("march.txt"):
    wrong.append("The search inside files didn't find march.txt")
if "mInputShown=true" in sh("dumpsys input_method"):
    back()

# ---- cleaning up
tap("Clean up")
time.sleep(14)
shot("12-clean")
tap("Duplicates")
shot("13-duplicates")
back()

# ---- moving something large, with its progress
tap("Home")
tap("Movies")
tap("large.bin", long=True, up=60)
tap("Trash")
time.sleep(2)
shot("14-trash")
there(f"{ROOT}/Movies/large.bin", yes=False)

crash = adb("logcat", "-d", "-b", "crash")
log = adb("logcat", "-d")
open("seen/log.txt", "w").write(crash + "\n----\n" + "\n".join(l for l in log.splitlines() if "foldo" in l.lower() or "AndroidRuntime" in l or "DEBUG" in l)[-60000:])
if APP in crash:
    wrong.append("It crashed:\n" + crash[:3000])
print("\n".join(["WRONG " + w for w in wrong]) or "ALL GOOD")
sys.exit(bool(wrong))
