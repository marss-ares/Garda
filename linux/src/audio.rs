//! Acces la PulseAudio / PipeWire (prin pipewire-pulse) și microfonul virtual.

use anyhow::{anyhow, Result};
use libpulse_binding::def::BufferAttr;
use libpulse_binding::sample::{Format, Spec};
use libpulse_binding::stream::Direction;
use libpulse_simple_binding::Simple;
use std::process::Command;

use crate::protocol::SAMPLE_RATE;

pub const VSINK: &str = "garda_sink";
pub const VSOURCE: &str = "garda_mic";

fn spec(channels: u8) -> Spec {
    Spec { format: Format::S16le, channels, rate: SAMPLE_RATE }
}

/// Fluxul audio folosit de motor (pe Windows e implementat separat, în win/audio.rs).
pub type Stream = Simple;

/// Numele ieșirii audio implicite.
pub fn current_sink() -> Option<String> {
    let o = Command::new("pactl").arg("get-default-sink").output().ok()?;
    let v = String::from_utf8_lossy(&o.stdout).trim().to_string();
    if v.is_empty() { None } else { Some(v) }
}

pub fn bytes_for_ms(ms: u32, channels: u8) -> u32 {
    SAMPLE_RATE / 1000 * ms * 2 * channels as u32
}

/// Captează ce se aude pe PC (monitorul ieșirii implicite).
pub fn open_capture(channels: u8, frame_samples: usize) -> Result<Simple> {
    let frame_bytes = (frame_samples * 2 * channels as usize) as u32;
    let attr = BufferAttr {
        maxlength: u32::MAX,
        tlength: u32::MAX,
        prebuf: u32::MAX,
        minreq: u32::MAX,
        fragsize: frame_bytes,
    };
    Simple::new(
        None,
        "Garda",
        Direction::Record,
        Some("@DEFAULT_MONITOR@"),
        "Sunet PC -> telefon",
        &spec(channels),
        None,
        Some(&attr),
    )
    .map_err(|e| anyhow!("nu pot deschide captura audio: {e}"))
}

/// Redare (microfonul telefonului) în sink-ul virtual sau în ieșirea implicită.
pub fn open_playback(channels: u8, buffer_ms: u32, frame_samples: usize, device: Option<&str>) -> Result<Simple> {
    let frame_bytes = (frame_samples * 2 * channels as usize) as u32;
    let tlength = bytes_for_ms(buffer_ms, channels).max(frame_bytes * 2);
    let attr = BufferAttr {
        maxlength: u32::MAX,
        tlength,
        prebuf: u32::MAX, // = tlength: pornește după ce buffer-ul țintă s-a umplut
        minreq: frame_bytes,
        fragsize: u32::MAX,
    };
    Simple::new(
        None,
        "Garda",
        Direction::Playback,
        device,
        "Microfon telefon",
        &spec(channels),
        None,
        Some(&attr),
    )
    .map_err(|e| anyhow!("nu pot deschide redarea audio: {e}"))
}

fn pactl(args: &[&str]) -> Result<String> {
    let out = Command::new("pactl").args(args).output().map_err(|e| anyhow!("pactl lipsește: {e}"))?;
    if !out.status.success() {
        return Err(anyhow!("pactl {:?}: {}", args, String::from_utf8_lossy(&out.stderr).trim()));
    }
    Ok(String::from_utf8_lossy(&out.stdout).trim().to_string())
}

/// Microfonul virtual: un null-sink în care redăm microfonul telefonului
/// + o sursă "remap" peste monitorul lui, care apare în aplicații ca microfon.
pub struct VirtualMic {
    modules: Vec<String>,
}

impl VirtualMic {
    pub fn create() -> Result<Self> {
        // Curățăm resturi de la o rulare anterioară oprită forțat, apoi le creăm din nou.
        Self::cleanup_leftovers();
        let mut vm = VirtualMic { modules: Vec::new() };
        vm.modules.push(pactl(&[
            "load-module",
            "module-null-sink",
            &format!("sink_name={VSINK}"),
            // prioritate minimă: PipeWire/Pulse să nu o aleagă niciodată ca ieșire implicită
            "sink_properties=\"device.description=Garda-Iesire-Microfon priority.session=0 priority.driver=0\"",
            &format!("rate={SAMPLE_RATE}"),
        ])?);
        vm.modules.push(pactl(&[
            "load-module",
            "module-remap-source",
            &format!("master={VSINK}.monitor"),
            &format!("source_name={VSOURCE}"),
            "source_properties=device.description=Garda-Microfon-Telefon",
        ])?);
        Ok(vm)
    }

    fn cleanup_leftovers() {
        let Ok(list) = pactl(&["list", "short", "modules"]) else { return };
        let ours = [format!("sink_name={VSINK} "), format!("source_name={VSOURCE} ")];
        for line in list.lines().rev() {
            let l = format!("{line} ");
            if ours.iter().any(|o| l.contains(o.as_str())) {
                if let Some(id) = line.split_whitespace().next() {
                    let _ = pactl(&["unload-module", id]);
                }
            }
        }
    }
}

impl Drop for VirtualMic {
    fn drop(&mut self) {
        for id in self.modules.iter().rev() {
            let _ = pactl(&["unload-module", id]);
        }
    }
}
