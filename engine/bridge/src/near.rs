// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

//! Files for others nearby: a page any browser opens, and LocalSend. Both live until the app stops them.

use crate::{Job, path, paths, shown, text};
use anyhow::{Context, Result};
use obsidra_core::localsend::{self, Device, Identity, Me, Net, Station};
use obsidra_core::share::{self, Share};
use serde_json::{Value, json};
use std::collections::{HashMap, VecDeque};
use std::sync::atomic::{AtomicU64, Ordering::Relaxed};
use std::sync::{Arc, Mutex, MutexGuard, OnceLock};

enum Offer {
    Web(share::Offer),
    Send(localsend::Offer),
}

#[derive(Default)]
struct Near {
    page: Option<Share>,
    station: Option<Station>,
    devices: Vec<Device>,
    offers: HashMap<u64, Offer>,
    news: VecDeque<Value>,
}

fn near() -> MutexGuard<'static, Near> {
    static ALL: OnceLock<Mutex<Near>> = OnceLock::new();
    ALL.get_or_init(Mutex::default).lock().unwrap_or_else(|e| e.into_inner())
}

fn next() -> u64 {
    static NEXT: AtomicU64 = AtomicU64::new(1);
    NEXT.fetch_add(1, Relaxed)
}

fn device(d: &Device) -> Value {
    json!({ "name": d.name, "model": d.model, "kind": d.kind, "id": d.fingerprint })
}

pub fn run(job: &Job, what: &str, v: &Value) -> Result<Option<Value>> {
    let cancel = job.control.canceller().clone();
    let tell = |p| job.tell(p);
    Ok(Some(match what {
        "pageStart" => {
            // The old one lets go of the port first.
            drop(near().page.take());
            let how = share::Options { at: None, into: v["into"].as_str().map(Into::into), thumb: Box::new(|_| None) };
            let page = Share::start(&paths(v, "files"), how, |event| match event {
                share::Event::Moved => {}
                share::Event::Arrived(file) => near().news.push_back(json!({ "arrived": shown(&file) })),
                share::Event::Offered(offer) => {
                    let id = next();
                    let mut near = near();
                    near.news.push_back(json!({ "offer": id, "from": offer.device, "files": offer.files.len(), "bytes": offer.files.iter().map(|f| f.1).sum::<u64>(), "name": offer.files.first().map(|f| f.0.clone()) }));
                    near.offers.insert(id, Offer::Web(offer));
                }
            })?;
            let link = page.link().to_owned();
            near().page = Some(page);
            json!({ "link": link })
        }
        "pageStop" => {
            let page = near().page.take();
            drop(page);
            json!({})
        }
        "pageInto" => {
            if let Some(page) = &near().page {
                page.set_into(v["into"].as_str().map(Into::into));
            }
            json!({})
        }
        "stationStart" => {
            drop(near().station.take());
            near().devices.clear();
            let me = Arc::new(Me { name: text(v, "name")?.to_owned(), identity: Identity::load(&path(v, "identity")?)? });
            let station = Station::start(me, Net::default(), path(v, "into")?, |event| match event {
                localsend::Event::Found(d) => {
                    let mut near = near();
                    match near.devices.iter_mut().find(|o| o.fingerprint == d.fingerprint) {
                        Some(old) => *old = d,
                        None => near.devices.push(d),
                    }
                }
                localsend::Event::Offered(offer) => {
                    let id = next();
                    let mut near = near();
                    near.news.push_back(json!({ "offer": id, "from": offer.from, "files": offer.files.len(), "bytes": offer.total(), "name": offer.files.first().map(|f| shown(&f.0)) }));
                    near.offers.insert(id, Offer::Send(offer));
                }
            })?;
            station.set_receiving(v["receiving"].as_bool().unwrap_or(false));
            station.set_looking(v["looking"].as_bool().unwrap_or(false));
            near().station = Some(station);
            json!({})
        }
        "stationSet" => {
            if let Some(s) = &near().station {
                s.set_receiving(v["receiving"].as_bool().unwrap_or(false));
                s.set_looking(v["looking"].as_bool().unwrap_or(false));
            }
            json!({})
        }
        "stationStop" => {
            let station = near().station.take();
            drop(station);
            near().devices.clear();
            json!({})
        }
        "nearNews" => {
            let mut near = near();
            let news: Vec<Value> = near.news.drain(..).collect();
            // Offers that were taken back are no longer asked about.
            let gone: Vec<u64> = near.offers.iter().filter(|(_, o)| matches!(o, Offer::Send(o) if o.withdrawn())).map(|(id, _)| *id).collect();
            gone.iter().for_each(|id| _ = near.offers.remove(id));
            let visits: Vec<Value> = near.page.as_ref().map(Share::visits).unwrap_or_default().iter().map(|p| json!({ "device": p.device, "file": p.file, "sent": p.sent, "total": p.total, "running": p.running, "incoming": p.incoming })).collect();
            json!({ "news": news, "gone": gone, "visits": visits, "devices": near.devices.iter().map(device).collect::<Vec<_>>() })
        }
        "answer" => {
            let offer = near().offers.remove(&v["offer"].as_u64().unwrap_or(0));
            match offer.filter(|_| v["yes"].as_bool().unwrap_or(false)) {
                Some(Offer::Web(o)) => {
                    o.accept();
                    json!({ "made": [] })
                }
                Some(Offer::Send(o)) => {
                    let got = o.accept(&cancel, &tell)?;
                    json!({ "made": got.items.iter().map(|p| shown(p)).collect::<Vec<_>>(), "files": got.files, "expected": got.expected })
                }
                None => json!({ "made": [] }),
            }
        }
        "send" => {
            let (me, to) = {
                let near = near();
                let me = near.station.as_ref().context("Sharing is switched off")?.me().clone();
                let to = near.devices.iter().find(|d| Some(d.fingerprint.as_str()) == v["to"].as_str()).cloned().context("That device is no longer there")?;
                (me, to)
            };
            let pin = v["pin"].as_str().filter(|p| !p.is_empty());
            match localsend::send(&me, &to, &paths(v, "sources"), pin, &cancel, &tell) {
                Ok(n) => json!({ "sent": n }),
                Err(e) => match e.downcast_ref::<localsend::Refusal>() {
                    Some(localsend::Refusal::Pin) => json!({ "pin": true }),
                    _ => return Err(e),
                },
            }
        }
        _ => return Ok(None),
    }))
}
