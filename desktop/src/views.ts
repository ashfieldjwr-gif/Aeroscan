import {
  DashboardSummary,
  ScanRecord,
  SettingEntry,
  SystemInfo,
  formatBytes,
  saveSetting,
} from "./api";
import { AeroScanViewer, DisplayMode } from "./viewer";

function escapeHtml(value: string): string {
  return value
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

export function renderDashboard(
  container: HTMLElement,
  summary: DashboardSummary,
  info: SystemInfo,
): void {
  const recentRows =
    summary.recent_scans.length === 0
      ? `<div class="empty-state">
           <strong>No scans imported yet</strong>
           Connect a Galaxy S25 Ultra via Wi-Fi/USB or import a <code>.aeroscan</code> package to populate your library.
         </div>`
      : `<table class="data-table">
           <thead>
             <tr>
               <th>Name</th>
               <th>Mode</th>
               <th>Status</th>
               <th>Size</th>
               <th>Created</th>
             </tr>
           </thead>
           <tbody>
             ${summary.recent_scans
               .map(
                 (s) => `<tr>
                   <td>${escapeHtml(s.name)}</td>
                   <td class="mono muted">${escapeHtml(s.scan_mode)}</td>
                   <td><span class="badge">${escapeHtml(s.reconstruction_status)}</span></td>
                   <td class="mono">${escapeHtml(formatBytes(s.file_size_bytes))}</td>
                   <td class="mono muted">${escapeHtml(s.created_at)}</td>
                 </tr>`,
               )
               .join("")}
           </tbody>
         </table>`;

  container.innerHTML = `
    <div class="metrics-grid">
      <div class="panel">
        <div class="metric-label">Phone Connection</div>
        <div class="metric-value">Idle</div>
        <div class="metric-sub">Wi-Fi TLS &amp; USB MTP pending Phase 2</div>
      </div>
      <div class="panel">
        <div class="metric-label">Scan Count</div>
        <div class="metric-value">${summary.scan_count}</div>
        <div class="metric-sub">SQLite library records</div>
      </div>
      <div class="panel">
        <div class="metric-label">Active Transfers</div>
        <div class="metric-value">${summary.active_transfers}</div>
        <div class="metric-sub">Queued or in progress</div>
      </div>
      <div class="panel">
        <div class="metric-label">Reconstruction Jobs</div>
        <div class="metric-value">${summary.active_reconstructions}</div>
        <div class="metric-sub">COLMAP CPU-only pipeline</div>
      </div>
    </div>

    <div class="panel">
      <div class="panel-header">
        <h2 class="panel-title">Recent Scans</h2>
        <span class="badge">${escapeHtml(formatBytes(summary.total_storage_bytes))} indexed</span>
      </div>
      ${recentRows}
    </div>

    <div class="two-col" style="margin-top: 12px;">
      <div class="panel">
        <div class="panel-header">
          <h2 class="panel-title">Storage &amp; Database</h2>
        </div>
        <div class="kv-list">
          <div class="kv-row">
            <span class="kv-key">Scan Storage Dir</span>
            <span class="kv-val" title="${escapeHtml(summary.storage_dir)}">${escapeHtml(summary.storage_dir)}</span>
          </div>
          <div class="kv-row">
            <span class="kv-key">SQLite Metadata DB</span>
            <span class="kv-val" title="${escapeHtml(summary.db_path)}">${escapeHtml(summary.db_path)}</span>
          </div>
          <div class="kv-row">
            <span class="kv-key">Format</span>
            <span class="kv-val">.aeroscan (schema v1)</span>
          </div>
        </div>
      </div>

      <div class="panel">
        <div class="panel-header">
          <h2 class="panel-title">Runtime &amp; Convention</h2>
        </div>
        <div class="kv-list">
          <div class="kv-row">
            <span class="kv-key">Platform</span>
            <span class="kv-val">${escapeHtml(info.os)} / ${escapeHtml(info.arch)}</span>
          </div>
          <div class="kv-row">
            <span class="kv-key">Coordinate System</span>
            <span class="kv-val">${escapeHtml(info.coordinate_system)}</span>
          </div>
          <div class="kv-row">
            <span class="kv-key">Units</span>
            <span class="kv-val">${escapeHtml(info.units)}</span>
          </div>
        </div>
      </div>
    </div>
  `;
}

export function renderLiveConnection(
  container: HTMLElement,
  settings: SettingEntry[],
): void {
  const port = settings.find((s) => s.key === "transfer_wifi_port")?.value ?? "8443";
  container.innerHTML = `
    <div class="two-col">
      <div class="panel">
        <div class="panel-header">
          <h2 class="panel-title">Wi-Fi Transfer (TLS)</h2>
          <span class="badge">Not started</span>
        </div>
        <div class="kv-list">
          <div class="kv-row">
            <span class="kv-key">Target Device</span>
            <span class="kv-val">Samsung Galaxy S25 Ultra</span>
          </div>
          <div class="kv-row">
            <span class="kv-key">Transport</span>
            <span class="kv-val">TLS + Pinned Cert + SHA-256</span>
          </div>
          <div class="kv-row">
            <span class="kv-key">Configured Port</span>
            <span class="kv-val">${escapeHtml(port)}</span>
          </div>
        </div>
        <p class="muted" style="margin: 12px 0 0; font-size: 12px;">
          Automated local pairing and TLS transfer service will be wired in the connectivity phase once the Android capture app is scaffolded.
        </p>
      </div>

      <div class="panel">
        <div class="panel-header">
          <h2 class="panel-title">USB Transfer (MTP)</h2>
          <span class="badge">Guided import</span>
        </div>
        <div class="empty-state" style="padding: 18px 8px;">
          <strong>No USB import in progress</strong>
          Guided MTP import validates <code>.aeroscan</code> manifests and SHA-256 checksums before indexing into SQLite.
        </div>
      </div>
    </div>

    <div class="panel" style="margin-top: 12px;">
      <div class="panel-header">
        <h2 class="panel-title">Transfer History</h2>
        <span class="badge">0 records</span>
      </div>
      <div class="empty-state">
        <strong>No transfers recorded</strong>
        Incoming and outgoing transfers will appear here as they are logged in SQLite.
      </div>
    </div>
  `;
}

export function renderScanLibrary(
  container: HTMLElement,
  scans: ScanRecord[],
): void {
  const body =
    scans.length === 0
      ? `<div class="empty-state">
           <strong>Scan Library is empty</strong>
           No <code>.aeroscan</code> packages are currently registered in the SQLite database.
         </div>`
      : `<table class="data-table">
           <thead>
             <tr>
               <th>Title</th>
               <th>Mode</th>
               <th>Device</th>
               <th>Reconstruction</th>
               <th>Size</th>
               <th>Created</th>
             </tr>
           </thead>
           <tbody>
             ${scans
               .map(
                 (s) => `<tr>
                   <td>${escapeHtml(s.name)}</td>
                   <td class="mono muted">${escapeHtml(s.scan_mode)}</td>
                   <td class="muted">${escapeHtml(s.source_device)}</td>
                   <td><span class="badge">${escapeHtml(s.reconstruction_status)}</span></td>
                   <td class="mono">${escapeHtml(formatBytes(s.file_size_bytes))}</td>
                   <td class="mono muted">${escapeHtml(s.created_at)}</td>
                 </tr>`,
               )
               .join("")}
           </tbody>
         </table>`;

  container.innerHTML = `
    <div class="panel">
      <div class="panel-header">
        <h2 class="panel-title">Scan Library</h2>
        <span class="badge">${scans.length} ${scans.length === 1 ? "scan" : "scans"}</span>
      </div>
      ${body}
    </div>
  `;
}

export function renderReconstruction(
  container: HTMLElement,
  settings: SettingEntry[],
): void {
  const profile =
    settings.find((s) => s.key === "reconstruction_profile")?.value ?? "preview_cpu";
  const colmapPath =
    settings.find((s) => s.key === "colmap_path")?.value || "Not configured";

  container.innerHTML = `
    <div class="two-col">
      <div class="panel">
        <div class="panel-header">
          <h2 class="panel-title">COLMAP Engine</h2>
          <span class="badge">CPU-only mode</span>
        </div>
        <div class="kv-list">
          <div class="kv-row">
            <span class="kv-key">Executable Path</span>
            <span class="kv-val">${escapeHtml(colmapPath)}</span>
          </div>
          <div class="kv-row">
            <span class="kv-key">Default Profile</span>
            <span class="kv-val">${escapeHtml(profile)}</span>
          </div>
          <div class="kv-row">
            <span class="kv-key">Hardware Target</span>
            <span class="kv-val">i7-6700K / 16 GB RAM / GTX 980 Ti</span>
          </div>
          <div class="kv-row">
            <span class="kv-key">COLMAP → AeroScan</span>
            <span class="kv-val">(x, -y, -z) — 180° around X</span>
          </div>
        </div>
      </div>

      <div class="panel">
        <div class="panel-header">
          <h2 class="panel-title">Job Queue</h2>
          <span class="badge">0 active</span>
        </div>
        <div class="empty-state" style="padding: 18px 8px;">
          <strong>No reconstruction jobs queued</strong>
          COLMAP installation and photogrammetry pipeline integration will happen after Android photo capture is ready.
        </div>
      </div>
    </div>

    <div class="panel" style="margin-top: 12px;">
      <div class="panel-header">
        <h2 class="panel-title">Process Output</h2>
      </div>
      <div class="empty-state" style="font-family: var(--mono); text-align: left; padding: 14px;">
        [idle] Waiting for COLMAP executable configuration and scan image sets.
      </div>
    </div>
  `;
}

export function renderViewer(container: HTMLElement): AeroScanViewer {
  container.innerHTML = `
    <div class="viewer-wrap">
      <div class="viewer-toolbar">
        <div class="toolbar-group">
          <button class="btn btn-sm active" data-mode="solid">Solid</button>
          <button class="btn btn-sm" data-mode="wireframe">Wireframe</button>
          <button class="btn btn-sm" data-mode="points">Points</button>
          <div class="toolbar-sep"></div>
          <button class="btn btn-sm active" id="toggle-grid">Grid</button>
          <button class="btn btn-sm active" id="toggle-axes">Axes</button>
          <button class="btn btn-sm active" id="toggle-lights">Lighting</button>
        </div>
        <div class="toolbar-group">
          <span class="badge accent">Calibration Scene (0.9 m)</span>
          <button class="btn btn-sm" id="reset-camera">Reset Camera</button>
        </div>
      </div>
      <div class="viewer-stage" id="viewer-stage">
        <div class="viewer-hud" id="viewer-hud">
          <span>Verts: —</span>
          <span>Tris: —</span>
          <span>Dist: —</span>
        </div>
        <div class="viewer-axes-legend">
          <span class="axis-x">+X Right</span>
          <span class="axis-y">+Y Up</span>
          <span class="axis-z">-Z Forward</span>
        </div>
      </div>
    </div>
  `;

  const stage = container.querySelector<HTMLElement>("#viewer-stage")!;
  const hud = container.querySelector<HTMLElement>("#viewer-hud")!;

  const viewer = new AeroScanViewer(stage, (stats) => {
    hud.innerHTML = `
      <span>Verts: ${stats.vertices}</span>
      <span>Tris: ${stats.triangles}</span>
      <span>Dist: ${stats.cameraDistance}</span>
    `;
  });

  const modeButtons = container.querySelectorAll<HTMLButtonElement>("[data-mode]");
  modeButtons.forEach((btn) => {
    btn.addEventListener("click", () => {
      const mode = btn.dataset.mode as DisplayMode;
      viewer.setDisplayMode(mode);
      modeButtons.forEach((b) => b.classList.toggle("active", b === btn));
    });
  });

  let gridOn = true;
  const gridBtn = container.querySelector<HTMLButtonElement>("#toggle-grid")!;
  gridBtn.addEventListener("click", () => {
    gridOn = !gridOn;
    viewer.setGridVisible(gridOn);
    gridBtn.classList.toggle("active", gridOn);
  });

  let axesOn = true;
  const axesBtn = container.querySelector<HTMLButtonElement>("#toggle-axes")!;
  axesBtn.addEventListener("click", () => {
    axesOn = !axesOn;
    viewer.setAxesVisible(axesOn);
    axesBtn.classList.toggle("active", axesOn);
  });

  let lightsOn = true;
  const lightsBtn = container.querySelector<HTMLButtonElement>("#toggle-lights")!;
  lightsBtn.addEventListener("click", () => {
    lightsOn = !lightsOn;
    viewer.setLightsEnabled(lightsOn);
    lightsBtn.classList.toggle("active", lightsOn);
  });

  container.querySelector<HTMLButtonElement>("#reset-camera")!.addEventListener("click", () => {
    viewer.resetCamera();
  });

  return viewer;
}

export function renderSettings(
  container: HTMLElement,
  settings: SettingEntry[],
  tauriActive: boolean,
  onSaved: () => void,
): void {
  const getVal = (key: string, fallback: string) =>
    settings.find((s) => s.key === key)?.value ?? fallback;

  const storageDir = getVal("storage_dir", "D:\\AeroScanData");
  const profile = getVal("reconstruction_profile", "preview_cpu");
  const wifiPort = getVal("transfer_wifi_port", "8443");
  const colmapPath = getVal("colmap_path", "");
  const logLevel = getVal("log_level", "info");

  container.innerHTML = `
    <div class="panel">
      <div class="panel-header">
        <h2 class="panel-title">Workstation Settings</h2>
        <span class="badge">${tauriActive ? "SQLite persistent" : "Preview mode"}</span>
      </div>

      <div class="form-row">
        <div>
          <div class="form-label">Scan Storage Directory</div>
          <div class="form-hint">Keep heavy scans &amp; assets on D:</div>
        </div>
        <input class="input" id="set-storage_dir" type="text" value="${escapeHtml(storageDir)}" />
        <button class="btn btn-sm" data-save="storage_dir">Save</button>
      </div>

      <div class="form-row">
        <div>
          <div class="form-label">COLMAP Executable Path</div>
          <div class="form-hint">Optional until photogrammetry phase</div>
        </div>
        <input class="input" id="set-colmap_path" type="text" placeholder="D:\\Tools\\COLMAP\\colmap.bat" value="${escapeHtml(colmapPath)}" />
        <button class="btn btn-sm" data-save="colmap_path">Save</button>
      </div>

      <div class="form-row">
        <div>
          <div class="form-label">Reconstruction Profile</div>
          <div class="form-hint">CPU-only default for 16 GB RAM</div>
        </div>
        <select class="select" id="set-reconstruction_profile">
          <option value="preview_cpu" ${profile === "preview_cpu" ? "selected" : ""}>preview_cpu (fast, low RAM)</option>
          <option value="balanced_cpu" ${profile === "balanced_cpu" ? "selected" : ""}>balanced_cpu (medium density)</option>
          <option value="detailed_cpu" ${profile === "detailed_cpu" ? "selected" : ""}>detailed_cpu (slow, high detail)</option>
        </select>
        <button class="btn btn-sm" data-save="reconstruction_profile">Save</button>
      </div>

      <div class="form-row">
        <div>
          <div class="form-label">Wi-Fi TLS Port</div>
          <div class="form-hint">Local listener for Galaxy S25 Ultra</div>
        </div>
        <input class="input" id="set-transfer_wifi_port" type="text" value="${escapeHtml(wifiPort)}" />
        <button class="btn btn-sm" data-save="transfer_wifi_port">Save</button>
      </div>

      <div class="form-row">
        <div>
          <div class="form-label">Log Level</div>
          <div class="form-hint">Desktop &amp; pipeline verbosity</div>
        </div>
        <select class="select" id="set-log_level">
          <option value="error" ${logLevel === "error" ? "selected" : ""}>error</option>
          <option value="warn" ${logLevel === "warn" ? "selected" : ""}>warn</option>
          <option value="info" ${logLevel === "info" ? "selected" : ""}>info</option>
          <option value="debug" ${logLevel === "debug" ? "selected" : ""}>debug</option>
        </select>
        <button class="btn btn-sm" data-save="log_level">Save</button>
      </div>

      <div id="settings-status" style="margin-top: 10px; min-height: 16px;"></div>
    </div>
  `;

  const statusEl = container.querySelector<HTMLElement>("#settings-status")!;
  container.querySelectorAll<HTMLButtonElement>("[data-save]").forEach((btn) => {
    btn.disabled = !tauriActive;
    btn.addEventListener("click", async () => {
      const key = btn.dataset.save!;
      const field = container.querySelector<HTMLInputElement | HTMLSelectElement>(`#set-${key}`);
      if (!field) return;
      try {
        await saveSetting(key, field.value.trim());
        statusEl.innerHTML = `<span class="toast">Saved ${escapeHtml(key)} to SQLite</span>`;
        onSaved();
      } catch (err) {
        statusEl.innerHTML = `<span style="color: var(--danger); font-family: var(--mono); font-size: 11px;">Error: ${escapeHtml(String(err))}</span>`;
      }
    });
  });
}
