//! Buffer calculat automat (aceeași idee ca AutoBuffer.kt pe Android).
//! Comparăm sosirea fiecărui pachet cu momentul ideal (seq × durata pachetului); buffer-ul
//! trebuie să acopere percentila 99 a întârzierilor, plus o rezervă mică.

use std::time::Instant;

pub struct AutoBuffer {
    rel: Vec<f64>,
    idx: usize,
    count: usize,
    since_calc: usize,
    start: Instant,
    last_arrival: f64,
    last_decrease: f64,
    pub target_ms: f64,
}

const N: usize = 1000;

impl AutoBuffer {
    pub fn new() -> Self {
        AutoBuffer { rel: vec![0.0; N], idx: 0, count: 0, since_calc: 0, start: Instant::now(), last_arrival: -1e9, last_decrease: 0.0, target_ms: 30.0 }
    }

    pub fn reset(&mut self) {
        self.idx = 0;
        self.count = 0;
        self.since_calc = 0;
    }

    pub fn on_packet(&mut self, seq: u32, frame_ms: f64) {
        let now = self.start.elapsed().as_secs_f64() * 1000.0;
        self.on_packet_at(now, seq, frame_ms);
    }

    fn on_packet_at(&mut self, now: f64, seq: u32, frame_ms: f64) {
        if now - self.last_arrival > 250.0 {
            self.reset(); // pauză lungă: reluăm măsurătoarea
        }
        self.last_arrival = now;
        self.rel[self.idx] = now - seq as f64 * frame_ms;
        self.idx = (self.idx + 1) % N;
        self.count = (self.count + 1).min(N);
        self.since_calc += 1;
        if self.since_calc < 25 || self.count < 50 {
            return;
        }
        self.since_calc = 0;
        let v = &self.rel[..self.count];
        let min = v.iter().cloned().fold(f64::MAX, f64::min);
        let mut j: Vec<f64> = v.iter().map(|x| x - min).collect();
        j.sort_by(|a, b| a.partial_cmp(b).unwrap());
        let p99 = j[((self.count - 1) as f64 * 0.99) as usize];
        // +6 ms: rezervă pentru serverul de sunet (PipeWire/Pulse)
        let want = (p99 + frame_ms + 6.0).clamp(8.0, 300.0);
        if want > self.target_ms {
            self.target_ms = want;
        } else if now - self.last_decrease > 500.0 {
            self.target_ms = want.max(self.target_ms - 1.0);
            self.last_decrease = now;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// generator simplu, determinist
    fn rnd(state: &mut u64) -> f64 {
        *state ^= *state << 13; *state ^= *state >> 7; *state ^= *state << 17;
        (*state % 10_000) as f64 / 10_000.0
    }

    #[test]
    fn stable_then_bad_then_stable() {
        let mut a = AutoBuffer::new();
        let mut r = 42u64;
        let f = 5.0;
        let mut t = 1000.0;
        // Wi-Fi bun: jitter 0..2 ms
        for seq in 0..4000u32 { t = 1000.0 + seq as f64 * f + rnd(&mut r) * 2.0; a.on_packet_at(t, seq, f); }
        let good = a.target_ms;
        // Wi-Fi prost: 3% din pachete întârzie 20..40 ms
        for seq in 4000..8000u32 {
            let extra = if rnd(&mut r) < 0.03 { 20.0 + rnd(&mut r) * 20.0 } else { rnd(&mut r) * 2.0 };
            t = 1000.0 + seq as f64 * f + extra; a.on_packet_at(t, seq, f);
        }
        let bad = a.target_ms;
        // iar bun, 20 s
        for seq in 8000..12000u32 { t = 1000.0 + seq as f64 * f + rnd(&mut r) * 2.0; a.on_packet_at(t, seq, f); }
        let after = a.target_ms;
        println!("bun: {good:.1} ms, prost: {bad:.1} ms, din nou bun: {after:.1} ms");
        assert!(good < 15.0);
        assert!(bad > 30.0);
        assert!(after < 16.0);
        let _ = t;
    }
}
