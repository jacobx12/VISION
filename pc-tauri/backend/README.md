# VISION backend (lokálny)

`vision_pc.py` je ten istý backend ako vo VISION PC 1.0.1 — poskytovatelia
(OpenRouter, NVIDIA, Google Gemini, Groq, Cloudflare, Claude, OpenAI,
vlastný), router Auto FREE FIRST s fallbackom, pamäť, počasie, nastavenia.
Počúva **len na 127.0.0.1:8770** a obsluhuje aj webové rozhranie v `web/`.

Rozdiel oproti 1.0.1 je jediný, pridaný pre Tauri vydanie:

- premenná prostredia **`VISION_PC_DATA`** — ak je nastavená, `config.json`
  (kľúče používateľa) a `memory.json` sa ukladajú do nej. Tauri shell ju
  nastavuje na systémový priečinok údajov aplikácie
  (Windows: `%APPDATA%\sk.vision.pc\`), aby dáta prežili preinštalovanie
  a aby program fungoval aj pri inštalácii do `Program Files`.
  Bez nej platí pôvodné správanie — priečinok `data/` vedľa skriptu.

Spustenie v Tauri programe rieši shell (`src-tauri/src/lib.rs`):

1. najprv skúsi sidecar `vision-backend` (zmrazený PyInstaller build),
2. inak spustí tento skript systémovým Pythonom (`py -3` / `python` /
   `python3`) s prepínačom `--no-open` (prehliadač sa neotvára — rozhranie
   zobrazí okno programu).

API kľúče zadáva používateľ sám v sekcii API programu. Nikdy nie sú
súčasťou tohto balíka.
