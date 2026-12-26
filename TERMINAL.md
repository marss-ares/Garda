# Terminalul Garda

Un terminal cu comenzi scurte pentru telefon și PC. Comenzile și răspunsurile sunt în engleză.

## Cum îl deschizi

- **Glisezi de la dreapta la stânga** pe ecranul principal (de pe ecran, nu din marginea cu literele).
- Sau pui acțiunea **„Terminal”** pe butonul de acțiune ori pe un gest desenat (Settings › Action button / Gestures).

Îl închizi glisând spre dreapta, cu Înapoi sau cu `exit`.

Sus apar răspunsurile, jos sunt butoanele pentru comenzile dese și rândul de scris. Tastatura apare doar când atingi rândul de scris (sau butoanele `alarm` / `event`). Butonul `↑` readuce ultima comandă.

## Alarmă

```
alarm <ora[:minute]> [nume]
```

| Comandă | Ce face |
|---|---|
| `alarm 7:30` | alarmă la 07:30 |
| `alarm 6 Gym` | alarmă la 06:00, cu numele „Gym” |

Alarma se pune în aplicația **Ceas** a telefonului, o singură dată. De acolo o ștergi sau o modifici.

## Eveniment în calendar

```
event [ziua] [ora:minute [durata]] <titlu>
```

| Parte | Cum se scrie | Dacă lipsește |
|---|---|---|
| ziua | `today`, `tomorrow`, `31.12`, `5.03.2027` (merg și `azi`, `maine`) | azi, sau mâine dacă ora a trecut |
| ora | `14:00` | eveniment de toată ziua |
| durata | `30m`, `2h` | 1 oră |
| titlu | orice text | obligatoriu |

| Comandă | Ce face |
|---|---|
| `event tomorrow 14:00 Dentist` | mâine la 14:00, o oră |
| `event 18:30 2h Football` | azi (sau mâine) la 18:30, două ore |
| `event 31.12 New Year` | toată ziua, pe 31 decembrie |
| `event 5.03 10:00 Bank` | pe 5 martie; dacă a trecut, anul următor |

- Se salvează direct în calendarul principal (de obicei Google), cu **memento cu 10 minute înainte** la evenimentele cu oră. Răspunsul spune în ce calendar.
- Prima dată cere permisiunea pentru calendar. După ce o dai, apeși `↑` și trimiți comanda din nou.
- Evenimentele se șterg sau se modifică din aplicația Calendar.

## Toate comenzile

| Comandă | Ce face |
|---|---|
| `help`, `help alarm`, `help event` | ajutor |
| `battery`, `time` | bateria, data și ora |
| `calendar` | evenimentele din următoarele 7 zile |
| `alarm …`, `event …` | vezi mai sus |
| `wifi on/off`, `bt on/off` | Wi-Fi, Bluetooth (fără `on/off`: comută) |
| `flash on/off` | lanterna |
| `rotate` | întoarce ecranul |
| `vol 0-100` | volumul muzicii (fără număr: arată cât e) |
| `bright 0-100` | luminozitatea |
| `dnd on/off` | Nu deranja |
| `open <aplicație>` | deschide aplicația |
| `apps <nume>` | caută aplicații |
| `lock pc` | blochează PC-ul (cere Tandem conectat) |
| `pc` | starea legăturii cu PC-ul |
| `tandem` | deschide pagina Tandem |
| `settings`, `settings garda` | setările telefonului / Garda |
| `clear` | golește ecranul |
| `exit` | închide terminalul |

Unele comenzi cer o permisiune prima dată (afișare peste aplicații, modificare setări sistem, Nu deranja, calendar). Toate se văd în Settings › Permissions.
