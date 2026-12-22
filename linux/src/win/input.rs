//! Windows: textul de la telefon scris prin SendInput (caractere Unicode direct, orice limbă).

use windows_sys::Win32::UI::Input::KeyboardAndMouse::*;

use crate::clip::Clip;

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

/// (tastă virtuală, e „extinsă”)
fn special_vk(code: u8) -> Option<(u16, bool)> {
    Some(match code {
        sk::BACKSPACE => (VK_BACK, false),
        sk::ENTER => (VK_RETURN, false),
        sk::TAB => (VK_TAB, false),
        sk::ESC => (VK_ESCAPE, false),
        sk::LEFT => (VK_LEFT, true),
        sk::RIGHT => (VK_RIGHT, true),
        sk::UP => (VK_UP, true),
        sk::DOWN => (VK_DOWN, true),
        sk::DELETE => (VK_DELETE, true),
        sk::HOME => (VK_HOME, true),
        sk::END => (VK_END, true),
        sk::PGUP => (VK_PRIOR, true),
        sk::PGDN => (VK_NEXT, true),
        c @ 20..=31 => (VK_F1 + (c - 20) as u16, false),
        sk::VOL_UP => (VK_VOLUME_UP, true),
        sk::VOL_DOWN => (VK_VOLUME_DOWN, true),
        sk::MUTE => (VK_VOLUME_MUTE, true),
        sk::PLAY_PAUSE => (VK_MEDIA_PLAY_PAUSE, true),
        sk::NEXT => (VK_MEDIA_NEXT_TRACK, true),
        sk::PREV => (VK_MEDIA_PREV_TRACK, true),
        sk::SPACE => (VK_SPACE, false),
        _ => return None,
    })
}

fn kb(vk: u16, scan: u16, flags: u32) -> INPUT {
    INPUT {
        r#type: INPUT_KEYBOARD,
        Anonymous: INPUT_0 { ki: KEYBDINPUT { wVk: vk, wScan: scan, dwFlags: flags, time: 0, dwExtraInfo: 0 } },
    }
}

fn send(v: &[INPUT]) {
    if v.is_empty() { return; }
    unsafe { SendInput(v.len() as u32, v.as_ptr(), std::mem::size_of::<INPUT>() as i32) };
}

pub struct Keyboard {
    pub uinput_error: Option<String>,
}

impl Keyboard {
    pub fn new() -> Keyboard { Keyboard { uinput_error: None } }

    pub fn describe(&self) -> String { "activă (Windows SendInput)".into() }

    /// Pe Windows tastatura merge direct, fără activare.
    pub fn is_uinput(&self) -> bool { true }

    pub fn type_text(&mut self, text: &str, _clip: &Clip) {
        let mut v = Vec::new();
        for c in text.chars() {
            match c {
                '\r' => {}
                '\n' => { v.push(kb(VK_RETURN, 0, 0)); v.push(kb(VK_RETURN, 0, KEYEVENTF_KEYUP)); }
                _ => {
                    let mut b = [0u16; 2];
                    for u in c.encode_utf16(&mut b).iter() {
                        v.push(kb(0, *u, KEYEVENTF_UNICODE));
                        v.push(kb(0, *u, KEYEVENTF_UNICODE | KEYEVENTF_KEYUP));
                    }
                }
            }
        }
        send(&v);
    }

    pub fn key(&mut self, mods: u8, code: u8, ch: Option<char>) {
        let (vk, ext) = if code != 0 {
            match special_vk(code) { Some(k) => k, None => return }
        } else {
            let Some(c) = ch else { return };
            let r = unsafe { VkKeyScanW(c as u16) };
            if r == -1 { return; }
            ((r as u16) & 0xFF, false)
        };
        let ms = [(MOD_CTRL, VK_CONTROL), (MOD_SHIFT, VK_SHIFT), (MOD_ALT, VK_MENU), (MOD_SUPER, VK_LWIN)];
        let mut v = Vec::new();
        for (m, k) in ms { if mods & m != 0 { v.push(kb(k, 0, 0)); } }
        let f = if ext { KEYEVENTF_EXTENDEDKEY } else { 0 };
        v.push(kb(vk, 0, f));
        v.push(kb(vk, 0, f | KEYEVENTF_KEYUP));
        for (m, k) in ms.iter().rev() { if mods & m != 0 { v.push(kb(*k, 0, KEYEVENTF_KEYUP)); } }
        send(&v);
    }
}

pub fn enable_uinput_access() -> std::io::Result<bool> { Ok(true) }
