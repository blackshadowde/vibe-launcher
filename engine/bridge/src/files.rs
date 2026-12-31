// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

//! Changing many files at once, and finding out about them.

use crate::{Job, entry, path, paths, shown, text};
use anyhow::{Context, Result, anyhow, bail};
use obsidra_core::archive::{self, Clash};
use obsidra_core::ops::info::{self, When};
use obsidra_core::ops::sums::{self, Algo};
use obsidra_core::ops::{self, Answer, Choice, Control, Report, Request, Undo};
use obsidra_core::rename::{self, Case, Rule};
use obsidra_core::{Cancel, Entry, below, compare, diff, listing, meta, notes, picture, songs, usage};
use serde_json::{Value, json};
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::sync::atomic::Ordering::Relaxed;

/// What a change did. `undo` is handed back as it is to turn it around.
pub fn told(report: &Report) -> Value {
    json!({
        "made": report.made.iter().map(|p| shown(p)).collect::<Vec<_>>(),
        "skipped": report.skipped,
        "cancelled": report.cancelled,
        "failed": report.failed.iter().map(|f| json!({ "path": shown(&f.path), "why": f.why })).collect::<Vec<_>>(),
        "undo": report.undo.as_ref().filter(|u| !u.steps.is_empty()).and_then(|u| serde_json::to_string(u).ok()),
        "label": report.undo.as_ref().map(|u| u.label.clone()),
    })
}

fn steps(label: &str, made: &Path, steps: Vec<ops::Step>) -> Value {
    let undo = Undo { label: label.into(), steps };
    json!({ "made": [shown(made)], "failed": [], "undo": serde_json::to_string(&undo).ok(), "label": label })
}

fn entries(v: &Value, key: &str) -> Result<Vec<Arc<Entry>>> {
    let all: Vec<_> = paths(v, key).iter().filter_map(|p| obsidra_core::list::entry_for(p)).map(Arc::new).collect();
    if all.is_empty() { bail!("Nothing was chosen") }
    Ok(all)
}

fn keep_both(_: &ops::Conflict) -> Choice {
    Choice { answer: Answer::KeepBoth, for_all: false }
}

fn change(request: &Request, ctl: &Control) -> Value {
    told(&ops::run(request, ctl, &keep_both))
}

fn rule(v: &Value) -> Rule {
    let word = |key: &str| v[key].as_str().unwrap_or("").to_owned();
    let on = |key: &str| v[key].as_bool().unwrap_or(false);
    Rule {
        template: word("template"),
        find: word("find"),
        replace: word("replace"),
        regex: on("regex"),
        match_case: on("matchCase"),
        extension: on("extension"),
        case: match v["case"].as_str() {
            Some("lower") => Case::Lower,
            Some("upper") => Case::Upper,
            Some("title") => Case::Title,
            Some("sentence") => Case::Sentence,
            _ => Case::Keep,
        },
        trim: on("trim"),
        start: v["start"].as_u64().unwrap_or(1),
    }
}

fn when(v: &Value) -> Option<When> {
    v["at"].as_i64().map(When::At).or_else(|| v["shift"].as_i64().map(When::Shift))
}

fn way(v: &Value) -> compare::Way {
    match v["way"].as_str() {
        Some("right") => compare::Way::ToRight,
        Some("left") => compare::Way::ToLeft,
        _ => compare::Way::Both,
    }
}

fn difference(d: &compare::Difference, way: compare::Way) -> Value {
    use compare::{Act, State};
    let plan = compare::plan(d.state, way);
    json!({
        "path": shown(&d.path),
        "left": d.left.as_ref().map(entry),
        "right": d.right.as_ref().map(entry),
        "state": match d.state { State::OnlyLeft => "left", State::OnlyRight => "right", State::LeftNewer => "leftNewer", State::RightNewer => "rightNewer", State::Different => "different" },
        "files": d.files,
        "bytes": d.bytes,
        "act": match plan.act { Act::Copy => "copy", Act::Replace => "replace", Act::Remove => "remove", Act::Leave => "leave" },
        "toRight": plan.right,
        "safe": plan.is_safe(),
    })
}

fn node(n: &usage::Node) -> Value {
    json!({ "name": n.label(), "size": n.size, "files": n.files, "dir": n.is_dir })
}

fn song_field(name: &str) -> Option<songs::Field> {
    use songs::Field::*;
    Some(match name {
        "title" => Title,
        "artist" => Artist,
        "album" => Album,
        "albumArtist" => AlbumArtist,
        "genre" => Genre,
        "track" => Track,
        "year" => Year,
        _ => return None,
    })
}

pub fn run(job: &Job, what: &str, v: &Value) -> Result<Option<Value>> {
    let ctl = &job.control;
    let cancel: Cancel = ctl.canceller().clone();
    let tell = |p: archive::Progress| job.tell(p);
    Ok(Some(match what {
        // ---- changes, all of which can be taken back
        "duplicate" => {
            job.counted.store(true, Relaxed);
            change(&Request::Duplicate(paths(v, "sources")), ctl)
        }
        "rename" | "sort" => {
            job.counted.store(true, Relaxed);
            let pairs: Vec<(PathBuf, PathBuf)> = v["pairs"].as_array().into_iter().flatten().filter_map(|p| Some((p[0].as_str()?.into(), p[1].as_str()?.into()))).collect();
            if pairs.is_empty() {
                bail!("There is nothing to change");
            }
            change(&if what == "rename" { Request::Rename(pairs) } else { Request::Sort(pairs) }, ctl)
        }
        "newFile" => {
            let to = path(v, "path")?;
            change(&Request::NewFile { path: to, contents: v["text"].as_str().unwrap_or("").as_bytes().to_vec() }, ctl)
        }
        "newFolder" => change(&Request::NewFolder(path(v, "path")?), ctl),
        "dates" => change(&Request::Dates { paths: paths(v, "sources"), modified: when(&v["modified"]), opened: when(&v["opened"]) }, ctl),
        "tagSongs" => {
            let fields = v["fields"].as_object().into_iter().flatten().filter_map(|(k, t)| Some((song_field(k)?, t.as_str()?.trim().to_owned()))).collect::<Vec<_>>();
            if let Some(wrong) = fields.iter().find_map(|(f, t)| songs::problem(*f, t)) {
                bail!(wrong);
            }
            let cover = match v["cover"].as_str() {
                Some("") => Some(songs::Cover::Remove),
                Some(file) => Some(songs::Cover::Put(std::fs::read(file)?)),
                None => None,
            };
            change(&Request::Songs { files: paths(v, "sources"), change: songs::Change { fields, cover } }, ctl)
        }
        "undo" => {
            job.counted.store(true, Relaxed);
            let undo: Undo = serde_json::from_str(text(v, "undo")?)?;
            told(&ops::undo(&undo, ctl))
        }
        "turn" => {
            let file = path(v, "file")?;
            let done = picture::turn(&file, v["clockwise"].as_bool().unwrap_or(true), &cancel)?;
            steps("Turn the picture", &file, done)
        }
        "strip" => {
            let file = path(v, "file")?;
            match picture::strip(&file)? {
                Some(done) => steps("Take out personal details", &file, done),
                None => json!({ "made": [], "failed": [], "nothing": true }),
            }
        }

        // ---- finding out
        "renamePlan" => {
            let all = entries(v, "sources")?;
            let rule = rule(v);
            if rule.reads_files() {
                meta::learn(&all, meta::Need::MEDIA, None, &cancel);
            }
            match rename::plan(&all, &rule) {
                Ok(lines) => json!({ "lines": lines.iter().map(|l| json!({ "old": shown(&l.old), "name": l.name.to_string_lossy(), "problem": l.problem, "changes": l.changes(), "standIn": l.stand_in })).collect::<Vec<_>>() }),
                Err(wrong) => json!({ "lines": [], "wrong": wrong }),
            }
        }
        "measure" => {
            let all = paths(v, "sources");
            let sum = info::Usage::default();
            info::measure(&all, &sum, ctl);
            json!({ "files": sum.files.load(Relaxed), "folders": sum.folders.load(Relaxed), "bytes": sum.bytes.load(Relaxed), "onDisk": sum.on_disk.load(Relaxed), "locked": sum.locked.load(Relaxed) })
        }
        "sums" => {
            job.counted.store(true, Relaxed);
            let file = path(v, "file")?;
            ctl.add_total(1, std::fs::metadata(&file)?.len());
            let algos = [Algo::Md5, Algo::Sha1, Algo::Sha256, Algo::Sha512, Algo::Blake3];
            let all = sums::digest(&file, &algos, ctl)?;
            json!({ "sums": algos.iter().zip(all).map(|(a, s)| json!([a.title(), s])).collect::<Vec<_>>() })
        }
        "song" => {
            let file = path(v, "file")?;
            let song = songs::read(&file)?;
            let names = ["title", "artist", "album", "albumArtist", "genre", "track", "year"];
            let mut out = json!({ "canEdit": songs::can_edit(&shown(&file)), "cover": song.cover.is_some() });
            for (name, value) in names.iter().zip(&song.fields) {
                out[*name] = json!(value);
            }
            out
        }
        "notes" => {
            let got = notes::of(&path(v, "file")?);
            json!({ "stars": got.stars, "comment": got.comment })
        }
        "below" => {
            let most = v["most"].as_u64().unwrap_or(5000) as usize;
            let got = std::sync::Mutex::new(vec![]);
            let end = Cancel::default();
            let walked = below::run(&path(v, "root")?, v["hidden"].as_bool().unwrap_or(false), &end, &|batch| {
                let mut got = got.lock().unwrap_or_else(|e| e.into_inner());
                got.extend(batch.iter().filter(|e| !e.is_dir()).map(entry));
                if got.len() >= most || cancel.is_cancelled() {
                    end.cancel();
                }
            });
            let mut got = got.into_inner().unwrap_or_else(|e| e.into_inner());
            if got.is_empty() {
                walked?;
            }
            let cut = got.len() > most;
            got.truncate(most);
            json!({ "entries": got, "cut": cut })
        }
        "listing" => {
            let form = match v["form"].as_str() {
                Some("csv") => listing::Form::Csv,
                Some("html") => listing::Form::Html,
                _ => listing::Form::Text,
            };
            let rows: Vec<Vec<String>> = v["rows"].as_array().into_iter().flatten().map(|r| r.as_array().into_iter().flatten().map(|c| c.as_str().unwrap_or("").to_owned()).collect()).collect();
            let head: Vec<&str> = v["head"].as_array().into_iter().flatten().filter_map(Value::as_str).collect();
            let text = listing::write(form, text(v, "title")?, &head, &rows);
            change(&Request::NewFile { path: path(v, "to")?, contents: text.into_bytes() }, ctl)
        }
        "map" => {
            // Kept by the app that asks again for a folder further down.
            let all = usage::scan(&path(v, "root")?, &cancel, &|n| job.done.store(n.files, Relaxed))?;
            let n = &all.root;
            let mut parts: Vec<Value> = n.children.iter().take(60).map(|c| {
                let mut one = node(c);
                one["kids"] = c.children.iter().take(12).map(|k| node(k)).collect();
                one
            }).collect();
            let more: u64 = n.children.iter().skip(60).map(|c| c.size).sum::<u64>() + n.rest.size;
            let files: u64 = n.children.iter().skip(60).map(|c| c.files).sum::<u64>() + n.rest.files;
            if more > 0 {
                parts.push(json!({ "name": "Smaller files", "size": more, "files": files, "dir": false, "rest": true }));
            }
            json!({ "size": n.size, "files": n.files, "parts": parts })
        }

        // ---- two of them beside each other
        "compare" => {
            let way = way(v);
            let got = compare::compare(&path(v, "left")?, &path(v, "right")?, v["hidden"].as_bool().unwrap_or(false), v["contents"].as_bool().unwrap_or(false), &cancel)?;
            json!({ "same": got.same, "unread": got.unread.len(), "found": got.found.iter().take(3000).map(|d| difference(d, way)).collect::<Vec<_>>(), "all": got.found.len() })
        }
        "bringInStep" => {
            job.counted.store(true, Relaxed);
            let (left, right) = (path(v, "left")?, path(v, "right")?);
            let way = way(v);
            let ticked = paths(v, "ticked");
            let got = compare::compare(&left, &right, v["hidden"].as_bool().unwrap_or(false), v["contents"].as_bool().unwrap_or(false), &cancel)?;
            let plans: Vec<(&Path, compare::Plan)> = got.found.iter().filter(|d| ticked.contains(&d.path)).map(|d| (d.path.as_path(), compare::plan(d.state, way))).collect();
            change(&compare::request(&left, &right, &plans), ctl)
        }
        "diff" => {
            let read = |key: &str| -> Result<String> {
                let (bytes, _) = obsidra_core::text::read(&path(v, key)?, 8 << 20)?;
                let coding = obsidra_core::text::detect(&bytes, true).context("Only files with text can be compared line by line")?;
                let (words, _) = obsidra_core::text::decode(&bytes, coding);
                Ok(obsidra_core::text::Ends::of(&words).plain(words))
            };
            let (a, b) = (read("left")?, read("right")?);
            let (a, b): (Vec<&str>, Vec<&str>) = (a.lines().collect(), b.lines().collect());
            let cut = |t: &str| t.chars().take(600).collect::<String>();
            let rows = diff::lines(&a, &b);
            let changed = rows.iter().filter(|r| !matches!(r, diff::Row::Same(..))).count();
            let mut out: Vec<Value> = vec![];
            for (i, row) in rows.iter().enumerate() {
                // Far from any change nobody has to read it.
                let near = rows[i.saturating_sub(3)..(i + 4).min(rows.len())].iter().any(|r| !matches!(r, diff::Row::Same(..)));
                if !near {
                    match out.last_mut() {
                        Some(last) if last["k"] == "gap" => last["n"] = json!(last["n"].as_u64().unwrap_or(0) + 1),
                        _ => out.push(json!({ "k": "gap", "n": 1 })),
                    }
                    continue;
                }
                out.push(match *row {
                    diff::Row::Same(x, y) => json!({ "k": "same", "a": x + 1, "b": y + 1, "x": cut(a[x]) }),
                    diff::Row::Gone(x) => json!({ "k": "gone", "a": x + 1, "x": cut(a[x]) }),
                    diff::Row::New(y) => json!({ "k": "new", "b": y + 1, "y": cut(b[y]) }),
                    diff::Row::Changed(x, y) => {
                        let (p, q) = diff::within(a[x], b[y]);
                        json!({ "k": "changed", "a": x + 1, "b": y + 1, "x": cut(a[x]), "y": cut(b[y]), "p": [after(a[x], p.0), after(a[x], p.1)], "q": [after(b[y], q.0), after(b[y], q.1)] })
                    }
                });
                if out.len() > 6000 {
                    break;
                }
            }
            json!({ "rows": out, "changed": changed })
        }

        // ---- archives
        "details" => {
            let d = archive::details(&path(v, "file")?)?;
            json!({ "files": d.files, "folders": d.folders, "size": d.size, "packed": d.packed, "methods": d.methods, "locked": d.locked, "solid": d.solid, "comment": d.comment, "canChange": archive::may_change(&path(v, "file")?) })
        }
        "test" => {
            let t = archive::test(&path(v, "file")?, &cancel, &tell)?;
            json!({ "files": t.files, "bytes": t.bytes })
        }
        "changeArchive" => {
            let file = path(v, "file")?;
            let change = match text(v, "how")? {
                "add" => archive::Change::Add { sources: paths(v, "sources"), into: PathBuf::from(v["into"].as_str().unwrap_or("")), clash: Clash::KeepBoth },
                "remove" => archive::Change::Remove(paths(v, "members")),
                "rename" => archive::Change::Rename(vec![(path(v, "from")?, path(v, "to")?)]),
                "newFolder" => archive::Change::NewFolder(path(v, "to")?),
                "update" => archive::Change::Update { member: path(v, "member")?, with: path(v, "with")? },
                other => bail!("The engine can't do {other}"),
            };
            let done = archive::change(&file, &change, &cancel, &tell)?;
            steps("Change the archive", &file, done)
        }
        "split" => {
            let made = archive::split(&path(v, "file")?, v["size"].as_u64().filter(|s| *s > 0).context("The size is missing")?, &cancel, &tell)?;
            json!({ "made": made.iter().map(|p| shown(p)).collect::<Vec<_>>() })
        }
        "join" => json!({ "made": [shown(&archive::join(&path(v, "file")?, &cancel, &tell)?)] }),
        _ => return Ok(None),
    }))
}

/// Where a place in the bytes of a text is for Java, which counts pairs of bytes.
pub fn utf16(text: &str, at: usize) -> usize {
    let at = (0..=at.min(text.len())).rev().find(|i| text.is_char_boundary(*i)).unwrap_or(0);
    text[..at].encode_utf16().count()
}

/// The same for a number of letters.
fn after(text: &str, letters: usize) -> usize {
    text.chars().take(letters).map(char::len_utf16).sum()
}

pub fn gone(what: &str) -> anyhow::Error {
    anyhow!("{what} is no longer open")
}
