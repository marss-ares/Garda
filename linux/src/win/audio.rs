//! Windows: sunetul PC-ului prin WASAPI loopback (ce se aude în difuzoare) și redarea
//! microfonului telefonului. Microfon virtual: dacă e instalat VB-CABLE, redăm în „CABLE Input”
//! și aplicațiile îl văd ca microfon pe „CABLE Output”.

use anyhow::{anyhow, Result};
use cpal::traits::{DeviceTrait, HostTrait, StreamTrait};
use std::collections::VecDeque;
use std::sync::{Arc, Condvar, Mutex};
use std::time::{Duration, Instant};

use crate::protocol::SAMPLE_RATE;

pub const VSINK: &str = "CABLE Input";

pub struct Lat(pub u64);

struct Buf {
    q: Mutex<VecDeque<i16>>,
    cv: Condvar,
}

/// Redimensionare liniară a ratei (ex. 44100 -> 48000), pe cadre intercalate.
struct Resampler {
    step: f64,
    t: f64,
    prev: Vec<f32>,
}

impl Resampler {
    fn new(in_rate: u32, out_rate: u32, ch: usize) -> Self {
        Resampler { step: in_rate as f64 / out_rate as f64, t: 0.0, prev: vec![0.0; ch] }
    }
    fn push(&mut self, frame: &[f32], out: &mut impl FnMut(&[f32])) {
        let mut tmp = [0f32; 8];
        let ch = frame.len().min(8);
        while self.t < 1.0 {
            for c in 0..ch {
                tmp[c] = self.prev[c] + (frame[c] - self.prev[c]) * self.t as f32;
            }
            out(&tmp[..ch]);
            self.t += self.step;
        }
        self.t -= 1.0;
        self.prev[..ch].copy_from_slice(&frame[..ch]);
    }
}

fn to_i16(v: f32) -> i16 {
    (v.clamp(-1.0, 1.0) * 32767.0) as i16
}

/// Cadru de la dispozitiv (dch canale) -> cadru cu `want` canale.
fn map_channels(src: &[f32], want: usize, dst: &mut [f32; 8]) {
    match (src.len(), want) {
        (_, 1) => dst[0] = if src.len() >= 2 { (src[0] + src[1]) * 0.5 } else { src[0] },
        (1, 2) => { dst[0] = src[0]; dst[1] = src[0]; }
        _ => { dst[0] = src[0]; dst[1] = src[1]; }
    }
}

pub enum Kind {
    Capture,
    Playback,
}

/// Un flux audio (captură sau redare) cu un tampon intern în format 48 kHz s16.
pub struct Stream {
    _stream: cpal::Stream,
    buf: Arc<Buf>,
    channels: usize,
    kind: Kind,
    frame_bytes: usize,
    /// redare: pornim după ce tamponul ajunge la ținta asta (în eșantioane)
    prebuf: Arc<std::sync::atomic::AtomicUsize>,
}

pub fn bytes_for_ms(ms: u32, channels: u8) -> u32 {
    SAMPLE_RATE / 1000 * ms * 2 * channels as u32
}

fn err_fn(e: cpal::StreamError) {
    eprintln!("audio: {e}");
}

/// Captează ce se aude pe PC (ieșirea implicită, prin loopback).
pub fn open_capture(channels: u8, frame_samples: usize) -> Result<Stream> {
    let host = cpal::default_host();
    let dev = host.default_output_device().ok_or_else(|| anyhow!("nu există ieșire audio"))?;
    let cfg = dev.default_output_config().map_err(|e| anyhow!("{e}"))?;
    let dch = cfg.channels() as usize;
    let rate = cfg.sample_rate().0;
    let want = channels as usize;
    let buf = Arc::new(Buf { q: Mutex::new(VecDeque::new()), cv: Condvar::new() });
    let b2 = buf.clone();
    let mut rs = Resampler::new(rate, SAMPLE_RATE, want);
    let mut handle = move |data: &[f32]| {
        let mut q = b2.q.lock().unwrap();
        let mut m = [0f32; 8];
        for fr in data.chunks_exact(dch) {
            map_channels(fr, want, &mut m);
            rs.push(&m[..want], &mut |o: &[f32]| q.extend(o.iter().map(|v| to_i16(*v))));
        }
        // nu lăsăm să se strângă întârziere (max ~200 ms)
        let max = SAMPLE_RATE as usize / 5 * want;
        while q.len() > max { q.pop_front(); }
        drop(q);
        b2.cv.notify_all();
    };
    let sc: cpal::StreamConfig = cfg.clone().into();
    let stream = match cfg.sample_format() {
        cpal::SampleFormat::F32 => dev.build_input_stream(&sc, move |d: &[f32], _: &cpal::InputCallbackInfo| handle(d), err_fn, None),
        cpal::SampleFormat::I16 => {
            let mut tmp = Vec::new();
            dev.build_input_stream(&sc, move |d: &[i16], _: &cpal::InputCallbackInfo| {
                tmp.clear(); tmp.extend(d.iter().map(|v| *v as f32 / 32768.0)); handle(&tmp)
            }, err_fn, None)
        }
        f => return Err(anyhow!("format audio nesuportat: {f:?}")),
    }
    .map_err(|e| anyhow!("nu pot porni captura (loopback): {e}"))?;
    stream.play().map_err(|e| anyhow!("{e}"))?;
    Ok(Stream { _stream: stream, buf, channels: want, kind: Kind::Capture, frame_bytes: frame_samples * want * 2,
        prebuf: Arc::new(std::sync::atomic::AtomicUsize::new(0)) })
}

fn find_output(name: &str) -> Option<cpal::Device> {
    cpal::default_host().output_devices().ok()?.find(|d| d.name().map(|n| n.contains(name)).unwrap_or(false))
}

/// Redare (microfonul telefonului) în VB-CABLE (dacă e cerut și instalat) sau în ieșirea implicită.
pub fn open_playback(channels: u8, buffer_ms: u32, frame_samples: usize, device: Option<&str>) -> Result<Stream> {
    let host = cpal::default_host();
    let dev = match device {
        Some(n) => find_output(n).ok_or_else(|| anyhow!("„{n}” nu există: instalează VB-CABLE (vb-audio.com/Cable)"))?,
        None => host.default_output_device().ok_or_else(|| anyhow!("nu există ieșire audio"))?,
    };
    let cfg = dev.default_output_config().map_err(|e| anyhow!("{e}"))?;
    let dch = cfg.channels() as usize;
    let rate = cfg.sample_rate().0;
    let ch = channels as usize;
    let buf = Arc::new(Buf { q: Mutex::new(VecDeque::new()), cv: Condvar::new() });
    let prebuf = Arc::new(std::sync::atomic::AtomicUsize::new(bytes_for_ms(buffer_ms, channels) as usize / 2));
    let (b2, p2) = (buf.clone(), prebuf.clone());
    // 48 kHz (telefon) -> rata dispozitivului
    let mut rs = Resampler::new(SAMPLE_RATE, rate, ch);
    let mut pending: VecDeque<f32> = VecDeque::new();
    let mut started = false;
    let mut fill = move |out: &mut [f32]| {
        let mut q = b2.q.lock().unwrap();
        if !started && q.len() >= p2.load(std::sync::atomic::Ordering::Relaxed) { started = true; }
        let frames = out.len() / dch;
        let mut fr = [0f32; 8];
        for i in 0..frames {
            while pending.len() < ch {
                if !started || q.len() < ch {
                    // gol: liniște până se umple iar tamponul
                    started = false;
                    for _ in 0..ch { pending.push_back(0.0); }
                    break;
                }
                let mut src = [0f32; 8];
                for c in 0..ch { src[c] = q.pop_front().unwrap_or(0) as f32 / 32768.0; }
                rs.push(&src[..ch], &mut |o: &[f32]| pending.extend(o.iter().copied()));
            }
            for c in 0..ch { fr[c] = pending.pop_front().unwrap_or(0.0); }
            for c in 0..dch { out[i * dch + c] = if ch == 1 { fr[0] } else { fr[c.min(1)] }; }
        }
    };
    let sc: cpal::StreamConfig = cfg.clone().into();
    let stream = match cfg.sample_format() {
        cpal::SampleFormat::F32 => dev.build_output_stream(&sc, move |d: &mut [f32], _: &cpal::OutputCallbackInfo| fill(d), err_fn, None),
        cpal::SampleFormat::I16 => {
            let mut tmp = Vec::new();
            dev.build_output_stream(&sc, move |d: &mut [i16], _: &cpal::OutputCallbackInfo| {
                tmp.resize(d.len(), 0.0); fill(&mut tmp);
                for (o, v) in d.iter_mut().zip(&tmp) { *o = to_i16(*v); }
            }, err_fn, None)
        }
        f => return Err(anyhow!("format audio nesuportat: {f:?}")),
    }
    .map_err(|e| anyhow!("nu pot porni redarea: {e}"))?;
    stream.play().map_err(|e| anyhow!("{e}"))?;
    Ok(Stream { _stream: stream, buf, channels: ch, kind: Kind::Playback, frame_bytes: frame_samples * ch * 2, prebuf })
}

impl Stream {
    /// Captură: un cadru întreg; dacă nu se aude nimic (loopback tace), liniște.
    pub fn read(&mut self, out: &mut [u8]) -> Result<(), String> {
        let need = out.len() / 2;
        let frame_dur = Duration::from_micros((need / self.channels.max(1)) as u64 * 1_000_000 / SAMPLE_RATE as u64);
        let deadline = Instant::now() + frame_dur * 3;
        let mut q = self.buf.q.lock().unwrap();
        while q.len() < need {
            let now = Instant::now();
            if now >= deadline { break; }
            q = self.buf.cv.wait_timeout(q, deadline - now).unwrap().0;
        }
        let have = q.len() >= need;
        for i in 0..need {
            let v = if have { q.pop_front().unwrap_or(0) } else { 0 };
            out[i * 2..i * 2 + 2].copy_from_slice(&v.to_le_bytes());
        }
        if !have {
            // tăcere: așteptăm durata unui cadru, ca ritmul să rămână corect
            drop(q);
            let _ = self.frame_bytes;
        }
        Ok(())
    }

    pub fn write(&mut self, data: &[u8]) -> Result<(), String> {
        let mut q = self.buf.q.lock().unwrap();
        q.extend(data.chunks_exact(2).map(|b| i16::from_le_bytes([b[0], b[1]])));
        Ok(())
    }

    pub fn get_latency(&self) -> Result<Lat, String> {
        let n = self.buf.q.lock().unwrap().len() / self.channels.max(1);
        let _ = (&self.kind, &self.prebuf);
        Ok(Lat(n as u64 * 1_000_000 / SAMPLE_RATE as u64))
    }

    pub fn flush(&mut self) -> Result<(), String> {
        self.buf.q.lock().unwrap().clear();
        Ok(())
    }
}

/// Numele ieșirii audio implicite (dacă se schimbă, redeschidem captura).
pub fn current_sink() -> Option<String> {
    cpal::default_host().default_output_device().and_then(|d| d.name().ok())
}

/// Pe Windows „microfonul virtual” e VB-CABLE (instalat separat); verificăm doar că există.
pub struct VirtualMic;

impl VirtualMic {
    pub fn create() -> Result<Self> {
        if find_output(VSINK).is_some() {
            Ok(VirtualMic)
        } else {
            Err(anyhow!("pe Windows microfonul virtual cere VB-CABLE (gratuit, vb-audio.com/Cable); fără el, microfonul se aude în difuzoare"))
        }
    }
}
