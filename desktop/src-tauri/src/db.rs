use rusqlite::{params, Connection, Result};
use serde::{Deserialize, Serialize};
use std::path::Path;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ScanRecord {
    pub scan_id: String,
    pub name: String,
    pub scan_mode: String,
    pub source_device: String,
    pub created_at: String,
    pub reconstruction_status: String,
    pub file_path: String,
    pub file_size_bytes: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SettingEntry {
    pub key: String,
    pub value: String,
    pub updated_at: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DashboardSummary {
    pub scan_count: i64,
    pub active_transfers: i64,
    pub active_reconstructions: i64,
    pub total_storage_bytes: i64,
    pub storage_dir: String,
    pub db_path: String,
    pub recent_scans: Vec<ScanRecord>,
}

pub fn init_db(db_path: &Path) -> Result<Connection> {
    if let Some(parent) = db_path.parent() {
        let _ = std::fs::create_dir_all(parent);
    }

    let conn = Connection::open(db_path)?;
    conn.execute_batch(
        "PRAGMA journal_mode = WAL;
         PRAGMA foreign_keys = ON;

         CREATE TABLE IF NOT EXISTS scans (
             scan_id TEXT PRIMARY KEY,
             name TEXT NOT NULL,
             scan_mode TEXT NOT NULL,
             source_device TEXT NOT NULL,
             created_at TEXT NOT NULL,
             coordinate_system TEXT NOT NULL DEFAULT 'right_handed_y_up_neg_z_forward',
             units TEXT NOT NULL DEFAULT 'metres',
             reconstruction_status TEXT NOT NULL DEFAULT 'none',
             file_path TEXT NOT NULL,
             file_size_bytes INTEGER NOT NULL DEFAULT 0,
             sha256 TEXT
         );

         CREATE TABLE IF NOT EXISTS transfers (
             transfer_id TEXT PRIMARY KEY,
             scan_id TEXT,
             direction TEXT NOT NULL,
             method TEXT NOT NULL,
             status TEXT NOT NULL,
             bytes_total INTEGER NOT NULL DEFAULT 0,
             bytes_transferred INTEGER NOT NULL DEFAULT 0,
             created_at TEXT NOT NULL,
             completed_at TEXT,
             FOREIGN KEY (scan_id) REFERENCES scans(scan_id) ON DELETE SET NULL
         );

         CREATE TABLE IF NOT EXISTS reconstruction_jobs (
             job_id TEXT PRIMARY KEY,
             scan_id TEXT NOT NULL,
             engine TEXT NOT NULL DEFAULT 'colmap',
             profile TEXT NOT NULL DEFAULT 'balanced',
             status TEXT NOT NULL,
             log_path TEXT,
             started_at TEXT,
             completed_at TEXT,
             FOREIGN KEY (scan_id) REFERENCES scans(scan_id) ON DELETE CASCADE
         );

         CREATE TABLE IF NOT EXISTS settings (
             key TEXT PRIMARY KEY,
             value TEXT NOT NULL,
             updated_at TEXT NOT NULL
         );",
    )?;

    let defaults = [
        ("storage_dir", r"D:\AeroScanData"),
        ("reconstruction_profile", "preview_cpu"),
        ("transfer_wifi_port", "8443"),
        ("colmap_path", ""),
        ("max_upload_mb", "4096"),
        ("theme", "dark"),
        ("log_level", "info"),
    ];

    for (key, value) in defaults {
        conn.execute(
            "INSERT OR IGNORE INTO settings (key, value, updated_at)
             VALUES (?1, ?2, datetime('now'))",
            params![key, value],
        )?;
    }

    Ok(conn)
}

pub fn get_dashboard_summary(conn: &Connection, db_path: &str) -> Result<DashboardSummary> {
    let scan_count: i64 = conn.query_row("SELECT COUNT(*) FROM scans", [], |r| r.get(0))?;
    let total_storage_bytes: i64 = conn.query_row(
        "SELECT COALESCE(SUM(file_size_bytes), 0) FROM scans",
        [],
        |r| r.get(0),
    )?;
    let active_transfers: i64 = conn.query_row(
        "SELECT COUNT(*) FROM transfers WHERE status IN ('queued', 'in_progress')",
        [],
        |r| r.get(0),
    )?;
    let active_reconstructions: i64 = conn.query_row(
        "SELECT COUNT(*) FROM reconstruction_jobs WHERE status IN ('queued', 'running')",
        [],
        |r| r.get(0),
    )?;
    let storage_dir: String = conn
        .query_row(
            "SELECT value FROM settings WHERE key = 'storage_dir'",
            [],
            |r| r.get(0),
        )
        .unwrap_or_else(|_| r"D:\AeroScanData".to_string());

    let recent_scans = list_scans(conn, Some(5))?;

    Ok(DashboardSummary {
        scan_count,
        active_transfers,
        active_reconstructions,
        total_storage_bytes,
        storage_dir,
        db_path: db_path.to_string(),
        recent_scans,
    })
}

pub fn list_scans(conn: &Connection, limit: Option<i64>) -> Result<Vec<ScanRecord>> {
    let sql = match limit {
        Some(_) => {
            "SELECT scan_id, name, scan_mode, source_device, created_at,
                    reconstruction_status, file_path, file_size_bytes
             FROM scans ORDER BY created_at DESC LIMIT ?1"
        }
        None => {
            "SELECT scan_id, name, scan_mode, source_device, created_at,
                    reconstruction_status, file_path, file_size_bytes
             FROM scans ORDER BY created_at DESC"
        }
    };

    let mut stmt = conn.prepare(sql)?;
    let map_row = |row: &rusqlite::Row<'_>| {
        Ok(ScanRecord {
            scan_id: row.get(0)?,
            name: row.get(1)?,
            scan_mode: row.get(2)?,
            source_device: row.get(3)?,
            created_at: row.get(4)?,
            reconstruction_status: row.get(5)?,
            file_path: row.get(6)?,
            file_size_bytes: row.get(7)?,
        })
    };

    let rows = match limit {
        Some(n) => stmt.query_map(params![n], map_row)?,
        None => stmt.query_map([], map_row)?,
    };

    let mut result = Vec::new();
    for item in rows {
        result.push(item?);
    }
    Ok(result)
}

pub fn get_settings(conn: &Connection) -> Result<Vec<SettingEntry>> {
    let mut stmt =
        conn.prepare("SELECT key, value, updated_at FROM settings ORDER BY key ASC")?;
    let rows = stmt.query_map([], |row| {
        Ok(SettingEntry {
            key: row.get(0)?,
            value: row.get(1)?,
            updated_at: row.get(2)?,
        })
    })?;

    let mut out = Vec::new();
    for item in rows {
        out.push(item?);
    }
    Ok(out)
}

pub fn update_setting(conn: &Connection, key: &str, value: &str) -> Result<SettingEntry> {
    conn.execute(
        "INSERT INTO settings (key, value, updated_at)
         VALUES (?1, ?2, datetime('now'))
         ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = datetime('now')",
        params![key, value],
    )?;

    conn.query_row(
        "SELECT key, value, updated_at FROM settings WHERE key = ?1",
        params![key],
        |row| {
            Ok(SettingEntry {
                key: row.get(0)?,
                value: row.get(1)?,
                updated_at: row.get(2)?,
            })
        },
    )
}
