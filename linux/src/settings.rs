use crate::protocol::{CODEC_OPUS, CODEC_PCM16, SAMPLE_RATE};

/// Setările stream-ului PC -> telefon (le alege expeditorul = PC-ul).
#[derive(Clone, Copy, PartialEq, Debug)]
pub struct StreamSettings {
    pub codec: u8,
    /// kbps, doar pentru Opus
    pub bitrate_kbps: u32,
    /// durata unui pachet, în zecimi de ms (25 = 2.5 ms)
    pub frame_tenth_ms: u32,
    pub stereo: bool,
}

impl Default for StreamSettings {
    fn default() -> Self {
        Self { codec: CODEC_OPUS, bitrate_kbps: 128, frame_tenth_ms: 50, stereo: true }
    }
}

impl StreamSettings {
    pub fn channels(&self) -> u8 {
        if self.stereo { 2 } else { 1 }
    }
    pub fn frame_samples(&self) -> usize {
        (SAMPLE_RATE as usize * self.frame_tenth_ms as usize) / 10_000
    }
    pub fn codec_name(&self) -> &'static str {
        match self.codec {
            CODEC_PCM16 => "PCM (necomprimat)",
            _ => "Opus",
        }
    }
    /// Lățimea de bandă estimată, kbps
    pub fn bandwidth_kbps(&self) -> u32 {
        let pkts_per_s = 10_000 / self.frame_tenth_ms;
        let overhead = pkts_per_s * (12 + 28) * 8 / 1000; // antet propriu + UDP/IP
        let audio = if self.codec == CODEC_OPUS {
            self.bitrate_kbps
        } else {
            SAMPLE_RATE * 16 * self.channels() as u32 / 1000
        };
        audio + overhead
    }
}

pub const FRAME_CHOICES: [u32; 4] = [25, 50, 100, 200];
pub const _CODECS: [u8; 2] = [CODEC_PCM16, CODEC_OPUS];

/// Setări pentru recepția microfonului de pe telefon.
#[derive(Clone, Copy, PartialEq, Debug)]
pub struct MicSettings {
    /// buffer țintă în ms; mai mic = întârziere mai mică, dar risc de sacadări
    pub buffer_ms: u32,
    pub virtual_mic: bool,
    /// buffer calculat automat după cât de stabil e Wi-Fi-ul
    pub auto_buffer: bool,
}

impl Default for MicSettings {
    fn default() -> Self {
        Self { buffer_ms: 30, virtual_mic: true, auto_buffer: true }
    }
}
