//! Windows: atingerile de pe telefon devin mișcări și clicuri de mouse (SendInput, poziție absolută).

use windows_sys::Win32::UI::Input::KeyboardAndMouse::*;

pub struct Pointer { down: bool }

impl Pointer {
    pub fn new() -> std::io::Result<Pointer> { Ok(Pointer { down: false }) }

    pub fn touch(&mut self, action: u8, x: f32, y: f32) {
        let mut flags = MOUSEEVENTF_MOVE | MOUSEEVENTF_ABSOLUTE | MOUSEEVENTF_VIRTUALDESK;
        match action {
            0 if !self.down => { self.down = true; flags |= MOUSEEVENTF_LEFTDOWN; }
            2 if self.down => { self.down = false; flags |= MOUSEEVENTF_LEFTUP; }
            _ => {}
        }
        let i = INPUT {
            r#type: INPUT_MOUSE,
            Anonymous: INPUT_0 { mi: MOUSEINPUT { dx: (x * 65535.0) as i32, dy: (y * 65535.0) as i32, mouseData: 0, dwFlags: flags, time: 0, dwExtraInfo: 0 } },
        };
        unsafe { SendInput(1, &i, std::mem::size_of::<INPUT>() as i32) };
    }
}
