#!/usr/bin/env python3
# Copyright 2027 blackshadowde
# SPDX-License-Identifier: GPL-3.0-or-later
"""Uses the app on a virtual phone like a person would, and takes pictures. The files are checked afterwards."""
import glob, html, os, re, subprocess, sys, time, zipfile

APP = "com.blackshadowde.foldo"
ROOT = "/sdcard"
os.makedirs("seen", exist_ok=True)
wrong = []


def adb(*args, check=False):
    return subprocess.run(["adb", *args], capture_output=True, text=True, check=check, timeout=120).stdout


def sh(line):
    return adb("shell", line)


phone = None


def nodes():
    """What is on the screen: words, description, and the corners."""
    global phone
    if phone is None:
        import uiautomator2

        phone = uiautomator2.connect()
        # Films never stand still, and nobody should wait for them.
        phone.jsonrpc.setConfigurator({"waitForIdleTimeout": 200})
    for _ in range(3):
        try:
            text = phone.dump_hierarchy()
        except Exception as e:
            print("dump", e)
            time.sleep(1)
            continue
        out = []
        for one in re.findall(r"<node [^>]*>", text):
            said = dict(re.findall(r' ([\w-]+)="([^"]*)"', one))
            g = lambda key: html.unescape(said.get(key, ""))
            box = re.findall(r"\d+", g("bounds"))
            if len(box) == 4 and (g("package") == APP or g("package") == "android"):
                out.append((g("text"), g("content-desc"), *box))
        return out
    return []


def find(word, exact=True, low=False):
    """The middle of something. With [low] the lowest one, for the bar at the bottom."""
    hits = []
    for text, desc, *box in nodes():
        if word in (text, desc) or (not exact and (word in text or word in desc)):
            a, b, c, d = map(int, box)
            if c > a and d > b:
                hits.append(((a + c) // 2, (b + d) // 2))
    return (max(hits, key=lambda p: p[1]) if low else hits[0]) if hits else None


def tap(word, long=False, exact=True, up=0, low=False):
    for _ in range(4):
        at = find(word, exact, low)
        if at:
            x, y = at[0], at[1] - up
            sh(f"input swipe {x} {y} {x} {y} 900" if long else f"input tap {x} {y}")
            time.sleep(1.5)
            return True
        time.sleep(1)
    wrong.append(f"'{word}' isn't on the screen (line {sys._getframe(1).f_lineno})")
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


def back(times=1):
    for _ in range(times):
        sh("input keyevent BACK")
        time.sleep(1.2)


def start():
    """The first page, whatever was open before."""
    sh(f"am force-stop {APP}; am start -W -n {APP}/.MainActivity")
    time.sleep(4)


def seek(word, long=False):
    """Scrolls down until it is there, then taps it."""
    for _ in range(9):
        at = find(word)
        # Not what lies under the bar.
        if at and at[1] < h * 0.84:
            sh(f"input swipe {at[0]} {at[1]} {at[0]} {at[1]} 900" if long else f"input tap {at[0]} {at[1]}")
            time.sleep(1.8)
            return True
        # Slowly, so that it stands still where the finger leaves it.
        sh(f"input swipe {w // 2} {int(h * .7)} {w // 2} {int(h * .36)} 900")
        time.sleep(1)
    return tap(word)


def say(words):
    sh("input text '" + words.replace(" ", "%s") + "'")
    time.sleep(0.8)


def crashed(where):
    text = adb("logcat", "-d", "-b", "crash")
    if APP in text:
        wrong.append(f"It crashed at {where}:\n" + text[:2500])
        adb("logcat", "-b", "crash", "-c")
        start()
        return True


def expect(word, where, exact=False):
    for _ in range(5):
        if find(word, exact):
            return True
        time.sleep(1.2)
    wrong.append(f"{where}: '{word}' isn't there")
    return False


def push(here, there):
    """A phone that has just started refuses now and then."""
    for _ in range(12):
        adb("push", here, there)
        if sh(f"stat -c %s '{there}'").strip() == str(os.path.getsize(here)):
            return
        time.sleep(3)
    sys.exit(f"{there} didn't arrive")


# ---- files to work with
for f in glob.glob("app/src/test/resources/photos/*.jpg"):
    sh(f"mkdir -p '{ROOT}/Pictures/Mountain trip'")
    push(f, f"{ROOT}/Pictures/Mountain trip/{os.path.basename(f)}")
push("app/src/test/resources/photos/dusk.jpg", f"{ROOT}/Download/copy of dusk.jpg")
with zipfile.ZipFile("/tmp/Letters.zip", "w", zipfile.ZIP_DEFLATED) as z:
    z.writestr("Letters/first.txt", "Dear friend, the invoice is enclosed.")
    z.writestr("Letters/deep/second.txt", "More words")
push("/tmp/Letters.zip", f"{ROOT}/Download/Letters.zip")
sh(f"mkdir -p {ROOT}/Documents/Bills; echo 'The invoice for March' > {ROOT}/Documents/Bills/march.txt")
sh(f"dd if=/dev/urandom of={ROOT}/Movies/large.bin bs=1048576 count=300 2>/dev/null")
if os.path.isdir("samples"):
    for name in sorted(os.listdir("samples")):
        sh(f"mkdir -p {ROOT}/Samples")
        push(f"samples/{name}", f"{ROOT}/Samples/{name}")
# Navigation by gestures, so that the whole screen belongs to the app.
sh("cmd overlay enable com.android.internal.systemui.navbar.gestural")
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
time.sleep(1)

# ---- choosing and copying
sh(f"input swipe {w // 6} {int(h * .5)} {w // 6} {int(h * .5)} 900")
time.sleep(1.5)
shot("05-chosen")
tap("Copy", low=True)
time.sleep(2)
shot("06a-after-copy")
back(), back()
shot("06-held")
tap("Documents", low=True)
tap("Put here")
time.sleep(2)
shot("07-copied")
print(sh(f"ls -R {ROOT}/Documents"))
if "jpg" not in sh(f"ls {ROOT}/Documents"):
    wrong.append("The photo wasn't copied")
start()

# ---- the archive
tap("Download")
shot("08-download")
seek("Letters.zip")
time.sleep(1)
shot("09-archive")
tap("Extract all")
time.sleep(3)
shot("10-extracted")
there(f"{ROOT}/Download/Letters/deep/second.txt")
start()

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

# ---- into the trash and back
start()
tap("Movies")
tap("large.bin", long=True, up=60)
tap("Trash")
time.sleep(2)
shot("14-trash")
there(f"{ROOT}/Movies/large.bin", yes=False)

tap("Undo")
time.sleep(2)
there(f"{ROOT}/Movies/large.bin")
crashed("the first part")

# ---- many names, undo, tags, sorting
start()
sh(f"mkdir -p {ROOT}/Work; for n in 1 2 3; do echo $n > {ROOT}/Work/file$n.txt; done")
start()
seek("Work")
tap("file1.txt", long=True, up=60)
tap("All")
tap("More", low=True)
shot("20-menu")
tap("Rename all")
tap("New name, for example Trip {nn}")
say("Day")
back()
tap("Number")
time.sleep(1)
shot("21-names")
tap("Rename 3")
time.sleep(2)
there(f"{ROOT}/Work/Day 02.txt")
shot("22-renamed")
tap("Undo")
time.sleep(2)
there(f"{ROOT}/Work/file2.txt")
tap("file1.txt", long=True, up=60)
tap("More", low=True)
tap("Tag and rate")
tap("Blue")
tap("4 stars")
shot("23-tag")
tap("Save")
shot("24-tagged")
tap("file2.txt", long=True, up=60)
tap("More", low=True)
tap("Pack")
shot("25-pack")
tap(".7z")
tap("Password, if you want one")
say("secret")
back()
tap("Pack", low=True)
time.sleep(3)
there(f"{ROOT}/Work/file2.7z")
tap("file2.7z", up=60)
time.sleep(1.5)
shot("26-password")
expect("Password for", "The packed file")
start()
seek("Work")
tap("Change the view")
shot("27-view")
tap("Compact list")
shot("28-compact")
tap("Change the view")
tap("Tiles")
tap("More")
tap("What takes the room")
time.sleep(2)
shot("29-room")
crashed("names, tags and packing")

# ---- every kind of file
KINDS = {
    "Plan.docx": "What to bring", "Budget.xlsx": "January", "Slides.pptx": "Ridge trip", "Lease.pdf": "Page 1 of 3", "Readme.md": "file manager", "Data.json": "sizes", "Main.kt": "Main.kt", "Table.csv": "ridge", "app.log": "something happened",
    "People.vcf": "Mira Holt", "Trip.ics": "First lift", "Letter.eml": "The hut", "Cube.stl": "12 triangles", "Colours.gpl": "Lake", "Round.ttf": "Designer", "Places.db": "Hut 1", "Book.epub": "It began to snow", "Paint.tga": "Paint.tga",
}
if os.path.isdir("samples"):
    start()
    seek("Samples")
    for name, words in KINDS.items():
        # Up again, because the files are found by going down.
        for _ in range(3):
            sh(f"input swipe {w // 2} {int(h * .35)} {w // 2} {int(h * .8)} 200")
        time.sleep(1.6)
        if not find("Samples"):
            start()
            seek("Samples")
        if not seek(name):
            continue
        time.sleep(2.5)
        shot("3-" + name)
        if crashed(name):
            seek("Samples")
            continue
        expect(words, name)
        back()
    # Changing a text
    start()
    seek("Samples")
    seek("Main.kt")
    tap("Change the text")
    sh(f"input tap {w // 2} {int(h * .3)}")
    say("x")
    shot("40-editing")
    back()
    tap("Save")
    time.sleep(1.5)
    print(sh(f"head -c 300 {ROOT}/Samples/Main.kt"))
    if "x" not in sh(f"cat {ROOT}/Samples/Main.kt"):
        wrong.append("The text wasn't saved")
    start()
    seek("Samples")
    seek("Comic.cbz")
    time.sleep(3)
    shot("41-comic")
    start()
    seek("Samples")
    seek("Film.mp4")
    time.sleep(4)
    shot("42-film")
    sh(f"input tap {w // 2} {int(h * .45)}")
    time.sleep(0.5)
    shot("43-film")
    start()
    seek("Samples")
    seek("Song.mp3")
    time.sleep(2.5)
    shot("44-song")
    expect("Long way up", "The song")
    tap("More")
    tap("Save all of it as")
    tap("Only its sound")
    time.sleep(3)
    crashed("films and songs")

# ---- parts of a film
if os.path.isdir("samples"):
    for way in ("As a film, without loss", "As a GIF"):
        start()
        seek("Samples")
        seek("Film.mp4")
        for _ in range(8):
            if find("Pause") or find("Play"):
                break
            sh(f"input tap {w // 2} {int(h * .45)}")
            time.sleep(0.6)
        tap("Pause") if find("Pause") else None
        tap("More")
        tap("Save all of it as")
        shot("45-parts")
        tap(way)
        time.sleep(6 if "film" in way else 40)
    print(sh(f"ls -la {ROOT}/Samples | grep Film"))
    made = sh(f"ls {ROOT}/Samples")
    for end in ("mp4", "gif"):
        if not re.search(r"Film 0.*\." + end, made):
            wrong.append(f"No {end} was made of the film")
    for name in re.findall(r"Film 0\S* ?\S*\.(?:mp4|gif)", made):
        adb("pull", f"{ROOT}/Samples/{name}", "/tmp/part" + name[-4:])
        print(name, subprocess.run(["ffprobe", "-v", "error", "-show_entries", "format=duration:stream=codec_name,width", "-of", "csv=p=0", "/tmp/part" + name[-4:]], capture_output=True, text=True).stdout)
    crashed("cutting")

# ---- a photo
start()
tap("Pictures")
tap("Mountain trip")
time.sleep(1.5)
sh(f"input tap {w // 2} {int(h * .55)}")
time.sleep(2.5)
tap("Edit")
time.sleep(2)
tap("Turn right")
tap("Light")
shot("50-edit")
tap("Save")
time.sleep(4)
if "edited" not in sh(f"ls '{ROOT}/Pictures/Mountain trip'"):
    wrong.append("The edited photo wasn't saved")
tap("More")
shot("51-photomenu")
tap("Details and colours")
time.sleep(3)
shot("52-colours")
expect("Copy the colours", "Details of a photo")
back()
tap("More")
tap("Pick a colour")
time.sleep(2)
sh(f"input swipe {int(w * .4)} {int(h * .5)} {int(w * .6)} {int(h * .55)} 700")
shot("53-pick")
back()
tap("More")
tap("Convert and resize")
shot("54-convert")
tap("WEBP")
tap("Convert", low=True)
time.sleep(4)
if ".webp" not in sh(f"ls '{ROOT}/Pictures/Mountain trip'"):
    wrong.append("The photo wasn't converted")
crashed("photos")

# ---- nearby
start()
seek("Work")
tap("file1.txt", long=True, up=60)
tap("More", low=True)
tap("Send nearby")
time.sleep(2)
shot("60-near")
if not find("Allow"):
    wrong.append("The page for devices nearby doesn't ask for its permissions")
for right in ("NEARBY_WIFI_DEVICES", "BLUETOOTH_SCAN", "BLUETOOTH_ADVERTISE", "BLUETOOTH_CONNECT"):
    sh(f"pm grant {APP} android.permission.{right}")
time.sleep(5)
shot("61-near-allowed")
if find("Allow"):
    wrong.append("The page still asks for permissions that it has")
tap("Name and settings", exact=False) if find("Name and settings", exact=False) else tap("Looking around as", exact=False)
shot("62-near-settings")
back()
tap("iPhone, computer and other apps")
tap("Page for any browser")
time.sleep(3)
shot("63-near-browser")
link = next((t for t, *_ in nodes() if t.startswith("http://")), None)
if link:
    host, port, token = re.match(r"http://([\d.]+):(\d+)/(\w+)/", link).groups()
    page = sh(f"printf 'GET /{token}/ HTTP/1.1\\r\\nHost: {host}:{port}\\r\\nConnection: close\\r\\n\\r\\n' | timeout 5 nc {host} {port}")
    print(page[:300])
    if "file1.txt" not in page:
        wrong.append("The page for browsers doesn't show the file")
else:
    wrong.append("There is no link for browsers")
back()

# A device outside sends something: a small program on the computer, through the port on which the app listens.
def ports():
    uid = re.search(r"userId=(\d+)", sh(f"dumpsys package {APP}")).group(1)
    out = set()
    for line in sh("cat /proc/net/tcp /proc/net/tcp6").splitlines():
        part = line.split()
        if len(part) > 7 and part[3] == "0A" and part[7] == uid:
            out.add(int(part[1].rsplit(":", 1)[1], 16))
    return out - {53317}


def receive(answer, *files):
    """Sends the files to the app and gives back what the sender saw."""
    for port in sorted(ports()):
        adb("forward", "tcp:45000", f"tcp:{port}")
        sender = subprocess.Popen(["scripts/sender/build/install/sender/bin/sender", "45000", *files], stdout=subprocess.PIPE, stderr=open("seen/sender.log", "a"), text=True)
        for _ in range(12):
            time.sleep(1)
            if find("Accept") or sender.poll() is not None:
                break
        if find("Accept"):
            answer()
            return sender.communicate(timeout=100)[0]
        sender.kill()
    wrong.append(f"Nobody was asked about files from outside, ports {ports()}")
    return ""


def yes():
    time.sleep(1)
    shot("64-asked")
    tap("Accept")


sh("input keyevent HOME")
start()
tap("More")
tap("Send and receive nearby")
time.sleep(4)
said = receive(yes, "app/src/test/resources/photos/ember.jpg", "app/src/test/resources/photos/alpine.jpg", "app/src/test/resources/photos/forest.jpg")
print(said)
time.sleep(3)
shot("65-arrived")
if "Completed" not in said:
    wrong.append(f"Receiving didn't work: {said}")
there(f"{ROOT}/Download/Foldo/ember.jpg")
same = sh(f"md5sum {ROOT}/Download/Foldo/alpine.jpg").split()[:1]
import hashlib
if same != [hashlib.md5(open("app/src/test/resources/photos/alpine.jpg", "rb").read()).hexdigest()]:
    wrong.append("A received photo isn't the one that was sent")
tap("Open folder")
time.sleep(2)
shot("66-in-folder")
start()
tap("More")
tap("Send and receive nearby")
time.sleep(4)
said = receive(lambda: tap("Decline"), "README.md")
if "Rejected" not in said:
    wrong.append(f"Declining didn't work: {said}")
there(f"{ROOT}/Download/Foldo/README.md", False)
tap("Earlier transfers")
shot("67-passed")
back(2)
# The receiver ends with the page.
time.sleep(4)
if "ReceiverForegroundService" in sh(f"dumpsys activity services {APP}"):
    wrong.append("The receiver still runs after the page was closed")
crashed("nearby")

# ---- other computers: servers run beside the virtual phone, which knows that place as 10.0.2.2
for kind, address, folder in (("FTP", "10.0.2.2:2121", ""), ("WebDAV", "10.0.2.2:8088", ""), ("SFTP", "10.0.2.2:2222", "/upload"), ("Windows share", "10.0.2.2:4450", "/files")):
    if os.environ.get("SERVERS") != "yes":
        break
    start()
    tap("More")
    tap("Add a network folder")
    tap(kind)
    if kind == "WebDAV":
        tap("cloud.example.com")
    else:
        tap("Name or address, such as 192.168.1.20")
    say(address)
    tap("User")
    say("tester")
    tap("Password")
    say("secret1")
    back()
    if folder:
        tap("Folder over there, if not the first one")
        say(folder)
        back()
    if kind == "WebDAV":
        tap("Without encryption (http)")
    seek("Connect")
    time.sleep(5)
    shot("70-" + kind.split()[0])
    if not find("10.0.2.2", True):
        wrong.append(f"{kind}: no connection")
        crashed(kind)
        continue
    tap("10.0.2.2")
    time.sleep(3)
    shot("71-" + kind.split()[0])
    if expect("hello.txt", kind):
        tap("hello.txt")
        time.sleep(4)
        shot("72-" + kind.split()[0])
        expect("Hello over there", kind)
        back()
    crashed(kind)
    start()
    tap("10.0.2.2")
    time.sleep(2)
    tap("More")
    tap("Remove this connection")
    tap("Remove")
    time.sleep(1)

# ---- a tablet
sh("wm size 1600x2560; wm density 240; settings put system accelerometer_rotation 0; settings put system user_rotation 1")
time.sleep(3)
w, h = 2560, 1600
start()
time.sleep(2)
shot("80-tablet")
seek("Samples") if os.path.isdir("samples") else seek("Pictures")
tap("More")
tap("Two folders side by side")
time.sleep(2)
shot("81-split")
start()
seek("Samples") if os.path.isdir("samples") else seek("Pictures")
tap("Change the view")
tap("Columns")
time.sleep(1.5)
shot("82-columns")
tap("Readme.md", long=True)
time.sleep(1.5)
shot("83-about")
crashed("the tablet")

crash = adb("logcat", "-d", "-b", "crash")
log = adb("logcat", "-d")
open("seen/log.txt", "w").write(crash + "\n----\n" + "\n".join(l for l in log.splitlines() if "foldo" in l.lower() or "AndroidRuntime" in l or "DEBUG" in l)[-60000:])
if APP in crash:
    wrong.append("It crashed:\n" + crash[:3000])
sh("wm size reset; wm density reset")
print("\n".join(["WRONG " + w for w in wrong]) or "ALL GOOD")
sys.exit(bool(wrong))
