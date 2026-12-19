mod audio;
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

struct App {
    engine: Option<Engine>,
    error: Option<String>,
    ip: String,
}

impl App {
    fn new() -> Self {
        match Engine::start() {
            Ok(e) => App { engine: Some(e), error: None, ip: local_ip() },
            Err(e) => App {
                engine: None,
                error: Some(format!("Nu pot porni serverul pe portul {PORT}: {e}")),
                ip: local_ip(),
            },
        }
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
        let Some(engine) = &self.engine else { return };
        let s = engine.shared.clone();

        ui.horizontal(|ui| {
            ui.label("Pe telefon, conectează-te la:");
            ui.strong(format!("{}", self.ip));
            ui.label(format!("(port {PORT}, sau apasă „Caută” în aplicație)"));
        });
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
