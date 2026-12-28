# Overenie v sandboxe (2026-12-28)

Čo sa reálne overilo tu, v Linux sandboxe:

- **Backend beží** — `backend/vision_pc.py` spustený z nového umiestnenia
  (aj s `VISION_PC_DATA`): `GET /api/state` vrátil stav (verzia 2.0,
  provideri, nastavenia), webové rozhranie odpovedalo HTTP 200.
- **JSON konfigurácie sú validné** — `tauri.conf.json`,
  `capabilities/default.json`, `package.json` prešli parsovaním.
- **Rust kód sa syntakticky analyzuje čisto** — `rustc` parse kontrola
  `src-tauri/src/lib.rs` hlási len očakávané chyby „chýba crate `tauri`"
  (bez zostavených závislostí) a chýbajúcu premennú `CARGO_MANIFEST_DIR`,
  ktorú pri skutočnom builde nastavuje cargo. Žiadna syntaktická chyba.
- **Ikony** vygenerované z loga č. 1 (modré časticové jadro) vo všetkých
  veľkostiach vrátane `.ico` a `.icns`.

Kde sa zastavilo plné overenie:

- `cargo check` **stroskotal na systémových knižniciach Linuxu**, nie na
  kóde: build skript crate `gdk-sys v0.19.0` nenašiel cez pkg-config
  knižnicu `gdk-3.0` (GTK/WebKit vývojové balíky). V tomto obraze systému
  sa nedajú doinštalovať — `apt` má poškodené podpisovanie repozitárov
  („Splitting up … InRelease … failed"), takže `libwebkit2gtk-4.1-dev`
  a spol. nie sú dostupné. Kontrola sa preto k nášmu crate vôbec
  nedostala.
- Na Windowse tieto knižnice **netreba** — Tauri tam používa WebView2,
  ktorý je súčasťou Windows/Edge. Plný build a spustenie preto overí
  až zostavenie podľa `ZOSTAV-NA-WINDOWSE.md`.
- Windows `.exe` sa v Linux sandboxe zostaviť nedá (MSVC/WebView2
  toolchain) — očakávané, nie je to chyba projektu.
