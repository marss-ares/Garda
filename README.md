# AudioTransfer

Sunet între PC-ul Linux și telefonul Android prin Wi-Fi, cu întârziere cât mai mică (în stilul AudioRelay).

- 🔊 **Sunet PC → telefon**: telefonul devine boxă sau căști wireless pentru PC.
- 🎤 **Microfon telefon → PC**: pe PC apare microfonul virtual **„AudioTransfer-Microfon-Telefon”**, pe care îl poți alege în Discord, OBS, Zoom etc.
- ⌨ **Telefonul ca tastatură**: ce scrii pe telefon apare imediat pe PC, în fereastra activă. Are și taste speciale (Ctrl, Alt, Esc, săgeți, F1–F12) și butoane media (volum, play/pauză).
- 📋 **Clipboard în ambele sensuri**: telefon → PC și PC → telefon.
- 🧩 **Widget** pe ecranul telefonului: stare, ping, conectare/oprire, tastatură și clipboard.

### Tastatura pe Linux

Cea mai bună metodă e o tastatură virtuală (uinput): merge pe X11 și pe Wayland, în orice desktop. Prima dată apasă în aplicația de pe PC **„🔑 Activează tastatura”** și introdu parola. Butonul instalează o regulă udev care dă acces la `/dev/uinput` utilizatorului logat. După asta, uneori trebuie un logout/login.

Dacă nu vrei asta, aplicația folosește `xdotool` (X11), `ydotool` sau `wtype` (Wayland), dacă le ai instalate. Pentru diacritice (ă, î, ș, ț) cu uinput e bine să ai instalat `xdotool` (X11) sau `wtype` (Wayland). Altfel se scriu prin clipboard + Ctrl+V.

## Instalare

Fișierele gata compilate sunt în tab-ul **Actions** de pe GitHub: deschide ultimul build reușit și descarcă de la **Artifacts**:

- `AudioTransfer-android`: APK-ul pentru telefon (Android 8+).
- `AudioTransfer-linux-x86_64`: programul pentru Linux.

**Update-uri:** APK-ul e semnat mereu cu aceeași cheie (`android/keystore/`), iar fiecare build are un număr de versiune mai mare. Așa că o versiune nouă se instalează direct peste cea veche, fără dezinstalare, și setările rămân. Păstrează cheia: dacă o pierzi, nu mai poți face update și trebuie dezinstalată aplicația. Nu face repo-ul public cât timp cheia e în el.

### Fedora (pachet .rpm)

Din Release descarci `audiotransfer-….x86_64.rpm`, apoi:

```bash
sudo dnf install ./audiotransfer-*.x86_64.rpm
```

`dnf` instalează singur ce îi trebuie. AudioTransfer apare în meniul de aplicații. Tastatura virtuală e activată din pachet: după instalare dă un logout/login o singură dată. Update-urile se instalează la fel, peste versiunea veche.

Dacă firewall-ul blochează conexiunea:

```bash
sudo firewall-cmd --permanent --add-port=51515/tcp --add-port=51515/udp && sudo firewall-cmd --reload
```

### Linux (orice distribuție)

Ai nevoie de PulseAudio sau PipeWire (cu `pipewire-pulse`, adică orice distribuție modernă), plus `pactl` și `libopus`:

```bash
# Ubuntu / Debian / Mint
sudo apt install pulseaudio-utils libopus0
# Fedora
sudo dnf install pulseaudio-utils opus
# Arch
sudo pacman -S libpulse opus
```

```bash
chmod +x audiotransfer
./audiotransfer
```

Dacă ai firewall, deschide portul UDP 51515 (de exemplu `sudo ufw allow 51515/udp`).

Fără interfață grafică: `./audiotransfer --headless`

### Compilare din sursă

```bash
cd linux && cargo build --release        # Linux (cere libpulse-dev, libopus-dev)
cd android && ./gradlew assembleRelease  # Android (cere Android SDK)
```

## Utilizare

1. Pornește `audiotransfer` pe PC.
2. Pe telefon (în același Wi-Fi) deschide aplicația, apasă **Caută** (sau scrie IP-ul afișat pe PC) și apoi **Conectează**.

## Cum obții întârziere minimă

| Setare | Unde | Efect |
|---|---|---|
| **Mărime pachet** 2.5 / 5 / 10 / 20 ms | PC (sunet PC), telefon (microfon) | Cel mai mare efect. Mai mic = mai rapid, dar mai multe pachete pe secundă |
| **Buffer** | telefon (redare), PC (microfon) | Rezerva care acoperă variațiile Wi-Fi. Mai mic = mai rapid, dar risc de sacadări |
| **Codec** PCM / Opus | expeditor | PCM nu are întârziere de codare, dar consumă ~1,5 Mbps. Opus adaugă ~2,5 ms și consumă mult mai puțin |
| **Bitrate (kbps)** | expeditor, doar Opus | Calitate față de lățime de bandă. **Nu** schimbă întârzierea, dar pe Wi-Fi aglomerat un bitrate mic poate evita pierderi |

Ca punct de plecare: Opus, 5 ms, buffer 30–40 ms. Coboară buffer-ul până auzi sacadări, apoi urcă-l puțin.

Alte lucruri care ajută: Wi-Fi pe 5 GHz, PC-ul conectat prin cablu la router, telefonul aproape de router. Aplicația ține Wi-Fi-ul telefonului în modul „low latency” cât timp e conectată.

Detaliile protocolului sunt în [PROTOCOL.md](PROTOCOL.md).
