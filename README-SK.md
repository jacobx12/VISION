<p align="center">
  <img src="docs/images/banner.svg" alt="VISION — Autonomous Intelligence System" width="100%">
</p>
<p align="center">
  <img src="docs/images/logo.svg" alt="Logo VISION" width="110">
</p>
<p align="center">
  <img src="https://img.shields.io/badge/version-8.12.0-2687ff" alt="Verzia 8.12.0">
  <img src="https://img.shields.io/badge/Android-API%2026%2B-3ddc84" alt="Android API 26+">
  <img src="https://img.shields.io/badge/checks-passing-36e7ad" alt="Kontroly prechádzajú">
  <img src="https://img.shields.io/badge/languages-SK%20%7C%20EN-408cff" alt="Jazyky: slovenčina a angličtina">
  <img src="https://img.shields.io/badge/status-active%20development-ffbe5a" alt="Aktívny vývoj">
</p>

# VISION — Autonomous Intelligence System

**VISION** je autonómny AI asistent pre Android: jedna aplikácia s vlastnou identitou, pamäťou, hlasom, nástrojmi a schopnosťou samostatne vykonávať viackrokové úlohy — pochopiť požiadavku, vybrať model a nástroje, naplánovať kroky, vykonať ich, skontrolovať výsledok a odovzdať ho.

> English version: [README.md](README.md)

Aktuálny stav: **8.12.0** (versionCode 101). Aplikácia je v aktívnom vývoji. Tento text popisuje stav poctivo — čo funguje, čo je čiastočné a čo je len plánované.

## Obrázky / náhľad rozhrania

Vektorové náhľady rozhrania nakreslené podľa skutočného rozloženia a farebnej palety aplikácie (tmavá `#040912`, panely `#091321`, modré jadro `#2687ff`) — ilustračné makety, nie snímky z telefónu.

<p align="center">
  <img src="docs/images/preview-home.svg" alt="Domov — HUD s modrým jadrom" width="240">
  <img src="docs/images/preview-messages.svg" alt="Správy — jednotný hlasový a textový chat" width="240">
  <img src="docs/images/preview-api.svg" alt="API — karty poskytovateľov a modelov" width="240">
</p>

- **Domov** — animované modré jadro, pozdrav podľa dennej doby, stav a report Dve správy.
- **Správy** — hlas a text v jednej konverzácii, s viditeľným plánom naviazaným na skutočné výsledky nástrojov.
- **API** — karty poskytovateľov so stavom kľúčov, overením, zdravím modelov a ističom.

## Cieľ

Dlhodobý cieľ (interne „9.0") je asistent, ktorý zvládne jedno komplexné zadanie — napríklad: preskúmať konkurenciu lokálneho podniku, navrhnúť značku, vytvoriť profesionálny web s fotografiami, jedálnym lístkom a rezervačným systémom, všetko skontrolovať a projekt si zapamätať — a dokončí ho sám od začiatku do konca. Rovnaký princíp sa má rozšíriť na programovanie, dokumenty, výskum, grafiku, automatizáciu a ovládanie telefónu.

## Architektúra

- **CEREBRO** — centrálna vrstva inteligencie: orchestrátor, štruktúrované plány úloh (`AgentPlan`), zbernica agentov, dlhodobá pamäť (`CerebroMemory`) a register nástrojov s oprávneniami a schvaľovaním.
- **Router AI modelov** — viac poskytovateľov za jednou smerovacou vrstvou so spoločným zoznamom overených modelov, automatickým striedaním a zálohami, históriou zdravia každého modelu a ističom (circuit breaker — model, ktorý opakovane zlyháva, sa odstaví a neskôr sám otestuje). Stratégia: najprv bezplatné služby.
  - Poskytovatelia: Google Gemini, OpenRouter, NVIDIA, Groq, Cloudflare Workers AI, OpenAI, Anthropic Claude, vlastný OpenAI-kompatibilný endpoint a lokálny model v zariadení.
- **Moduly** — 21 registrovaných interných modulov (počasie, správy, vyhľadávanie, súbory, pripomienky, informácie o zariadení, konektory a ďalšie) so stavovým a diagnostickým reportom.
- **Creative Studio** — generuje viacstránkové weby z podnikateľského zadania: dizajnový smer, komponenty, fotografie, základný editor, lokálny náhľad a ukladanie projektov.
- **Hlas** — hlasové zadávanie a hovorené odpovede, vlastné aktivačné slovo, päť hlasových profilov (predvoľby výšky a rýchlosti nad systémovou syntézou reči), diagnostika mikrofónu a reči.
- **Pilot** — ovládanie telefónu a aplikácií s overením každého kroku, cez službu prístupnosti, ktorú používateľ výslovne zapne.
- **PC agent** — ovládanie počítača v lokálnej sieti z aplikácie.
- **Bezpečnosť** — API kľúče sú uložené šifrovane (Android KeyStore, AES-GCM), PIN aplikácie používa PBKDF2 s uzamknutím po neúspešných pokusoch, systémová záloha vylučuje úložisko poverení a exporty sú allowlistové s redakciou tajomstiev.

## Jazyky

- **Rozhranie:** slovenčina a angličtina — prepínateľné v nastaveniach (*Jazyk rozhrania*: Automaticky / Slovenčina / Angličtina), nezávisle od jazyka konverzácie.
- **Konverzácia:** slovenčina a angličtina — asistent jazyk rozpozná a odpovedá v ňom; rozpoznávanie reči a hovorené odpovede nasledujú zvolený jazyk.
- Ďalšie jazyky sú **plánované** rozšírenie; momentálne sú reálne implementované len slovenčina a angličtina.

## Čo funguje

- Android aplikácia s vlastnou modrou identitou, animovaným jadrom a zjednotenou obrazovkou Správy (hlas + textový chat).
- Všetci poskytovatelia vyššie sú integrovaní; každý používateľ si v aplikácii zadáva **vlastné API kľúče** — v tomto repozitári žiadne kľúče nie sú.
- Hromadné overovanie modelov, spoločný zoznam overených a zapnutých modelov, automatické striedanie a zálohy (aj pri ručne vybranom modeli), jednotná politika opakovaní (opakuje sa len pri 429/5xx/timeoute, pri neplatnom kľúči alebo kvóte sa končí hneď) a metriky zdravia modelov s ističom.
- Štruktúrované vykonávanie plánu v chate: kroky sa viažu na skutočné výsledky nástrojov, každý krok má jeden opravný pokus, druhé zlyhanie beh pravdivo zastaví a priebeh sa zobrazuje ako odškrtávací zoznam.
- Dlhodobá pamäť faktov, ktorú možno prezerať, opravovať (oprava prepíše starý záznam, bez duplicít) a mazať; kontext konverzácie 20 správ.
- Smerovanie počasia a správ pre slovenské miesta (vrátane skloňovania názvov a textu bez diakritiky); slovenské správy sa skladajú z dvoch označených RSS zdrojov; odpovede obsahujú zdroje.
- Creative Studio: webové projekty zo zadania, dizajnový systém a komponenty, práca s fotografiami, základný editor, lokálny náhľad, uložené projekty.
- Stavový report všetkých 21 modulov; nahlasovanie problémov s redigovaným záznamom pádu (CrashGuard).
- Tlačidlo Stop, ktoré bežiacu požiadavku naozaj zastaví; smerovanie offline režimu („len lokálne").

## Čo je čiastočné

- **Lokálny model v zariadení** — modely (Qwen2.5 0.5B / 1.5B) sa stiahnu a offline režim je zapojený správne, ale úspešný beh na fyzickom telefóne zatiaľ nie je potvrdený.
- **Pochopenie v CEREBRO** — rozpoznávanie zložitých zámerov a plne autonómny výber nástrojov sa zlepšujú, ale ešte nie sú spoľahlivé; plán stále pochádza z výstupu modelu, nie z nezávislého plánovača, a beh chatu sa po reštarte aplikácie neobnoví.
- **Vyhľadávanie** — vyhľadávanie so zdrojmi existuje; obsahové porovnávanie viacerých zdrojov a univerzálny výskumný agent chýbajú.
- **Overovanie** — prázdne alebo čisto technické odpovede sa skúšajú iným modelom; sémantická kontrola, či odpoveď naozaj patrí k otázke, nie je implementovaná.
- **Správca modulov** — report kontroluje register, oprávnenia a počty nástrojov; nie je to živý hardvérový test každého modulu.
- **Hlasová konverzácia** — na spoľahlivosti rozpoznávania slovenčiny a úplne plynulom, okamžite prerušiteľnom rozhovore sa stále pracuje. Hlasové profily sú predvoľby syntézy reči; vlastný neurónový hlasový model zatiaľ neexistuje.
- **Úložisko** — dáta stále žijú v jednom SharedPreferences JSON úložisku; bezpečná migrácia na SQLite je navrhnutá, ale zámerne zatiaľ nevykonaná.
- **Kvalita výstupov Studia** — profesionálna úroveň dizajnu, automatická vizuálna kontrola a pokročilé úpravy sú rozpracované.

## Plánované

- Migrácia úložiska na SQLite (postup s tieňovým zápisom, bez straty dát).
- Výber modelu podľa typu úlohy a nameranej kvality (chat / kód / výskum / tvorba).
- Univerzálny výskumný agent s porovnávaním viacerých zdrojov.
- Profesionálna úroveň Studia: vizuálna kontrola, drag-and-drop editor, AI generovanie obrázkov, backend/CMS, rezervačné systémy, publikovanie.
- Pokročilá pamäť: kontext naprieč rozhovormi, učenie sa z opráv používateľa, znalostný graf.
- Ďalšie jazyky rozhrania a konverzácie.
- Plná autonómnosť od zadania po odovzdanie (cieľ 9.0 vyššie).

## Zostavenie

Požiadavky: JDK 21, Bash, Python 3, Android SDK s `platforms/android-34` a `build-tools/34.0.0`.

```bash
export ANDROID_TOOLCHAIN_ROOT="$HOME/android-toolchain"   # priečinok obsahujúci sdk/
bash verify-all.sh
```

`verify-all.sh` skontroluje hashe závislostí, zostaví nepodpísanú APK do `build/` a spustí celú sadu kontrol v `checks/` (regresné testy, simulované HTTP, testy poolu a záloh modelov, zapojenie správ). Podpisovanie robí samostatne vlastník kľúča; v tomto repozitári žiadne podpisové kľúče nie sú.

**Čo v tomto repozitári nie je:** binárne závislosti tretích strán (`deps/` — AAR a JAR knižnice MediaPipe/ML Kit/Kotlin/Guava) a pripnutý runtime payload (`release/dependency-runtime/` — vopred zostavené `classes2–classes4.dex`, natívne knižnice pre arm64 a modelové assety) tu nie sú zverejnené pre ich veľkosť (~225 MB). Súbor `DEPENDENCIES.sha256` uvádza ich presné názvy a hashe; na úplné lokálne zostavenie ich treba obnoviť do `deps/` a `release/`. Tento prvý verejný snapshot zatiaľ neobsahuje ani malú skupinu binárnych súborov: ikony spúšťača (`res/mipmap-*/ic_launcher.png`), obrázky avatara (`assets/avatar_face_*.webp`), vopred zostavené ABI triedy sherpa-onnx (`extras/abiclasses/`) a `extras/gson-2.10.jar`. Všetko ostatné — zdrojový kód aplikácie, zdroje, kontroly a nástroje na zostavenie — je súčasťou repozitára.

## Poznámky

- Úspešné automatizované testy nezaručujú správanie na fyzickom zariadení; živé testovanie je súčasťou vývojového cyklu.
- Tento verejný strom používa neutrálny balík `sk.vision.assistant`.
- Licencia: zatiaľ neurčená.
