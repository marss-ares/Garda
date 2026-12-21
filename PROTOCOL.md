# Protocolul AudioTransfer (UDP, port 51515)

Toate numerele sunt big-endian, cu excepția eșantioanelor PCM (little-endian, 16 biți, 48 kHz).

Fiecare pachet începe cu 4 octeți: `'A' 'T' versiune(=1) tip`.

| tip | nume | direcție | conținut după antet |
|---|---|---|---|
| 1 | AUDIO | ambele | `seq u32`, `codec u8` (0 = PCM16, 1 = Opus), `canale u8`, `eșantioane_pe_canal u16`, apoi datele |
| 2 | HELLO | telefon → PC | `flags u8` (bit0 = vreau sunetul PC-ului, bit1 = trimit microfonul), apoi numele dispozitivului (UTF-8) |
| 3 | DISCOVER | telefon → broadcast | – |
| 4 | DISCOVER_REPLY | PC → telefon | numele PC-ului (UTF-8) |
| 5 | BYE | telefon → PC | – |
| 6 | PING | telefon → PC | `u64` timestamp al telefonului |
| 7 | PONG | PC → telefon | același conținut ca PING |

Cum merge:

- PC-ul ascultă pe portul 51515. Telefonul trimite HELLO la fiecare 500 ms din același socket. PC-ul consideră clientul deconectat după 10 s fără HELLO.
- PC-ul trimite AUDIO cu sunetul lui la adresa de unde vine HELLO-ul (deci merge și dacă telefonul nu are port deschis).
- Telefonul trimite AUDIO cu microfonul din același socket.
- **Expeditorul** alege codecul, bitrate-ul și mărimea pachetului; **receptorul** alege buffer-ul. De aceea setările pentru sunetul PC-ului sunt în aplicația Linux, iar buffer-ul de redare e pe telefon (și invers pentru microfon).
- Pachetele pierdute: Opus le ascunde (PLC, maximum 3 la rând). Pachetele vechi sau duplicate sunt ignorate.
- Controlul întârzierii: dacă buffer-ul receptorului crește peste țintă + max(țintă, 20 ms), se aruncă pachete până revine la țintă. Așa întârzierea nu se strânge în timp, chiar dacă ceasurile plăcilor de sunet diferă puțin.

## Canalul de control (TCP, port 51515): tastatură și clipboard

Telefonul deschide o conexiune TCP la PC (același port 51515, dar TCP) și o reface automat dacă pică. TCP, ca să nu se piardă nicio literă. `TCP_NODELAY` e activ pe ambele părți.

Cadru: `[u32 lungime BE = 1 + payload][tip u8][payload]`

| tip | nume | direcție | payload |
|---|---|---|---|
| 0x01 | HELLO | telefon → PC | numele telefonului (UTF-8) |
| 0x02 | PING | telefon → PC | 8 octeți (la 3 s, ține conexiunea vie) |
| 0x03 | PONG | PC → telefon | ce a venit în PING |
| 0x10 | TEXT | telefon → PC | text UTF-8 de scris |
| 0x11 | KEY | telefon → PC | `modificatori u8`, `cod u8`, opțional un caracter UTF-8 (când cod = 0, pentru combinații de tipul Ctrl+C) |
| 0x20 | CLIP_SET | ambele | text UTF-8 pentru clipboard-ul celuilalt |
| 0x21 | CLIP_GET | telefon → PC | cere clipboard-ul PC-ului, care răspunde cu CLIP_SET sau CLIP_IMAGE |
| 0x22 | CLIP_IMAGE | ambele | `lungime mime u8`, mime (ex. `image/png`), apoi octeții fișierului imagine |

Modificatori: 1 = Ctrl, 2 = Shift, 4 = Alt, 8 = Super/Win.

Coduri: 1 Backspace, 2 Enter, 3 Tab, 4 Esc, 5 ←, 6 →, 7 ↑, 8 ↓, 9 Delete, 10 Home, 11 End, 12 PgUp, 13 PgDn, 20–31 F1–F12, 40 Vol+, 41 Vol−, 42 Mute, 43 Play/Pauză, 44 Următoarea, 45 Anterioara, 50 Spațiu.
