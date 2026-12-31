// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

//! What is in a file, in a form the app can put on the screen. A file that was opened keeps a number until it is
//! closed, and is given out in pieces: nobody waits for the end of a long book.

use crate::files::gone;
use crate::{Job, path, shown, text};
use anyhow::{Context, Result, anyhow, bail};
use obsidra_core::about::{self, Tone, Value as Fact};
use obsidra_core::colour::{self, Form};
use obsidra_core::doc::grid::{self, Across, Grid};
use obsidra_core::doc::separated::Separated;
use obsidra_core::doc::shape::{Fill, Seg, Shape};
use obsidra_core::doc::{self, Align, Block, Deck, Doc, HOLE, LINE, Look, Para, Rise, Stand, Table, Thing, Trouble, Under};
use obsidra_core::kinds::model::{self, Model, solid};
use obsidra_core::kinds::{cards, letter, package, torrent};
use obsidra_core::text::tree::{Form as TreeForm, Key, Tree, What};
use obsidra_core::text::{self as words, Coding, Ends, Stamp, log};
use obsidra_core::{Cancel, covers, font, palette, picture, raster, retouch, subtitles};
use serde_json::{Value, json};
use std::collections::HashMap;
use std::path::Path;
use std::sync::atomic::{AtomicU64, Ordering::Relaxed};
use std::sync::{Arc, Mutex, OnceLock};

enum Open {
    Paper(Doc),
    Deck(Deck),
    Grid(Arc<Grid>),
    Rows(Separated),
    Tree(Tree, Arc<[u8]>),
    Text { path: std::path::PathBuf, coding: Coding, ends: Ends, stamp: Mutex<Stamp> },
    Letter(letter::Letter, Doc),
    Model(Model),
}

fn all() -> &'static Mutex<HashMap<u64, Arc<Open>>> {
    static ALL: OnceLock<Mutex<HashMap<u64, Arc<Open>>>> = OnceLock::new();
    ALL.get_or_init(Mutex::default)
}

fn keep(open: Open) -> u64 {
    static NEXT: AtomicU64 = AtomicU64::new(1);
    let id = NEXT.fetch_add(1, Relaxed);
    all().lock().unwrap_or_else(|e| e.into_inner()).insert(id, Arc::new(open));
    id
}

fn opened(v: &Value) -> Result<Arc<Open>> {
    let id = v["open"].as_u64().context("open is missing")?;
    all().lock().unwrap_or_else(|e| e.into_inner()).get(&id).cloned().ok_or_else(|| gone("The file"))
}

fn rgb([r, g, b]: [u8; 3]) -> u32 {
    u32::from(r) << 16 | u32::from(g) << 8 | u32::from(b)
}

/// Said by the engine for its own name and system, so the app has words of its own.
fn trouble(t: Trouble) -> anyhow::Error {
    anyhow!(match t {
        Trouble::Missing => "The file can't be read. It may be gone.",
        Trouble::Damaged => "The file is damaged, or it is not what its name says.",
        Trouble::Locked => "The file is protected with a password, which can't be opened here.",
        Trouble::Empty => "There is nothing in this file.",
        Trouble::Unknown | Trouble::NoLibrary => "This kind of file can't be shown here.",
        Trouble::TooLarge => "The file is too large to be shown here.",
    })
}

// ---- documents

fn spans(para: &Para) -> (String, Vec<Value>) {
    // Holes for pictures are left out: those stand below the paragraph.
    let mut out = String::with_capacity(para.text.len());
    let mut spans = vec![];
    let mut from = 0usize;
    let mut at = 0usize;
    for (end, look) in &para.spans {
        let end = (*end as usize).min(para.text.len());
        if end <= from || !para.text.is_char_boundary(end) || !para.text.is_char_boundary(from) {
            continue;
        }
        let start = at;
        for c in para.text[from..end].chars().filter(|c| *c != HOLE) {
            let c = if c == LINE { '\n' } else { c };
            out.push(c);
            at += c.len_utf16();
        }
        from = end;
        if at > start {
            spans.push(look_of(look, start, at));
        }
    }
    (out, spans)
}

/// [from, to, bits, size, colour, ground, link]
fn look_of(look: &Look, from: usize, to: usize) -> Value {
    let mono = ["mono", "courier", "consolas", "code"].iter().any(|m| look.font.to_lowercase().contains(m));
    let bits = u8::from(look.bold) | u8::from(look.italic) << 1 | u8::from(look.under != Under::None) << 2 | u8::from(look.strike) << 3 | u8::from(look.rise == Rise::Super) << 4 | u8::from(look.rise == Rise::Sub) << 5 | u8::from(mono) << 6;
    json!([from, to, bits, look.size, look.colour.map_or(-1, |c| i64::from(rgb(c))), look.back.map_or(-1, |c| i64::from(rgb(c))), look.link.as_deref()])
}

fn align(a: Align) -> u8 {
    match a {
        Align::Left | Align::Justify => 0,
        Align::Centre => 1,
        Align::Right => 2,
    }
}

fn put(doc: &Doc, block: &Block, out: &mut Vec<Value>, depth: usize) {
    if depth > 12 {
        return;
    }
    match block {
        Block::Para(at) => {
            let Some(para) = doc.paras.get(*at as usize) else { return };
            let (words, spans) = spans(para);
            if !words.trim().is_empty() || para.marker.as_ref().is_some_and(|m| !m.text.is_empty()) {
                out.push(json!({
                    "t": "p", "x": words, "s": spans, "h": para.level, "m": para.marker.as_ref().map(|m| m.text.clone()),
                    "l": para.look.left, "a": align(para.look.align), "c": para.code.as_deref(), "f": para.look.fill.map(rgb),
                    "b": para.look.before, "e": para.look.after, "r": para.look.rtl,
                }));
            }
            for (_, thing) in &para.things {
                if let Thing::Shape(shape) = thing {
                    drawn(doc, shape, out, depth + 1);
                }
            }
        }
        Block::Table(table) => out.push(table_of(doc, table, depth)),
        Block::PageBreak => out.push(json!({ "t": "page" })),
        Block::ColumnBreak => {}
        Block::Rule => out.push(json!({ "t": "rule" })),
    }
}

/// A drawing between the lines: its picture and its words, without the frame.
fn drawn(doc: &Doc, shape: &Shape, out: &mut Vec<Value>, depth: usize) {
    if depth > 12 {
        return;
    }
    if let Some(id) = shape.picture {
        out.push(json!({ "t": "pic", "id": id, "w": shape.w, "h": shape.h, "alt": shape.alt }));
    }
    if let Some(frame) = &shape.text {
        frame.blocks.iter().for_each(|b| put(doc, b, out, depth + 1));
    }
    if let Some(table) = &shape.table {
        out.push(table_of(doc, table, depth));
    }
    if let Some(chart) = &shape.chart {
        out.push(chart_of(chart));
    }
    shape.kids.iter().for_each(|k| drawn(doc, k, out, depth + 1));
}

fn chart_of(c: &doc::chart::Chart) -> Value {
    json!({
        "t": "chart", "kind": format!("{:?}", c.kind), "title": c.title, "names": c.names.iter().take(200).collect::<Vec<_>>(), "stacked": c.stacked, "shares": c.shares,
        "series": c.series.iter().take(24).map(|s| json!({ "name": s.name, "values": s.values.iter().take(200).collect::<Vec<_>>(), "across": s.across.iter().take(200).collect::<Vec<_>>(), "colour": rgb(s.colour), "each": s.each.iter().map(|c| rgb(*c)).collect::<Vec<_>>(), "kind": format!("{:?}", s.kind) })).collect::<Vec<_>>(),
    })
}

fn table_of(doc: &Doc, table: &Table, depth: usize) -> Value {
    let rows: Vec<Value> = table
        .rows
        .iter()
        .take(2000)
        .map(|r| {
            let cells: Vec<Value> = r
                .cells
                .iter()
                .map(|c| {
                    let mut inside = vec![];
                    c.blocks.iter().for_each(|b| put(doc, b, &mut inside, depth + 1));
                    json!({ "c": c.column, "w": c.wide, "f": c.fill.map(rgb), "b": inside })
                })
                .collect();
            json!({ "head": r.head, "cells": cells })
        })
        .collect();
    let columns = table.columns.len().max(table.rows.iter().flat_map(|r| &r.cells).map(|c| c.column + c.wide.max(1)).max().unwrap_or(1));
    json!({ "t": "table", "columns": columns, "widths": table.columns, "rows": rows })
}

fn paper(d: Doc, title: Option<String>) -> Value {
    let (count, contents) = (d.blocks.len(), outline(&d));
    let counted = d.count();
    let out = json!({ "as": "paper", "count": count, "title": title.or_else(|| d.title.clone()), "contents": contents, "trouble": d.trouble, "words": counted.0 });
    let mut out = out;
    out["open"] = json!(keep(Open::Paper(d)));
    out
}

fn outline(d: &Doc) -> Vec<Value> {
    d.outline().iter().take(2000).filter_map(|(level, words, para)| Some(json!([level, words, d.homes.get(*para as usize).filter(|h| **h != u32::MAX)?]))).collect()
}

fn blocks(d: &Doc, v: &Value) -> Value {
    let from = v["from"].as_u64().unwrap_or(0) as usize;
    let to = (from + v["count"].as_u64().unwrap_or(60) as usize).min(d.blocks.len());
    let list: Vec<Value> = d.blocks.get(from..to).unwrap_or_default().iter().map(|b| {
        let mut out = vec![];
        put(d, b, &mut out, 0);
        Value::Array(out)
    }).collect();
    json!({ "blocks": list })
}

// ---- slides

fn fill(f: &Fill) -> Value {
    match f {
        Fill::None => Value::Null,
        Fill::Solid(c, solid) => json!({ "c": rgb(*c), "a": solid }),
        Fill::Gradient(stops, angle) => json!({ "stops": stops.iter().map(|(at, c, a)| json!([at, rgb(*c), a])).collect::<Vec<_>>(), "angle": angle }),
        Fill::Picture(id) => json!({ "pic": id }),
    }
}

fn form(all: &[Seg]) -> Option<String> {
    use std::fmt::Write;
    if all.is_empty() || all.len() > 4000 {
        return None;
    }
    let mut out = String::new();
    for s in all {
        _ = match *s {
            Seg::Move(x, y) => write!(out, "M{x:.2} {y:.2}"),
            Seg::Line(x, y) => write!(out, "L{x:.2} {y:.2}"),
            Seg::Curve(a, b, c, d, x, y) => write!(out, "C{a:.2} {b:.2} {c:.2} {d:.2} {x:.2} {y:.2}"),
            Seg::Close => write!(out, "Z"),
        };
    }
    Some(out)
}

fn slide_shape(d: &Doc, s: &Shape, depth: usize) -> Value {
    let mut out = json!({
        "x": s.x, "y": s.y, "w": s.w, "h": s.h, "turn": s.turn, "fx": s.flip.0, "fy": s.flip.1, "form": form(&s.form), "fill": fill(&s.fill),
        "line": s.line.as_ref().map(|l| json!([l.width, rgb(l.colour), l.solid])), "pic": s.picture, "crop": s.crop,
    });
    if let Some(frame) = &s.text {
        let mut inside = vec![];
        frame.blocks.iter().for_each(|b| put(d, b, &mut inside, depth + 1));
        out["text"] = json!({ "b": inside, "pad": frame.pad, "stand": match frame.stand { Stand::Top => 0, Stand::Middle => 1, Stand::Bottom => 2 }, "shrink": frame.shrink });
    }
    if let Some(t) = &s.table {
        out["table"] = table_of(d, t, depth + 1);
    }
    if let Some(c) = &s.chart {
        out["chart"] = chart_of(c);
    }
    if depth < 12 && !s.kids.is_empty() {
        out["kids"] = s.kids.iter().map(|k| slide_shape(d, k, depth + 1)).collect();
    }
    out
}

// ---- facts

/// [name, kind, value]
fn fact(name: &str, value: &Fact) -> Value {
    match value {
        Fact::Text(t) => json!([name, "text", t]),
        Fact::Code(t) => json!([name, "code", t]),
        Fact::Time(t) => json!([name, "time", t]),
        Fact::Size(n) => json!([name, "size", n]),
        Fact::Number(n) => json!([name, "number", n]),
        Fact::Address(n) => json!([name, "code", format!("{n:#x}")]),
        Fact::Moment(ms) => json!([name, "text", about::moment(*ms)]),
    }
}

fn facts(a: &about::About) -> Value {
    json!({
        "as": "facts", "title": a.title, "line": a.line, "text": a.text,
        "cards": a.cards.iter().map(|c| json!({
            "title": c.title,
            "note": c.note.as_ref().map(|n| n.1.clone()),
            "tone": c.note.as_ref().map(|n| match n.0 { Tone::Good => "good", Tone::Warning => "warning", Tone::Bad => "bad" }),
            "facts": c.facts.iter().map(|(n, x)| fact(n, x)).collect::<Vec<_>>(),
        })).collect::<Vec<_>>(),
        "tables": a.tables.iter().map(|t| json!({ "name": t.name, "heads": t.heads, "wide": t.wide, "count": t.rows.len(), "rows": t.rows.iter().take(1000).map(|r| r.iter().map(|x| fact("", x)).collect::<Vec<_>>()).collect::<Vec<_>>() })).collect::<Vec<_>>(),
    })
}

fn card(title: &str, facts: Vec<Value>) -> Value {
    json!({ "title": title, "facts": facts.into_iter().filter(|f| f[2].as_str() != Some("") && !f[2].is_null()).collect::<Vec<_>>() })
}

fn clock(w: &cards::When) -> Value {
    json!({ "at": w.clock, "day": w.whole_day, "zone": w.zone })
}

fn files_table(files: impl Iterator<Item = (String, u64)>, count: usize) -> Value {
    json!({ "name": "Files", "heads": ["Name", "Size"], "wide": 0, "count": count, "rows": files.take(1000).map(|(n, s)| json!([["", "text", n], ["", "size", s]])).collect::<Vec<_>>() })
}

fn read_letter(file: &Path, at: Option<(u64, u64)>) -> Result<Value> {
    let l = letter::Letter::read(file, at).map_err(trouble)?;
    let (d, remote) = l.doc(file, None);
    let people = |all: &[letter::Person]| all.iter().map(|p| p.shown().to_owned()).collect::<Vec<_>>().join(", ");
    let mut out = json!({
        "as": "letter", "title": l.subject, "from": people(&l.from), "to": people(&l.to), "copy": people(&l.copy), "date": l.date, "sealed": l.sealed, "remote": remote,
        "parts": l.parts.iter().map(|p| json!({ "name": p.name, "size": p.bytes.len() })).collect::<Vec<_>>(), "count": d.blocks.len(), "contents": [],
    });
    out["open"] = json!(keep(Open::Letter(l, d)));
    Ok(out)
}

/// What a file is and how it is best shown. `{"as": "outside"}` when nothing here can do it.
fn show(file: &Path) -> Result<Value> {
    let name = file.file_name().unwrap_or_default().to_string_lossy().to_lowercase();
    let end = name.rsplit_once('.').map_or("", |(_, e)| e).to_owned();
    let end = end.as_str();
    if doc::DOCUMENTS.contains(&end) || end == "dot" {
        return Ok(paper(doc::read(file).map_err(trouble)?, None));
    }
    if doc::DECKS.contains(&end) {
        let d = doc::read_deck(file).map_err(trouble)?;
        let mut out = json!({ "as": "deck", "width": d.width, "height": d.height, "count": d.slides.len(), "titles": d.slides.iter().map(|s| s.title.clone()).collect::<Vec<_>>(), "trouble": d.doc.trouble });
        out["open"] = json!(keep(Open::Deck(d)));
        return Ok(out);
    }
    if matches!(end, "csv" | "tsv" | "tab") {
        let s = Separated::open(file).map_err(trouble)?;
        let mut out = json!({ "as": "sheets", "canChange": s.whole && s.writable, "sheets": [{ "name": "", "rows": s.tall(), "columns": s.wide.min(400), "widths": [] }] });
        out["open"] = json!(keep(Open::Rows(s)));
        return Ok(out);
    }
    if doc::SHEETS.contains(&end) {
        let g = grid::read_whole(file).map_err(trouble)?;
        let sheets: Vec<Value> = g.sheets().iter().map(|s| {
            let b = s.body();
            let wide = b.wide.clamp(1, 400);
            json!({ "name": s.name, "hidden": s.hidden, "rows": b.tall(), "columns": wide, "widths": (0..wide).map(|c| b.column(c).map_or(b.width, |c| if c.hidden { 0.0 } else { c.width.unwrap_or(b.width) })).collect::<Vec<_>>(), "frozen": b.frozen.0 })
        }).collect();
        let mut out = json!({ "as": "sheets", "sheets": sheets, "first": g.first, "trouble": g.trouble() });
        out["open"] = json!(keep(Open::Grid(g)));
        return Ok(out);
    }
    match end {
        "eml" => return read_letter(file, None),
        "mbox" => {
            let all = letter::mailbox(file, &Cancel::default()).map_err(trouble)?;
            let Some(all) = all else { return read_letter(file, None) };
            return Ok(json!({ "as": "mailbox", "letters": all.iter().take(5000).map(|e| json!({ "from": e.at.0, "length": e.at.1, "subject": e.subject, "who": e.from, "date": e.date })).collect::<Vec<_>>() }));
        }
        "vcf" | "vcard" => {
            let all = cards::contacts(file).map_err(trouble)?;
            let list: Vec<Value> = all.iter().take(5000).map(|c| {
                use cards::What as W;
                let facts = c.facts.iter().map(|f| json!([match f.what { W::Phone => "phone", W::Mail => "mail", W::Chat => "chat", W::Address => "address", W::Web => "web", W::Birthday => "birthday", W::Anniversary => "anniversary", W::Note => "note" }, f.of.to_lowercase(), f.value])).collect::<Vec<_>>();
                json!({ "name": c.name, "nick": c.nick, "work": c.work, "photo": c.photo.as_ref().filter(|p| p.len() < 2 << 20).map(|p| obsidra_core::kinds::to_base64(p)), "facts": facts })
            }).collect();
            return Ok(json!({ "as": "contacts", "contacts": list }));
        }
        "ics" | "ical" | "vcs" => {
            let c = cards::calendar(file).map_err(trouble)?;
            let list: Vec<Value> = c.events.iter().take(5000).map(|e| json!({
                "title": e.title, "place": e.place, "about": e.about, "link": e.link, "start": e.start.as_ref().map(clock), "end": e.end.as_ref().map(clock),
                "every": e.rule.as_ref().map(|r| json!([r.step, format!("{:?}", r.every).to_lowercase()])), "host": e.host, "guests": e.guests, "cancelled": e.cancelled, "todo": e.todo, "done": e.done,
            })).collect();
            return Ok(json!({ "as": "calendar", "title": c.name, "events": list }));
        }
        "torrent" => {
            let t = torrent::read(file).map_err(trouble)?;
            let count = t.files.len();
            return Ok(json!({
                "as": "facts", "title": t.name, "line": "Torrent",
                "cards": [card("", vec![json!(["Size", "size", t.size]), json!(["Files", "number", count]), json!(["Made", "time", t.made]), json!(["Made with", "text", t.maker]), json!(["Comment", "text", t.comment]), json!(["Parts of", "size", t.piece]), json!(["Private", "text", if t.private { "Yes" } else { "" }]), json!(["Checksum", "code", t.hash]), json!(["Magnet link", "code", t.magnet]), json!(["Trackers", "text", t.trackers.join("\n")])])],
                "tables": [files_table(t.files.iter().map(|(p, s)| (shown(p), *s)), count)],
            }));
        }
        "stl" | "obj" | "ply" | "3mf" | "gltf" | "glb" => {
            let m = model::read(file).map_err(trouble)?;
            let mut out = json!({ "as": "model", "triangles": m.triangles(), "size": m.size, "unit": m.unit });
            out["open"] = json!(keep(Open::Model(m)));
            return Ok(out);
        }
        "gpl" | "ase" | "aco" | "act" | "soc" | "sbz" | "kpl" | "clr" | "acb" => {
            if let Ok(p) = palette::read(file) {
                return Ok(json!({ "as": "swatches", "title": p.name, "swatches": p.colours.iter().take(4000).map(|s| json!([rgb(s.colour), s.name, s.group])).collect::<Vec<_>>() }));
            }
        }
        _ if font::ENDS.contains(&end) => {
            let f = font::read(file)?;
            let characters: String = f.characters.iter().filter(|c| !c.is_control()).take(3000).collect();
            return Ok(json!({
                "as": "font", "title": f.family, "facts": f.facts.iter().map(|(n, x)| json!([n, "text", x])).collect::<Vec<_>>(),
                "axes": f.axes.iter().map(|a| json!({ "tag": a.tag, "name": a.name, "least": a.least, "usual": a.usual, "most": a.most })).collect::<Vec<_>>(),
                "styles": f.styles.iter().map(|(n, at)| json!({ "name": n, "at": at })).collect::<Vec<_>>(), "count": f.characters.len(), "characters": characters, "sample": f.sample, "packed": end.starts_with("woff"),
            }));
        }
        _ if raster::knows(end) => return Ok(json!({ "as": "picture", "layers": raster::layers(file).iter().take(500).map(|l| json!([l.name, l.depth, l.group, l.shown])).collect::<Vec<_>>() })),
        _ => {}
    }
    if package::is_package(&name) {
        let p = package::read(file).map_err(|e| anyhow!("{e}"))?;
        let (files, _) = package::contents(file, &p, &Cancel::default());
        let count = files.len();
        return Ok(json!({
            "as": "facts", "title": p.name, "line": p.kind.name(),
            "cards": [card("", vec![json!(["Version", "text", p.version]), json!(["About", "text", p.summary]), json!(["", "text", p.about]), json!(["Size once installed", "size", p.size]), json!(["For", "text", p.arch]), json!(["From", "text", p.maker]), json!(["Licence", "text", p.licence]), json!(["Page", "text", p.home]), json!(["Needs", "text", p.needs.join("\n")])])],
            "tables": if count > 0 { json!([files_table(files.iter().map(|(p, s)| (shown(p), *s)), count)]) } else { json!([]) },
        }));
    }
    if let Some(kind) = TreeForm::of(&name).filter(|k| file.metadata().is_ok_and(|m| m.len() <= k.largest().min(64 << 20))) {
        let bytes: Arc<[u8]> = std::fs::read(file)?.into();
        let tree = Tree::read(bytes.clone(), kind);
        let flaw = tree.flaw.as_ref().map(|f| json!({ "what": f.what, "line": f.place(&bytes).0, "column": f.place(&bytes).1 }));
        if !bytes.trim_ascii().is_empty() {
            let mut out = json!({ "as": "tree", "flaw": flaw });
            out["open"] = json!(keep(Open::Tree(tree, bytes)));
            return Ok(out);
        }
    }
    // The rest is known by what is in it.
    if let Ok(a) = about::read(file)
        && !a.text
    {
        return Ok(facts(&a));
    }
    let head = head_of(file, 64 << 10)?;
    let whole = file.metadata()?.len() as usize == head.len();
    Ok(match words::detect(&head, whole) {
        Some(_) => json!({ "as": "text", "log": log::is_log(&name) || log::looks_like(&String::from_utf8_lossy(&head)) }),
        None => json!({ "as": "bytes" }),
    })
}

fn head_of(file: &Path, most: u64) -> Result<Vec<u8>> {
    use std::io::Read;
    let mut out = vec![];
    std::fs::File::open(file)?.take(most).read_to_end(&mut out)?;
    Ok(out)
}

fn cell(g: &Grid, c: &grid::Cell) -> Value {
    let style = g.style(c.style);
    let shown = g.write(c);
    let to = match style.across {
        Across::Left | Across::Justify => 0,
        Across::Centre | Across::CentreOver => 1,
        Across::Right => 2,
        Across::General => match c.value() {
            grid::Value::Number(_) => 2,
            grid::Value::Truth(_) => 1,
            _ => 0,
        },
    };
    let bits = u8::from(style.look.bold) | u8::from(style.look.italic) << 1 | u8::from(style.look.under != Under::None) << 2 | u8::from(style.look.strike) << 3;
    json!([c.column(), shown.text, bits, to, style.look.colour.map_or(-1, |c| i64::from(rgb(c))), style.fill.map_or(-1, |c| i64::from(rgb(c)))])
}

fn pixels(file: &Path) -> Result<retouch::Pixels> {
    let name = file.file_name().unwrap_or_default().to_string_lossy().to_lowercase();
    if name.rsplit_once('.').is_some_and(|(_, e)| raster::knows(e))
        && let Some(raster::Found::Pixels(r)) = raster::read(file, Some(1200))
    {
        return retouch::Pixels::new(r.bytes, (r.wide, r.high), r.wide * r.deep, r.deep, 1).context("The picture can't be read");
    }
    fn other(_: &Path) -> Result<retouch::Pixels> {
        bail!("This kind of picture is read by the app")
    }
    Ok(retouch::read(file, other)?.pixels)
}

pub fn run(_: &Job, what: &str, v: &Value) -> Result<Option<Value>> {
    Ok(Some(match what {
        "show" => match v["length"].as_u64() {
            Some(length) => read_letter(&path(v, "file")?, Some((v["from"].as_u64().unwrap_or(0), length)))?,
            None => show(&path(v, "file")?)?,
        },
        "close" => {
            all().lock().unwrap_or_else(|e| e.into_inner()).remove(&v["open"].as_u64().unwrap_or(0));
            json!({})
        }
        "blocks" => match &*opened(v)? {
            Open::Paper(d) | Open::Letter(_, d) => blocks(d, v),
            _ => bail!("That is no document"),
        },
        "slide" => {
            let open = opened(v)?;
            let Open::Deck(d) = &*open else { bail!("Those are no slides") };
            let slide = d.slides.get(v["at"].as_u64().unwrap_or(0) as usize).context("There is no such slide")?;
            let mut notes = vec![];
            slide.notes.iter().for_each(|b| put(&d.doc, b, &mut notes, 0));
            json!({ "back": fill(&slide.back), "shapes": slide.shapes.iter().map(|s| slide_shape(&d.doc, s, 0)).collect::<Vec<_>>(), "notes": notes, "title": slide.title, "hidden": slide.hidden })
        }
        "cells" => {
            let (from, count) = (v["from"].as_u64().unwrap_or(0) as u32, v["count"].as_u64().unwrap_or(60) as u32);
            match &*opened(v)? {
                Open::Grid(g) => {
                    let sheets = g.sheets();
                    let sheet = sheets.get(v["sheet"].as_u64().unwrap_or(0) as usize).context("There is no such sheet")?;
                    let b = sheet.body();
                    let rows: Vec<Value> = (from..from + count).map(|r| match b.find_row(r) {
                        Some(at) => json!({ "hidden": b.rows[at].hidden, "cells": b.cells(at).iter().filter(|c| c.column() < 400).map(|c| cell(g, c)).collect::<Vec<_>>() }),
                        None => json!({ "cells": [] }),
                    }).collect();
                    json!({ "rows": rows })
                }
                Open::Rows(s) => {
                    let rows: Vec<Value> = (from as usize..((from + count) as usize).min(s.tall())).map(|r| {
                        let cells = s.row(r).into_iter().take(400).enumerate().map(|(c, t)| {
                            let number = !t.is_empty() && t.trim().parse::<f64>().is_ok();
                            json!([c, t, u8::from(r == 0), if number { 2 } else { 0 }, -1, -1])
                        }).collect::<Vec<_>>();
                        json!({ "cells": cells })
                    }).collect();
                    json!({ "rows": rows })
                }
                _ => bail!("That is no table"),
            }
        }
        "setCell" => {
            // Read again with every change, so that nothing another program wrote gets lost.
            let file = path(v, "file")?;
            let mut s = Separated::open(&file).map_err(trouble)?;
            if !s.whole || !s.writable {
                bail!("This table can't be changed here");
            }
            s.set(v["row"].as_u64().unwrap_or(0) as usize, v["column"].as_u64().unwrap_or(0) as usize, text(v, "text")?);
            s.save(false, &|_| Ok(())).map_err(refused)?;
            json!({})
        }
        "kids" => {
            let open = opened(v)?;
            let Open::Tree(tree, source) = &*open else { bail!("That has no structure") };
            let of = v["of"].as_u64().map_or(obsidra_core::text::tree::TOP, |n| n as u32);
            let kids = tree.kids(of);
            let most = v["most"].as_u64().unwrap_or(500) as usize;
            let list: Vec<Value> = (0..kids.len().min(most)).filter_map(|i| tree.item(&kids, i)).map(|i| json!({
                "key": match &i.key { Key::Name(n) => json!(n), Key::Number(n) => json!(n) },
                "what": match i.what { What::Object => "object", What::List => "list", What::Text => "text", What::Number => "number", What::Word => "word", What::Side => "side" },
                "text": i.text, "folds": i.folds, "id": i.id, "value": if i.folds { Value::Null } else { json!(tree.value(&i, source).chars().take(20_000).collect::<String>()) },
            })).collect();
            json!({ "kids": list, "all": kids.len() })
        }

        // ---- text that can be changed
        "text" => {
            let file = path(v, "file")?;
            let most = v["most"].as_u64().unwrap_or(3 << 20);
            let len = file.metadata()?.len();
            if len > most {
                let head = head_of(&file, most)?;
                let coding = words::detect(&head, false).unwrap_or_default();
                let (all, _) = words::decode(&head, coding);
                return Ok(Some(json!({ "text": Ends::of(&all).plain(all), "cut": true, "canSave": false, "coding": coding.name() })));
            }
            let (bytes, stamp) = words::read(&file, most)?;
            let coding = if bytes.is_empty() { Coding::default() } else { words::detect(&bytes, true).context("This file has no text in it")? };
            let (all, good) = words::decode(&bytes, coding);
            let ends = Ends::of(&all);
            let can = good && words::may_write(&file);
            let open = keep(Open::Text { path: file, coding, ends, stamp: Mutex::new(stamp) });
            json!({ "text": ends.plain(all), "cut": false, "canSave": can, "coding": coding.name(), "ends": ends.name(), "open": open })
        }
        "save" => {
            let open = opened(v)?;
            let Open::Text { path, coding, ends, stamp } = &*open else { bail!("That is no text") };
            let mut stamp = stamp.lock().unwrap_or_else(|e| e.into_inner());
            let bytes = words::encode(&ends.written(text(v, "text")?.to_owned()), *coding).map_err(|c| anyhow!("“{c}” can't be written in {}", coding.name()))?;
            let seen = (!v["anyway"].as_bool().unwrap_or(false)).then_some(*stamp);
            *stamp = words::save(path, &bytes, seen, &|| Ok(())).map_err(refused)?;
            json!({})
        }

        // ---- pictures
        "colours" => {
            let p = pixels(&path(v, "file")?)?;
            let all = colour::main(&p, v["count"].as_u64().unwrap_or(6) as usize);
            json!({ "colours": all.iter().map(|(c, part)| json!([rgb(*c), part])).collect::<Vec<_>>(), "counts": colour::counts(&p).iter().map(|c| c.to_vec()).collect::<Vec<_>>() })
        }
        "writeColour" => {
            let c = v["colour"].as_u64().unwrap_or(0) as u32;
            let four = [(c >> 16) as u8, (c >> 8) as u8, c as u8, 255];
            json!({ "forms": Form::ALL.iter().map(|f| json!([f.label(), f.write(four)])).collect::<Vec<_>>() })
        }
        "savePalette" => {
            let colours = v["colours"].as_array().into_iter().flatten().filter_map(Value::as_u64).map(|c| [(c >> 16) as u8, (c >> 8) as u8, c as u8]);
            let to = path(v, "to")?;
            let p = palette::Palette::of(v["name"].as_str().unwrap_or("Colours"), colours);
            let kind = match to.extension().and_then(|e| e.to_str()) { Some("ase") => palette::To::Ase, Some("css") => palette::To::Css, _ => palette::To::Gpl };
            std::fs::write(&to, p.write(kind))?;
            json!({ "made": [shown(&to)] })
        }
        "canChangePicture" => {
            let name = path(v, "file")?.to_string_lossy().into_owned();
            let low = name.to_lowercase();
            json!({ "turn": low.ends_with(".jpg") || low.ends_with(".jpeg"), "strip": picture::can_strip(&name) })
        }

        // ---- films
        "subtitles" => {
            if v["film"].is_string() {
                json!({ "files": subtitles::beside(&path(v, "film")?).iter().map(|(n, p)| json!([n, shown(p)])).collect::<Vec<_>>() })
            } else {
                let file = path(v, "file")?;
                let bytes = head_of(&file, 8 << 20)?;
                let coding = words::detect(&bytes, true).unwrap_or_default();
                let (all, _) = words::decode(&bytes, coding);
                let end = file.extension().unwrap_or_default().to_string_lossy().to_lowercase();
                let lines = if matches!(end.as_str(), "ass" | "ssa") { subtitles::read_ass(&all) } else { subtitles::read(&all) };
                json!({ "lines": lines.iter().take(20_000).map(|l| json!([l.from, l.to, l.text])).collect::<Vec<_>>() })
            }
        }
        _ => return Ok(None),
    }))
}

fn refused(r: words::Refused) -> anyhow::Error {
    match r {
        words::Refused::Changed => anyhow!("Another app changed this file in the meantime"),
        words::Refused::Failed(e) => e.into(),
    }
}

fn sized(w: usize, h: usize, rgba: impl IntoIterator<Item = u8>) -> Vec<u8> {
    let mut out = vec![1u8];
    out.extend((w as u32).to_be_bytes());
    out.extend((h as u32).to_be_bytes());
    out.extend(rgba);
    out
}

/// Pictures. The first byte says what follows: 0 a picture file after one byte for how it lies, 1 width and height
/// in four bytes each and then red, green, blue and alpha.
pub fn bytes(what: &str, v: &Value) -> Result<Vec<u8>> {
    let file = |lies: u8, all: Vec<u8>| {
        let mut out = vec![0, lies];
        out.extend(all);
        out
    };
    Ok(match what {
        "picture" => {
            let id = v["id"].as_u64().unwrap_or(0) as u32;
            let all = match &*opened(v)? {
                Open::Paper(d) | Open::Letter(_, d) => d.picture_bytes(id),
                Open::Deck(d) => d.doc.picture_bytes(id),
                _ => None,
            };
            file(1, all.context("The picture is missing")?)
        }
        "part" => {
            let open = opened(v)?;
            let Open::Letter(l, _) = &*open else { bail!("That is no letter") };
            l.parts.get(v["at"].as_u64().unwrap_or(0) as usize).context("The attachment is missing")?.bytes.to_vec()
        }
        "model" => {
            let open = opened(v)?;
            let Open::Model(m) = &*open else { bail!("That is no model") };
            let number = |key: &str, usual: f64| v[key].as_f64().unwrap_or(usual) as f32;
            let view = solid::View { turn: number("turn", -0.6), tilt: number("tilt", 0.45), zoom: number("zoom", 1.0) };
            let (w, h) = (v["w"].as_u64().unwrap_or(800).clamp(16, 2400) as usize, v["h"].as_u64().unwrap_or(800).clamp(16, 2400) as usize);
            let c = v["colour"].as_u64().unwrap_or(0xC8D4E0);
            let c = [(c >> 16) as u8, (c >> 8) as u8, c as u8];
            sized(w, h, if v["moving"].as_bool().unwrap_or(false) { solid::draw(m.moving(&view), &view, w, h, c) } else { solid::fine(m, &view, w, h, c) })
        }
        "raster" => match raster::read(&path(v, "file")?, v["want"].as_u64().map(|w| w as usize)).context("This picture can't be read")? {
            raster::Found::File { bytes, lies, .. } => file(lies as u8, bytes),
            raster::Found::Pixels(r) if r.deep == 4 => sized(r.wide, r.high, r.bytes),
            raster::Found::Pixels(r) => sized(r.wide, r.high, r.bytes.chunks_exact(3).flat_map(|p| [p[0], p[1], p[2], 255])),
        },
        "cover" => file(1, covers::cover(&path(v, "file")?).context("There is no picture in it")?),
        "font" => {
            let from = path(v, "file")?;
            match font::unpacked(&from)? {
                Some(all) => all,
                None => std::fs::read(from)?,
            }
        }
        other => bail!("The engine can't do {other}"),
    })
}
