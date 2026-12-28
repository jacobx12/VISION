# VISION PC (Tauri) — zostavenie na Windowse

Tento projekt je hotový zdrojový kód programu VISION pre PC: vlastné okno
(Tauri 2), vnútri beží náš lokálny backend a rozhranie z VISION PC 1.0.1.
Hotový inštalátor (.msi / .exe) sa skladá na Windowse — tu je presný postup.

## Čo si nainštalovať (raz)

1. **Node.js LTS** — https://nodejs.org (kvôli Tauri CLI).
2. **Rust** — https://rustup.rs — spusti inštalátor, nechaj predvolené.
   Po inštalácii **zavri a znova otvor** príkazový riadok / PowerShell.
3. **Microsoft C++ Build Tools** — https://visualstudio.microsoft.com/visual-cpp-build-tools/
   Pri inštalácii zaškrtni **„Desktop development with C++"**.
4. **WebView2** — nič nerob, na Windows 10/11 už spravidla je.
   (Ak by chýbal: „Microsoft Edge WebView2 Runtime" zo stránky Microsoftu.)
5. **Python 3** — https://www.python.org/downloads/ — zaškrtni
   **„Add python.exe to PATH"**. Treba ho len na krok 1 nižšie (výroba
   sidecaru); hotový program Python **nepotrebuje**.

## Zostavenie (3 kroky, v tomto poradí)

Všetko sa robí v priečinku tohto projektu.

### Krok 1 — sidecar backend (zmrazený Python do jedného .exe)

```bat
backend\build-sidecar-windows.bat
```

Skript sám doinštaluje PyInstaller, zabalí `vision_pc.py` aj s priečinkom
`web/` do `vision-backend.exe` a skopíruje ho tam, kde ho Tauri čaká:
`src-tauri\binaries\vision-backend-x86_64-pc-windows-msvc.exe`.

> Bez tohto kroku inštalátor vznikne tiež, ale program by na cieľovom PC
> potreboval nainštalovaný Python (backend by bežal zo skriptu, ako v 1.0.1).
> So sidecarom je program úplne samostatný.

### Krok 2 — závislosti

```bat
npm install
```

### Krok 3 — inštalátor

```bat
npm run build
```

Výsledok nájdeš v:

```text
src-tauri\target\release\bundle\msi\      (inštalátor .msi)
src-tauri\target\release\bundle\nsis\     (inštalátor .exe)
src-tauri\target\release\vision-pc.exe    (samotný program bez inštalácie)
```

## Spustenie hotového programu

- Po inštalácii: ikona **VISION** v ponuke Štart / na ploche.
- Bez inštalácie: dvojklik na `vision-pc.exe` — **pozor**, vedľa neho musí
  ležať aj `vision-backend.exe` (pri variante bez inštalátora ich drž spolu
  v jednom priečinku).

Program po štarte sám spustí backend na pozadí (žiadne okno konzoly,
žiadny prehliadač) a v okne ukáže VISION. Zatvorením okna sa backend
ukončí.

## Kde budú dáta

- Kľúče a pamäť: `%APPDATA%\sk.vision.pc\` (`config.json`, `memory.json`)
  — prežijú preinštalovanie programu.
- Dáta z verzie 1.0.1 (priečinok `data\` pri starom skripte) sa samé
  nepresunú; kľúče v programe zadaš raz znova v sekcii API.

## Keď niečo zlyhá

- `cargo` / `rustc` sa nenašiel → Rust sa nenainštaloval do PATH; zavri
  a otvor nový príkazový riadok, prípadne Rust preinštaluj.
- Chyba o WebView2 → doinštaluj „Microsoft Edge WebView2 Runtime".
- Program sa otvorí, ale zostane na „Spúšťa sa jadro…" → backend nebeží:
  skontroluj, či vedľa programu leží `vision-backend.exe`, alebo či máš
  Python v PATH; tiež či port **8770** neblokuje firewall/antivírus.
- Pošli presný text chyby — podľa neho sa to dá opraviť.
