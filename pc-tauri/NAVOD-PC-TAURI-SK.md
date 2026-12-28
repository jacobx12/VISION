# VISION PC 2.0 (Tauri) — návod

Rovnaký projekt ako mobilná VISION a PC verzia 1.0.1, ale konečne ako
**skutočný program**: vlastné okno, vlastná ikona, žiadny prehliadač,
žiadne okno servera, žiaden potrebný Python (v inštalátore so sidecarom).

## Ako to funguje vnútri

- Okno programu je tenká Tauri škrupina. Po štarte ukáže úvodnú obrazovku
  s modrým jadrom („Spúšťa sa jadro…").
- Na pozadí sa spustí náš lokálny backend (ten istý ako v 1.0.1) — buď
  zmrazený `vision-backend.exe`, alebo skript `vision_pc.py` systémovým
  Pythonom. Počúva len na `127.0.0.1:8770`, z iného počítača sa k nemu
  nikto nedostane.
- Keď backend odpovie, okno sa samo prepne na rozhranie VISION.
- Zatvorenie okna backend ukončí.

## Čo program vie (parita s 1.0.1)

- **Domov** — modré časticové jadro (reaguje na premýšľanie a rozprávanie),
  pozdrav podľa dennej doby (neutrálny — meno len ak si ho nastavíš),
  Dve správy.
- **Chat** — provideri ako v mobile (Gemini, OpenRouter, NVIDIA, Groq,
  Cloudflare, OpenAI, Claude, Custom), režim **Auto (FREE FIRST)**
  s fallbackom, výber modelu, Stop, história.
- **Hlas** — mikrofón a predčítanie cez Web Speech API vo WebView2
  (SK aj EN). Rozpoznávanie reči vo WebView2 môže byť obmedzenejšie než
  v Chrome — keď nepôjde, appka to poctivo ukáže a textový chat funguje.
- **Studio** — návrh jednostránkového webu z popisu (3 štýly), náhľad,
  stiahnutie HTML. Len návrh, nič sa nepublikuje.
- **Pamäť** — fakty: pridanie, úprava, mazanie po jednom, „zapamätaj si: …"
  priamo v chate.
- **Nástroje** — počasie (Open-Meteo, bez kľúča), kalkulačka, generátor
  hesiel, systémové info.
- **API** — vlastné kľúče zadávaš v programe; ukladajú sa len na tomto PC
  do `%APPDATA%\sk.vision.pc\config.json` (obyčajný JSON — priečinok drž
  v súkromí svojho účtu).
- **Nastavenia** — jazyk rozhrania **English (základ) / Slovenčina**, meno
  (nepovinné), hlas, export a zmazanie údajov.

## Rozdiel oproti 1.0.1

| | 1.0.1 | 2.0 Tauri |
|---|---|---|
| Spustenie | `Start VISION.cmd` + Python | ikona programu |
| Okno | prehliadač | vlastné okno programu |
| Konzola servera | áno, musela ostať otvorená | nie, beží skryto |
| Python na cieľovom PC | nutný | netreba (so sidecarom) |
| Dáta | `data\` pri skripte | `%APPDATA%\sk.vision.pc\` |
| Funkcie a rozhranie | — | rovnaké |

## Úprimné limity

- **Hotový .exe/.msi z tohto prostredia nemáme** — Windows inštalátor sa
  skladá na Windowse (postup: `ZOSTAV-NA-WINDOWSE.md`). Zdrojový kód je
  skontrolovaný, ale reálny Windows build a spustenie sú na otestovanie
  až u teba.
- Offline lokálny model z telefónu tu nie je (len cloud provideri
  s tvojimi kľúčmi), wake word a ovládanie telefónu tiež nie — rovnako
  ako v 1.0.1.
- Ak na porte 8770 už niečo beží (napr. ručne spustená 1.0.1), program
  to použije a vlastný backend nespustí.
