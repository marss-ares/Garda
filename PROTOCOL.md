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

- PC-ul ascultă pe portul 51515. Telefonul trimite HELLO la fiecare 500 ms din același socket. PC-ul consideră clientul deconectat după 3 s fără HELLO.
- PC-ul trimite AUDIO cu sunetul lui la adresa de unde vine HELLO-ul (deci merge și dacă telefonul nu are port deschis).
- Telefonul trimite AUDIO cu microfonul din același socket.
- **Expeditorul** alege codecul, bitrate-ul și mărimea pachetului; **receptorul** alege buffer-ul. De aceea setările pentru sunetul PC-ului sunt în aplicația Linux, iar buffer-ul de redare e pe telefon (și invers pentru microfon).
- Pachetele pierdute: Opus le ascunde (PLC, maximum 3 la rând). Pachetele vechi sau duplicate sunt ignorate.
- Controlul întârzierii: dacă buffer-ul receptorului crește peste țintă + max(țintă, 20 ms), se aruncă pachete până revine la țintă. Așa întârzierea nu se strânge în timp, chiar dacă ceasurile plăcilor de sunet diferă puțin.
