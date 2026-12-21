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

// ------------------------------------------------------------------ culori și stil

const BG: egui::Color32 = egui::Color32::from_rgb(0x0E, 0x10, 0x14);
const CARD: egui::Color32 = egui::Color32::from_rgb(0x18, 0x1B, 0x22);
const TILE: egui::Color32 = egui::Color32::from_rgb(0x22, 0x26, 0x31);
const ACCENT: egui::Color32 = egui::Color32::from_rgb(0x5B, 0x8C, 0xFF);
const ACCENT_BG: egui::Color32 = egui::Color32::from_rgb(0x23, 0x34, 0x57);
const GREEN: egui::Color32 = egui::Color32::from_rgb(0x34, 0xC7, 0x59);
const AMBER: egui::Color32 = egui::Color32::from_rgb(0xFF, 0xB0, 0x20);
const SUB: egui::Color32 = egui::Color32::from_rgb(0x9A, 0xA0, 0xAA);

fn setup_style(ctx: &egui::Context) {
    let mut v = egui::Visuals::dark();
    v.panel_fill = BG;
    v.window_fill = CARD;
    v.extreme_bg_color = TILE;
    v.selection.bg_fill = ACCENT;
    v.hyperlink_color = ACCENT;
    v.widgets.inactive.bg_fill = TILE;
    v.widgets.inactive.weak_bg_fill = TILE;
    v.widgets.hovered.weak_bg_fill = egui::Color32::from_rgb(0x2C, 0x31, 0x3E);
    v.widgets.active.weak_bg_fill = ACCENT_BG;
    for w in [&mut v.widgets.inactive, &mut v.widgets.hovered, &mut v.widgets.active, &mut v.widgets.noninteractive] {
        w.corner_radius = egui::CornerRadius::same(10);
    }
    ctx.set_visuals(v);
    ctx.all_styles_mut(|s| {
        s.spacing.item_spacing = egui::vec2(10.0, 10.0);
        s.spacing.button_padding = egui::vec2(14.0, 8.0);
        s.spacing.slider_width = 260.0;
        s.text_styles.insert(egui::TextStyle::Body, egui::FontId::proportional(15.0));
        s.text_styles.insert(egui::TextStyle::Button, egui::FontId::proportional(15.0));
    });
}

fn card<R>(ui: &mut egui::Ui, add: impl FnOnce(&mut egui::Ui) -> R) -> R {
    egui::Frame::new()
        .fill(CARD)
        .corner_radius(egui::CornerRadius::same(16))
        .inner_margin(egui::Margin::same(18))
        .show(ui, |ui| {
            ui.set_width(ui.available_width());
            add(ui)
        })
        .inner
}

fn title(ui: &mut egui::Ui, s: &str) {
    ui.label(egui::RichText::new(s).size(17.0).strong().color(egui::Color32::WHITE));
}

fn sub(ui: &mut egui::Ui, s: impl Into<String>) {
    ui.label(egui::RichText::new(s.into()).size(13.0).color(SUB));
}

/// Buton mare, "tile", evidențiat când e activ.
fn chip(ui: &mut egui::Ui, active: bool, text: &str) -> bool {
    let b = egui::Button::new(egui::RichText::new(text).size(15.0).color(if active { egui::Color32::WHITE } else { SUB }))
        .fill(if active { ACCENT_BG } else { TILE })
        .stroke(if active { egui::Stroke::new(1.0, ACCENT) } else { egui::Stroke::NONE })
        .corner_radius(egui::CornerRadius::same(12))
        .min_size(egui::vec2(120.0, 40.0));
    ui.add(b).clicked()
}

fn primary(ui: &mut egui::Ui, text: &str) -> bool {
    let b = egui::Button::new(egui::RichText::new(text).size(15.0).strong().color(egui::Color32::WHITE))
        .fill(ACCENT)
        .corner_radius(egui::CornerRadius::same(12))
        .min_size(egui::vec2(0.0, 40.0));
    ui.add(b).clicked()
}

#[derive(PartialEq, Clone, Copy)]
enum Tab {
    Home,
    Sound,
    Mic,
    Keyboard,
    Log,
}

/// Presetări de întârziere pentru sunetul PC -> telefon.
const PRESETS: [(&str, &str, u8, u32, u32); 3] = [
    ("⚡ Minimă", "PCM, pachete de 2.5 ms (~1.6 Mbps, Wi-Fi bun)", CODEC_PCM16, 25, 0),
    ("⚖ Normală", "Opus 128 kbps, pachete de 5 ms", CODEC_OPUS, 50, 128),
    ("📶 Stabilă", "Opus 96 kbps, pachete de 10 ms (Wi-Fi aglomerat)", CODEC_OPUS, 100, 96),
];

struct App {
    engine: Option<Engine>,
    error: Option<String>,
    ip: String,
    ips: Vec<String>,
    sink: Option<String>,
    checked: std::time::Instant,
    autostart: bool,
    tab: Tab,
    copied: Option<std::time::Instant>,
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
            tab: Tab::Home,
            copied: None,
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
        if self.checked.elapsed() > Duration::from_secs(3) {
            self.recheck();
        }
        egui::Frame::new().fill(BG).inner_margin(egui::Margin::same(16)).show(ui, |ui| {
            self.header(ui);
            ui.add_space(6.0);
            egui::ScrollArea::vertical().auto_shrink([false, false]).show(ui, |ui| self.page(ui));
        });
    }

    fn on_exit(&mut self) {
        if let Some(mut e) = self.engine.take() {
            e.stop();
        }
    }
}

impl App {
    fn header(&mut self, ui: &mut egui::Ui) {
        let n = self.engine.as_ref().map(|e| e.shared.clients.lock().unwrap().len()).unwrap_or(0);
        ui.horizontal(|ui| {
            ui.label(egui::RichText::new("AudioTransfer").size(24.0).strong().color(egui::Color32::WHITE));
            ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                let (dot, txt) = if self.error.is_some() {
                    (egui::Color32::RED, "eroare".to_string())
                } else if n == 0 {
                    (AMBER, "aștept telefonul".to_string())
                } else {
                    (GREEN, if n == 1 { "1 telefon conectat".into() } else { format!("{n} telefoane conectate") })
                };
                egui::Frame::new().fill(CARD).corner_radius(egui::CornerRadius::same(20)).inner_margin(egui::Margin::symmetric(12, 6)).show(ui, |ui| {
                    ui.horizontal(|ui| {
                        ui.label(egui::RichText::new("●").color(dot));
                        ui.label(egui::RichText::new(txt).color(egui::Color32::WHITE));
                    });
                });
            });
        });
        ui.add_space(8.0);
        ui.horizontal(|ui| {
            for (t, name) in [
                (Tab::Home, "🏠 Acasă"),
                (Tab::Sound, "🔊 Sunet"),
                (Tab::Mic, "🎤 Microfon"),
                (Tab::Keyboard, "⌨ Tastatură"),
                (Tab::Log, "📜 Jurnal"),
            ] {
                if chip(ui, self.tab == t, name) {
                    self.tab = t;
                }
            }
        });
    }

    fn page(&mut self, ui: &mut egui::Ui) {
        if let Some(err) = &self.error {
            card(ui, |ui| {
                ui.colored_label(egui::Color32::RED, err);
            });
            return;
        }
        match self.tab {
            Tab::Home => self.home(ui),
            Tab::Sound => self.sound(ui),
            Tab::Mic => self.mic(ui),
            Tab::Keyboard => self.keyboard(ui),
            Tab::Log => self.log(ui),
        }
    }

    // ---------------------------------------------------------------- Acasă

    fn home(&mut self, ui: &mut egui::Ui) {
        let Some(engine) = &self.engine else { return };
        let s = engine.shared.clone();

        card(ui, |ui| {
            sub(ui, "Pe telefon apasă 🔍 sau scrie IP-ul:");
            ui.horizontal(|ui| {
                ui.label(egui::RichText::new(&self.ip).size(32.0).strong().color(egui::Color32::WHITE));
                let label = if self.copied.is_some_and(|t| t.elapsed() < Duration::from_secs(2)) { "✔ copiat" } else { "📋 Copiază" };
                if ui.button(label).clicked() {
                    ui.ctx().copy_text(self.ip.clone());
                    self.copied = Some(std::time::Instant::now());
                }
            });
            if self.ips.len() > 1 {
                sub(ui, format!("Alte IP-uri: {}", self.ips.join(", ")));
            }
            if self.ip == "necunoscut" || self.ip.is_empty() {
                ui.colored_label(AMBER, "⚠ PC-ul nu pare conectat la rețea.");
            }
            match self.sink.as_deref() {
                Some(audio::VSINK) => {
                    ui.colored_label(AMBER, "⚠ Ieșirea audio a PC-ului e „AudioTransfer-Iesire-Microfon”. Alege boxele sau căștile reale în setările de sunet.");
                }
                None => {
                    ui.colored_label(AMBER, "⚠ Nu găsesc nicio ieșire audio.");
                }
                _ => {}
            }
        });
        ui.add_space(4.0);

        // dispozitive
        card(ui, |ui| {
            title(ui, "📱 Dispozitive");
            let clients = s.clients.lock().unwrap().clone();
            if clients.is_empty() {
                sub(ui, "Niciun telefon conectat. Deschide aplicația pe telefon, în același Wi-Fi.");
            }
            let kb: Vec<String> = engine
                .control
                .as_ref()
                .map(|c| c.conns.lock().unwrap().iter().map(|x| x.name.lock().unwrap().clone()).collect())
                .unwrap_or_default();
            for (addr, c) in clients {
                egui::Frame::new().fill(TILE).corner_radius(egui::CornerRadius::same(12)).inner_margin(egui::Margin::same(12)).show(ui, |ui| {
                    ui.set_width(ui.available_width());
                    ui.horizontal(|ui| {
                        ui.label(egui::RichText::new(&c.name).size(16.0).strong().color(egui::Color32::WHITE));
                        sub(ui, addr.ip().to_string());
                    });
                    ui.horizontal(|ui| {
                        let tag = |ui: &mut egui::Ui, on: bool, t: &str| {
                            ui.label(egui::RichText::new(t).color(if on { egui::Color32::WHITE } else { egui::Color32::from_gray(90) }));
                        };
                        tag(ui, c.flags & F_WANT_SPEAKER != 0, "🔊 sunet");
                        tag(ui, c.flags & F_SEND_MIC != 0, "🎤 microfon");
                        tag(ui, kb.contains(&c.name), "⌨ tastatură");
                        sub(ui, format!("· trimise {} · mic {} (pierdute {})", c.sent_packets, c.mic_packets, c.mic_lost));
                    });
                });
            }
        });
        ui.add_space(4.0);

        // presetări
        card(ui, |ui| {
            title(ui, "⏱ Întârziere sunet PC → telefon");
            let mut st = *s.stream.lock().unwrap();
            ui.horizontal(|ui| {
                for (name, _, codec, frame, br) in PRESETS {
                    let active = st.codec == codec && st.frame_tenth_ms == frame && (codec == CODEC_PCM16 || st.bitrate_kbps == br);
                    if chip(ui, active, name) {
                        st.codec = codec;
                        st.frame_tenth_ms = frame;
                        if br > 0 {
                            st.bitrate_kbps = br;
                        }
                    }
                }
            });
            let desc = PRESETS
                .iter()
                .find(|p| st.codec == p.2 && st.frame_tenth_ms == p.3 && (p.2 == CODEC_PCM16 || st.bitrate_kbps == p.4))
                .map(|p| p.1.to_string())
                .unwrap_or_else(|| "Setare personalizată (vezi tab-ul 🔊 Sunet)".into());
            sub(ui, desc);
            *s.stream.lock().unwrap() = st;
        });
        ui.add_space(4.0);

        // acțiuni rapide
        card(ui, |ui| {
            title(ui, "⚡ Rapid");
            ui.horizontal(|ui| {
                if let Some(ctl) = engine.control.clone() {
                    if primary(ui, "📋 Trimite clipboard-ul la telefon") {
                        let n = ctl.push_clipboard();
                        s.log(if n == 0 { "Niciun telefon conectat pentru clipboard".to_string() } else { format!("📋 Clipboard trimis la {n} telefon(oane)") });
                    }
                }
                if ui.checkbox(&mut self.autostart, "Pornește automat la login").changed() {
                    if let Err(e) = set_autostart(self.autostart) {
                        s.log(format!("Nu pot seta pornirea automată: {e}"));
                    }
                }
            });
        });
    }

    // ---------------------------------------------------------------- Sunet

    fn sound(&mut self, ui: &mut egui::Ui) {
        let Some(engine) = &self.engine else { return };
        let s = engine.shared.clone();
        let mut st = *s.stream.lock().unwrap();
        card(ui, |ui| {
            title(ui, "🔊 Sunetul PC-ului pe telefon");
            sub(ui, "Setările se aplică imediat. Buffer-ul de redare se alege pe telefon.");
            ui.add_space(6.0);
            egui::Grid::new("stream").num_columns(2).spacing([18.0, 12.0]).show(ui, |ui| {
                ui.label("Codec");
                ui.horizontal(|ui| {
                    if chip(ui, st.codec == CODEC_OPUS, "Opus") { st.codec = CODEC_OPUS; }
                    if chip(ui, st.codec == CODEC_PCM16, "PCM (cel mai rapid)") { st.codec = CODEC_PCM16; }
                });
                ui.end_row();

                ui.label("Bitrate");
                ui.add_enabled(st.codec == CODEC_OPUS, egui::Slider::new(&mut st.bitrate_kbps, 32..=510).suffix(" kbps").logarithmic(true));
                ui.end_row();

                ui.label("Mărime pachet");
                ui.horizontal(|ui| {
                    for f in FRAME_CHOICES {
                        if chip(ui, st.frame_tenth_ms == f, &frame_label(f)) { st.frame_tenth_ms = f; }
                    }
                });
                ui.end_row();

                ui.label("Canale");
                ui.horizontal(|ui| {
                    if chip(ui, st.stereo, "Stereo") { st.stereo = true; }
                    if chip(ui, !st.stereo, "Mono") { st.stereo = false; }
                });
                ui.end_row();

                ui.label("Lățime de bandă");
                ui.label(format!("≈ {} kbps", st.bandwidth_kbps()));
                ui.end_row();

                ui.label("Stare");
                ui.label(s.status.lock().unwrap().capture.clone());
                ui.end_row();

                ui.label("Captez de pe");
                ui.label(self.sink.clone().unwrap_or_else(|| "—".into()));
                ui.end_row();
            });
            ui.add_space(6.0);
            sub(ui, "Pachete mai mici = întârziere mai mică, dar mai multe pachete pe secundă. Bitrate-ul schimbă calitatea, nu viteza.");
        });
        *s.stream.lock().unwrap() = st;
    }

    // ---------------------------------------------------------------- Microfon

    fn mic(&mut self, ui: &mut egui::Ui) {
        let Some(engine) = &self.engine else { return };
        let s = engine.shared.clone();
        let mut ms = *s.mic.lock().unwrap();
        card(ui, |ui| {
            title(ui, "🎤 Microfonul telefonului pe PC");
            sub(ui, "Codecul și mărimea pachetului se aleg pe telefon (Setări avansate).");
            ui.add_space(6.0);
            let status = s.status.lock().unwrap();
            egui::Grid::new("mic").num_columns(2).spacing([18.0, 12.0]).show(ui, |ui| {
                ui.label("Buffer");
                ui.add(egui::Slider::new(&mut ms.buffer_ms, 5..=300).suffix(" ms"));
                ui.end_row();
                ui.label("Microfon virtual");
                ui.checkbox(&mut ms.virtual_mic, "„AudioTransfer-Microfon-Telefon”");
                ui.end_row();
                ui.label("");
                sub(ui, status.virtual_mic.clone());
                ui.end_row();
                ui.label("Stare");
                ui.label(if status.mic.is_empty() { "inactiv".to_string() } else { status.mic.clone() });
                ui.end_row();
                ui.label("Întârziere buffer");
                ui.label(format!("{:.0} ms   (cadre aruncate: {})", status.mic_latency_ms, status.mic_dropped));
                ui.end_row();
            });
            ui.add_space(6.0);
            sub(ui, "În Discord, OBS, Zoom etc. alege microfonul „AudioTransfer-Microfon-Telefon”.");
        });
        *s.mic.lock().unwrap() = ms;
    }

    // ---------------------------------------------------------------- Tastatură

    fn keyboard(&mut self, ui: &mut egui::Ui) {
        let Some(engine) = &self.engine else { return };
        let s = engine.shared.clone();
        let Some(ctl) = engine.control.clone() else {
            card(ui, |ui| sub(ui, "Tastatura și clipboard-ul nu au pornit (vezi Jurnal)."));
            return;
        };
        let (desc, uinput) = {
            let k = ctl.keyboard.lock().unwrap();
            (k.describe(), k.is_uinput())
        };
        card(ui, |ui| {
            title(ui, "⌨ Telefonul ca tastatură");
            ui.add_space(4.0);
            egui::Grid::new("kb").num_columns(2).spacing([18.0, 12.0]).show(ui, |ui| {
                ui.label("Tastatură");
                ui.label(egui::RichText::new(desc).color(if uinput { GREEN } else { egui::Color32::WHITE }));
                ui.end_row();
                ui.label("Caractere scrise");
                ui.label(ctl.typed.load(std::sync::atomic::Ordering::Relaxed).to_string());
                ui.end_row();
                ui.label("Telefoane");
                let names: Vec<String> = ctl.conns.lock().unwrap().iter().map(|c| c.name.lock().unwrap().clone()).collect();
                ui.label(if names.is_empty() { "niciunul".to_string() } else { names.join(", ") });
                ui.end_row();
            });
            if !uinput {
                ui.add_space(8.0);
                sub(ui, "Pentru cea mai bună tastatură (merge pe X11 și Wayland) activeaz-o o singură dată:");
                if primary(ui, "🔑 Activează tastatura (cere parola)") {
                    let (ctl2, s2) = (ctl.clone(), s.clone());
                    std::thread::spawn(move || match input::enable_uinput_access() {
                        Ok(true) => {
                            ctl2.reload_keyboard();
                            s2.log(format!("Tastatura: {}", ctl2.keyboard.lock().unwrap().describe()));
                        }
                        Ok(false) => s2.log("Activarea tastaturii a fost anulată"),
                        Err(e) => s2.log(format!("Nu pot activa tastatura (pkexec): {e}")),
                    });
                }
            }
        });
        ui.add_space(4.0);
        card(ui, |ui| {
            title(ui, "📋 Clipboard");
            let last = ctl.last_clip_in.lock().unwrap().clone();
            let preview: String = last.chars().take(200).collect();
            sub(ui, "Ultimul primit de la telefon:");
            egui::Frame::new().fill(TILE).corner_radius(egui::CornerRadius::same(10)).inner_margin(egui::Margin::same(10)).show(ui, |ui| {
                ui.set_width(ui.available_width());
                ui.label(if last.is_empty() { "—".to_string() } else { preview });
            });
            if primary(ui, "📋 Trimite clipboard-ul PC-ului la telefon") {
                let n = ctl.push_clipboard();
                s.log(if n == 0 { "Niciun telefon conectat pentru clipboard".to_string() } else { format!("📋 Clipboard trimis la {n} telefon(oane)") });
            }
        });
    }

    // ---------------------------------------------------------------- Jurnal

    fn log(&mut self, ui: &mut egui::Ui) {
        let Some(engine) = &self.engine else { return };
        card(ui, |ui| {
            title(ui, "📜 Jurnal");
            if ui.button("📋 Copiază tot").clicked() {
                let t: Vec<String> = engine.shared.log.lock().unwrap().iter().cloned().collect();
                ui.ctx().copy_text(t.join("\n"));
            }
            for l in engine.shared.log.lock().unwrap().iter().rev() {
                ui.label(egui::RichText::new(l).monospace().size(13.0));
            }
        });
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
        viewport: egui::ViewportBuilder::default()
            .with_inner_size([760.0, 720.0])
            .with_min_inner_size([560.0, 480.0])
            .with_title("AudioTransfer"),
        ..Default::default()
    };
    eframe::run_native(
        "AudioTransfer",
        opts,
        Box::new(|cc| {
            setup_style(&cc.egui_ctx);
            Ok(Box::new(App::new()))
        }),
    )
}
