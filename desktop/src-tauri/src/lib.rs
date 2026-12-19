mod db;

use db::{DashboardSummary, ScanRecord, SettingEntry};
use rusqlite::Connection;
use serde::Serialize;
use std::path::PathBuf;
use std::sync::Mutex;
use tauri::{Manager, State};

struct AppState {
    db: Mutex<Connection>,
    db_path: String,
}

#[derive(Debug, Serialize)]
struct SystemInfo {
    app_version: String,
    os: String,
    arch: String,
    coordinate_system: String,
    units: String,
    db_path: String,
}

#[tauri::command]
fn get_dashboard_summary(state: State<'_, AppState>) -> Result<DashboardSummary, String> {
    let conn = state.db.lock().map_err(|e| e.to_string())?;
    db::get_dashboard_summary(&conn, &state.db_path).map_err(|e| e.to_string())
}

#[tauri::command]
fn list_scans(state: State<'_, AppState>) -> Result<Vec<ScanRecord>, String> {
    let conn = state.db.lock().map_err(|e| e.to_string())?;
    db::list_scans(&conn, None).map_err(|e| e.to_string())
}

#[tauri::command]
fn get_settings(state: State<'_, AppState>) -> Result<Vec<SettingEntry>, String> {
    let conn = state.db.lock().map_err(|e| e.to_string())?;
    db::get_settings(&conn).map_err(|e| e.to_string())
}

#[tauri::command]
fn update_setting(
    state: State<'_, AppState>,
    key: String,
    value: String,
) -> Result<SettingEntry, String> {
    let conn = state.db.lock().map_err(|e| e.to_string())?;
    db::update_setting(&conn, &key, &value).map_err(|e| e.to_string())
}

#[tauri::command]
fn get_system_info(state: State<'_, AppState>) -> SystemInfo {
    SystemInfo {
        app_version: env!("CARGO_PKG_VERSION").to_string(),
        os: std::env::consts::OS.to_string(),
        arch: std::env::consts::ARCH.to_string(),
        coordinate_system: "Right-handed Y-up (-Z forward)".to_string(),
        units: "metres".to_string(),
        db_path: state.db_path.clone(),
    }
}

fn resolve_db_path(app: &tauri::AppHandle) -> PathBuf {
    if let Ok(app_data) = app.path().app_data_dir() {
        app_data.join("aeroscan.db")
    } else {
        PathBuf::from(r"D:\AeroScanData\aeroscan.db")
    }
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .setup(|app| {
            let db_path = resolve_db_path(app.handle());
            let conn = db::init_db(&db_path)
                .map_err(|e| format!("Failed to initialize SQLite database at {:?}: {}", db_path, e))?;

            app.manage(AppState {
                db: Mutex::new(conn),
                db_path: db_path.to_string_lossy().to_string(),
            });
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            get_dashboard_summary,
            list_scans,
            get_settings,
            update_setting,
            get_system_info
        ])
        .run(tauri::generate_context!())
        .expect("error while running AeroScan desktop");
}
