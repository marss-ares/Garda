//! Ecranul PC-ului pe telefon (oglindire): captură (portal PipeWire pe Linux, WGC pe Windows),
//! codare H.264 (OpenH264, ecran în timp real) și trimitere prin TCP pe portul 51516.
//! Telefonul trimite înapoi atingerile, iar PC-ul le face mișcări și clicuri de mouse.
//!
//! Protocol (TCP, PORT_SCREEN):
//!   telefon -> PC, o dată:  [u32 lățime max][u32 înălțime max][u32 fps][u32 kbps]   (big-endian)
//!   PC -> telefon, repetat: [u32 lungime][cadru H.264 Annex-B]
//!   telefon -> PC, repetat: [u8 1=atingere][u8 0 jos/1 mișcare/2 sus][f32 x 0..1][f32 y 0..1]

use std::io::{Read, Write};
use std::net::{TcpListener, TcpStream};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::thread;
use std::time::{Duration, Instant};

use openh264::encoder::{BitRate, Encoder, EncoderConfig, FrameRate, RateControlMode, UsageType};
use openh264::formats::YUVSlices;
use openh264::OpenH264API;

use crate::engine::Shared;

pub const PORT_SCREEN: u16 = 51516;

pub fn start(shared: Arc<Shared>) {
    thread::Builder::new().name("screen".into()).spawn(move || {
        let l = match TcpListener::bind(("0.0.0.0", PORT_SCREEN)) {
            Ok(l) => l,
            Err(e) => { shared.log(format!("Ecran: nu pot asculta pe TCP {PORT_SCREEN}: {e}")); return; }
        };
        let _ = l.set_nonblocking(true);
        let busy = Arc::new(AtomicBool::new(false));
        while shared.running.load(Ordering::Relaxed) {
            match l.accept() {
                Ok((s, addr)) => {
                    if busy.swap(true, Ordering::SeqCst) {
                        drop(s); // un singur telefon odată
                        continue;
                    }
                    let (sh, b) = (shared.clone(), busy.clone());
                    thread::spawn(move || {
                        sh.log(format!("Ecran: telefonul {addr} vrea ecranul PC-ului"));
                        if let Err(e) = serve(&sh, s) { sh.log(format!("Ecran oprit: {e}")); } else { sh.log("Ecran oprit"); }
                        b.store(false, Ordering::SeqCst);
                    });
                }
                Err(_) => thread::sleep(Duration::from_millis(200)),
            }
        }
    }).unwrap();
}

fn be32(b: &[u8]) -> u32 { u32::from_be_bytes([b[0], b[1], b[2], b[3]]) }

fn serve(shared: &Arc<Shared>, mut s: TcpStream) -> anyhow::Result<()> {
    s.set_nonblocking(false)?;
    s.set_nodelay(true)?;
    let mut req = [0u8; 16];
    s.set_read_timeout(Some(Duration::from_secs(5)))?;
    s.read_exact(&mut req)?;
    let (max_w, max_h, fps, kbps) = (be32(&req[0..]), be32(&req[4..]), be32(&req[8..]).clamp(10, 60), be32(&req[12..]).clamp(1000, 40000));

    // atingerile de la telefon -> mouse
    let alive = Arc::new(AtomicBool::new(true));
    {
        let mut r = s.try_clone()?;
        let a = alive.clone();
        let sh = shared.clone();
        thread::spawn(move || {
            let _ = r.set_read_timeout(None);
            let mut ptr = crate::pointer::Pointer::new();
            if let Err(e) = &ptr { sh.log(format!("Ecran: atingerile nu pot mișca mouse-ul: {e}")); }
            let mut b = [0u8; 10];
            while r.read_exact(&mut b).is_ok() {
                if b[0] == 1 {
                    let x = f32::from_be_bytes([b[2], b[3], b[4], b[5]]);
                    let y = f32::from_be_bytes([b[6], b[7], b[8], b[9]]);
                    if let Ok(p) = ptr.as_mut() { p.touch(b[1], x.clamp(0.0, 1.0), y.clamp(0.0, 1.0)); }
                }
            }
            a.store(false, Ordering::SeqCst);
        });
    }

    let opts = scap::capturer::Options {
        fps,
        show_cursor: true,
        show_highlight: false,
        target: None,
        crop_area: None,
        output_type: scap::frame::FrameType::BGRAFrame,
        output_resolution: scap::capturer::Resolution::Captured,
        excluded_targets: None,
    };
    shared.log("Ecran: pornesc captura (pe Linux, alege ecranul în fereastra care apare pe PC)");
    let mut cap = std::panic::catch_unwind(|| scap::capturer::Capturer::build(opts))
        .map_err(|_| anyhow::anyhow!("captura ecranului nu a pornit"))?
        .map_err(|e| anyhow::anyhow!("captura ecranului: {e:?}"))?;
    cap.start_capture();

    let mut enc: Option<(Encoder, usize, usize)> = None;
    let (mut y, mut u, mut v) = (Vec::new(), Vec::new(), Vec::new());
    let mut out = Vec::with_capacity(1 << 20);
    let mut frames = 0u64;
    let mut t0 = Instant::now();
    let frame_gap = Duration::from_micros(1_000_000 / fps as u64);
    let mut last = Instant::now() - frame_gap;
    while alive.load(Ordering::Relaxed) && shared.running.load(Ordering::Relaxed) {
        let f = match cap.get_next_frame() { Ok(f) => f, Err(_) => break };
        // nu mai repede decât cere telefonul
        if last.elapsed() < frame_gap { continue; }
        last = Instant::now();
        let (sw, sh, data, order) = match &f {
            scap::frame::Frame::BGRA(f) => (f.width as usize, f.height as usize, &f.data, Order::Bgr),
            scap::frame::Frame::BGRx(f) => (f.width as usize, f.height as usize, &f.data, Order::Bgr),
            scap::frame::Frame::RGBx(f) => (f.width as usize, f.height as usize, &f.data, Order::Rgb),
            scap::frame::Frame::XBGR(f) => (f.width as usize, f.height as usize, &f.data, Order::Xbgr),
            _ => continue,
        };
        if sw == 0 || sh == 0 || data.len() < sw * sh * 4 { continue; }
        // mărimea transmisă: cât încape pe telefon, păstrând proporția, cu laturi pare
        let scale = (max_w as f32 / sw as f32).min(max_h as f32 / sh as f32).min(1.0);
        let (w, h) = (((sw as f32 * scale) as usize) & !1, ((sh as f32 * scale) as usize) & !1);
        if enc.as_ref().map(|e| (e.1, e.2)) != Some((w, h)) {
            let cfg = EncoderConfig::new()
                .usage_type(UsageType::ScreenContentRealTime)
                .rate_control_mode(RateControlMode::Bitrate)
                .bitrate(BitRate::from_bps(kbps * 1000))
                .max_frame_rate(FrameRate::from_hz(fps as f32))
                .skip_frames(true);
            enc = Some((Encoder::with_api_config(OpenH264API::from_source(), cfg)?, w, h));
            y = vec![0; w * h]; u = vec![0; w * h / 4]; v = vec![0; w * h / 4];
            shared.log(format!("Ecran: {sw}×{sh} -> telefon {w}×{h}, {fps} fps, {kbps} kbps"));
        }
        to_i420(data, sw, sh, order, w, h, &mut y, &mut u, &mut v);
        let (e, _, _) = enc.as_mut().unwrap();
        let yuv = YUVSlices::new((&y, &u, &v), (w, h), (w, w / 2, w / 2));
        let bs = e.encode(&yuv)?;
        out.clear();
        bs.write_vec(&mut out);
        if out.is_empty() { continue; }
        s.write_all(&(out.len() as u32).to_be_bytes())?;
        s.write_all(&out)?;
        frames += 1;
        if t0.elapsed() > Duration::from_secs(10) {
            shared.log(format!("Ecran: {:.0} cadre/s", frames as f32 / t0.elapsed().as_secs_f32()));
            frames = 0; t0 = Instant::now();
        }
    }
    cap.stop_capture();
    Ok(())
}

#[derive(Clone, Copy)]
enum Order { Bgr, Rgb, Xbgr }

/// BGRx/RGBx (4 octeți/pixel) -> I420, cu micșorare (cel mai apropiat pixel).
#[allow(clippy::too_many_arguments)]
fn to_i420(src: &[u8], sw: usize, sh: usize, ord: Order, w: usize, h: usize, y: &mut [u8], u: &mut [u8], v: &mut [u8]) {
    let stride = src.len() / sh; // octeți pe rând (poate avea completare)
    let (ri, gi, bi) = match ord { Order::Bgr => (2, 1, 0), Order::Rgb => (0, 1, 2), Order::Xbgr => (3, 2, 1) };
    let xs: Vec<usize> = (0..w).map(|x| (x * sw / w).min(sw - 1) * 4).collect();
    for row in 0..h {
        let sr = (row * sh / h).min(sh - 1) * stride;
        let yr = &mut y[row * w..(row + 1) * w];
        for (x, &sx) in xs.iter().enumerate() {
            let p = &src[sr + sx..sr + sx + 4];
            let (r, g, b) = (p[ri] as i32, p[gi] as i32, p[bi] as i32);
            yr[x] = (((66 * r + 129 * g + 25 * b + 128) >> 8) + 16) as u8;
        }
        if row % 2 == 0 {
            let cr = row / 2;
            for cx in 0..w / 2 {
                let p = &src[sr + xs[cx * 2]..sr + xs[cx * 2] + 4];
                let (r, g, b) = (p[ri] as i32, p[gi] as i32, p[bi] as i32);
                u[cr * (w / 2) + cx] = (((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128) as u8;
                v[cr * (w / 2) + cx] = (((112 * r - 94 * g - 18 * b + 128) >> 8) + 128) as u8;
            }
        }
    }
}
