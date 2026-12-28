# VISION PC — Tauri edition (2.0.0)

Desktop program for **VISION — Autonomous Intelligence System**, at parity
with mobile VISION 8.13/8.14 and VISION PC 1.0.1: same blue particle core,
same sections (Home / Chat / Studio / Memory / Tools / API / Settings),
same providers with Auto FREE FIRST routing and fallback.

Unlike 1.0.1 (a Python server opened in a browser), this is a real program:
a Tauri 2 window that starts the local backend invisibly in the background
and shows the VISION interface inside its own window.

- Shell layout adapted from the OpenUltron desktop app (Apache License
  2.0 — see `LICENSE` and `NOTICE`); all content, UI and logic are VISION's.
- Backend: the VISION PC Python backend (`backend/vision_pc.py`), shipped
  either as a frozen PyInstaller sidecar or run by the system Python.
- Your API keys are entered by you in the app and stored only in the OS
  app-data folder on your PC. No keys are in this package.
- Interface: English (base) + Slovak option. Neutral greeting — no
  personal name anywhere.
- Build the Windows installer by following `ZOSTAV-NA-WINDOWSE.md`
  (Slovak). User guide: `NAVOD-PC-TAURI-SK.md` (Slovak).
