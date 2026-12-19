import { invoke } from "@tauri-apps/api/core";

export interface ScanRecord {
  scan_id: string;
  name: string;
  scan_mode: string;
  source_device: string;
  created_at: string;
  reconstruction_status: string;
  file_path: string;
  file_size_bytes: number;
}

export interface SettingEntry {
  key: string;
  value: string;
  updated_at: string;
}

export interface DashboardSummary {
  scan_count: number;
  active_transfers: number;
  active_reconstructions: number;
  total_storage_bytes: number;
  storage_dir: string;
  db_path: string;
  recent_scans: ScanRecord[];
}

export interface SystemInfo {
  app_version: string;
  os: string;
  arch: string;
  coordinate_system: string;
  units: string;
  db_path: string;
}

export function isTauriRuntime(): boolean {
  return typeof window !== "undefined" && "__TAURI_INTERNALS__" in window;
}

export async function fetchDashboardSummary(): Promise<DashboardSummary> {
  if (!isTauriRuntime()) {
    return {
      scan_count: 0,
      active_transfers: 0,
      active_reconstructions: 0,
      total_storage_bytes: 0,
      storage_dir: "D:\\AeroScanData",
      db_path: "(browser preview — SQLite inactive)",
      recent_scans: [],
    };
  }
  return invoke<DashboardSummary>("get_dashboard_summary");
}

export async function fetchScans(): Promise<ScanRecord[]> {
  if (!isTauriRuntime()) return [];
  return invoke<ScanRecord[]>("list_scans");
}

export async function fetchSettings(): Promise<SettingEntry[]> {
  if (!isTauriRuntime()) return [];
  return invoke<SettingEntry[]>("get_settings");
}

export async function saveSetting(key: string, value: string): Promise<SettingEntry> {
  return invoke<SettingEntry>("update_setting", { key, value });
}

export async function fetchSystemInfo(): Promise<SystemInfo> {
  if (!isTauriRuntime()) {
    return {
      app_version: "0.1.0",
      os: "browser",
      arch: "web",
      coordinate_system: "Right-handed Y-up (-Z forward)",
      units: "metres",
      db_path: "(browser preview)",
    };
  }
  return invoke<SystemInfo>("get_system_info");
}

export function formatBytes(bytes: number): string {
  if (bytes <= 0) return "0 B";
  const units = ["B", "KB", "MB", "GB", "TB"];
  const idx = Math.min(Math.floor(Math.log(bytes) / Math.log(1024)), units.length - 1);
  const val = bytes / Math.pow(1024, idx);
  return `${val >= 10 || idx === 0 ? val.toFixed(0) : val.toFixed(1)} ${units[idx]}`;
}
