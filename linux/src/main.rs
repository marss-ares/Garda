#![cfg_attr(windows, windows_subsystem = "windows")]

#[cfg(not(windows))]
mod audio;
#[cfg(windows)]
#[path = "win/audio.rs"]
mod audio;
mod clip;
mod control;
#[cfg(not(windows))]
mod input;
#[cfg(windows)]
#[path = "win/input.rs"]
mod input;
#[cfg(not(windows))]
mod install;
#[cfg(windows)]
#[path = "win/install.rs"]
mod install;
mod jitter;
#[cfg(not(windows))]
mod pointer;
#[cfg(windows)]
#[path = "win/pointer.rs"]
mod pointer;
mod screen;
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
    if cfg!(windows) {
        v.push(local_ip());
        return v;
    }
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
    audio::current_sink()
}

/// Folderul de setări: ~/.config (Linux) sau %APPDATA% (Windows).
fn config_base() -> Option<std::path::PathBuf> {
    std::env::var_os("XDG_CONFIG_HOME")
        .map(std::path::PathBuf::from)
        .or_else(|| std::env::var_os("APPDATA").map(std::path::PathBuf::from))
        .or_else(|| std::env::var_os("HOME").map(|h| std::path::PathBuf::from(h).join(".config")))
}

fn autostart_path() -> Option<std::path::PathBuf> {
    let base = config_base()?;
    if cfg!(windows) {
        return Some(base.join("Microsoft/Windows/Start Menu/Programs/Startup/garda.cmd"));
    }
    Some(base.join("autostart").join("garda.desktop"))
}

fn set_autostart(on: bool) -> std::io::Result<()> {
    set_autostart_exe(on, std::env::current_exe()?)
}

fn set_autostart_exe(on: bool, exe: std::path::PathBuf) -> std::io::Result<()> {
    let Some(p) = autostart_path() else { return Ok(()) };
    if on {
        std::fs::create_dir_all(p.parent().unwrap())?;
        if cfg!(windows) {
            return std::fs::write(&p, format!("@start \"\" \"{}\"\r\n", exe.display()));
        }
        std::fs::write(
            &p,
            format!(
                "[Desktop Entry]\nType=Application\nName=Garda\nComment=Sunet intre PC si telefon\nExec=\"{}\"\nTerminal=false\nX-GNOME-Autostart-enabled=true\n",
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

#[derive(Clone, Copy)]
struct Theme {
    name: &'static str,
    light: bool,
    bg: egui::Color32,
    card: egui::Color32,
    tile: egui::Color32,
    hover: egui::Color32,
    accent: egui::Color32,
    accent_bg: egui::Color32,
    on_accent: egui::Color32,
    text: egui::Color32,
    sub: egui::Color32,
    dim: egui::Color32,
}

const fn rgb(r: u8, g: u8, b: u8) -> egui::Color32 {
    egui::Color32::from_rgb(r, g, b)
}

const THEMES: [Theme; 4] = [
    Theme { name: "Gri", light: false, bg: rgb(0x26, 0x27, 0x29), card: rgb(0x30, 0x31, 0x34), tile: rgb(0x3C, 0x3D, 0x41),
        hover: rgb(0x47, 0x48, 0x4D), accent: rgb(0xA8, 0xB0, 0xBC), accent_bg: rgb(0x4E, 0x52, 0x59), on_accent: rgb(0x1E, 0x1F, 0x21),
        text: rgb(0xEC, 0xEC, 0xEC), sub: rgb(0xA3, 0xA6, 0xAB), dim: rgb(0x6A, 0x6C, 0x70) },
    Theme { name: "Grafit", light: false, bg: rgb(0x11, 0x12, 0x13), card: rgb(0x1B, 0x1C, 0x1E), tile: rgb(0x27, 0x28, 0x2B),
        hover: rgb(0x32, 0x33, 0x37), accent: rgb(0x8C, 0x96, 0xA3), accent_bg: rgb(0x34, 0x38, 0x3E), on_accent: rgb(0x11, 0x12, 0x13),
        text: rgb(0xE6, 0xE6, 0xE6), sub: rgb(0x92, 0x95, 0x9B), dim: rgb(0x55, 0x57, 0x5B) },
    Theme { name: "Luminos", light: true, bg: rgb(0xE4, 0xE5, 0xE7), card: rgb(0xF4, 0xF4, 0xF5), tile: rgb(0xDB, 0xDC, 0xDF),
        hover: rgb(0xCF, 0xD1, 0xD5), accent: rgb(0x3F, 0x47, 0x52), accent_bg: rgb(0xC3, 0xC8, 0xD0), on_accent: rgb(0xFF, 0xFF, 0xFF),
        text: rgb(0x1A, 0x1B, 0x1E), sub: rgb(0x5C, 0x60, 0x67), dim: rgb(0xA0, 0xA3, 0xA8) },
    Theme { name: "Albastru", light: false, bg: rgb(0x0E, 0x10, 0x14), card: rgb(0x18, 0x1B, 0x22), tile: rgb(0x22, 0x26, 0x31),
        hover: rgb(0x2C, 0x31, 0x3E), accent: rgb(0x5B, 0x8C, 0xFF), accent_bg: rgb(0x23, 0x34, 0x57), on_accent: rgb(0xFF, 0xFF, 0xFF),
        text: rgb(0xFF, 0xFF, 0xFF), sub: rgb(0x9A, 0xA0, 0xAA), dim: rgb(0x5A, 0x5F, 0x68) },
];

static THEME: std::sync::atomic::AtomicUsize = std::sync::atomic::AtomicUsize::new(0);

fn t() -> &'static Theme {
    &THEMES[THEME.load(std::sync::atomic::Ordering::Relaxed).min(THEMES.len() - 1)]
}

fn theme_file() -> Option<std::path::PathBuf> {
    let base = config_base()?;
    Some(base.join("garda/theme"))
}

fn load_theme() {
    if let Some(name) = theme_file().and_then(|p| std::fs::read_to_string(p).ok()) {
        if let Some(i) = THEMES.iter().position(|th| th.name == name.trim()) {
            THEME.store(i, std::sync::atomic::Ordering::Relaxed);
        }
    }
}

fn set_theme(ctx: &egui::Context, i: usize) {
    THEME.store(i, std::sync::atomic::Ordering::Relaxed);
    if let Some(p) = theme_file() {
        let _ = std::fs::create_dir_all(p.parent().unwrap());
        let _ = std::fs::write(p, THEMES[i].name);
    }
    setup_style(ctx);
}

/// Colțuri aproape drepte: aspect serios, „pătrat”.
const R: u8 = 4;

const GREEN: egui::Color32 = egui::Color32::from_rgb(0x34, 0xC7, 0x59);
const AMBER: egui::Color32 = egui::Color32::from_rgb(0xE0, 0x9A, 0x1A);

/// Iconițe Lucide (https://lucide.dev, licență ISC): un font mic, adăugat ca rezervă,
/// deci o iconiță se scrie direct în text, ca un caracter (ex. "\u{E1AB} Sunet").
fn setup_fonts(ctx: &egui::Context) {
    let mut fonts = egui::FontDefinitions::default();
    fonts.font_data.insert(
        "lucide".into(),
        std::sync::Arc::new(egui::FontData::from_static(include_bytes!("../assets/lucide-subset.ttf")).tweak(egui::FontTweak {
            scale: 1.05,
            y_offset_factor: 0.08,
            ..Default::default()
        })),
    );
    for fam in [egui::FontFamily::Proportional, egui::FontFamily::Monospace] {
        fonts.families.get_mut(&fam).unwrap().push("lucide".into());
    }
    ctx.set_fonts(fonts);
}

fn setup_style(ctx: &egui::Context) {
    let th = t();
    let mut v = if th.light { egui::Visuals::light() } else { egui::Visuals::dark() };
    v.panel_fill = th.bg;
    v.window_fill = th.card;
    v.extreme_bg_color = th.tile;
    v.selection.bg_fill = th.accent;
    v.selection.stroke = egui::Stroke::new(1.0, th.on_accent);
    v.hyperlink_color = th.accent;
    v.override_text_color = Some(th.text);
    v.widgets.inactive.bg_fill = th.tile;
    v.widgets.inactive.weak_bg_fill = th.tile;
    v.widgets.hovered.weak_bg_fill = th.hover;
    v.widgets.hovered.bg_fill = th.hover;
    v.widgets.active.weak_bg_fill = th.accent_bg;
    for w in [&mut v.widgets.inactive, &mut v.widgets.hovered, &mut v.widgets.active, &mut v.widgets.noninteractive] {
        w.corner_radius = egui::CornerRadius::same(R);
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
        .fill(t().card)
        .corner_radius(egui::CornerRadius::same(R))
        .inner_margin(egui::Margin::same(18))
        .show(ui, |ui| {
            ui.set_width(ui.available_width());
            add(ui)
        })
        .inner
}

fn title(ui: &mut egui::Ui, s: &str) {
    ui.label(egui::RichText::new(s).size(17.0).strong().color(t().text));
}

fn sub(ui: &mut egui::Ui, s: impl Into<String>) {
    ui.label(egui::RichText::new(s.into()).size(13.0).color(t().sub));
}

/// Buton mare, "tile", evidențiat când e activ.
/// Element din bara laterală: iconiță + nume, pe toată lățimea, aliniat la stânga.
fn nav_item(ui: &mut egui::Ui, active: bool, icon: &str, name: &str) -> bool {
    let col = if active { t().text } else { t().sub };
    let b = egui::Button::new(egui::RichText::new(format!("{icon}   {name}")).size(15.0).color(col))
        .fill(if active { t().accent_bg } else { egui::Color32::TRANSPARENT })
        .stroke(egui::Stroke::NONE)
        .corner_radius(egui::CornerRadius::same(R))
        .min_size(egui::vec2(0.0, 38.0));
    ui.add(b).clicked()
}

fn chip(ui: &mut egui::Ui, active: bool, text: &str) -> bool {
    let b = egui::Button::new(egui::RichText::new(text).size(15.0).color(if active { t().text } else { t().sub }))
        .fill(if active { t().accent_bg } else { t().tile })
        .stroke(if active { egui::Stroke::new(1.0, t().accent) } else { egui::Stroke::NONE })
        .corner_radius(egui::CornerRadius::same(R))
        .min_size(egui::vec2(120.0, 40.0));
    ui.add(b).clicked()
}

fn primary(ui: &mut egui::Ui, text: &str) -> bool {
    let b = egui::Button::new(egui::RichText::new(text).size(15.0).strong().color(t().on_accent))
        .fill(t().accent)
        .corner_radius(egui::CornerRadius::same(R))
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
    Settings,
}

const NAV: [(Tab, &str, &str); 6] = [
    (Tab::Home, "\u{E0F5}", "Acasă"),
    (Tab::Sound, "\u{E1AB}", "Sunet"),
    (Tab::Mic, "\u{E118}", "Microfon"),
    (Tab::Keyboard, "\u{E284}", "Tastatură și clipboard"),
    (Tab::Log, "\u{E45F}", "Jurnal"),
    (Tab::Settings, "\u{E154}", "Setări"),
];

/// Ce se poate căuta din bara laterală: (nume, cuvinte cheie, pagină).
const SEARCH: [(&str, &str, Tab); 17] = [
    ("Sună telefonul (găsește-l)", "gaseste telefon find phone suna pierdut", Tab::Home),
    ("IP-ul PC-ului", "ip adresa conectare telefon", Tab::Home),
    ("Dispozitive conectate", "telefon dispozitive conectate", Tab::Home),
    ("Întârziere (presetări)", "intarziere latenta lag presetari rapid", Tab::Home),
    ("Codec Opus / PCM", "codec opus pcm compresie", Tab::Sound),
    ("Bitrate (kbps)", "bitrate kbps calitate", Tab::Sound),
    ("Mărime pachet", "pachet frame ms", Tab::Sound),
    ("Stereo / Mono", "stereo mono canale", Tab::Sound),
    ("Buffer microfon", "buffer microfon auto", Tab::Mic),
    ("Microfon virtual", "microfon virtual discord obs zoom", Tab::Mic),
    ("Activează tastatura", "tastatura uinput parola wayland", Tab::Keyboard),
    ("Clipboard", "clipboard copiere imagine", Tab::Keyboard),
    ("Jurnal", "jurnal log erori", Tab::Log),
    ("Temă", "tema culori gri luminos albastru grafit", Tab::Settings),
    ("Pornire automată", "pornire automata login autostart", Tab::Settings),
    ("Instalare / dezinstalare", "instalare dezinstalare meniu", Tab::Settings),
    ("Despre Garda", "despre versiune licente", Tab::Settings),
];

fn norm(s: &str) -> String {
    s.to_lowercase()
        .chars()
        .map(|c| match c { 'ă' | 'â' => 'a', 'î' => 'i', 'ș' | 'ş' => 's', 'ț' | 'ţ' => 't', c => c })
        .collect()
}

/// Presetări de întârziere pentru sunetul PC -> telefon.
const PRESETS: [(&str, &str, u8, u32, u32); 3] = [
    ("\u{E1B4} Minimă", "PCM, pachete de 2.5 ms (~1.6 Mbps, Wi-Fi bun)", CODEC_PCM16, 25, 0),
    ("\u{E212} Normală", "Opus 128 kbps, pachete de 5 ms", CODEC_OPUS, 50, 128),
    ("\u{E1AE} Stabilă", "Opus 96 kbps, pachete de 10 ms (Wi-Fi aglomerat)", CODEC_OPUS, 100, 96),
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
    query: String,
}

impl App {
    fn new() -> Self {
        match Engine::start() {
            Ok(e) => App::with(Some(e), None),
            Err(e) => App::with(None, Some(format!(
                "Nu pot porni serverul pe portul {PORT}: {e}\nPoate Garda rulează deja (verifică iconițele / procesele)."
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
            query: String::new(),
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
        egui::Panel::left("nav")
            .exact_size(230.0)
            .resizable(false)
            .frame(egui::Frame::new().fill(t().card).inner_margin(egui::Margin::same(14)))
            .show(ui, |ui| self.sidebar(ui));
        egui::CentralPanel::default()
            .frame(egui::Frame::new().fill(t().bg).inner_margin(egui::Margin::same(18)))
            .show(ui, |ui| {
                let title = NAV.iter().find(|n| n.0 == self.tab).map(|n| n.2).unwrap_or("");
                ui.label(egui::RichText::new(title).size(22.0).color(t().text));
                ui.add_space(8.0);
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
    fn sidebar(&mut self, ui: &mut egui::Ui) {
        ui.horizontal(|ui| {
            ui.label(egui::RichText::new("\u{E158}").size(22.0).color(t().accent));
            ui.label(egui::RichText::new("Garda").size(22.0).color(t().text));
        });
        ui.add_space(10.0);
        ui.add(
            egui::TextEdit::singleline(&mut self.query)
                .hint_text("\u{E151}  Caută în setări…")
                .desired_width(f32::INFINITY)
                .margin(egui::Margin::symmetric(10, 8)),
        );
        ui.add_space(8.0);

        ui.with_layout(egui::Layout::top_down_justified(egui::Align::LEFT), |ui| {
            let q = norm(self.query.trim());
            if !q.is_empty() {
                let hits: Vec<_> = SEARCH.iter().filter(|(n, k, _)| norm(n).contains(&q) || norm(k).contains(&q)).collect();
                if hits.is_empty() {
                    sub(ui, "Nimic găsit.");
                }
                for (name, _, tab) in hits {
                    let icon = NAV.iter().find(|n| n.0 == *tab).map(|n| n.1).unwrap_or("");
                    if nav_item(ui, false, icon, name) {
                        self.tab = *tab;
                        self.query.clear();
                    }
                }
                return;
            }
            for (tab, icon, name) in NAV {
                if nav_item(ui, self.tab == tab, icon, name) {
                    self.tab = tab;
                }
            }
        });

        // jos: starea
        ui.with_layout(egui::Layout::bottom_up(egui::Align::LEFT), |ui| {
            let n = self.engine.as_ref().map(|e| e.shared.clients.lock().unwrap().len()).unwrap_or(0);
            let (dot, txt) = if self.error.is_some() {
                (egui::Color32::RED, "eroare".to_string())
            } else if n == 0 {
                (AMBER, "aștept telefonul".to_string())
            } else {
                (GREEN, if n == 1 { "1 telefon conectat".into() } else { format!("{n} telefoane conectate") })
            };
            sub(ui, format!("IP: {}", self.ip));
            ui.horizontal(|ui| {
                ui.label(egui::RichText::new("●").color(dot));
                ui.label(egui::RichText::new(txt).color(t().text));
            });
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
            Tab::Settings => self.settings(ui),
        }
    }

    // ---------------------------------------------------------------- Acasă

    fn home(&mut self, ui: &mut egui::Ui) {
        let Some(engine) = &self.engine else { return };
        let s = engine.shared.clone();

        // găsește-mi telefonul (mereu vizibil, primul pe pagina principală)
        {
            let ctl = engine.control.clone();
            card(ui, |ui| {
                ui.horizontal(|ui| {
                    ui.label(egui::RichText::new("Nu-ți găsești telefonul?").strong());
                    ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                        if primary(ui, "Sună telefonul") {
                            let n = ctl.as_ref().map(|c| c.ring_phones()).unwrap_or(0);
                            s.log(if n == 0 { "Niciun telefon conectat la tastatură/clipboard: deschide Tandem pe telefon".to_string() }
                                  else { "Telefonul sună (și pe silențios). Oprește-l din ecranul lui.".to_string() });
                        }
                    });
                });
            });
            ui.add_space(4.0);
        }

        if !install::is_installed() {
            egui::Frame::new()
                .fill(t().accent_bg)
                .stroke(egui::Stroke::new(1.0, t().accent))
                .corner_radius(egui::CornerRadius::same(R))
                .inner_margin(egui::Margin::same(16))
                .show(ui, |ui| {
                    ui.set_width(ui.available_width());
                    title(ui, "\u{E0B2} Instalează Garda pe acest PC");
                    ui.label("Acum rulezi varianta portabilă. Instalat, apare în meniul de aplicații și nu mai trebuie pornit din Descărcări.");
                    ui.add_space(4.0);
                    if primary(ui, "\u{E0B2} Instalează (fără parolă)") {
                        match install::install() {
                            Ok(bin) => {
                                if self.autostart {
                                    let _ = set_autostart_exe(true, bin.clone());
                                }
                                s.log(format!("Instalat în {}. Pornesc versiunea instalată…", bin.display()));
                                install::relaunch(&bin);
                                ui.ctx().send_viewport_cmd(egui::ViewportCommand::Close);
                            }
                            Err(e) => s.log(format!("Instalarea a eșuat: {e}")),
                        }
                    }
                });
            ui.add_space(4.0);
        }

        card(ui, |ui| {
            sub(ui, "Pe telefon apasă \u{E151} sau scrie IP-ul:");
            ui.horizontal(|ui| {
                ui.label(egui::RichText::new(&self.ip).size(32.0).strong().color(t().text));
                let label = if self.copied.is_some_and(|t| t.elapsed() < Duration::from_secs(2)) { "\u{E06C} copiat" } else { "\u{E085} Copiază" };
                if ui.button(label).clicked() {
                    ui.ctx().copy_text(self.ip.clone());
                    self.copied = Some(std::time::Instant::now());
                }
            });
            if self.ips.len() > 1 {
                sub(ui, format!("Alte IP-uri: {}", self.ips.join(", ")));
            }
            if self.ip == "necunoscut" || self.ip.is_empty() {
                ui.colored_label(AMBER, "\u{E193} PC-ul nu pare conectat la rețea.");
            }
            match self.sink.as_deref() {
                Some(audio::VSINK) => {
                    ui.colored_label(AMBER, "\u{E193} Ieșirea audio a PC-ului e „Garda-Iesire-Microfon”. Alege boxele sau căștile reale în setările de sunet.");
                }
                None => {
                    ui.colored_label(AMBER, "\u{E193} Nu găsesc nicio ieșire audio.");
                }
                _ => {}
            }
        });
        ui.add_space(4.0);

        // dispozitive
        card(ui, |ui| {
            title(ui, "\u{E163} Dispozitive");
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
                egui::Frame::new().fill(t().tile).corner_radius(egui::CornerRadius::same(R)).inner_margin(egui::Margin::same(12)).show(ui, |ui| {
                    ui.set_width(ui.available_width());
                    ui.horizontal(|ui| {
                        ui.label(egui::RichText::new(&c.name).size(16.0).strong().color(t().text));
                        sub(ui, addr.ip().to_string());
                    });
                    ui.horizontal(|ui| {
                        let tag = |ui: &mut egui::Ui, on: bool, label: &str| {
                            ui.label(egui::RichText::new(label).color(if on { t().text } else { t().dim }));
                        };
                        tag(ui, c.flags & F_WANT_SPEAKER != 0, "\u{E1AB} sunet");
                        tag(ui, c.flags & F_SEND_MIC != 0, "\u{E118} microfon");
                        tag(ui, kb.contains(&c.name), "\u{E284} tastatură");
                        sub(ui, format!("· trimise {} · mic {} (pierdute {})", c.sent_packets, c.mic_packets, c.mic_lost));
                    });
                });
            }
        });
        ui.add_space(4.0);

        // presetări
        card(ui, |ui| {
            title(ui, "\u{E1E0} Întârziere sunet PC → telefon");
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
                .unwrap_or_else(|| "Setare personalizată (vezi tab-ul \u{E1AB} Sunet)".into());
            sub(ui, desc);
            *s.stream.lock().unwrap() = st;
        });
        ui.add_space(4.0);

        // acțiuni rapide
        card(ui, |ui| {
            title(ui, "\u{E1B4} Rapid");
            ui.horizontal(|ui| {
                if let Some(ctl) = engine.control.clone() {
                    if primary(ui, "\u{E085} Trimite clipboard-ul la telefon") {
                        let n = ctl.push_clipboard();
                        s.log(if n == 0 { "Niciun telefon conectat pentru clipboard".to_string() } else { format!("\u{E085} Clipboard trimis la {n} telefon(oane)") });
                    }
                }
            });
        });
    }

    // ---------------------------------------------------------------- Setări

    fn settings(&mut self, ui: &mut egui::Ui) {
        let Some(engine) = &self.engine else { return };
        let s = engine.shared.clone();
        card(ui, |ui| {
            title(ui, "\u{E1DD} Temă");
            ui.horizontal(|ui| {
                let cur = THEME.load(std::sync::atomic::Ordering::Relaxed);
                for (i, th) in THEMES.iter().enumerate() {
                    if chip(ui, i == cur, th.name) {
                        set_theme(ui.ctx(), i);
                    }
                }
            });
        });
        ui.add_space(4.0);
        card(ui, |ui| {
            title(ui, "\u{E154} Pornire și instalare");
            if ui.checkbox(&mut self.autostart, "Pornește Garda automat la login").changed() {
                if let Err(e) = set_autostart(self.autostart) {
                    s.log(format!("Nu pot seta pornirea automată: {e}"));
                }
            }
            ui.add_space(4.0);
            if install::is_installed() {
                sub(ui, "Garda e instalată pe acest PC (apare în meniul de aplicații).");
                if install::is_user_install() && ui.button("\u{E18E} Dezinstalează").clicked() {
                    let _ = set_autostart(false);
                    match install::uninstall() {
                        Ok(()) => {
                            s.log("Dezinstalat. Închid aplicația.");
                            ui.ctx().send_viewport_cmd(egui::ViewportCommand::Close);
                        }
                        Err(e) => s.log(format!("Dezinstalarea a eșuat: {e}")),
                    }
                }
            } else if primary(ui, "\u{E0B2} Instalează (fără parolă)") {
                match install::install() {
                    Ok(bin) => {
                        if self.autostart {
                            let _ = set_autostart_exe(true, bin.clone());
                        }
                        install::relaunch(&bin);
                        ui.ctx().send_viewport_cmd(egui::ViewportCommand::Close);
                    }
                    Err(e) => s.log(format!("Instalarea a eșuat: {e}")),
                }
            }
        });
        ui.add_space(4.0);
        card(ui, |ui| {
            title(ui, "\u{E0F9} Despre Garda");
            sub(ui, format!("Versiunea {} · port {PORT} (UDP pentru sunet, TCP pentru tastatură și clipboard)", env!("CARGO_PKG_VERSION")));
            sub(ui, "Iconițe: Lucide (licență ISC). Codec: Opus.");
        });
    }

    // ---------------------------------------------------------------- Sunet

    fn sound(&mut self, ui: &mut egui::Ui) {
        let Some(engine) = &self.engine else { return };
        let s = engine.shared.clone();
        let mut st = *s.stream.lock().unwrap();
        card(ui, |ui| {
            title(ui, "\u{E1AB} Sunetul PC-ului pe telefon");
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
            title(ui, "\u{E118} Microfonul telefonului pe PC");
            sub(ui, "Codecul și mărimea pachetului se aleg pe telefon (Setări avansate).");
            ui.add_space(6.0);
            let status = s.status.lock().unwrap();
            egui::Grid::new("mic").num_columns(2).spacing([18.0, 12.0]).show(ui, |ui| {
                ui.label("Buffer");
                ui.horizontal(|ui| {
                    if chip(ui, ms.auto_buffer, "\u{E412} Auto") { ms.auto_buffer = true; }
                    if chip(ui, !ms.auto_buffer, "\u{E1D7} Manual") { ms.auto_buffer = false; }
                });
                ui.end_row();
                ui.label("");
                if ms.auto_buffer {
                    sub(ui, format!("Calculat după Wi-Fi: acum {} ms", status.mic_target_ms.max(5)));
                } else {
                    ui.add(egui::Slider::new(&mut ms.buffer_ms, 5..=300).suffix(" ms"));
                }
                ui.end_row();
                ui.label("Microfon virtual");
                ui.checkbox(&mut ms.virtual_mic, "„Garda-Microfon-Telefon”");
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
            sub(ui, "În Discord, OBS, Zoom etc. alege microfonul „Garda-Microfon-Telefon”.");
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
            title(ui, "\u{E284} Telefonul ca tastatură");
            ui.add_space(4.0);
            egui::Grid::new("kb").num_columns(2).spacing([18.0, 12.0]).show(ui, |ui| {
                ui.label("Tastatură");
                ui.label(egui::RichText::new(desc).color(if uinput { GREEN } else { t().text }));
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
                if primary(ui, "\u{E4A3} Activează tastatura (cere parola)") {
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
            title(ui, "\u{E085} Clipboard");
            let last = ctl.last_clip_in.lock().unwrap().clone();
            let preview: String = last.chars().take(200).collect();
            sub(ui, "Ultimul primit de la telefon:");
            egui::Frame::new().fill(t().tile).corner_radius(egui::CornerRadius::same(R)).inner_margin(egui::Margin::same(10)).show(ui, |ui| {
                ui.set_width(ui.available_width());
                ui.label(if last.is_empty() { "—".to_string() } else { preview });
            });
            if primary(ui, "\u{E085} Trimite clipboard-ul PC-ului la telefon") {
                let n = ctl.push_clipboard();
                s.log(if n == 0 { "Niciun telefon conectat pentru clipboard".to_string() } else { format!("\u{E085} Clipboard trimis la {n} telefon(oane)") });
            }
        });
    }

    // ---------------------------------------------------------------- Jurnal

    fn log(&mut self, ui: &mut egui::Ui) {
        let Some(engine) = &self.engine else { return };
        card(ui, |ui| {
            title(ui, "\u{E45F} Jurnal");
            if ui.button("\u{E085} Copiază tot").clicked() {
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
        eprintln!("Garda rulează fără interfață. IP: {}  port {PORT}. Ctrl+C pentru oprire.", local_ip());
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
            .with_title("Garda"),
        ..Default::default()
    };
    eframe::run_native(
        "Garda",
        opts,
        Box::new(|cc| {
            load_theme();
            setup_fonts(&cc.egui_ctx);
            setup_style(&cc.egui_ctx);
            Ok(Box::new(App::new()))
        }),
    )
}
