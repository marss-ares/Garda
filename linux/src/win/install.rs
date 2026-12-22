//! Windows: Garda rulează ca program portabil (un singur .exe), nu are nevoie de instalare.

use std::path::PathBuf;

pub fn is_installed() -> bool { true }
pub fn is_user_install() -> bool { false }
pub fn install() -> std::io::Result<PathBuf> { Err(std::io::Error::other("pe Windows nu e nevoie de instalare")) }
pub fn uninstall() -> std::io::Result<()> { Ok(()) }
pub fn relaunch(_bin: &std::path::Path) {}
