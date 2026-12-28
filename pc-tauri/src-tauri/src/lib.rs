//! VISION PC (Tauri edition) — desktop shell.
//!
//! The window first shows a small bundled splash page. This shell starts the
//! local VISION backend (the same Python backend as VISION PC 1.0.1, either
//! as a frozen `vision-backend` sidecar binary or, as a fallback, by running
//! the bundled `vision_pc.py` with the system Python), waits until it answers
//! on 127.0.0.1:8770 and then navigates the window to it. The user only ever
//! sees the VISION program window — no console, no browser. Closing the
//! program stops the backend.
//!
//! The shell structure follows the common Tauri 2 layout (main.rs + lib.rs,
//! capabilities, bundle config) — the same layout the OpenUltron desktop app
//! uses (Apache License 2.0, see LICENSE and NOTICE). All content, UI and
//! logic are VISION's own.

use std::net::TcpStream;
use std::path::PathBuf;
use std::process::{Child, Command, Stdio};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};
use tauri::{Manager, RunEvent};

const BACKEND_PORT: u16 = 8770;
const START_TIMEOUT: Duration = Duration::from_secs(25);

fn backend_url() -> String {
    format!("http://127.0.0.1:{}/", BACKEND_PORT)
}

fn port_open() -> bool {
    let addr: std::net::SocketAddr = match format!("127.0.0.1:{}", BACKEND_PORT).parse() {
        Ok(a) => a,
        Err(_) => return false,
    };
    TcpStream::connect_timeout(&addr, Duration::from_millis(200)).is_ok()
}

/// Configure a child command so it never flashes a console window on Windows.
fn quiet(cmd: &mut Command) {
    cmd.stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(Stdio::null());
    #[cfg(target_os = "windows")]
    {
        use std::os::windows::process::CommandExt;
        cmd.creation_flags(0x0800_0000); // CREATE_NO_WINDOW
    }
}

/// The frozen sidecar binary, once built with PyInstaller (see
/// backend/build-sidecar-windows.bat), is installed next to the program.
fn sidecar_path() -> Option<PathBuf> {
    let exe = std::env::current_exe().ok()?;
    let dir = exe.parent()?;
    let name = if cfg!(target_os = "windows") {
        "vision-backend.exe"
    } else {
        "vision-backend"
    };
    let p = dir.join(name);
    if p.is_file() {
        Some(p)
    } else {
        None
    }
}

/// The bundled backend script (Tauri resource), with a dev-mode fallback to
/// the project tree so `cargo tauri dev` works straight from the sources.
fn script_path(app: &tauri::App) -> Option<PathBuf> {
    if let Ok(res) = app.path().resource_dir() {
        let p = res.join("backend").join("vision_pc.py");
        if p.is_file() {
            return Some(p);
        }
    }
    let dev = PathBuf::from(env!("CARGO_MANIFEST_DIR"))
        .join("..")
        .join("backend")
        .join("vision_pc.py");
    if dev.is_file() {
        return Some(dev);
    }
    None
}

fn spawn_backend(app: &tauri::App, data_dir: &PathBuf) -> Option<Child> {
    // 1) Frozen sidecar — the normal case for an installed release build.
    if let Some(sidecar) = sidecar_path() {
        let mut cmd = Command::new(&sidecar);
        cmd.arg("--no-open").env("VISION_PC_DATA", data_dir);
        quiet(&mut cmd);
        if let Ok(child) = cmd.spawn() {
            return Some(child);
        }
    }
    // 2) Fallback: run the bundled script with the system Python.
    let script = script_path(app)?;
    let script_str = script.to_string_lossy().to_string();
    #[cfg(target_os = "windows")]
    let interpreters: Vec<Vec<&str>> = vec![
        vec!["py", "-3"],
        vec!["python"],
        vec!["python3"],
    ];
    #[cfg(not(target_os = "windows"))]
    let interpreters: Vec<Vec<&str>> = vec![vec!["python3"], vec!["python"]];
    for parts in interpreters {
        let mut cmd = Command::new(parts[0]);
        cmd.args(&parts[1..])
            .arg(&script_str)
            .arg("--no-open")
            .env("VISION_PC_DATA", data_dir);
        quiet(&mut cmd);
        if let Ok(child) = cmd.spawn() {
            // Give it a moment: a missing interpreter fails instantly, and we
            // only know after a short wait whether the process survived.
            std::thread::sleep(Duration::from_millis(350));
            return Some(child);
        }
    }
    None
}

fn set_splash_status(app: &tauri::AppHandle, msg: &str) {
    if let Some(window) = app.get_webview_window("main") {
        let js = format!(
            "var e=document.getElementById('status'); if(e){{e.textContent={:?};}}",
            msg
        );
        let _ = window.eval(&js);
    }
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    let child_state: Arc<Mutex<Option<Child>>> = Arc::new(Mutex::new(None));
    let child_for_setup = child_state.clone();

    let app = tauri::Builder::default()
        .setup(move |app| {
            // Writable per-user data folder (config.json with the user's own
            // API keys + memory.json live here, nowhere else).
            let data_dir = app
                .path()
                .app_data_dir()
                .unwrap_or_else(|_| PathBuf::from("vision-data"));
            let _ = std::fs::create_dir_all(&data_dir);

            if port_open() {
                // A backend is already listening (e.g. the 1.0.1 server was
                // started by hand) — just use it, spawn nothing.
            } else if let Some(child) = spawn_backend(app, &data_dir) {
                *child_for_setup.lock().unwrap() = Some(child);
            } else {
                set_splash_status(
                    app.handle(),
                    "Backend sa nepodarilo spustiť. / The backend could not be started.",
                );
                return Ok(());
            }

            // Wait for the backend in the background, then swap the splash
            // for the real VISION interface.
            let handle = app.handle().clone();
            std::thread::spawn(move || {
                let started = Instant::now();
                loop {
                    if port_open() {
                        if let Some(window) = handle.get_webview_window("main") {
                            if let Ok(url) = backend_url().parse() {
                                let _ = window.navigate(url);
                            }
                        }
                        return;
                    }
                    if started.elapsed() > START_TIMEOUT {
                        set_splash_status(
                            &handle,
                            "Backend neodpovedá. Skontroluj, či port 8770 nie je blokovaný. / The backend is not responding (port 8770).",
                        );
                        return;
                    }
                    std::thread::sleep(Duration::from_millis(250));
                }
            });
            Ok(())
        })
        .build(tauri::generate_context!())
        .expect("error while building the VISION application");

    let child_for_run = child_state.clone();
    app.run(move |_handle, event| match event {
        RunEvent::ExitRequested { .. } | RunEvent::Exit => {
            if let Some(mut child) = child_for_run.lock().unwrap().take() {
                let _ = child.kill();
                let _ = child.wait();
            }
        }
        _ => {}
    });
}
