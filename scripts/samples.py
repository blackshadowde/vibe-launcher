#!/usr/bin/env python3
# Copyright 2027 blackshadowde
# SPDX-License-Identifier: GPL-3.0-or-later
"""Makes one file of every kind that the app shows, for scripts/try.py. All of it is made up."""
import json, os, shutil, sqlite3, subprocess, sys, zipfile

out = sys.argv[1]
os.makedirs(out, exist_ok=True)
at = lambda name: os.path.join(out, name)


def write(name, text):
    with open(at(name), "w") as f:
        f.write(text)


from docx import Document

d = Document()
d.add_heading("Plan for the ridge", 0)
p = d.add_paragraph("Two days, one hut and a lot of ")
p.add_run("up").bold = True
p.add_run(". Take the first lift.")
d.add_heading("What to bring", 1)
for line in ("Rope and harness", "Stove and gas"):
    d.add_paragraph(line, style="List Bullet")
t = d.add_table(rows=2, cols=3, style="Table Grid")
for c, words in enumerate(("Part", "Hours", "Climb")):
    t.rows[0].cells[c].text = words
for c, words in enumerate(("To the hut", "3", "820 m")):
    t.rows[1].cells[c].text = words
d.add_picture("app/src/test/resources/photos/alpine.jpg", width=3000000)
d.save(at("Plan.docx"))

from openpyxl import Workbook
from openpyxl.styles import Font, PatternFill

b = Workbook()
s = b.active
s.title = "Year"
s.append(["Month", "Rent", "Food", "Total"])
for i, m in enumerate("January February March April May June".split()):
    s.append([m, 1240 + i, 380 + i * 9, 1620 + i * 10])
for c in s[1]:
    c.font = Font(bold=True)
    c.fill = PatternFill("solid", fgColor="DDEBF7")
b.create_sheet("Notes")["A1"] = "Second sheet"
b.save(at("Budget.xlsx"))

from pptx import Presentation

p = Presentation()
s = p.slides.add_slide(p.slide_layouts[0])
s.shapes.title.text = "Ridge trip"
s.placeholders[1].text = "What we saw"
s = p.slides.add_slide(p.slide_layouts[1])
s.shapes.title.text = "Day one"
s.placeholders[1].text = "Up to the hut\nSoup"
s.shapes.add_picture("app/src/test/resources/photos/dusk.jpg", 5000000, 2500000, width=3000000)
p.save(at("Slides.pptx"))

from fpdf import FPDF

f = FPDF()
for n in range(1, 4):
    f.add_page()
    f.set_font("Helvetica", size=28)
    f.cell(0, 20, f"Page {n} of the lease")
f.output(at("Lease.pdf"))

write("Readme.md", "# Foldo\n\nA **file manager** with a [page](https://example.org).\n\n1. first\n2. second\n\n```kotlin\nfun main() = println(1)\n```\n\n| a | b |\n|---|---|\n| 1 | 2 |\n")
write("Data.json", json.dumps({"name": "Foldo", "sizes": [1, 2, 3], "deep": {"on": True, "words": "some text"}}, indent=2))
write("Main.kt", "// A small program\nfun main() {\n    val name = \"Foldo\"\n    println(\"Hello $name\") // said once\n    repeat(3) { println(it * 42) }\n}\n")
write("Table.csv", "name,size\nridge,12\nhut,40\n")
write("app.log", "".join(f"2027-01-01 10:0{i}:00 {l} something happened\n" for i, l in enumerate(["INFO", "WARN", "ERROR", "DEBUG"])))
write("People.vcf", "BEGIN:VCARD\nVERSION:3.0\nFN:Mira Holt\nORG:Ridges\nTEL;TYPE=CELL:+49 170 0000000\nEMAIL:mira@example.org\nEND:VCARD\n")
write("Trip.ics", "BEGIN:VCALENDAR\nBEGIN:VEVENT\nSUMMARY:First lift\nLOCATION:Lower station\nDTSTART:20270205T063000Z\nDTEND:20270205T070000Z\nEND:VEVENT\nEND:VCALENDAR\n")
write("Letter.eml", "From: Mira Holt <mira@example.org>\nTo: you@example.org\nSubject: The hut\nDate: Fri, 01 Jan 2027 10:00:00 +0000\nMIME-Version: 1.0\nContent-Type: multipart/mixed; boundary=x\n\n--x\nContent-Type: text/plain\n\nThe hut is booked.\n--x\nContent-Type: text/plain; name=\"note.txt\"\nContent-Disposition: attachment; filename=\"note.txt\"\n\nBring soup\n--x--\n")
write("Cube.stl", "solid c\n" + "".join(f"facet normal 0 0 0\nouter loop\n" + "".join("vertex %d %d %d\n" % v for v in tri) + "endloop\nendfacet\n" for tri in [((0,0,0),(0,1,0),(1,1,0)),((0,0,0),(1,1,0),(1,0,0)),((0,0,1),(1,0,1),(1,1,1)),((0,0,1),(1,1,1),(0,1,1)),((0,0,0),(1,0,0),(1,0,1)),((0,0,0),(1,0,1),(0,0,1)),((0,1,0),(0,1,1),(1,1,1)),((0,1,0),(1,1,1),(1,1,0)),((0,0,0),(0,0,1),(0,1,1)),((0,0,0),(0,1,1),(0,1,0)),((1,0,0),(1,1,0),(1,1,1)),((1,0,0),(1,1,1),(1,0,1))]) + "endsolid c\n")
write("Colours.gpl", "GIMP Palette\nName: Ridge\n#\n 46 127 148\tLake\n240 150 138\tDawn\n255 207 115\tSun\n")
shutil.copy("app/src/main/res/font/round_semibold.ttf", at("Round.ttf"))

db = sqlite3.connect(at("Places.db"))
db.execute("CREATE TABLE huts (id INTEGER PRIMARY KEY, name TEXT, metres INTEGER)")
db.executemany("INSERT INTO huts (name, metres) VALUES (?, ?)", [(f"Hut {i}", 1800 + i) for i in range(300)])
db.commit()
db.close()

with zipfile.ZipFile(at("Book.epub"), "w") as z:
    z.writestr("mimetype", "application/epub+zip")
    z.writestr("META-INF/container.xml", '<container xmlns="urn:oasis:names:tc:opendocument:xmlns:container" version="1.0"><rootfiles><rootfile full-path="c.opf" media-type="application/oebps-package+xml"/></rootfiles></container>')
    z.writestr("c.opf", '<package xmlns="http://www.idpf.org/2007/opf" version="3.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>The hut</dc:title></metadata><manifest><item id="a" href="a.xhtml" media-type="application/xhtml+xml"/><item id="b" href="b.xhtml" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="a"/><itemref idref="b"/></spine></package>')
    for n, words in (("a", "It began to snow."), ("b", "In the morning the sky was clear.")):
        z.writestr(f"{n}.xhtml", f'<html xmlns="http://www.w3.org/1999/xhtml"><head><title>{n}</title></head><body><h1>Chapter {n}</h1><p>{words}</p></body></html>')
with zipfile.ZipFile(at("Comic.cbz"), "w") as z:
    for i, n in enumerate(("dusk", "alpine", "ember")):
        z.write(f"app/src/test/resources/photos/{n}.jpg", f"{i + 1}.jpg")

from PIL import Image

Image.open("app/src/test/resources/photos/dune.jpg").save(at("Paint.tga"))
subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", "testsrc=size=640x360:rate=25:duration=12", "-f", "lavfi", "-i", "sine=frequency=440:duration=12", "-c:v", "libx264", "-pix_fmt", "yuv420p", "-g", "25", "-c:a", "aac", at("Film.mp4")], check=True)
write("Film.srt", "1\n00:00:00,000 --> 00:00:11,000\nHello from below\n")
subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", "sine=frequency=330:duration=20", "-metadata", "title=Long way up", "-metadata", "artist=Mira Holt", at("Song.mp3")], check=True)
print("\n".join(sorted(os.listdir(out))))
