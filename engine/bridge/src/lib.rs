// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

//! The app calls everything through `call`, with a name and JSON, on a worker thread. Long work belongs to a job:
//! the app asks for its progress, takes what was found so far, pauses and cancels it by its number.

mod files;
mod near;
mod show;

use anyhow::{Context, Result, anyhow, bail};
use obsidra_core::ops::{self, Answer, Choice, Control, Request};
use obsidra_core::{archive, cleanup, dupes, search, usage};
use serde_json::{Value, json};
use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering::Relaxed};
use std::sync::{Arc, Mutex, OnceLock};

/// Work that takes a while.
#[derive(Default)]
struct Job {
    control: Control,
    done: AtomicU64,
    total: AtomicU64,
    name: Mutex<String>,
    /// Counted by `control` instead of by the fields above.
    counted: std::sync::atomic::AtomicBool,
    found: Mutex<Vec<Value>>,
}

impl Job {
    fn tell(&self, p: archive::Progress) {
        self.done.store(p.done, Relaxed);
        self.total.store(p.total, Relaxed);
        *self.name.lock().unwrap_or_else(|e| e.into_inner()) = p.name;
    }
}

fn jobs() -> &'static Mutex<HashMap<i64, Arc<Job>>> {
    static ALL: OnceLock<Mutex<HashMap<i64, Arc<Job>>>> = OnceLock::new();
    ALL.get_or_init(Mutex::default)
}

fn job(id: i64) -> Arc<Job> {
    jobs().lock().unwrap_or_else(|e| e.into_inner()).entry(id).or_default().clone()
}

fn text<'a>(v: &'a Value, key: &str) -> Result<&'a str> {
    v[key].as_str().with_context(|| format!("{key} is missing"))
}

fn path(v: &Value, key: &str) -> Result<PathBuf> {
    Ok(PathBuf::from(text(v, key)?))
}

fn paths(v: &Value, key: &str) -> Vec<PathBuf> {
    v[key].as_array().into_iter().flatten().filter_map(|p| p.as_str().map(PathBuf::from)).collect()
}

fn shown(p: &Path) -> String {
    p.to_string_lossy().into_owned()
}

fn entry(e: &obsidra_core::Entry) -> Value {
    json!({ "path": shown(&e.path()), "name": e.display_name(), "dir": e.is_dir(), "size": e.size, "modified": e.modified })
}

pub fn run(id: i64, what: &str, v: &Value) -> Result<Value> {
    let job = job(id);
    let cancel = job.control.canceller().clone();
    let tell = |p: archive::Progress| job.tell(p);
    Ok(match what {
        "init" => {
            let cache = text(v, "cache")?;
            // SAFETY: called once at the start, before any other thread of the engine exists.
            unsafe {
                std::env::set_var("HOME", cache);
                std::env::set_var("XDG_CACHE_HOME", cache);
                std::env::set_var("XDG_DATA_HOME", cache);
                std::env::set_var("TMPDIR", cache);
            }
            json!({})
        }
        "copy" | "move" | "delete" => {
            job.counted.store(true, Relaxed);
            let sources = paths(v, "sources");
            if sources.is_empty() {
                bail!("Nothing was chosen");
            }
            let request = match what {
                "copy" => Request::Copy { sources, to: path(v, "to")? },
                "move" => Request::Move { sources, to: path(v, "to")? },
                _ => Request::Delete(sources),
            };
            let wish = v["taken"].as_str().unwrap_or("both").to_owned();
            let ask = |c: &ops::Conflict| {
                let answer = match wish.as_str() {
                    "skip" => Answer::Skip,
                    "replace" if c.can_merge() => Answer::Merge,
                    "replace" => Answer::Replace,
                    _ => Answer::KeepBoth,
                };
                Choice { answer, for_all: false }
            };
            if v["check"].as_bool().unwrap_or(false) {
                job.control.verify(true);
            }
            files::told(&ops::run(&request, &job.control, &ask))
        }
        "entries" => {
            let inner = PathBuf::from(v["inner"].as_str().unwrap_or(""));
            let all = archive::entries(&path(v, "file")?, &inner)?;
            json!({ "entries": all.iter().map(entry).collect::<Vec<_>>() })
        }
        "unlock" => {
            archive::unlock(&path(v, "file")?, text(v, "password")?)?;
            json!({})
        }
        "extract" => {
            let members = paths(v, "members");
            let members = (!members.is_empty()).then_some(members.as_slice());
            let on = |key: &str| v[key].as_bool().unwrap_or(false);
            let how = archive::How { own_folder: on("ownFolder"), broken: on("broken"), ask: None };
            let got = archive::extract_how(&path(v, "file")?, members, &path(v, "to")?, how, &cancel, &tell)?;
            json!({ "made": got.items.iter().map(|p| shown(p)).collect::<Vec<_>>(), "skipped": got.skipped.len(), "damaged": got.damaged.len() })
        }
        "pack" => {
            let how = packing(v);
            let made = archive::create(&path(v, "to")?, &paths(v, "sources"), &how, &cancel, &tell)?;
            json!({ "made": [shown(&made)] })
        }
        "repack" => {
            let got = archive::convert(&path(v, "file")?, &path(v, "to")?, &packing(v), &cancel, &tell)?;
            json!({ "made": got.items.iter().map(|p| shown(p)).collect::<Vec<_>>(), "skipped": got.skipped.len() })
        }
        "search" => {
            let how = search::How { everywhere: false, words: v["words"].as_bool().unwrap_or(false), regex: v["regex"].as_bool().unwrap_or(false) };
            let seen = AtomicU64::new(0);
            search::run(&path(v, "root")?, text(v, "query")?, v["contents"].as_bool().unwrap_or(false), how, &cancel, &|batch| {
                let rows: Vec<Value> = batch
                    .iter()
                    .map(|f| {
                        let mut row = entry(&f.entry);
                        if let Some(line) = &f.line {
                            row["line"] = json!(line.chars().take(200).collect::<String>());
                        }
                        row
                    })
                    .collect();
                // Nobody reads more, and each one has to be drawn.
                if seen.fetch_add(rows.len() as u64, Relaxed) > 3000 {
                    cancel.cancel();
                }
                job.found.lock().unwrap_or_else(|e| e.into_inner()).extend(rows);
            })?;
            json!({})
        }
        "duplicates" => {
            let groups = dupes::find(&path(v, "root")?, &cancel, &|p| match p {
                dupes::Progress::Looking(files) => job.done.store(files, Relaxed),
                dupes::Progress::Comparing(done, total) => {
                    job.done.store(done, Relaxed);
                    job.total.store(total, Relaxed);
                }
            })?;
            let wasted: u64 = groups.iter().map(dupes::Group::wasted).sum();
            let list = groups.iter().take(500).map(|g| json!({ "size": g.size, "files": g.files.iter().map(|f| json!({ "path": shown(&f.path), "modified": f.modified })).collect::<Vec<_>>() }));
            json!({ "wasted": wasted, "groups": list.collect::<Vec<_>>() })
        }
        "leftovers" => {
            let limits = cleanup::Limits { size: v["size"].as_u64().unwrap_or(100 << 20), before: 0 };
            let (all, _) = cleanup::find(&path(v, "root")?, limits, &paths(v, "keep"), &cancel, &|n| job.done.store(n, Relaxed))?;
            let list = all.iter().map(|f| {
                let kind = match f.kind {
                    cleanup::Kind::EmptyFolder => "folder",
                    cleanup::Kind::EmptyFile => "empty",
                    cleanup::Kind::BrokenLink => "link",
                    cleanup::Kind::File => "large",
                };
                json!({ "path": shown(&f.path), "kind": kind, "size": f.size, "touched": f.touched })
            });
            json!({ "found": list.collect::<Vec<_>>() })
        }
        "usage" => {
            let all = usage::scan(&path(v, "root")?, &cancel, &|_| {})?;
            let parts = all.root.children.iter().map(|n| json!({ "name": n.label(), "size": n.size, "files": n.files, "dir": n.is_dir }));
            json!({ "size": all.root.size, "files": all.root.files, "parts": parts.collect::<Vec<_>>() })
        }
        other => match files::run(&job, other, v)? {
            Some(done) => done,
            None => match show::run(&job, other, v)? {
                Some(done) => done,
                None => near::run(&job, other, v)?.with_context(|| format!("The engine can't do {other}"))?,
            },
        },
    })
}

fn packing(v: &Value) -> archive::Options {
    use archive::{Format, Level};
    let format = match v["format"].as_str() {
        Some("7z") => Format::SevenZ,
        Some("tar") => Format::Tar,
        Some("tar.gz" | "tgz") => Format::TarGz,
        Some("tar.bz2") => Format::TarBz2,
        Some("tar.xz") => Format::TarXz,
        Some("tar.zst") => Format::TarZst,
        _ => Format::Zip,
    };
    let level = match v["level"].as_str() {
        Some("fast") => Level::Fast,
        Some("best") => Level::Small,
        _ => Level::default(),
    };
    let password = v["password"].as_str().filter(|p| !p.is_empty()).map(str::to_owned);
    archive::Options { format, level, password, split: v["split"].as_u64().filter(|s| *s > 0), ..Default::default() }
}

/// Pictures and other things that are no text: a 1 and the bytes, or a 0 and what went wrong.
pub fn bytes(what: &str, args: &str) -> Vec<u8> {
    let work = || show::bytes(what, &serde_json::from_str(args).map_err(|e| anyhow!(e))?);
    let done = std::panic::catch_unwind(std::panic::AssertUnwindSafe(work)).unwrap_or_else(|_| Err(anyhow!("The engine stopped unexpectedly")));
    let (first, rest) = match done {
        Ok(all) => (1, all),
        Err(e) => (0, format!("{e:#}").into_bytes()),
    };
    let mut out = Vec::with_capacity(rest.len() + 1);
    out.push(first);
    out.extend(rest);
    out
}

/// The answer as text: `{"ok": …}`, or `{"error": …}` with `"locked"` when a password is missing or wrong.
pub fn answer(id: i64, what: &str, args: &str) -> String {
    let work = || run(id, what, &serde_json::from_str(args).map_err(|e| anyhow!(e))?);
    let done = std::panic::catch_unwind(std::panic::AssertUnwindSafe(work)).unwrap_or_else(|_| Err(anyhow!("The engine stopped unexpectedly")));
    match done {
        Ok(v) => json!({ "ok": v }).to_string(),
        Err(e) => {
            let locked = e.downcast_ref::<archive::Locked>().map(|l| if matches!(l, archive::Locked::Wrong) { "wrong" } else { "needed" });
            json!({ "error": format!("{e:#}"), "locked": locked }).to_string()
        }
    }
}

/// How far a job is, and what it found since the last time it was asked.
pub fn progress(id: i64) -> String {
    let Some(job) = jobs().lock().unwrap_or_else(|e| e.into_inner()).get(&id).cloned() else { return "{}".into() };
    let found = std::mem::take(&mut *job.found.lock().unwrap_or_else(|e| e.into_inner()));
    if job.counted.load(Relaxed) {
        let p = job.control.progress();
        let name = p.current.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
        return json!({ "done": p.bytes, "total": p.bytes_total, "files": p.files, "filesTotal": p.files_total, "name": name, "path": shown(&p.current), "paused": job.control.is_paused(), "found": found }).to_string();
    }
    let name = job.name.lock().unwrap_or_else(|e| e.into_inner()).clone();
    json!({ "done": job.done.load(Relaxed), "total": job.total.load(Relaxed), "name": name, "found": found }).to_string()
}

pub fn steer(id: i64, what: &str) {
    let job = job(id);
    match what {
        "cancel" => job.control.cancel(),
        "pause" => job.control.pause(true),
        "go" => job.control.pause(false),
        "forget" => {
            jobs().lock().unwrap_or_else(|e| e.into_inner()).remove(&id);
        }
        _ => {}
    }
}

mod java {
    use jni::JNIEnv;
    use jni::objects::{JClass, JString};
    use jni::sys::{jbyteArray, jlong, jstring};

    fn read(env: &mut JNIEnv, s: &JString) -> String {
        env.get_string(s).map(Into::into).unwrap_or_default()
    }

    fn give(env: &JNIEnv, s: String) -> jstring {
        env.new_string(s).map_or(std::ptr::null_mut(), |s| s.into_raw())
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_blackshadowde_foldo_engine_Native_call<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, id: jlong, what: JString<'a>, args: JString<'a>) -> jstring {
        let (what, args) = (read(&mut env, &what), read(&mut env, &args));
        give(&env, super::answer(id, &what, &args))
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_blackshadowde_foldo_engine_Native_bytes<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, what: JString<'a>, args: JString<'a>) -> jbyteArray {
        let (what, args) = (read(&mut env, &what), read(&mut env, &args));
        env.byte_array_from_slice(&super::bytes(&what, &args)).map_or(std::ptr::null_mut(), |a| a.into_raw())
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_blackshadowde_foldo_engine_Native_progress<'a>(env: JNIEnv<'a>, _: JClass<'a>, id: jlong) -> jstring {
        give(&env, super::progress(id))
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_blackshadowde_foldo_engine_Native_steer<'a>(mut env: JNIEnv<'a>, _: JClass<'a>, id: jlong, what: JString<'a>) {
        let what = read(&mut env, &what);
        super::steer(id, &what);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn ok(id: i64, what: &str, v: Value) -> Value {
        let all: Value = serde_json::from_str(&answer(id, what, &v.to_string())).unwrap();
        assert!(all["error"].is_null(), "{what}: {all}");
        all["ok"].clone()
    }

    #[test]
    fn copies_packs_and_finds() {
        let dir = tempfile::tempdir().unwrap();
        let at = |n: &str| dir.path().join(n).to_string_lossy().into_owned();
        std::fs::create_dir_all(at("a/deep")).unwrap();
        std::fs::create_dir(at("b")).unwrap();
        std::fs::write(at("a/one.txt"), "an invoice for March").unwrap();
        std::fs::write(at("a/deep/two.txt"), "something else").unwrap();
        std::fs::write(at("a/deep/photo.jpg"), vec![7; 9000]).unwrap();

        ok(1, "copy", json!({ "sources": [at("a")], "to": at("b") }));
        assert_eq!(std::fs::read_to_string(at("b/a/deep/two.txt")).unwrap(), "something else");
        // The same name again: both stay.
        ok(2, "copy", json!({ "sources": [at("a/one.txt")], "to": at("a") }));
        assert_eq!(std::fs::read_dir(at("a")).unwrap().count(), 3);

        let zip = ok(3, "pack", json!({ "sources": [at("a")], "to": at("a.zip") }))["made"][0].as_str().unwrap().to_owned();
        let inside = ok(4, "entries", json!({ "file": zip }));
        assert_eq!(inside["entries"][0]["name"], "a");
        std::fs::create_dir(at("out")).unwrap();
        ok(5, "extract", json!({ "file": zip, "to": at("out") }));
        assert!(dir.path().join("out/a/one.txt").exists());

        ok(6, "search", json!({ "root": at("a"), "query": "two" }));
        let found: Value = serde_json::from_str(&progress(6)).unwrap();
        assert_eq!(found["found"][0]["name"], "two.txt");
        ok(7, "search", json!({ "root": at("a/deep"), "query": "something", "contents": true }));
        let found: Value = serde_json::from_str(&progress(7)).unwrap();
        assert!(found["found"][0]["line"].as_str().unwrap().contains("something"));

        let same = ok(8, "duplicates", json!({ "root": dir.path() }));
        assert!(!same["groups"].as_array().unwrap().is_empty());
        ok(9, "move", json!({ "sources": [at("b/a")], "to": at("out") , "taken": "both" }));
        assert!(!dir.path().join("b/a").exists());
        ok(10, "delete", json!({ "sources": [at("out")] }));
        assert!(!dir.path().join("out").exists());
    }

    #[test]
    fn changes_many_and_takes_them_back() {
        let dir = tempfile::tempdir().unwrap();
        let at = |n: &str| dir.path().join(n).to_string_lossy().into_owned();
        for n in ["b 1.txt", "b 2.txt", "b 10.txt"] {
            std::fs::write(at(n), n).unwrap();
        }
        let all = json!([at("b 1.txt"), at("b 2.txt"), at("b 10.txt")]);
        let plan = ok(40, "renamePlan", json!({ "sources": all, "template": "Trip {nn}", "case": "upper" }));
        assert_eq!(plan["lines"][1]["name"], "TRIP 02.txt");
        let pairs: Vec<Value> = plan["lines"].as_array().unwrap().iter().map(|l| json!([l["old"], at(l["name"].as_str().unwrap())])).collect();
        let done = ok(41, "rename", json!({ "pairs": pairs }));
        assert!(dir.path().join("TRIP 03.txt").exists(), "{done}");
        ok(42, "undo", json!({ "undo": done["undo"] }));
        assert!(dir.path().join("b 10.txt").exists());
        ok(43, "duplicate", json!({ "sources": [at("b 1.txt")] }));
        assert_eq!(std::fs::read_dir(dir.path()).unwrap().count(), 4);
        ok(44, "dates", json!({ "sources": [at("b 1.txt")], "modified": { "at": 1_000_000_000 } }));
        let sums = ok(45, "sums", json!({ "file": at("b 2.txt") }));
        assert_eq!(sums["sums"][2][1].as_str().unwrap().len(), 64);
        let list = ok(46, "below", json!({ "root": dir.path() }));
        assert_eq!(list["entries"].as_array().unwrap().len(), 4);
        ok(47, "listing", json!({ "to": at("list.csv"), "title": "x", "form": "csv", "head": ["Name", "Size"], "rows": [["a", "1"]] }));
        std::fs::create_dir_all(at("l")).unwrap();
        std::fs::create_dir_all(at("r")).unwrap();
        std::fs::write(at("l/new.txt"), "one\ntwo\nthree\n").unwrap();
        let two = ok(48, "compare", json!({ "left": at("l"), "right": at("r") }));
        assert_eq!(two["found"][0]["act"], "copy");
        ok(49, "bringInStep", json!({ "left": at("l"), "right": at("r"), "ticked": ["new.txt"] }));
        std::fs::write(at("r/new.txt"), "one\n2\nthree\n").unwrap();
        let rows = ok(50, "diff", json!({ "left": at("l/new.txt"), "right": at("r/new.txt") }));
        assert_eq!(rows["rows"][1]["k"], "changed");
        let map = ok(51, "map", json!({ "root": dir.path() }));
        assert!(map["parts"].as_array().unwrap().iter().any(|p| p["name"] == "l" && p["dir"] == true), "{map}");
    }

    #[test]
    fn shows_files() {
        let dir = tempfile::tempdir().unwrap();
        let at = |n: &str| dir.path().join(n).to_string_lossy().into_owned();
        std::fs::write(at("a.md"), "# Plan\n\nSome **bold** words with a [link](https://example.org).\n\n- one\n- two\n\n| a | b |\n|---|---|\n| 1 | 2 |\n").unwrap();
        let d = ok(60, "show", json!({ "file": at("a.md") }));
        assert_eq!(d["as"], "paper");
        let all = ok(61, "blocks", json!({ "open": d["open"], "from": 0, "count": 50 }));
        let text = all.to_string();
        assert!(text.contains("Plan") && text.contains("table") && text.contains("example.org"), "{text}");
        ok(62, "close", json!({ "open": d["open"] }));

        std::fs::write(at("a.csv"), "name,size\nx,12\ny,40\n").unwrap();
        let d = ok(63, "show", json!({ "file": at("a.csv") }));
        assert_eq!((d["as"].as_str(), d["sheets"][0]["rows"].as_u64()), (Some("sheets"), Some(3)));
        ok(64, "setCell", json!({ "file": at("a.csv"), "row": 1, "column": 1, "text": "13" }));
        assert!(std::fs::read_to_string(at("a.csv")).unwrap().contains("x,13"));

        std::fs::write(at("a.json"), r#"{"name": "Foldo", "list": [1, 2, {"deep": true}]}"#).unwrap();
        let d = ok(65, "show", json!({ "file": at("a.json") }));
        let kids = ok(66, "kids", json!({ "open": d["open"] }));
        assert_eq!((kids["kids"][0]["key"].as_str(), kids["kids"][1]["folds"].as_bool()), (Some("name"), Some(true)));
        assert_eq!(ok(67, "kids", json!({ "open": d["open"], "of": kids["kids"][1]["id"] }))["all"], 3);

        std::fs::write(at("a.txt"), "first\r\nsecond\r\n").unwrap();
        assert_eq!(ok(68, "show", json!({ "file": at("a.txt") }))["as"], "text");
        let t = ok(69, "text", json!({ "file": at("a.txt") }));
        assert_eq!(t["text"], "first\nsecond\n");
        ok(70, "save", json!({ "open": t["open"], "text": "new\nsecond\n" }));
        assert_eq!(std::fs::read(at("a.txt")).unwrap(), b"new\r\nsecond\r\n");

        std::fs::write(at("a.stl"), "solid a\nfacet normal 0 0 1\nouter loop\nvertex 0 0 0\nvertex 1 0 0\nvertex 0 1 0\nendloop\nendfacet\nendsolid a\n").unwrap();
        let m = ok(71, "show", json!({ "file": at("a.stl") }));
        assert_eq!(m["triangles"], 1);
        let picture = bytes("model", &json!({ "open": m["open"], "w": 64, "h": 48 }).to_string());
        assert_eq!((picture[0], picture.len()), (1, 1 + 9 + 64 * 48 * 4));

        std::fs::write(at("a.vcf"), "BEGIN:VCARD\nVERSION:3.0\nFN:Mira Holt\nTEL;TYPE=CELL:123\nEND:VCARD\n").unwrap();
        assert_eq!(ok(72, "show", json!({ "file": at("a.vcf") }))["contacts"][0]["name"], "Mira Holt");
        std::fs::write(at("a.ics"), "BEGIN:VCALENDAR\nBEGIN:VEVENT\nSUMMARY:Dinner\nDTSTART:20270105T190000Z\nEND:VEVENT\nEND:VCALENDAR\n").unwrap();
        assert_eq!(ok(73, "show", json!({ "file": at("a.ics") }))["events"][0]["title"], "Dinner");
        std::fs::write(at("a.eml"), "From: Mira <mira@example.org>\nTo: you@example.org\nSubject: Hello\n\nSome words\n").unwrap();
        assert_eq!(ok(74, "show", json!({ "file": at("a.eml") }))["title"], "Hello");
        std::fs::write(at("a.srt"), "1\n00:00:01,000 --> 00:00:02,500\nHi there\n").unwrap();
        assert_eq!(ok(75, "subtitles", json!({ "file": at("a.srt") }))["lines"][0], json!([1000, 2500, "Hi there"]));
        std::fs::write(at("a.bin"), [0u8, 200, 3, 7, 0, 1, 255, 9].repeat(200)).unwrap();
        assert_eq!(ok(76, "show", json!({ "file": at("a.bin") }))["as"], "bytes");
    }

    #[test]
    fn changes_archives() {
        let dir = tempfile::tempdir().unwrap();
        let at = |n: &str| dir.path().join(n).to_string_lossy().into_owned();
        std::fs::write(at("one.txt"), "one").unwrap();
        std::fs::write(at("two.txt"), "two").unwrap();
        ok(80, "pack", json!({ "sources": [at("one.txt")], "to": at("a.zip"), "level": "best" }));
        ok(81, "changeArchive", json!({ "file": at("a.zip"), "how": "add", "sources": [at("two.txt")], "into": "" }));
        assert_eq!(ok(82, "test", json!({ "file": at("a.zip") }))["files"], 2);
        ok(83, "repack", json!({ "file": at("a.zip"), "to": at("a.7z"), "format": "7z" }));
        assert_eq!(ok(84, "details", json!({ "file": at("a.7z") }))["files"], 2);
        ok(85, "changeArchive", json!({ "file": at("a.zip"), "how": "remove", "members": ["one.txt"] }));
        assert_eq!(ok(86, "entries", json!({ "file": at("a.zip") }))["entries"].as_array().unwrap().len(), 1);
        std::fs::write(at("large.dat"), vec![5; 3000]).unwrap();
        let parts = ok(87, "split", json!({ "file": at("large.dat"), "size": 1000 }));
        assert_eq!(parts["made"].as_array().unwrap().len(), 3);
        std::fs::remove_file(at("large.dat")).unwrap();
        ok(88, "join", json!({ "file": parts["made"][0] }));
        assert_eq!(std::fs::metadata(at("large.dat")).unwrap().len(), 3000);
    }

    #[test]
    fn asks_for_the_password() {
        let dir = tempfile::tempdir().unwrap();
        let at = |n: &str| dir.path().join(n).to_string_lossy().into_owned();
        std::fs::write(at("secret.txt"), "hidden words").unwrap();
        let file = ok(20, "pack", json!({ "sources": [at("secret.txt")], "to": at("s.zip"), "password": "right" }))["made"][0].as_str().unwrap().to_owned();
        std::fs::create_dir(at("out")).unwrap();
        // Packing remembers nothing for the one who opens it, or it does and opens at once: both end with the file.
        let first: Value = serde_json::from_str(&answer(21, "extract", &json!({ "file": file, "to": at("out") }).to_string())).unwrap();
        if first["locked"] == "needed" {
            ok(22, "unlock", json!({ "file": file, "password": "right" }));
            ok(23, "extract", json!({ "file": file, "to": at("out") }));
        }
        assert_eq!(std::fs::read_to_string(at("out/secret.txt")).unwrap(), "hidden words");
    }
}
