# Ghid Garda — unde se află fiecare funcție

Acest fișier descrie aplicația **Garda** (launcher pentru Android + modul „Tandem” care leagă telefonul de PC)
și programul **Garda pentru PC** (Linux și Windows). Scopul lui: un asistent AI care îl citește să poată spune
utilizatorului **unde găsește o funcție și cum o folosește**. Răspunde în limba utilizatorului (de obicei română).

Interfața aplicației Android e în **engleză**; interfața programului de PC e în **română**.
Numele butoanelor sunt scrise mai jos exact cum apar pe ecran (între ghilimele).

---

## 1. Noțiuni de bază

- **Garda (Android)** = ecranul principal al telefonului (launcher), inspirat de Niagara, dar cu design propriu.
- **Tandem** = partea care leagă telefonul de PC: sunetul PC-ului pe telefon, microfonul telefonului pe PC,
  telefonul ca tastatură, clipboard (text și imagini), blocarea PC-ului, „găsește-mi telefonul”.
- **Garda pentru PC** trebuie să ruleze pe calculator pentru tot ce ține de Tandem. Telefonul și PC-ul trebuie să
  fie în aceeași rețea Wi-Fi și să aibă **aceeași versiune** de Garda.
- Actualizări: fiecare versiune nouă e pe pagina „Releases” a proiectului (fișiere `Garda-vX.apk`,
  `Garda-vX-windows.exe`, `garda-vX-linux-x86_64`, `garda-X.rpm` pentru Fedora).
  Pe telefon se instalează peste versiunea veche cu: `adb install -r Garda-vX.apk`.

---

## 2. Ecranul principal (Android)

| Ce | Unde / cum |
|---|---|
| Ceas, dată, alarmă, vreme, calendar, baterie | Sus pe ecranul principal. Se aleg din apăsare lungă pe ecran (vezi mai jos). |
| **Favorite** (aplicațiile de pe ecranul principal) | Lista de pe ecran. Adaugi o aplicație: apăsare lungă pe ea (în listă) › „Add to favorites”. |
| Notificări pe favorite | Bulină cu numărul pe colțul iconiței + un rând cu ultimul mesaj sub nume. Atingi rândul = deschide notificarea. |
| **Meniul ecranului principal** | **Apăsare lungă pe o zonă goală** a ecranului principal. Conține: „Clock style”, „Calendar”, „Weather”, „Add custom widget”, „Move widgets”, „Show media player”, „Show battery percentage”, „Music button”, „Edit favorites”, „Home screen settings”, „All Garda settings”. |
| **Mutarea widget-urilor** (unde încep aplicațiile) | Meniul ecranului principal › „Move widgets”: apare o linie verde „Apps start here”; tragi oriunde pe ecran. Butoane jos: „Done”, „Reset”, „Add”, „Remove widgets”. |
| Adăugare widget (al altor aplicații sau al Garda) | Meniul ecranului principal › „Add custom widget”. |
| Widget de muzică (ce cântă acum) | Apare singur când cântă muzica. Oprire: meniul ecranului principal › „Show media player”, sau Settings › Home screen widgets › „Now playing”. |
| **Butonul de muzică** (cerc mic jos, lângă butonul de acțiune) | Apare cât e o aplicație de muzică activă; marginea „pulsează” cât cântă. **Atingere** = pauză/redare. **Tragi**: sus = următoarea melodie, stânga = anterioara, diagonală (sus-stânga) = deschide aplicația de muzică. Ascundere: meniul ecranului principal › „Music button”. Cere „Notification access” (vezi Permisiuni). |
| **Cipul Tandem** (jos în stânga) | Arată „Tandem · numele PC-ului”. Atingere = deschide pagina Tandem (cu animație). Apare doar dacă Tandem e pornit în setări. |
| **Butonul de acțiune** (cerc jos în dreapta) | Atingere, glisare în sus, glisare la stânga și glisare diagonală (sus-stânga) — fiecare face ce alegi. **Ții apăsat fără să miști** = apare schema cu ce face fiecare direcție. Setări: Settings › „Action button”. |
| **Setările rapide** | **Glisezi de la stânga la dreapta** pe ecranul principal (panoul vine după deget); spre stânga = se închid. Pot fi puse și pe butonul de acțiune („Quick settings”). |
| **Gesturi desenate** | Desenezi o formă pe o zonă goală: cerc, triunghi, pătrat, bifă, zigzag, săgeată ^. Forma perfectă apare o clipă în verde, apoi se face acțiunea. Implicit cercul = „Flip screen” (întoarce ecranul cu 180°). Setări: Settings › „Gestures”. |
| **Dosarul rapid** | Pui acțiunea „Quick folder” pe o formă desenată sau pe butonul de acțiune; aplicațiile lui le alegi în Settings › Gestures › „Quick folder apps”. |
| Coborârea ecranului (pentru partea de sus stricată) | Tragi în jos pe ecranul principal (dacă e pornit în Settings › Screen). Atingi sus sau glisezi în sus ca să revină. |

### Alfabetul (bara de litere din dreapta)
- Stă **jos în dreapta**. Pui degetul pe marginea dreaptă și tragi în sus/jos.
- Cât ții degetul: vezi **doar aplicațiile literei** (de la ~30% din înălțimea ecranului), iar litera apare mare într-un cerc colorat.
- **Iei degetul** = se deschide **lista completă** a aplicațiilor, exact la litera aceea; atingi aplicația dorită.
- Coloana se îndoaie în formă de V cu vârful în fața degetului; tragi degetul spre stânga și coloana vine după el.
- Reglaje în Settings › „Home screen”: modul („Letter apps (Niagara)” sau „Full list”), „Finger distance per letter” (cât miști degetul pentru o literă), „Alphabet touch area”, „Alphabet height”, „Alphabet position”, „Letter apps start at”, „Alphabet follows your finger”.

### Lista completă și căutarea
- Lista completă se deschide la ridicarea degetului de pe alfabet sau cu acțiunea „All apps”.
- **Căutare**: butonul cu lupă din colțul de jos al listei (sau acțiunea „Search apps”). Cu câmpul gol arată aplicațiile **instalate în ultimele 3 zile**. Caută și în aplicațiile ascunse și după numele schimbate.

### Apăsare lungă pe o aplicație
Foaie de jos cu: iconița (atingi = altă iconiță din pachetele instalate), numele cu creion (atingi = redenumire), „ⓘ” (informații), „Add/Remove favorites”, „Move up/down” (în favorite), „Hide from app list”, „More” › „Change icon”, „Rename”, „App info”, „Uninstall”, plus „Garda settings”.

---

## 3. Setările rapide (Android)

Deschidere: glisare spre dreapta pe ecranul principal. Totul e așezat **jos** (pentru ecranul stricat sus).

- Sus: ora, data, **bateria** (roșie sub 15%, verde la încărcare) și **calendarul** (următoarele evenimente de azi/mâine; prima dată cere acces).
- Dale (atingere = pornit/oprit, **ținut apăsat** = setările de sistem ale dalei):
  - **Wi-Fi** — pornit/oprit direct; arată numele rețelei (cere permisiunea „Location”).
  - **Bluetooth** — pornit/oprit direct; arată dispozitivul conectat. Cât se schimbă starea, iconița pulsează („Working…”).
  - **Flashlight** (lanterna), **Sound** (sonerie / vibrații / silențios), **No disturb** (Nu deranja), **Flip screen**,
    **Location**, **Tandem** (sau „Airplane” dacă Tandem e oprit).
- Glisoare: **luminozitate** (prima dată cere „Modify system settings”) și **volum**.
- Jos: butoanele „Phone” (setările telefonului), „Garda” (setările Garda), „Display”.
- **Culoarea dalelor**: Settings › Appearance › „Quick settings color”: „Wallpaper” (culoarea din imaginea de fundal), „Phone theme” (culorile telefonului, Android 12+), „My color” (alegi dintr-o paletă).

---

### Terminalul (panoul din dreapta)
Deschidere: **glisezi de la dreapta la stânga** pe ecranul principal (pornește de pe ecran, nu din marginea cu literele), sau pui acțiunea „Terminal” pe butonul de acțiune / un gest desenat. Închidere: glisezi spre dreapta, Înapoi, sau `exit`.
Are butoane pentru comenzile dese și un rând de scris jos. Comenzi:
`help`, `battery`, `calendar`, `time`, `alarm 7:30 Nume`, `event tomorrow 14:00 Titlu` (detalii în TERMINAL.md), `wifi on|off`, `bt on|off`, `flash on|off`, `rotate`, `vol 0-100`, `bright 0-100`, `dnd on|off`, `open <aplicație>`, `apps <nume>`, `lock pc`, `pc`, `tandem`, `settings`, `settings garda`, `clear`, `exit`.

---

## 4. Setările Garda (Android)

Deschidere: setările rapide › „Garda”, sau meniul ecranului principal › „All Garda settings”.
Pagina principală are categorii:

- **Home screen** — launcher implicit, modul alfabetului și toate reglajele lui.
- **Appearance** — mărimi (text, iconițe, spații, margini, ceas, dată), poziția listei, forma iconițelor (System, Circle, Squircle, Rounded, Square, Teardrop), pachet de iconițe, „Colors from your wallpaper” (**aici se oprește/pornește culoarea luată din imaginea de fundal**), „Quick settings color”, „App list looks like the home screen”, animații (viteză, rotunjirea animației), temă.
- **Gestures** — pornire/oprire gesturi desenate, acțiunea fiecărei forme, aplicațiile dosarului rapid.
- **Action button** — ce face fiecare gest al butonului, mărimea lui (și a cipului Tandem), iconița lui.
- **Home screen widgets** — muzică, vreme (oraș), numărători inverse, widget-uri.
- **Favorites** — ordinea și eliminarea favoritelor.
- **Hidden apps** — aplicațiile ascunse (și reafișarea lor).
- **Screen** (partea de sus stricată) — zona de sus ignorată, tragerea în jos.
- **Permissions** — toate permisiunile într-un loc, cu „Allowed” (verde) sau „Allow”: launcher implicit, acces la notificări, afișare peste aplicații, modificare setări sistem, Nu deranja, locație (nume Wi-Fi), calendar, microfon, notificări, fără limite de baterie, App info.
  Dacă Android spune că o setare e „restricționată”: App info › ⋮ › „Allow restricted settings”, apoi încă o dată.
- **Tandem** — pornește modul Tandem (cipul de pe ecran și pagina Tandem).

---

## 5. Tandem (telefon ↔ PC)

### Pe telefon
Pagina Tandem: atingi cipul Tandem de pe ecranul principal (sau acțiunea „Tandem (PC)”).
- „Connect” / „Disconnect”; adresa PC-ului (lupa caută PC-ul în rețea, ceasul arată PC-urile recente); „Auto-connect on open”.
- **PC sound** — sunetul PC-ului pe telefon. **Microphone** — microfonul telefonului pe PC.
- **Keyboard** — scrii pe PC de pe telefon. **Send** / **Receive** — clipboard telefon → PC / PC → telefon (text și imagini).
- **Lock PC** — blochează ecranul PC-ului (ca Win+L / Super+L). Trebuie să fie conectat.
- Rotirea ecranului întregului telefon; latența (Auto, Small, Medium, Large); setări avansate.

### Widget-uri Tandem (pe ecranul principal: meniul ecranului principal › „Add custom widget” › Garda)
- **„Tandem buttons”** — 6 butoane mari, doar iconițe (verde = pornit): rândul de sus = conectare, sunetul PC-ului, microfon; rândul de jos = scrie pe PC, trimite la PC ce ai copiat, ia de pe PC ce ai copiat.
- **„Tandem details”** — varianta cu detalii tehnice (ping, buffer, pierderi, ieșirea audio) și mai multe butoane.

### Găsește-mi telefonul
- **Pe PC**, în Garda, **pagina principală („Acasă”), primul card: „Nu-ți găsești telefonul?” › butonul „Sună telefonul”**. Se găsește și scriind „suna telefonul” în căutarea din bara laterală.
- Telefonul sună tare (și pe silențios), vibrează și arată „Here I am!” cu butonul „Found it” (oprește sunetul).
- Condiție: telefonul e conectat în Tandem (partea de tastatură/clipboard).

---

## 6. Garda pentru PC (Linux / Windows)

- Bară laterală cu căutare și paginile: **Acasă** (IP-ul PC-ului, telefoane conectate, „Sună telefonul”, întârziere), **Sunet** (codec, bitrate, pachet, stereo), **Microfon** (buffer, microfon virtual), **Tastatură** (starea tastaturii, clipboard), **Jurnal** (ce s-a întâmplat — util când ceva nu merge), **Setări** (temă, pornire automată, instalare).
- **Linux**: la prima folosire a tastaturii poate cere „Activează tastatura (cere parola)”. Microfonul telefonului apare în aplicații ca „Garda-Microfon-Telefon”.
- **Windows**: un singur `.exe`, fără instalare; la prima pornire permite accesul în rețea (firewall). Microfonul telefonului ca microfon pe PC cere programul gratuit VB-CABLE.
- **Blocarea PC-ului** (cerută de pe telefon): în **Jurnal** apare „Telefonul a cerut blocarea PC-ului: …” cu rezultatul.

---

## 7. Probleme frecvente

| Problemă | Ce faci |
|---|---|
| Butonul de muzică / widget-ul de muzică nu apare | Settings › Permissions › „Notification access” trebuie să fie „Allowed”. |
| Wi-Fi nu arată numele rețelei | Settings › Permissions › „Location” + locația telefonului pornită. |
| „Flip screen” nu merge | Settings › Permissions › „Display over other apps”. |
| Tandem nu se conectează | Garda pornit pe PC, aceeași rețea Wi-Fi, aceeași versiune; în Tandem, lupa caută PC-ul. |
| Lock PC / Sună telefonul nu merg | Ambele aplicații actualizate la aceeași versiune; Tandem conectat; pe PC, verifică pagina „Jurnal”. |
| Instalarea APK-ului dă „App not installed” | Instalează cu `adb install -r Garda-vX.apk` de pe PC (cu USB debugging pornit). |
