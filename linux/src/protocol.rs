//! Protocolul UDP AudioTransfer. Vezi PROTOCOL.md din rădăcina repo-ului.
//! Trebuie să fie identic cu `Protocol.kt` din aplicația Android.

pub const PORT: u16 = 51515;
pub const SAMPLE_RATE: u32 = 48_000;
pub const VERSION: u8 = 1;

pub const T_AUDIO: u8 = 1;
pub const T_HELLO: u8 = 2;
pub const T_DISCOVER: u8 = 3;
pub const T_DISCOVER_REPLY: u8 = 4;
pub const T_BYE: u8 = 5;
pub const T_PING: u8 = 6;
pub const T_PONG: u8 = 7;

pub const CODEC_PCM16: u8 = 0;
pub const CODEC_OPUS: u8 = 1;

/// HELLO flags
pub const F_WANT_SPEAKER: u8 = 1; // clientul vrea sunetul PC-ului
pub const F_SEND_MIC: u8 = 2; // clientul trimite microfonul către PC

pub const HEADER_LEN: usize = 4;
pub const AUDIO_HEADER_LEN: usize = 12;

pub fn header(t: u8) -> [u8; 4] {
    [b'A', b'T', VERSION, t]
}

/// Întoarce tipul pachetului dacă antetul e valid.
pub fn packet_type(buf: &[u8]) -> Option<u8> {
    if buf.len() >= HEADER_LEN && buf[0] == b'A' && buf[1] == b'T' && buf[2] == VERSION {
        Some(buf[3])
    } else {
        None
    }
}

pub struct AudioHeader {
    pub seq: u32,
    pub codec: u8,
    pub channels: u8,
    pub frame_samples: u16,
}

pub fn write_audio(out: &mut Vec<u8>, h: &AudioHeader, payload: &[u8]) {
    out.clear();
    out.extend_from_slice(&header(T_AUDIO));
    out.extend_from_slice(&h.seq.to_be_bytes());
    out.push(h.codec);
    out.push(h.channels);
    out.extend_from_slice(&h.frame_samples.to_be_bytes());
    out.extend_from_slice(payload);
}

pub fn parse_audio(buf: &[u8]) -> Option<(AudioHeader, &[u8])> {
    if buf.len() < AUDIO_HEADER_LEN {
        return None;
    }
    let h = AudioHeader {
        seq: u32::from_be_bytes([buf[4], buf[5], buf[6], buf[7]]),
        codec: buf[8],
        channels: buf[9],
        frame_samples: u16::from_be_bytes([buf[10], buf[11]]),
    };
    if h.channels == 0 || h.channels > 2 {
        return None;
    }
    Some((h, &buf[AUDIO_HEADER_LEN..]))
}
