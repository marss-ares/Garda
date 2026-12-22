//! Motorul de rețea + audio. Rulează în fire separate de interfață.

use std::collections::{HashMap, VecDeque};
use std::net::{SocketAddr, UdpSocket};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{sync_channel, Receiver, RecvTimeoutError, SyncSender};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::{Duration, Instant};

use opus::{Application, Bitrate, Channels, Decoder, Encoder};

use crate::audio::{self, VirtualMic, VSINK};
use crate::protocol::*;
use crate::settings::{MicSettings, StreamSettings};

// Generos: telefonul poate întârzia mesajele când Wi-Fi-ul lui doarme puțin.
const CLIENT_TIMEOUT: Duration = Duration::from_secs(10);

#[derive(Clone, Debug)]
pub struct ClientInfo {
    pub name: String,
    pub flags: u8,
    pub last_seen: Instant,
    pub sent_packets: u64,
    pub mic_packets: u64,
    pub mic_lost: u64,
}

#[derive(Default)]
pub struct Status {
    pub capture: String,
    pub mic: String,
    pub virtual_mic: String,
    pub mic_latency_ms: f32,
    pub mic_dropped: u64,
    pub mic_target_ms: u32,
}

pub struct Shared {
    pub stream: Mutex<StreamSettings>,
    pub mic: Mutex<MicSettings>,
    pub clients: Mutex<HashMap<SocketAddr, ClientInfo>>,
    pub status: Mutex<Status>,
    pub log: Mutex<VecDeque<String>>,
    pub running: AtomicBool,
}

impl Shared {
    pub fn log(&self, msg: impl Into<String>) {
        let msg = msg.into();
        eprintln!("{msg}");
        let mut l = self.log.lock().unwrap();
        l.push_back(msg);
        while l.len() > 50 {
            l.pop_front();
        }
    }
}

pub struct Engine {
    pub shared: Arc<Shared>,
    pub control: Option<Arc<crate::control::Control>>,
    ctrl_running: Arc<AtomicBool>,
    threads: Vec<thread::JoinHandle<()>>,
}

impl Engine {
    pub fn start() -> std::io::Result<Engine> {
        let shared = Arc::new(Shared {
            stream: Mutex::new(StreamSettings::default()),
            mic: Mutex::new(MicSettings::default()),
            clients: Mutex::new(HashMap::new()),
            status: Mutex::new(Status::default()),
            log: Mutex::new(VecDeque::new()),
            running: AtomicBool::new(true),
        });
        let sock = UdpSocket::bind(("0.0.0.0", PORT))?;
        sock.set_read_timeout(Some(Duration::from_millis(200)))?;
        let _ = set_low_delay_tos(&sock);
        shared.log(format!("Ascult pe portul UDP {PORT}"));

        let (mic_tx, mic_rx) = sync_channel::<Vec<u8>>(64);
        let mut threads = Vec::new();
        {
            let (s, sock) = (shared.clone(), sock.try_clone()?);
            threads.push(thread::Builder::new().name("net-recv".into()).spawn(move || recv_loop(s, sock, mic_tx)).unwrap());
        }
        {
            let (s, sock) = (shared.clone(), sock.try_clone()?);
            threads.push(thread::Builder::new().name("pc-capture".into()).spawn(move || capture_loop(s, sock)).unwrap());
        }
        {
            let s = shared.clone();
            threads.push(thread::Builder::new().name("mic-play".into()).spawn(move || mic_loop(s, mic_rx)).unwrap());
        }
        // ecranul PC-ului pe telefon (TCP 51516)
        crate::screen::start(shared.clone());
        let ctrl_running = Arc::new(AtomicBool::new(true));
        let s2 = shared.clone();
        let control = match crate::control::Control::start(ctrl_running.clone(), move |m| s2.log(m)) {
            Ok(c) => Some(c),
            Err(e) => {
                shared.log(format!("Nu pot porni tastatura/clipboard (TCP {PORT}): {e}"));
                None
            }
        };
        if let Some(c) = &control {
            if let Some(e) = &c.keyboard.lock().unwrap().uinput_error {
                shared.log(format!("Tastatura virtuală (uinput) indisponibilă: {e}"));
            }
        }
        Ok(Engine { shared, control, ctrl_running, threads })
    }

    pub fn stop(&mut self) {
        self.shared.running.store(false, Ordering::SeqCst);
        self.ctrl_running.store(false, Ordering::SeqCst);
        for t in self.threads.drain(..) {
            let _ = t.join();
        }
    }
}

impl Drop for Engine {
    fn drop(&mut self) {
        self.stop();
    }
}

/// Marchează pachetele ca "low delay" (DSCP EF) — ajută pe unele routere Wi-Fi (WMM voice).
#[cfg(windows)]
fn set_low_delay_tos(_sock: &UdpSocket) -> std::io::Result<()> {
    Ok(()) // Windows ignoră IP_TOS pentru aplicații obișnuite
}

#[cfg(not(windows))]
fn set_low_delay_tos(sock: &UdpSocket) -> std::io::Result<()> {
    use std::os::fd::AsRawFd;
    let tos: libc_int = 0xB8;
    let r = unsafe { setsockopt(sock.as_raw_fd(), 0 /*IPPROTO_IP*/, 1 /*IP_TOS*/, &tos as *const _ as *const _, 4) };
    if r == 0 { Ok(()) } else { Err(std::io::Error::last_os_error()) }
}
#[allow(non_camel_case_types)]
type libc_int = i32;
#[cfg(not(windows))]
unsafe extern "C" {
    fn setsockopt(fd: i32, level: i32, name: i32, val: *const std::ffi::c_void, len: u32) -> i32;
}

pub fn hostname() -> String {
    std::fs::read_to_string("/proc/sys/kernel/hostname").map(|s| s.trim().to_string()).unwrap_or_else(|_| "linux".into())
}

fn recv_loop(s: Arc<Shared>, sock: UdpSocket, mic_tx: SyncSender<Vec<u8>>) {
    let mut buf = vec![0u8; 65536];
    let mut last_cleanup = Instant::now();
    while s.running.load(Ordering::Relaxed) {
        if last_cleanup.elapsed() > Duration::from_millis(500) {
            last_cleanup = Instant::now();
            let mut c = s.clients.lock().unwrap();
            let gone: Vec<_> = c.iter().filter(|(_, i)| i.last_seen.elapsed() > CLIENT_TIMEOUT).map(|(a, _)| *a).collect();
            for a in gone {
                let i = c.remove(&a).unwrap();
                drop(c);
                s.log(format!("Client deconectat (timeout): {} {a}", i.name));
                c = s.clients.lock().unwrap();
            }
        }
        let (n, from) = match sock.recv_from(&mut buf) {
            Ok(v) => v,
            Err(_) => continue,
        };
        let pkt = &buf[..n];
        match packet_type(pkt) {
            Some(T_AUDIO) => {
                if let Some(c) = s.clients.lock().unwrap().get_mut(&from) {
                    c.last_seen = Instant::now();
                }
                // dacă firul de redare e în urmă, aruncăm (mai bine pierdere decât întârziere)
                let _ = mic_tx.try_send(pkt.to_vec());
            }
            Some(T_HELLO) if n >= 5 => {
                let flags = pkt[4];
                let name = String::from_utf8_lossy(&pkt[5..]).to_string();
                let mut c = s.clients.lock().unwrap();
                let new = !c.contains_key(&from);
                let e = c.entry(from).or_insert(ClientInfo {
                    name: name.clone(),
                    flags,
                    last_seen: Instant::now(),
                    sent_packets: 0,
                    mic_packets: 0,
                    mic_lost: 0,
                });
                e.flags = flags;
                e.name = name.clone();
                e.last_seen = Instant::now();
                drop(c);
                if new {
                    s.log(format!("Client conectat: {name} {from} (sunet PC: {}, microfon: {})",
                        da_nu(flags & F_WANT_SPEAKER != 0), da_nu(flags & F_SEND_MIC != 0)));
                }
            }
            Some(T_BYE) => {
                if let Some(i) = s.clients.lock().unwrap().remove(&from) {
                    s.log(format!("Client deconectat: {} {from}", i.name));
                }
            }
            Some(T_PING) => {
                let mut out = pkt.to_vec();
                out[3] = T_PONG;
                let _ = sock.send_to(&out, from);
            }
            Some(T_DISCOVER) => {
                let mut out = header(T_DISCOVER_REPLY).to_vec();
                out.extend_from_slice(hostname().as_bytes());
                let _ = sock.send_to(&out, from);
            }
            _ => {}
        }
    }
}

fn da_nu(b: bool) -> &'static str {
    if b { "da" } else { "nu" }
}

fn set_status(s: &Shared, f: impl FnOnce(&mut Status)) {
    f(&mut s.status.lock().unwrap());
}

/// Captează sunetul PC-ului și îl trimite la clienții care îl vor.
fn capture_loop(s: Arc<Shared>, sock: UdpSocket) {
    let mut cur: Option<(StreamSettings, audio::Stream, Option<Encoder>)> = None;
    let mut seq: u32 = 0;
    let mut raw = Vec::new();
    let mut pcm: Vec<i16> = Vec::new();
    let mut enc_buf = vec![0u8; 4000];
    let mut pkt = Vec::with_capacity(8000);
    let mut targets: Vec<SocketAddr> = Vec::new();
    let mut last_err = Instant::now() - Duration::from_secs(10);
    let mut n_read: u64 = 0;
    // ieșirea audio implicită: dacă se schimbă (căști, HDMI, Bluetooth...), redeschidem captura
    let mut sink = current_sink();
    let mut sink_checked = Instant::now();

    while s.running.load(Ordering::Relaxed) {
        targets.clear();
        targets.extend(
            s.clients.lock().unwrap().iter().filter(|(_, c)| c.flags & F_WANT_SPEAKER != 0).map(|(a, _)| *a),
        );
        if targets.is_empty() {
            if cur.take().is_some() {
                set_status(&s, |st| st.capture = "oprit (niciun client)".into());
            }
            thread::sleep(Duration::from_millis(30));
            continue;
        }

        if sink_checked.elapsed() > Duration::from_secs(2) {
            sink_checked = Instant::now();
            let now = current_sink();
            if now != sink {
                s.log(format!("Ieșirea audio s-a schimbat: {} -> {}", sink.as_deref().unwrap_or("?"), now.as_deref().unwrap_or("?")));
                sink = now;
                cur = None;
            }
        }
        let want = *s.stream.lock().unwrap();
        if cur.as_ref().map(|c| c.0) != Some(want) {
            cur = None;
            match open_stream(want) {
                Ok((pa, enc)) => {
                    set_status(&s, |st| st.capture = format!("activ – {} {}", want.codec_name(),
                        if want.codec == CODEC_OPUS { format!("{} kbps", want.bitrate_kbps) } else { String::new() }));
                    cur = Some((want, pa, enc));
                }
                Err(e) => {
                    if last_err.elapsed() > Duration::from_secs(5) {
                        s.log(format!("Eroare captură: {e}"));
                        last_err = Instant::now();
                    }
                    set_status(&s, |st| st.capture = format!("eroare: {e}"));
                    thread::sleep(Duration::from_millis(500));
                    continue;
                }
            }
        }
        let (st, pa, enc) = cur.as_mut().unwrap();
        let ch = st.channels();
        let fs = st.frame_samples();
        raw.resize(fs * ch as usize * 2, 0);
        if let Err(e) = pa.read(&mut raw) {
            s.log(format!("Eroare citire audio: {e}"));
            cur = None;
            continue;
        }
        n_read += 1;
        // Dacă s-a strâns întârziere în buffer-ul de captură, o aruncăm.
        if n_read % 50 == 0 {
            if let Ok(lat) = pa.get_latency() {
                let frame_us = st.frame_tenth_ms as u64 * 100;
                if lat.0 > frame_us * 3 + 15_000 {
                    let _ = pa.flush();
                }
            }
        }

        let payload: &[u8] = if let Some(enc) = enc.as_mut() {
            pcm.clear();
            pcm.extend(raw.chunks_exact(2).map(|b| i16::from_le_bytes([b[0], b[1]])));
            match enc.encode(&pcm, &mut enc_buf) {
                Ok(n) => &enc_buf[..n],
                Err(e) => {
                    s.log(format!("Eroare Opus: {e}"));
                    continue;
                }
            }
        } else {
            &raw
        };
        write_audio(&mut pkt, &AudioHeader { seq, codec: st.codec, channels: ch, frame_samples: fs as u16 }, payload);
        seq = seq.wrapping_add(1);
        for a in &targets {
            let _ = sock.send_to(&pkt, a);
        }
        let mut c = s.clients.lock().unwrap();
        for a in &targets {
            if let Some(ci) = c.get_mut(a) {
                ci.sent_packets += 1;
            }
        }
    }
}

fn current_sink() -> Option<String> {
    audio::current_sink()
}

fn open_stream(st: StreamSettings) -> anyhow::Result<(audio::Stream, Option<Encoder>)> {
    let pa = audio::open_capture(st.channels(), st.frame_samples())?;
    let enc = if st.codec == CODEC_OPUS {
        let ch = if st.stereo { Channels::Stereo } else { Channels::Mono };
        let mut e = Encoder::new(SAMPLE_RATE, ch, Application::LowDelay)?;
        e.set_bitrate(Bitrate::Bits(st.bitrate_kbps as i32 * 1000))?;
        e.set_vbr(false)?;
        Some(e)
    } else {
        None
    };
    Ok((pa, enc))
}

/// Primește microfonul telefonului și îl redă în microfonul virtual.
fn mic_loop(s: Arc<Shared>, rx: Receiver<Vec<u8>>) {
    struct Out {
        pa: audio::Stream,
        channels: u8,
        buffer_ms: u32,
        frame_samples: usize,
    }
    let mut vmic: Option<VirtualMic> = None;
    let mut vmic_wanted: Option<bool> = None;
    let mut out: Option<Out> = None;
    let mut decoders: HashMap<u8, Decoder> = HashMap::new();
    let mut last_seq: Option<u32> = None;
    let mut last_pkt = Instant::now();
    let mut pcm = vec![0i16; 5760 * 2];
    let mut bytes: Vec<u8> = Vec::new();
    let mut count: u64 = 0;
    let mut dropping = false;
    let mut auto = crate::jitter::AutoBuffer::new();
    let mut auto_ms: u32 = 30;
    let mut auto_changed = Instant::now();

    while s.running.load(Ordering::Relaxed) {
        let ms = *s.mic.lock().unwrap();
        if vmic_wanted != Some(ms.virtual_mic) {
            vmic_wanted = Some(ms.virtual_mic);
            out = None;
            vmic = None;
            if ms.virtual_mic {
                match VirtualMic::create() {
                    Ok(v) => {
                        vmic = Some(v);
                        set_status(&s, |st| st.virtual_mic = "„Garda-Microfon-Telefon” e disponibil în aplicații".into());
                    }
                    Err(e) => {
                        s.log(format!("Nu pot crea microfonul virtual: {e}"));
                        set_status(&s, |st| st.virtual_mic = format!("eroare: {e}"));
                    }
                }
            } else {
                set_status(&s, |st| st.virtual_mic = "dezactivat – sunetul se aude în difuzoare".into());
            }
        }

        let pkt = match rx.recv_timeout(Duration::from_millis(300)) {
            Ok(p) => p,
            Err(RecvTimeoutError::Timeout) => {
                if out.is_some() && last_pkt.elapsed() > Duration::from_secs(2) {
                    out = None;
                    last_seq = None;
                    set_status(&s, |st| st.mic = "inactiv".into());
                }
                continue;
            }
            Err(RecvTimeoutError::Disconnected) => break,
        };
        last_pkt = Instant::now();
        let Some((h, payload)) = parse_audio(&pkt) else { continue };
        let fs = h.frame_samples as usize;
        if fs == 0 || fs > 5760 {
            continue;
        }

        // pierderi / ordine
        let mut lost = 0u32;
        if let Some(l) = last_seq {
            if h.seq.wrapping_sub(l) > u32::MAX / 2 && l.wrapping_sub(h.seq) > 500 {
                // telefonul a repornit fluxul și numără iar de la 0
                last_seq = None;
                auto.reset();
            }
        }
        if let Some(l) = last_seq {
            let d = h.seq.wrapping_sub(l);
            if d == 0 || d > u32::MAX / 2 {
                continue; // duplicat sau întârziat -> ignorăm
            }
            lost = d - 1;
        }
        last_seq = Some(h.seq);

        // buffer automat: redeschidem redarea doar la schimbări clare (fiecare redeschidere = mic click)
        auto.on_packet(h.seq, fs as f64 * 1000.0 / SAMPLE_RATE as f64);
        let a = ((auto.target_ms / 5.0).ceil() * 5.0) as u32;
        if a > auto_ms || (a + 10 <= auto_ms && auto_changed.elapsed() > Duration::from_secs(15)) {
            auto_ms = a;
            auto_changed = Instant::now();
        }
        let want_buf = if ms.auto_buffer { auto_ms } else { ms.buffer_ms };
        set_status(&s, |st| st.mic_target_ms = want_buf);

        if out.as_ref().map(|o| (o.channels, o.buffer_ms, o.frame_samples)) != Some((h.channels, want_buf, fs)) {
            let dev = if vmic.is_some() { Some(VSINK) } else { None };
            match audio::open_playback(h.channels, want_buf, fs, dev) {
                Ok(pa) => {
                    out = Some(Out { pa, channels: h.channels, buffer_ms: want_buf, frame_samples: fs });
                    set_status(&s, |st| st.mic = format!("primesc – {}", if h.codec == CODEC_OPUS { "Opus" } else { "PCM" }));
                }
                Err(e) => {
                    s.log(format!("{e}"));
                    thread::sleep(Duration::from_millis(500));
                    continue;
                }
            }
        }
        let o = out.as_mut().unwrap();
        let ch = h.channels as usize;

        bytes.clear();
        match h.codec {
            CODEC_OPUS => {
                let dec = match decoders.entry(h.channels) {
                    std::collections::hash_map::Entry::Occupied(e) => e.into_mut(),
                    std::collections::hash_map::Entry::Vacant(v) => {
                        let c = if ch == 2 { Channels::Stereo } else { Channels::Mono };
                        match Decoder::new(SAMPLE_RATE, c) {
                            Ok(d) => v.insert(d),
                            Err(_) => continue,
                        }
                    }
                };
                // ascundem pachetele pierdute (PLC), maxim 3
                for _ in 0..lost.min(3) {
                    if let Ok(n) = dec.decode(&[], &mut pcm[..fs * ch], false) {
                        for v in &pcm[..n * ch] {
                            bytes.extend_from_slice(&v.to_le_bytes());
                        }
                    }
                }
                match dec.decode(payload, &mut pcm, false) {
                    Ok(n) => {
                        for v in &pcm[..n * ch] {
                            bytes.extend_from_slice(&v.to_le_bytes());
                        }
                    }
                    Err(_) => continue,
                }
            }
            CODEC_PCM16 => bytes.extend_from_slice(&payload[..payload.len() & !1]),
            _ => continue,
        }

        // control al întârzierii: dacă buffer-ul a crescut peste țintă, aruncăm cadre
        count += 1;
        if count % 10 == 0 {
            if let Ok(lat) = o.pa.get_latency() {
                let lat_ms = lat.0 as f32 / 1000.0;
                let target = o.buffer_ms as f32;
                if lat_ms > target + target.max(20.0) {
                    dropping = true;
                } else if lat_ms <= target {
                    dropping = false;
                }
                set_status(&s, |st| st.mic_latency_ms = lat_ms);
            }
        }
        if dropping {
            set_status(&s, |st| st.mic_dropped += 1);
            continue;
        }
        if let Err(e) = o.pa.write(&bytes) {
            s.log(format!("Eroare redare: {e}"));
            out = None;
        }
        // statistici pe client (nu avem adresa aici; aproximăm pe primul client care trimite mic)
        if let Some(c) = s.clients.lock().unwrap().values_mut().find(|c| c.flags & F_SEND_MIC != 0) {
            c.mic_packets += 1;
            c.mic_lost += lost as u64;
        }
    }
}
