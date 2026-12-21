//! Clipboard-ul PC-ului. Pe Linux, cine pune ceva în clipboard trebuie să rămână pornit ca să-l
//! „servească”, așa că ținem un fir dedicat care deține obiectul de clipboard.

use std::process::{Command, Stdio};
use std::sync::mpsc::{channel, Sender};
use std::thread;

enum Cmd {
    Set(String, Option<Sender<()>>),
    Get(Sender<Option<String>>),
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
    for (cmd, args) in [("wl-paste", vec!["-n"]), ("xclip", vec!["-selection", "clipboard", "-o"]), ("xsel", vec!["-b", "-o"])] {
        if let Ok(o) = Command::new(cmd).args(&args).stderr(Stdio::null()).output() {
            if o.status.success() {
                return Some(String::from_utf8_lossy(&o.stdout).to_string());
            }
        }
    }
    None
}
