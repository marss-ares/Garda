mod audio;
mod clip;
mod control;
mod input;
mod engine;
mod protocol;
mod settings;

use eframe::egui;
use engine::Engine;
use protocol::{CODEC_OPUS, CODEC_PCM16, F_SEND_MIC, F_WANT_SPEAKER, PORT};
use settings::FRAME_CHOICES;
use std::time::Duration;

fn local_ip() -> String {
    // Nu trimite nimic: doar află ce interfață ar folosi sistemul pentru rețea.
    std::net::UdpSocket::bind("0.0.0.0:0")
        .and_then(|s| {
            s.connect("8.8.8.8:80")?;
            s.local_addr()
        })
        .map(|a| a.ip().to_string())
        .unwrap_or_else(|_| "necunoscut".into())
}

/// Toate IP-urile IPv4 ale PC-ului (fără loopback / docker), pentru afișare.
fn all_ips() -> Vec<String> {
    let mut v = Vec::new();
    if let Ok(o) = std::process::Command::new("ip").args(["-4", "-o", "addr", "show", "scope", "global"]).output() {
        for l in String::from_utf8_lossy(&o.stdout).lines() {
            let f: Vec<&str> = l.split_whitespace().collect();
            if f.len() > 3 && !f[1].starts_with("docker") && !f[1].starts_with("br-") && !f[1].starts_with("veth") {
                if let Some(ip) = f[3].split('/').next() {
                    v.push(format!("{ip} ({})", f[1]));
                }
            }
        }
    }
    v
}

fn default_sink() -> Option<String> {
    let o = std::process::Command::new("pactl").arg("get-default-sink").output().ok()?;
    let s = String::from_utf8_lossy(&o.stdout).trim().to_string();
    if s.is_empty() { None } else { Some(s) }
}

fn autostart_path() -> Option<std::path::PathBuf> {
    let base = std::env::var_os("XDG_CONFIG_HOME")
        .map(std::path::PathBuf::from)
        .or_else(|| std::env::var_os("HOME").map(|h| std::path::PathBuf::from(h).join(".config")))?;
    Some(base.join("autostart").join("audiotransfer.desktop"))
}

fn set_autostart(on: bool) -> std::io::Result<()> {
    let Some(p) = autostart_path() else { return Ok(()) };
    if on {
        let exe = std::env::current_exe()?;
        std::fs::create_dir_all(p.parent().unwrap())?;
        std::fs::write(
            &p,
            format!(
                "[Desktop Entry]\nType=Application\nName=AudioTransfer\nComment=Sunet intre PC si telefon\nExec=\"{}\"\nTerminal=false\nX-GNOME-Autostart-enabled=true\n",
                exe.display()
            ),
        )
    } else if p.exists() {
        std::fs::remove_file(p)
    } else {
        Ok(())
    }
}

struct App {
    engine: Option<Engine>,
    error: Option<String>,
    ip: String,
    ips: Vec<String>,
    sink: Option<String>,
    checked: std::time::Instant,
    autostart: bool,
}

impl App {
    fn new() -> Self {
        match Engine::start() {
            Ok(e) => App::with(Some(e), None),
            Err(e) => App::with(None, Some(format!(
                "Nu pot porni serverul pe portul {PORT}: {e}\nPoate AudioTransfer rulează deja (verifică iconițele / procesele)."
            ))),
        }
    }

    fn with(engine: Option<Engine>, error: Option<String>) -> Self {
        let mut a = App {
            engine,
            error,
            ip: String::new(),
            ips: Vec::new(),
            sink: None,
            checked: std::time::Instant::now(),
            autostart: autostart_path().is_some_and(|p| p.exists()),
        };
        a.recheck();
        a
    }

    /// IP-ul și ieșirea audio se pot schimba (ex. Wi-Fi conectat după pornirea aplicației).
    fn recheck(&mut self) {
        self.ip = local_ip();
        self.ips = all_ips();
        self.sink = default_sink();
        self.checked = std::time::Instant::now();
    }
}

fn frame_label(t: u32) -> String {
    format!("{} ms", t as f32 / 10.0)
}

impl eframe::App for App {
    fn ui(&mut self, ui: &mut egui::Ui, _frame: &mut eframe::Frame) {
        ui.ctx().request_repaint_after(Duration::from_millis(250));
        egui::Frame::central_panel(ui.style()).show(ui, |ui| {
            egui::ScrollArea::vertical().show(ui, |ui| self.draw(ui));
        });
    }

    fn on_exit(&mut self) {
        if let Some(mut e) = self.engine.take() {
            e.stop();
        }
    }
}

impl App {
    fn draw(&mut self, ui: &mut egui::Ui) {
        ui.heading("AudioTransfer");
        if let Some(err) = &self.error {
            ui.colored_label(egui::Color32::RED, err);
            return;
        }
        if self.checked.elapsed() > Duration::from_secs(3) {
            self.recheck();
        }
        let Some(engine) = &self.engine else { return };
        let s = engine.shared.clone();

        ui.horizontal(|ui| {
            ui.label("Pe telefon, conectează-te la:");
            ui.strong(&self.ip);
            ui.label(format!("(port UDP {PORT}, sau apasă „Caută” în aplicație)"));
        });
        if self.ips.len() > 1 {
            ui.small(format!("Toate IP-urile PC-ului: {}", self.ips.join(", ")));
        }
        if self.ip == "necunoscut" || self.ip.is_empty() {
            ui.colored_label(egui::Color32::YELLOW, "⚠ PC-ul nu pare conectat la rețea.");
        }
        match self.sink.as_deref() {
            Some(audio::VSINK) => {
                ui.colored_label(
                    egui::Color32::YELLOW,
                    "⚠ Ieșirea audio implicită a PC-ului e „AudioTransfer-Iesire-Microfon”. Alege boxele/căștile reale \
                     ca ieșire în setările de sunet, altfel telefonul nu primește sunetul PC-ului.",
                );
            }
            Some(sink) => {
                ui.small(format!("Captez sunetul de pe ieșirea: {sink}"));
            }
            None => {
                ui.colored_label(egui::Color32::YELLOW, "⚠ Nu găsesc nicio ieșire audio (pactl get-default-sink).");
            }
        }
        if ui.checkbox(&mut self.autostart, "Pornește AudioTransfer automat la login").changed() {
            if let Err(e) = set_autostart(self.autostart) {
                s.log(format!("Nu pot seta pornirea automată: {e}"));
            }
        }
        ui.separator();

        // ---- PC -> telefon
        ui.collapsing_header_open("🔊  Sunet PC → telefon", |ui| {
            let mut st = *s.stream.lock().unwrap();
            egui::Grid::new("stream").num_columns(2).spacing([16.0, 8.0]).show(ui, |ui| {
                ui.label("Codec");
                ui.horizontal(|ui| {
                    ui.radio_value(&mut st.codec, CODEC_OPUS, "Opus (comprimat)");
                    ui.radio_value(&mut st.codec, CODEC_PCM16, "PCM (fără compresie, cel mai rapid)");
                });
                ui.end_row();

                ui.label("Bitrate");
                ui.add_enabled(
                    st.codec == CODEC_OPUS,
                    egui::Slider::new(&mut st.bitrate_kbps, 32..=510).suffix(" kbps").logarithmic(true),
                );
                ui.end_row();

                ui.label("Mărime pachet");
                ui.horizontal(|ui| {
                    for f in FRAME_CHOICES {
                        ui.radio_value(&mut st.frame_tenth_ms, f, frame_label(f));
                    }
                });
                ui.end_row();

                ui.label("Canale");
                ui.horizontal(|ui| {
                    ui.radio_value(&mut st.stereo, true, "Stereo");
                    ui.radio_value(&mut st.stereo, false, "Mono");
                });
                ui.end_row();

                ui.label("Lățime de bandă");
                ui.label(format!("≈ {} kbps", st.bandwidth_kbps()));
                ui.end_row();

                ui.label("Stare");
                ui.label(s.status.lock().unwrap().capture.clone());
                ui.end_row();
            });
            ui.small("Pachete mai mici = întârziere mai mică, dar mai multe pachete pe secundă (Wi-Fi-ul trebuie să facă față). \
                      Buffer-ul de redare se reglează în aplicația de pe telefon.");
            *s.stream.lock().unwrap() = st;
        });

        // ---- telefon -> PC
        ui.collapsing_header_open("🎤  Microfon telefon → PC", |ui| {
            let mut ms = *s.mic.lock().unwrap();
            let status = s.status.lock().unwrap();
            egui::Grid::new("mic").num_columns(2).spacing([16.0, 8.0]).show(ui, |ui| {
                ui.label("Buffer");
                ui.add(egui::Slider::new(&mut ms.buffer_ms, 5..=300).suffix(" ms"));
                ui.end_row();
                ui.label("Microfon virtual");
                ui.checkbox(&mut ms.virtual_mic, "Creează „AudioTransfer-Microfon-Telefon”");
                ui.end_row();
                ui.label("");
                ui.small(status.virtual_mic.clone());
                ui.end_row();
                ui.label("Stare");
                ui.label(if status.mic.is_empty() { "inactiv".to_string() } else { status.mic.clone() });
                ui.end_row();
                ui.label("Întârziere buffer");
                ui.label(format!("{:.0} ms   (cadre aruncate ca să nu crească: {})", status.mic_latency_ms, status.mic_dropped));
                ui.end_row();
            });
            drop(status);
            *s.mic.lock().unwrap() = ms;
        });

        // ---- tastatură + clipboard
        if let Some(ctl) = engine.control.clone() {
            ui.collapsing_header_open("⌨  Tastatură și 📋 clipboard", |ui| {
                let (desc, uinput) = {
                    let k = ctl.keyboard.lock().unwrap();
                    (k.describe(), k.is_uinput())
                };
                egui::Grid::new("kb").num_columns(2).spacing([16.0, 8.0]).show(ui, |ui| {
                    ui.label("Tastatură");
                    ui.label(desc);
                    ui.end_row();
                    ui.label("Caractere scrise");
                    ui.label(ctl.typed.load(std::sync::atomic::Ordering::Relaxed).to_string());
                    ui.end_row();
                    ui.label("Conectate");
                    let names: Vec<String> = ctl.conns.lock().unwrap().iter().map(|c| c.name.lock().unwrap().clone()).collect();
                    ui.label(if names.is_empty() { "niciun telefon".to_string() } else { names.join(", ") });
                    ui.end_row();
                    ui.label("Ultimul clipboard primit");
                    let last = ctl.last_clip_in.lock().unwrap().clone();
                    let preview: String = last.chars().take(80).collect();
                    ui.label(if last.is_empty() { "—".to_string() } else if last.chars().count() > 80 { format!("{preview}…") } else { preview });
                    ui.end_row();
                });
                ui.horizontal(|ui| {
                    if ui.button("📋 Trimite clipboard-ul PC-ului la telefon").clicked() {
                        let n = ctl.push_clipboard();
                        s.log(if n == 0 { "Niciun telefon conectat pentru clipboard".to_string() } else { format!("📋 Clipboard trimis la {n} telefon(oane)") });
                    }
                    if !uinput && ui.button("🔑 Activează tastatura (cere parola o dată)").clicked() {
                        let (ctl2, s2) = (ctl.clone(), s.clone());
                        std::thread::spawn(move || {
                            match input::enable_uinput_access() {
                                Ok(true) => {
                                    ctl2.reload_keyboard();
                                    s2.log(format!("Tastatura: {}", ctl2.keyboard.lock().unwrap().describe()));
                                }
                                Ok(false) => s2.log("Activarea tastaturii a fost anulată"),
                                Err(e) => s2.log(format!("Nu pot activa tastatura (pkexec): {e}")),
                            }
                        });
                    }
                });
            });
        }

        ui.separator();
        ui.strong("Dispozitive conectate");
        let clients = s.clients.lock().unwrap().clone();
        if clients.is_empty() {
            ui.label("Niciunul încă. Deschide aplicația pe telefon (același Wi-Fi).");
        }
        for (addr, c) in clients {
            ui.label(format!(
                "📱 {}  ({})   sunet PC: {}   microfon: {}   trimise: {}   mic primite: {} / pierdute: {}",
                c.name,
                addr,
                if c.flags & F_WANT_SPEAKER != 0 { "da" } else { "nu" },
                if c.flags & F_SEND_MIC != 0 { "da" } else { "nu" },
                c.sent_packets,
                c.mic_packets,
                c.mic_lost
            ));
        }

        ui.separator();
        egui::CollapsingHeader::new("Jurnal").show(ui, |ui| {
            for l in s.log.lock().unwrap().iter().rev() {
                ui.monospace(l);
            }
        });
    }
}

trait UiExt {
    fn collapsing_header_open(&mut self, title: &str, add: impl FnOnce(&mut egui::Ui));
}
impl UiExt for egui::Ui {
    fn collapsing_header_open(&mut self, title: &str, add: impl FnOnce(&mut egui::Ui)) {
        egui::CollapsingHeader::new(egui::RichText::new(title).strong().size(16.0))
            .default_open(true)
            .show(self, add);
    }
}

fn main() -> eframe::Result {
    if std::env::args().any(|a| a == "--headless") {
        let mut e = Engine::start().expect("nu pot porni serverul");
        eprintln!("AudioTransfer rulează fără interfață. IP: {}  port {PORT}. Ctrl+C pentru oprire.", local_ip());
        let (tx, rx) = std::sync::mpsc::channel();
        ctrlc::set_handler(move || {
            let _ = tx.send(());
        })
        .expect("ctrlc");
        let _ = rx.recv();
        e.stop();
        return Ok(());
    }
    let opts = eframe::NativeOptions {
        viewport: egui::ViewportBuilder::default().with_inner_size([720.0, 640.0]).with_title("AudioTransfer"),
        ..Default::default()
    };
    eframe::run_native("AudioTransfer", opts, Box::new(|_cc| Ok(Box::new(App::new()))))
}
