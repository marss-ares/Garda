//! Canalul de control pe TCP (port 51515): tastatură și clipboard.
//! TCP și nu UDP, pentru că aici nu avem voie să pierdem nicio literă.
//! Cadru: [u32 lungime BE = 1 + payload][tip u8][payload]

use std::io::{Read, Write};
use std::net::{SocketAddr, TcpListener, TcpStream};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::Duration;

use crate::clip::Clip;
use crate::input::Keyboard;

pub const C_HELLO: u8 = 0x01;
pub const C_PING: u8 = 0x02;
pub const C_PONG: u8 = 0x03;
pub const C_TEXT: u8 = 0x10;
pub const C_KEY: u8 = 0x11;
pub const C_CLIP_SET: u8 = 0x20;
pub const C_CLIP_GET: u8 = 0x21;
/// imagine: [lungime mime u8][mime][octeții fișierului]
pub const C_CLIP_IMAGE: u8 = 0x22;
/// telefon -> PC: blochează ecranul
pub const C_LOCK_PC: u8 = 0x30;
/// PC -> telefon: „găsește-mi telefonul” (sună tare)
pub const C_RING: u8 = 0x31;

const MAX_FRAME: usize = 48 * 1024 * 1024;

pub struct Conn {
    pub addr: SocketAddr,
    pub name: Mutex<String>,
    stream: Mutex<TcpStream>,
}

impl Conn {
    fn send(&self, t: u8, payload: &[u8]) -> std::io::Result<()> {
        let mut f = Vec::with_capacity(5 + payload.len());
        f.extend_from_slice(&((payload.len() + 1) as u32).to_be_bytes());
        f.push(t);
        f.extend_from_slice(payload);
        self.stream.lock().unwrap().write_all(&f)
    }
}

pub struct Control {
    pub keyboard: Mutex<Keyboard>,
    pub clip: Clip,
    pub conns: Mutex<Vec<Arc<Conn>>>,
    pub typed: AtomicU64,
    pub last_clip_in: Mutex<String>,
    running: Arc<AtomicBool>,
}

impl Control {
    pub fn start(running: Arc<AtomicBool>, log: impl Fn(String) + Send + Sync + 'static) -> std::io::Result<Arc<Control>> {
        let listener = TcpListener::bind(("0.0.0.0", crate::protocol::PORT))?;
        listener.set_nonblocking(true)?;
        let ctl = Arc::new(Control {
            keyboard: Mutex::new(Keyboard::new()),
            clip: Clip::start(),
            conns: Mutex::new(Vec::new()),
            typed: AtomicU64::new(0),
            last_clip_in: Mutex::new(String::new()),
            running,
        });
        let log = Arc::new(log);
        let c = ctl.clone();
        thread::Builder::new()
            .name("ctrl-accept".into())
            .spawn(move || {
                while c.running.load(Ordering::Relaxed) {
                    match listener.accept() {
                        Ok((s, addr)) => {
                            let _ = s.set_nonblocking(false);
                            let _ = s.set_nodelay(true);
                            let _ = s.set_read_timeout(Some(Duration::from_millis(500)));
                            let Ok(w) = s.try_clone() else { continue };
                            let conn = Arc::new(Conn { addr, name: Mutex::new(addr.to_string()), stream: Mutex::new(w) });
                            c.conns.lock().unwrap().push(conn.clone());
                            let (c2, log2) = (c.clone(), log.clone());
                            thread::spawn(move || {
                                c2.serve(s, &conn, &*log2);
                                c2.conns.lock().unwrap().retain(|x| !Arc::ptr_eq(x, &conn));
                                log2(format!("Tastatură/clipboard deconectat: {}", conn.name.lock().unwrap()));
                            });
                        }
                        Err(_) => thread::sleep(Duration::from_millis(100)),
                    }
                }
            })
            .unwrap();
        Ok(ctl)
    }

    fn serve(&self, mut s: TcpStream, conn: &Conn, log: &dyn Fn(String)) {
        let mut hdr = [0u8; 4];
        while self.running.load(Ordering::Relaxed) {
            match read_full(&mut s, &mut hdr, &self.running) {
                Ok(true) => {}
                _ => return,
            }
            let len = u32::from_be_bytes(hdr) as usize;
            if len == 0 || len > MAX_FRAME {
                return;
            }
            let mut body = vec![0u8; len];
            if !matches!(read_full(&mut s, &mut body, &self.running), Ok(true)) {
                return;
            }
            let (t, p) = (body[0], &body[1..]);
            match t {
                C_HELLO => {
                    let n = String::from_utf8_lossy(p).to_string();
                    log(format!("Tastatură/clipboard conectat: {n} ({})", conn.addr));
                    *conn.name.lock().unwrap() = n;
                }
                C_PING => {
                    let _ = conn.send(C_PONG, p);
                }
                C_TEXT => {
                    let text = String::from_utf8_lossy(p);
                    self.typed.fetch_add(text.chars().count() as u64, Ordering::Relaxed);
                    self.keyboard.lock().unwrap().type_text(&text, &self.clip);
                }
                C_KEY if p.len() >= 2 => {
                    let ch = std::str::from_utf8(&p[2..]).ok().and_then(|s| s.chars().next());
                    self.keyboard.lock().unwrap().key(p[0], p[1], ch);
                }
                C_CLIP_SET => {
                    let text = String::from_utf8_lossy(p).to_string();
                    log(format!("\u{E085} Clipboard primit de la telefon ({} caractere)", text.chars().count()));
                    *self.last_clip_in.lock().unwrap() = text.clone();
                    self.clip.set(text);
                }
                C_CLIP_GET => {
                    log(self.send_clip_to(conn));
                }
                C_CLIP_IMAGE if !p.is_empty() => {
                    let ml = p[0] as usize;
                    if p.len() > 1 + ml {
                        let mime = String::from_utf8_lossy(&p[1..1 + ml]).to_string();
                        let data = p[1 + ml..].to_vec();
                        log(format!("\u{E0F6} Imagine primită de la telefon ({mime}, {} KB)", data.len() / 1024));
                        *self.last_clip_in.lock().unwrap() = format!("[imagine {mime}, {} KB]", data.len() / 1024);
                        self.clip.set_image(mime, data);
                    }
                }
                C_LOCK_PC => {
                    log("\u{E0B2} Telefonul a cerut blocarea PC-ului".to_string());
                    lock_pc();
                }
                _ => {}
            }
        }
    }

    /// Fă telefoanele conectate să sune („găsește-mi telefonul”). Întoarce câte au primit cererea.
    pub fn ring_phones(&self) -> usize {
        let conns = self.conns.lock().unwrap().clone();
        conns.iter().filter(|c| c.send(C_RING, &[]).is_ok()).count()
    }

    /// Trimite clipboard-ul PC-ului la toate telefoanele conectate.
    /// Trimite clipboard-ul PC-ului (text sau imagine) la un telefon. Întoarce mesajul pentru jurnal.
    fn send_clip_to(&self, conn: &Conn) -> String {
        match self.clip.get_any() {
            Some(crate::clip::Content::Image { mime, data }) => {
                let mut p = vec![mime.len() as u8];
                p.extend_from_slice(mime.as_bytes());
                p.extend_from_slice(&data);
                let _ = conn.send(C_CLIP_IMAGE, &p);
                format!("\u{E0F6} Imagine trimisă la telefon ({mime}, {} KB)", data.len() / 1024)
            }
            Some(crate::clip::Content::Text(t)) => {
                let _ = conn.send(C_CLIP_SET, t.as_bytes());
                format!("\u{E085} Clipboard trimis la telefon ({} caractere)", t.chars().count())
            }
            None => {
                let _ = conn.send(C_CLIP_SET, b"");
                "\u{E085} Clipboard-ul PC-ului e gol".into()
            }
        }
    }

    pub fn push_clipboard(&self) -> usize {
        let conns = self.conns.lock().unwrap().clone();
        for c in &conns {
            let _ = self.send_clip_to(c);
        }
        conns.len()
    }

    pub fn reload_keyboard(&self) {
        *self.keyboard.lock().unwrap() = Keyboard::new();
    }
}

/// Citește exact buf.len() octeți. Ok(false) = conexiune închisă.
fn read_full(s: &mut TcpStream, buf: &mut [u8], running: &AtomicBool) -> std::io::Result<bool> {
    let mut got = 0;
    while got < buf.len() {
        match s.read(&mut buf[got..]) {
            Ok(0) => return Ok(false),
            Ok(n) => got += n,
            Err(e) if matches!(e.kind(), std::io::ErrorKind::WouldBlock | std::io::ErrorKind::TimedOut) => {
                if !running.load(Ordering::Relaxed) {
                    return Ok(false);
                }
            }
            Err(e) => return Err(e),
        }
    }
    Ok(true)
}

/// Blochează ecranul PC-ului (ca Super+L / Win+L).
#[cfg(not(windows))]
fn lock_pc() {
    use std::process::Command;
    // întâi sesiunea curentă prin systemd, apoi variantele desktop-urilor
    let tries: &[&[&str]] = &[
        &["loginctl", "lock-session"],
        &["dbus-send", "--session", "--dest=org.freedesktop.ScreenSaver", "--type=method_call", "/org/freedesktop/ScreenSaver", "org.freedesktop.ScreenSaver.Lock"],
        &["xdg-screensaver", "lock"],
    ];
    for t in tries {
        if Command::new(t[0]).args(&t[1..]).status().is_ok_and(|s| s.success()) { return; }
    }
}

#[cfg(windows)]
fn lock_pc() {
    unsafe { windows_sys::Win32::System::Shutdown::LockWorkStation() };
}
