//! Instalarea „adevărată” pentru utilizatorul curent (fără parolă):
//! ~/.local/bin/audiotransfer + intrare în meniul de aplicații + iconiță.

use std::path::PathBuf;

const ICON: &str = include_str!("../packaging/audiotransfer.svg");

fn home() -> Option<PathBuf> {
    std::env::var_os("HOME").map(PathBuf::from)
}

fn data_dir() -> Option<PathBuf> {
    std::env::var_os("XDG_DATA_HOME").map(PathBuf::from).or_else(|| home().map(|h| h.join(".local/share")))
}

pub fn target_bin() -> Option<PathBuf> {
    home().map(|h| h.join(".local/bin/audiotransfer"))
}

fn desktop_file() -> Option<PathBuf> {
    data_dir().map(|d| d.join("applications/audiotransfer.desktop"))
}

/// Rulează din pachetul de sistem (rpm) sau din instalarea pentru utilizator?
pub fn is_installed() -> bool {
    let Ok(exe) = std::env::current_exe() else { return false };
    exe.starts_with("/usr") || Some(exe) == target_bin()
}

pub fn is_user_install() -> bool {
    std::env::current_exe().ok() == target_bin() && target_bin().is_some()
}

pub fn install() -> std::io::Result<PathBuf> {
    let exe = std::env::current_exe()?;
    let bin = target_bin().ok_or_else(|| std::io::Error::other("HOME lipsește"))?;
    std::fs::create_dir_all(bin.parent().unwrap())?;
    if exe != bin {
        // copiem printr-un fișier temporar: merge și când versiunea veche rulează
        let tmp = bin.with_extension("new");
        std::fs::copy(&exe, &tmp)?;
        use std::os::unix::fs::PermissionsExt;
        std::fs::set_permissions(&tmp, std::fs::Permissions::from_mode(0o755))?;
        std::fs::rename(&tmp, &bin)?;
    }
    if let Some(d) = data_dir() {
        let icon = d.join("icons/hicolor/scalable/apps/audiotransfer.svg");
        std::fs::create_dir_all(icon.parent().unwrap())?;
        std::fs::write(icon, ICON)?;
    }
    if let Some(df) = desktop_file() {
        std::fs::create_dir_all(df.parent().unwrap())?;
        std::fs::write(
            &df,
            format!(
                "[Desktop Entry]\nType=Application\nName=AudioTransfer\nGenericName=Sunet, tastatură și clipboard cu telefonul\n\
                 Comment=Sunetul PC-ului pe telefon, microfonul telefonului pe PC, telefonul ca tastatură\n\
                 Exec=\"{}\"\nIcon=audiotransfer\nTerminal=false\nCategories=AudioVideo;Audio;Utility;\n",
                bin.display()
            ),
        )?;
        let _ = std::process::Command::new("update-desktop-database").arg(df.parent().unwrap()).status();
    }
    Ok(bin)
}

pub fn uninstall() -> std::io::Result<()> {
    for p in [target_bin(), desktop_file(), data_dir().map(|d| d.join("icons/hicolor/scalable/apps/audiotransfer.svg"))]
        .into_iter()
        .flatten()
    {
        if p.exists() {
            std::fs::remove_file(p)?;
        }
    }
    Ok(())
}

/// Pornește programul instalat după ce acesta se închide (portul trebuie eliberat întâi).
pub fn relaunch(bin: &std::path::Path) {
    let _ = std::process::Command::new("sh")
        .arg("-c")
        .arg(format!("sleep 1.5; exec \"{}\" >/dev/null 2>&1", bin.display()))
        .spawn();
}
