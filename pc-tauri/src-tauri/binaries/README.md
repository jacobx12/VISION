# Sidecar backend — sem patrí `vision-backend`

Tauri pri balení hľadá v tomto priečinku zostavený backend:

- Windows: `vision-backend-x86_64-pc-windows-msvc.exe`
- (prípadne iná cieľová platforma: `vision-backend-<target-triple>`)

Vznikne z `../../backend/vision_pc.py` cez PyInstaller — presný postup je
v `../../backend/build-sidecar-windows.bat` a v `ZOSTAV-NA-WINDOWSE.md`
v koreni projektu.

Bez tohto súboru program tiež funguje: shell vtedy spustí priložený
`vision_pc.py` systémovým Pythonom (rovnaké správanie ako VISION PC 1.0.1).
Sidecar je teda podmienkou len pre inštalátor „bez Pythonu".
