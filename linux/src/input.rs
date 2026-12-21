//! Scrierea pe PC a textului venit de la telefon.
//!
//! Ordinea metodelor:
//!  1. uinput: o tastatură virtuală la nivel de kernel. Merge pe X11 și pe Wayland, în orice desktop,
//!     cu întârziere minimă. Cere acces la /dev/uinput (se activează o singură dată din interfață).
//!  2. xdotool (X11), ydotool sau wtype (Wayland), dacă sunt instalate.
//! Caracterele care nu sunt ASCII (ă, ș, emoji…) merg prin xdotool/wtype dacă există,
//! altfel prin clipboard + Ctrl+V.

use evdev::uinput::VirtualDevice;
use evdev::{AttributeSet, InputEvent, KeyCode};
use std::process::Command;
use std::thread;
use std::time::Duration;

use crate::clip::Clip;

// coduri speciale din protocol (vezi PROTOCOL.md)
pub mod sk {
    pub const BACKSPACE: u8 = 1;
    pub const ENTER: u8 = 2;
    pub const TAB: u8 = 3;
    pub const ESC: u8 = 4;
    pub const LEFT: u8 = 5;
    pub const RIGHT: u8 = 6;
    pub const UP: u8 = 7;
    pub const DOWN: u8 = 8;
    pub const DELETE: u8 = 9;
    pub const HOME: u8 = 10;
    pub const END: u8 = 11;
    pub const PGUP: u8 = 12;
    pub const PGDN: u8 = 13;
    #[allow(dead_code)]
    pub const F1: u8 = 20; // ... F12 = 31
    pub const VOL_UP: u8 = 40;
    pub const VOL_DOWN: u8 = 41;
    pub const MUTE: u8 = 42;
    pub const PLAY_PAUSE: u8 = 43;
    pub const NEXT: u8 = 44;
    pub const PREV: u8 = 45;
    pub const SPACE: u8 = 50;
}
pub const MOD_CTRL: u8 = 1;
pub const MOD_SHIFT: u8 = 2;
pub const MOD_ALT: u8 = 4;
pub const MOD_SUPER: u8 = 8;

const K_LEFTCTRL: u16 = 29;
const K_LEFTSHIFT: u16 = 42;
const K_LEFTALT: u16 = 56;
const K_LEFTMETA: u16 = 125;

/// Cod de tastă Linux pentru un cod special din protocol.
fn special_keycode(code: u8) -> Option<u16> {
    Some(match code {
        sk::BACKSPACE => 14,
        sk::ENTER => 28,
        sk::TAB => 15,
        sk::ESC => 1,
        sk::LEFT => 105,
        sk::RIGHT => 106,
        sk::UP => 103,
        sk::DOWN => 108,
        sk::DELETE => 111,
        sk::HOME => 102,
        sk::END => 107,
        sk::PGUP => 104,
        sk::PGDN => 109,
        c @ 20..=29 => 59 + (c - 20) as u16, // F1..F10
        30 => 87,                             // F11
        31 => 88,                             // F12
        sk::VOL_UP => 115,
        sk::VOL_DOWN => 114,
        sk::MUTE => 113,
        sk::PLAY_PAUSE => 164,
        sk::NEXT => 163,
        sk::PREV => 165,
        sk::SPACE => 57,
        _ => return None,
    })
}

fn special_xname(code: u8) -> Option<String> {
    Some(match code {
        sk::BACKSPACE => "BackSpace".into(),
        sk::ENTER => "Return".into(),
        sk::TAB => "Tab".into(),
        sk::ESC => "Escape".into(),
        sk::LEFT => "Left".into(),
        sk::RIGHT => "Right".into(),
        sk::UP => "Up".into(),
        sk::DOWN => "Down".into(),
        sk::DELETE => "Delete".into(),
        sk::HOME => "Home".into(),
        sk::END => "End".into(),
        sk::PGUP => "Prior".into(),
        sk::PGDN => "Next".into(),
        c @ 20..=31 => format!("F{}", c - 19),
        sk::VOL_UP => "XF86AudioRaiseVolume".into(),
        sk::VOL_DOWN => "XF86AudioLowerVolume".into(),
        sk::MUTE => "XF86AudioMute".into(),
        sk::PLAY_PAUSE => "XF86AudioPlay".into(),
        sk::NEXT => "XF86AudioNext".into(),
        sk::PREV => "XF86AudioPrev".into(),
        sk::SPACE => "space".into(),
        _ => return None,
    })
}

/// Caracter ASCII -> (cod tastă, cu Shift) pentru aranjamentul US (și RO standard, la ASCII).
fn ascii_key(c: char) -> Option<(u16, bool)> {
    const ROW_QWERTY: &str = "qwertyuiop"; // 16..25
    const ROW_ASDF: &str = "asdfghjkl"; // 30..38
    const ROW_ZXCV: &str = "zxcvbnm"; // 44..50
    let lower = c.to_ascii_lowercase();
    if c.is_ascii_alphabetic() {
        let shift = c.is_ascii_uppercase();
        if let Some(i) = ROW_QWERTY.find(lower) {
            return Some((16 + i as u16, shift));
        }
        if let Some(i) = ROW_ASDF.find(lower) {
            return Some((30 + i as u16, shift));
        }
        if let Some(i) = ROW_ZXCV.find(lower) {
            return Some((44 + i as u16, shift));
        }
    }
    Some(match c {
        '1'..='9' => (2 + (c as u16 - '1' as u16), false),
        '0' => (11, false),
        '!' => (2, true),
        '@' => (3, true),
        '#' => (4, true),
        '$' => (5, true),
        '%' => (6, true),
        '^' => (7, true),
        '&' => (8, true),
        '*' => (9, true),
        '(' => (10, true),
        ')' => (11, true),
        '-' => (12, false),
        '_' => (12, true),
        '=' => (13, false),
        '+' => (13, true),
        '[' => (26, false),
        '{' => (26, true),
        ']' => (27, false),
        '}' => (27, true),
        ';' => (39, false),
        ':' => (39, true),
        '\'' => (40, false),
        '"' => (40, true),
        '`' => (41, false),
        '~' => (41, true),
        '\\' => (43, false),
        '|' => (43, true),
        ',' => (51, false),
        '<' => (51, true),
        '.' => (52, false),
        '>' => (52, true),
        '/' => (53, false),
        '?' => (53, true),
        ' ' => (57, false),
        '\n' => (28, false),
        '\t' => (15, false),
        _ => return None,
    })
}

fn have(cmd: &str) -> bool {
    Command::new("sh").arg("-c").arg(format!("command -v {cmd} >/dev/null 2>&1")).status().is_ok_and(|s| s.success())
}

/// wtype merge doar pe compozitoare wlroots (Sway, Hyprland…), nu pe GNOME / KDE.
fn wtype_works() -> bool {
    let d = std::env::var("XDG_CURRENT_DESKTOP").unwrap_or_default().to_lowercase();
    !(d.contains("gnome") || d.contains("kde") || d.contains("plasma")) && have("wtype")
}

fn is_wayland() -> bool {
    std::env::var_os("WAYLAND_DISPLAY").is_some()
        || std::env::var("XDG_SESSION_TYPE").is_ok_and(|v| v == "wayland")
}

pub enum Backend {
    Uinput(VirtualDevice),
    Xdotool,
    Ydotool,
    Wtype,
    None,
}

pub struct Keyboard {
    backend: Backend,
    /// pentru caractere non-ASCII când tastatura principală e uinput
    unicode_helper: Option<&'static str>,
    pub uinput_error: Option<String>,
}

impl Keyboard {
    pub fn new() -> Keyboard {
        let wayland = is_wayland();
        let unicode_helper = if !wayland && have("xdotool") {
            Some("xdotool")
        } else if wayland && wtype_works() {
            Some("wtype")
        } else {
            None
        };
        let (backend, uinput_error) = match make_uinput() {
            Ok(d) => (Backend::Uinput(d), None),
            Err(e) => {
                let b = if !wayland && have("xdotool") {
                    Backend::Xdotool
                } else if have("ydotool") {
                    Backend::Ydotool
                } else if wayland && wtype_works() {
                    Backend::Wtype
                } else {
                    Backend::None
                };
                (b, Some(e.to_string()))
            }
        };
        Keyboard { backend, unicode_helper, uinput_error }
    }

    pub fn describe(&self) -> String {
        match &self.backend {
            Backend::Uinput(_) => format!(
                "activă (tastatură virtuală uinput{})",
                self.unicode_helper.map(|h| format!(", diacritice prin {h}")).unwrap_or_default()
            ),
            Backend::Xdotool => "activă (xdotool, X11)".into(),
            Backend::Ydotool => "activă (ydotool)".into(),
            Backend::Wtype => "activă (wtype, Wayland)".into(),
            Backend::None => "INACTIVĂ: apasă „Activează tastatura”".into(),
        }
    }

    pub fn is_uinput(&self) -> bool {
        matches!(self.backend, Backend::Uinput(_))
    }

    pub fn type_text(&mut self, text: &str, clip: &Clip) {
        match &mut self.backend {
            Backend::Uinput(dev) => {
                let mut pending = String::new();
                for c in text.chars() {
                    if let Some((k, shift)) = ascii_key(c) {
                        if !pending.is_empty() {
                            type_unicode(dev, self.unicode_helper, &pending, clip);
                            pending.clear();
                        }
                        let mods = if shift { MOD_SHIFT } else { 0 };
                        tap(dev, k, mods);
                    } else if c != '\r' {
                        pending.push(c);
                    }
                }
                if !pending.is_empty() {
                    type_unicode(dev, self.unicode_helper, &pending, clip);
                }
            }
            Backend::Xdotool => run("xdotool", &["type", "--clearmodifiers", "--delay", xdo_delay(text), "--", text]),
            Backend::Ydotool => run("ydotool", &["type", "--", text]),
            Backend::Wtype => run("wtype", &["--", text]),
            Backend::None => {}
        }
    }

    /// Tastă specială (code != 0) sau combinație cu un caracter (ex. Ctrl + c).
    pub fn key(&mut self, mods: u8, code: u8, ch: Option<char>) {
        match &mut self.backend {
            Backend::Uinput(dev) => {
                let k = if code != 0 {
                    special_keycode(code)
                } else {
                    ch.and_then(|c| ascii_key(c.to_ascii_lowercase())).map(|(k, _)| k)
                };
                if let Some(k) = k {
                    tap(dev, k, mods);
                }
            }
            Backend::Xdotool | Backend::Ydotool | Backend::Wtype => {
                let name = if code != 0 { special_xname(code) } else { ch.map(|c| c.to_ascii_lowercase().to_string()) };
                let Some(name) = name else { return };
                let mut combo = String::new();
                if mods & MOD_CTRL != 0 { combo += "ctrl+"; }
                if mods & MOD_ALT != 0 { combo += "alt+"; }
                if mods & MOD_SHIFT != 0 { combo += "shift+"; }
                if mods & MOD_SUPER != 0 { combo += "super+"; }
                combo += &name;
                match self.backend {
                    Backend::Xdotool => run("xdotool", &["key", "--clearmodifiers", &combo]),
                    Backend::Wtype => {
                        // wtype: -M ctrl -k Return -m ctrl
                        let mut args: Vec<String> = Vec::new();
                        let ms = [(MOD_CTRL, "ctrl"), (MOD_ALT, "alt"), (MOD_SHIFT, "shift"), (MOD_SUPER, "logo")];
                        for (m, n) in ms { if mods & m != 0 { args.push("-M".into()); args.push(n.into()); } }
                        if code != 0 { args.push("-k".into()); args.push(name.clone()); } else { args.push(name.clone()); }
                        for (m, n) in ms { if mods & m != 0 { args.push("-m".into()); args.push(n.into()); } }
                        let a: Vec<&str> = args.iter().map(|s| s.as_str()).collect();
                        run("wtype", &a);
                    }
                    Backend::Ydotool => {
                        // ydotool folosește coduri de tastă: 29:1 46:1 46:0 29:0
                        let k = if code != 0 { special_keycode(code) } else { ch.and_then(|c| ascii_key(c.to_ascii_lowercase())).map(|(k, _)| k) };
                        if let Some(k) = k {
                            let mut seq = Vec::new();
                            let mk = [(MOD_CTRL, K_LEFTCTRL), (MOD_SHIFT, K_LEFTSHIFT), (MOD_ALT, K_LEFTALT), (MOD_SUPER, K_LEFTMETA)];
                            for (m, kc) in mk { if mods & m != 0 { seq.push(format!("{kc}:1")); } }
                            seq.push(format!("{k}:1"));
                            seq.push(format!("{k}:0"));
                            for (m, kc) in mk.iter().rev() { if mods & m != 0 { seq.push(format!("{kc}:0")); } }
                            let mut a = vec!["key"];
                            a.extend(seq.iter().map(|s| s.as_str()));
                            run("ydotool", &a);
                        }
                    }
                    _ => {}
                }
            }
            Backend::None => {}
        }
    }
}

/// xdotool remapează o tastă pentru caracterele non-ASCII; cu pauză 0 le pierde.
fn xdo_delay(text: &str) -> &'static str {
    if text.is_ascii() { "0" } else { "6" }
}

fn run(cmd: &str, args: &[&str]) {
    let mut c = Command::new(cmd);
    c.args(args);
    // xdotool/wtype citesc textul după locale; fără UTF-8 strică diacriticele
    let utf8 = ["LC_ALL", "LC_CTYPE", "LANG"].iter().find_map(|k| std::env::var(k).ok().filter(|v| !v.is_empty()))
        .is_some_and(|v| v.to_lowercase().contains("utf"));
    if !utf8 {
        c.env("LC_ALL", "C.UTF-8");
    }
    if let Err(e) = c.status() {
        eprintln!("{cmd}: {e}");
    }
}

fn make_uinput() -> std::io::Result<VirtualDevice> {
    let mut keys = AttributeSet::<KeyCode>::new();
    for k in 1..=255u16 {
        keys.insert(KeyCode(k));
    }
    let dev = VirtualDevice::builder()?.name("AudioTransfer Tastatura Telefon").with_keys(&keys)?.build()?;
    // desktop-ul are nevoie de un moment ca să "vadă" tastatura nouă
    thread::sleep(Duration::from_millis(300));
    Ok(dev)
}

fn ev(code: u16, value: i32) -> InputEvent {
    InputEvent::new(1 /* EV_KEY */, code, value)
}

fn tap(dev: &mut VirtualDevice, key: u16, mods: u8) {
    let mk = [(MOD_CTRL, K_LEFTCTRL), (MOD_SHIFT, K_LEFTSHIFT), (MOD_ALT, K_LEFTALT), (MOD_SUPER, K_LEFTMETA)];
    let mut down = Vec::with_capacity(6);
    for (m, k) in mk {
        if mods & m != 0 {
            down.push(ev(k, 1));
        }
    }
    down.push(ev(key, 1));
    let _ = dev.emit(&down);
    let mut up = vec![ev(key, 0)];
    for (m, k) in mk.iter().rev() {
        if mods & m != 0 {
            up.push(ev(*k, 0));
        }
    }
    let _ = dev.emit(&up);
}

static PASTE_GEN: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);
static PASTE_SAVED: std::sync::Mutex<Option<String>> = std::sync::Mutex::new(None);

fn type_unicode(dev: &mut VirtualDevice, helper: Option<&str>, s: &str, clip: &Clip) {
    match helper {
        Some("xdotool") => run("xdotool", &["type", "--delay", xdo_delay(s), "--", s]),
        Some("wtype") => run("wtype", &["--", s]),
        _ => {
            // fără ajutor: punem textul în clipboard și apăsăm Ctrl+V, apoi refacem clipboard-ul.
            // Clipboard-ul original îl salvăm o singură dată pe „rafală” și îl punem la loc doar
            // după ce nu mai lipim nimic o vreme. Altfel, la scris rapid, restaurarea veche
            // ar suprascrie cuvântul următor înainte să fie lipit.
            use std::sync::atomic::Ordering::SeqCst;
            {
                let mut saved = PASTE_SAVED.lock().unwrap();
                if saved.is_none() {
                    *saved = Some(clip.get().unwrap_or_default());
                }
            }
            let my_gen = PASTE_GEN.fetch_add(1, SeqCst) + 1;
            clip.set_wait(s.to_string());
            thread::sleep(Duration::from_millis(30));
            tap(dev, 47 /* V */, MOD_CTRL);
            // aplicația cere conținutul clipboard-ului asincron: îi lăsăm timp înainte de următoarele taste
            thread::sleep(Duration::from_millis(80));
            let c = clip.clone();
            thread::spawn(move || {
                thread::sleep(Duration::from_millis(800));
                if PASTE_GEN.load(SeqCst) == my_gen {
                    if let Some(old) = PASTE_SAVED.lock().unwrap().take() {
                        c.set(old);
                    }
                }
            });
        }
    }
}

/// Comanda care dă acces la /dev/uinput utilizatorului logat (se rulează o dată, cu parolă).
pub fn enable_uinput_access() -> std::io::Result<bool> {
    let script = r#"set -e
modprobe uinput || true
echo 'KERNEL=="uinput", SUBSYSTEM=="misc", TAG+="uaccess", OPTIONS+="static_node=uinput"' > /etc/udev/rules.d/60-audiotransfer-uinput.rules
echo uinput > /etc/modules-load.d/audiotransfer-uinput.conf
udevadm control --reload-rules
udevadm trigger --name-match=uinput || udevadm trigger
"#;
    let st = Command::new("pkexec").args(["sh", "-c", script]).status()?;
    thread::sleep(Duration::from_millis(800));
    Ok(st.success())
}
