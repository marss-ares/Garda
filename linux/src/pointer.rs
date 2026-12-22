//! Mouse virtual pentru atingerile de pe ecranul oglindit (Linux: uinput, poziție absolută).

use evdev::uinput::VirtualDevice;
use evdev::{AbsInfo, AbsoluteAxisCode, AttributeSet, EventType, InputEvent, KeyCode, UinputAbsSetup};

const MAX: i32 = 32767;

pub struct Pointer { dev: VirtualDevice, down: bool }

impl Pointer {
    pub fn new() -> std::io::Result<Pointer> {
        let mut keys = AttributeSet::<KeyCode>::new();
        keys.insert(KeyCode::BTN_LEFT);
        keys.insert(KeyCode::BTN_TOUCH);
        let abs = |c| UinputAbsSetup::new(c, AbsInfo::new(0, 0, MAX, 0, 0, 1));
        let dev = VirtualDevice::builder()?
            .name("Garda phone touch")
            .with_keys(&keys)?
            .with_absolute_axis(&abs(AbsoluteAxisCode::ABS_X))?
            .with_absolute_axis(&abs(AbsoluteAxisCode::ABS_Y))?
            .build()?;
        Ok(Pointer { dev, down: false })
    }

    /// action: 0 = deget jos, 1 = mișcare, 2 = deget sus; x, y între 0 și 1.
    pub fn touch(&mut self, action: u8, x: f32, y: f32) {
        let mut ev = vec![
            InputEvent::new(EventType::ABSOLUTE.0, AbsoluteAxisCode::ABS_X.0, (x * MAX as f32) as i32),
            InputEvent::new(EventType::ABSOLUTE.0, AbsoluteAxisCode::ABS_Y.0, (y * MAX as f32) as i32),
        ];
        match action {
            0 if !self.down => { self.down = true; ev.push(InputEvent::new(EventType::KEY.0, KeyCode::BTN_LEFT.0, 1)); }
            2 if self.down => { self.down = false; ev.push(InputEvent::new(EventType::KEY.0, KeyCode::BTN_LEFT.0, 0)); }
            _ => {}
        }
        let _ = self.dev.emit(&ev);
    }
}
