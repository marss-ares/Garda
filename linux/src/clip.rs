//! Clipboard-ul PC-ului. Pe Linux, cine pune ceva în clipboard trebuie să rămână pornit ca să-l
//! „servească”, așa că ținem un fir dedicat care deține obiectul de clipboard.

use std::process::{Command, Stdio};
use std::sync::mpsc::{channel, Sender};
use std::thread;

enum Cmd {
    Set(String, Option<Sender<()>>),
    Get(Sender<Option<String>>),
    GetAny(Sender<Option<Content>>),
    SetImage(String, Vec<u8>),
}

/// Ce e în clipboard: text sau imagine (octeții fișierului, ex. PNG).
pub enum Content {
    Text(String),
    Image { mime: String, data: Vec<u8> },
}

#[derive(Clone)]
pub struct Clip {
    tx: Sender<Cmd>,
}

impl Clip {
    pub fn start() -> Clip {
        let (tx, rx) = channel::<Cmd>();
        thread::Builder::new()
            .name("clipboard".into())
            .spawn(move || {
                let mut cb = arboard::Clipboard::new().ok();
                for cmd in rx {
                    match cmd {
                        Cmd::Set(s, ack) => {
                            // pe Wayland, wl-copy e cel mai sigur (merge și pe GNOME)
                            let ok = (wayland() && cli_set(&s)) || cb.as_mut().is_some_and(|c| c.set_text(s.clone()).is_ok());
                            if !ok {
                                cli_set(&s);
                            }
                            if let Some(a) = ack {
                                let _ = a.send(());
                            }
                        }
                        Cmd::Get(reply) => {
                            let v = cb.as_mut().and_then(|c| c.get_text().ok()).or_else(cli_get);
                            let _ = reply.send(v);
                        }
                        Cmd::GetAny(reply) => {
                            let v = cli_get_image()
                                .map(|(mime, data)| Content::Image { mime, data })
                                .or_else(|| cb.as_mut().and_then(|c| c.get_text().ok()).or_else(cli_get).map(Content::Text))
                                .or_else(|| cb.as_mut().and_then(|c| c.get_image().ok()).and_then(|img| {
                                    encode_png(img.width as u32, img.height as u32, &img.bytes).map(|data| Content::Image { mime: "image/png".into(), data })
                                }));
                            let _ = reply.send(v);
                        }
                        Cmd::SetImage(mime, data) => {
                            if !cli_set_typed(&mime, &data) {
                                if let (Some(c), Some((w, h, rgba))) = (cb.as_mut(), decode_png(&data)) {
                                    let _ = c.set_image(arboard::ImageData { width: w as usize, height: h as usize, bytes: rgba.into() });
                                }
                            }
                        }
                    }
                }
            })
            .unwrap();
        Clip { tx }
    }

    pub fn set(&self, s: String) {
        let _ = self.tx.send(Cmd::Set(s, None));
    }

    /// Pune textul în clipboard și așteaptă să fie gata.
    pub fn set_wait(&self, s: String) {
        let (tx, rx) = channel();
        if self.tx.send(Cmd::Set(s, Some(tx))).is_ok() {
            let _ = rx.recv_timeout(std::time::Duration::from_secs(1));
        }
    }

    /// Imagine sau text (pentru trimiterea la telefon).
    pub fn get_any(&self) -> Option<Content> {
        let (tx, rx) = channel();
        self.tx.send(Cmd::GetAny(tx)).ok()?;
        rx.recv_timeout(std::time::Duration::from_secs(3)).ok().flatten()
    }

    pub fn set_image(&self, mime: String, data: Vec<u8>) {
        let _ = self.tx.send(Cmd::SetImage(mime, data));
    }

    pub fn get(&self) -> Option<String> {
        let (tx, rx) = channel();
        self.tx.send(Cmd::Get(tx)).ok()?;
        rx.recv_timeout(std::time::Duration::from_secs(2)).ok().flatten()
    }
}

fn wayland() -> bool {
    std::env::var_os("WAYLAND_DISPLAY").is_some()
}

/// Unelte din linia de comandă (wl-clipboard pe Wayland, xclip/xsel pe X11). true = reușit.
fn cli_set(s: &str) -> bool {
    use std::io::Write;
    let tools: &[(&str, &[&str])] = if wayland() {
        &[("wl-copy", &[])]
    } else {
        &[("xclip", &["-selection", "clipboard"]), ("xsel", &["-b", "-i"])]
    };
    for (cmd, args) in tools {
        if let Ok(mut ch) = Command::new(cmd).args(*args).stdin(Stdio::piped()).stdout(Stdio::null()).stderr(Stdio::null()).spawn() {
            if let Some(mut i) = ch.stdin.take() {
                let _ = i.write_all(s.as_bytes());
            }
            // wl-copy/xclip lasă în fundal un proces care servește clipboard-ul;
            // procesul pornit de noi se termină imediat ce clipboard-ul e setat
            let _ = ch.wait();
            return true;
        }
    }
    false
}

fn cli_get() -> Option<String> {
    // cerem explicit text: altfel, dacă e copiată o imagine, am primi octeții ei
    let tools: &[(&str, &[&str])] = if wayland() {
        &[("wl-paste", &["-n", "-t", "text"])]
    } else {
        &[("xclip", &["-selection", "clipboard", "-t", "UTF8_STRING", "-o"]), ("xsel", &["-b", "-o"])]
    };
    for (cmd, args) in tools {
        if let Ok(o) = Command::new(cmd).args(*args).stderr(Stdio::null()).output() {
            if o.status.success() {
                return String::from_utf8(o.stdout).ok();
            }
        }
    }
    None
}

/// Tipurile din clipboard (ex. "image/png", "text/plain").
fn cli_types() -> Vec<String> {
    let out = if wayland() {
        Command::new("wl-paste").arg("--list-types").stderr(Stdio::null()).output()
    } else {
        Command::new("xclip").args(["-selection", "clipboard", "-t", "TARGETS", "-o"]).stderr(Stdio::null()).output()
    };
    match out {
        Ok(o) if o.status.success() => String::from_utf8_lossy(&o.stdout).lines().map(|l| l.trim().to_string()).collect(),
        _ => Vec::new(),
    }
}

fn cli_get_image() -> Option<(String, Vec<u8>)> {
    let types = cli_types();
    // dacă e și text (ex. text copiat dintr-o pagină web), preferăm textul
    if types.iter().any(|t| t.starts_with("text/plain") || t == "UTF8_STRING") {
        return None;
    }
    let mime = ["image/png", "image/jpeg", "image/webp", "image/gif", "image/bmp"]
        .into_iter()
        .find(|m| types.iter().any(|t| t == m))?;
    let o = if wayland() {
        Command::new("wl-paste").args(["-t", mime]).stderr(Stdio::null()).output().ok()?
    } else {
        Command::new("xclip").args(["-selection", "clipboard", "-t", mime, "-o"]).stderr(Stdio::null()).output().ok()?
    };
    (o.status.success() && !o.stdout.is_empty()).then(|| (mime.to_string(), o.stdout))
}

fn cli_set_typed(mime: &str, data: &[u8]) -> bool {
    use std::io::Write;
    let (cmd, args): (&str, Vec<&str>) = if wayland() {
        ("wl-copy", vec!["-t", mime])
    } else {
        ("xclip", vec!["-selection", "clipboard", "-t", mime, "-i"])
    };
    let Ok(mut ch) = Command::new(cmd).args(&args).stdin(Stdio::piped()).stdout(Stdio::null()).stderr(Stdio::null()).spawn() else {
        return false;
    };
    if let Some(mut i) = ch.stdin.take() {
        let _ = i.write_all(data);
    }
    ch.wait().is_ok_and(|s| s.success())
}

fn encode_png(w: u32, h: u32, rgba: &[u8]) -> Option<Vec<u8>> {
    let mut out = Vec::new();
    {
        let mut e = png::Encoder::new(&mut out, w, h);
        e.set_color(png::ColorType::Rgba);
        e.set_depth(png::BitDepth::Eight);
        let mut wr = e.write_header().ok()?;
        wr.write_image_data(rgba).ok()?;
    }
    Some(out)
}

fn decode_png(data: &[u8]) -> Option<(u32, u32, Vec<u8>)> {
    let mut d = png::Decoder::new(std::io::Cursor::new(data));
    d.set_transformations(png::Transformations::EXPAND | png::Transformations::ALPHA);
    let mut r = d.read_info().ok()?;
    let mut buf = vec![0; r.output_buffer_size()?];
    let info = r.next_frame(&mut buf).ok()?;
    buf.truncate(info.buffer_size());
    if info.color_type != png::ColorType::Rgba {
        return None;
    }
    Some((info.width, info.height, buf))
}
