@echo off
REM ============================================================
REM  VISION PC (Tauri) — build the frozen backend sidecar.
REM  Run this on Windows BEFORE "npm run tauri build".
REM  Needs: Python 3 (python.org, "Add python.exe to PATH").
REM  Result: ..\src-tauri\binaries\vision-backend-x86_64-pc-windows-msvc.exe
REM ============================================================
setlocal
cd /d "%~dp0"

python -m pip install --upgrade pyinstaller
if errorlevel 1 goto :fail

python -m PyInstaller --onefile --noconsole --name vision-backend --add-data "web;web" vision_pc.py
if errorlevel 1 goto :fail

if not exist "..\src-tauri\binaries" mkdir "..\src-tauri\binaries"
copy /Y "dist\vision-backend.exe" "..\src-tauri\binaries\vision-backend-x86_64-pc-windows-msvc.exe"
if errorlevel 1 goto :fail

echo.
echo OK — sidecar je pripraveny v src-tauri\binaries\
echo Teraz v koreni projektu spusti:  npm run build
goto :eof

:fail
echo.
echo CHYBA — sidecar sa nepodarilo zostavit. Pozri vypis vyssie.
exit /b 1
