import "./style.css";
import {
  fetchDashboardSummary,
  fetchScans,
  fetchSettings,
  fetchSystemInfo,
  isTauriRuntime,
} from "./api";
import { AeroScanViewer } from "./viewer";
import {
  renderDashboard,
  renderLiveConnection,
  renderReconstruction,
  renderScanLibrary,
  renderSettings,
  renderViewer,
} from "./views";

type RouteId =
  | "dashboard"
  | "connection"
  | "library"
  | "reconstruction"
  | "viewer"
  | "settings";

interface NavItem {
  id: RouteId;
  label: string;
  meta: string;
  icon: string;
}

const NAV_ITEMS: NavItem[] = [
  {
    id: "dashboard",
    label: "Dashboard",
    meta: "System overview",
    icon: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><rect x="3" y="3" width="7" height="7" rx="1"/><rect x="14" y="3" width="7" height="7" rx="1"/><rect x="3" y="14" width="7" height="7" rx="1"/><rect x="14" y="14" width="7" height="7" rx="1"/></svg>`,
  },
  {
    id: "connection",
    label: "Live Connection",
    meta: "Galaxy S25 Ultra · Wi-Fi / USB",
    icon: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M5 12.5a10 10 0 0 1 14 0"/><path d="M8.5 16a5 5 0 0 1 7 0"/><circle cx="12" cy="19.5" r="1" fill="currentColor"/></svg>`,
  },
  {
    id: "library",
    label: "Scan Library",
    meta: ".aeroscan archive index",
    icon: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/></svg>`,
  },
  {
    id: "reconstruction",
    label: "Reconstruction",
    meta: "COLMAP · CPU-only",
    icon: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M12 2l8.5 5v10L12 22l-8.5-5V7z"/><path d="M12 22V12"/><path d="M20.5 7L12 12 3.5 7"/></svg>`,
  },
  {
    id: "viewer",
    label: "3D Viewer",
    meta: "Three.js · Right-handed Y-up · metres",
    icon: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><circle cx="12" cy="12" r="9"/><ellipse cx="12" cy="12" rx="4" ry="9"/><path d="M3 12h18"/></svg>`,
  },
  {
    id: "settings",
    label: "Settings",
    meta: "Storage, paths & defaults",
    icon: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09a1.65 1.65 0 0 0-1-1.51 1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09a1.65 1.65 0 0 0 1.51-1 1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33h.01a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51h.01a1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82v.01a1.65 1.65 0 0 0 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z"/></svg>`,
  },
];

let activeRoute: RouteId = "dashboard";
let activeViewer: AeroScanViewer | null = null;
const tauriActive = isTauriRuntime();

const appRoot = document.querySelector<HTMLElement>("#app")!;
appRoot.innerHTML = `
  <div class="app-shell">
    <aside class="sidebar">
      <div class="brand">
        <div class="brand-mark">
          <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2">
            <polygon points="12 2 21 7 21 17 12 22 3 17 3 7 12 2"/>
            <circle cx="12" cy="12" r="2.5" fill="currentColor" stroke="none"/>
          </svg>
        </div>
        <div class="brand-text">
          <span class="brand-title">AeroScan</span>
          <span class="brand-sub">v0.1.0 · Phase 1</span>
        </div>
      </div>

      <nav class="nav-list" id="nav-list">
        ${NAV_ITEMS.map(
          (item) => `
          <button class="nav-item" data-route="${item.id}">
            ${item.icon}
            <span>${item.label}</span>
          </button>`,
        ).join("")}
      </nav>

      <div class="sidebar-footer">
        <div class="status-row">
          <span class="dot ${tauriActive ? "ok" : "warn"}"></span>
          <span>${tauriActive ? "Tauri IPC · SQLite ready" : "Browser preview"}</span>
        </div>
        <div class="status-row">
          <span class="dot"></span>
          <span>No device connected</span>
        </div>
      </div>
    </aside>

    <main class="workspace">
      <header class="topbar">
        <h1 class="topbar-title" id="topbar-title">Dashboard</h1>
        <span class="topbar-meta" id="topbar-meta">System overview</span>
      </header>
      <section class="content" id="content"></section>
    </main>
  </div>
`;

const titleEl = document.querySelector<HTMLElement>("#topbar-title")!;
const metaEl = document.querySelector<HTMLElement>("#topbar-meta")!;
const contentEl = document.querySelector<HTMLElement>("#content")!;
const navButtons = document.querySelectorAll<HTMLButtonElement>(".nav-item");

async function navigate(route: RouteId): Promise<void> {
  if (activeViewer) {
    activeViewer.dispose();
    activeViewer = null;
  }

  activeRoute = route;
  const item = NAV_ITEMS.find((n) => n.id === route)!;
  titleEl.textContent = item.label;
  metaEl.textContent = item.meta;

  navButtons.forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.route === route);
  });

  contentEl.classList.toggle("viewer-mode", route === "viewer");

  try {
    if (route === "dashboard") {
      const [summary, info] = await Promise.all([
        fetchDashboardSummary(),
        fetchSystemInfo(),
      ]);
      if (activeRoute !== route) return;
      renderDashboard(contentEl, summary, info);
    } else if (route === "connection") {
      const settings = await fetchSettings();
      if (activeRoute !== route) return;
      renderLiveConnection(contentEl, settings);
    } else if (route === "library") {
      const scans = await fetchScans();
      if (activeRoute !== route) return;
      renderScanLibrary(contentEl, scans);
    } else if (route === "reconstruction") {
      const settings = await fetchSettings();
      if (activeRoute !== route) return;
      renderReconstruction(contentEl, settings);
    } else if (route === "viewer") {
      activeViewer = renderViewer(contentEl);
    } else if (route === "settings") {
      const settings = await fetchSettings();
      if (activeRoute !== route) return;
      renderSettings(contentEl, settings, tauriActive, () => {
        void fetchDashboardSummary();
      });
    }
  } catch (err) {
    contentEl.innerHTML = `
      <div class="panel">
        <div class="panel-header"><h2 class="panel-title">Error loading view</h2></div>
        <pre class="mono" style="color: var(--danger); margin: 0; white-space: pre-wrap;">${String(err)}</pre>
      </div>
    `;
  }
}

navButtons.forEach((btn) => {
  btn.addEventListener("click", () => {
    const route = btn.dataset.route as RouteId;
    void navigate(route);
  });
});

void navigate("dashboard");
