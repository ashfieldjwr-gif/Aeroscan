# AeroScan `.aeroscan` Data Format

> Schema version: `1`  
> Container: Versioned ZIP-compatible archive (`.aeroscan`)  
> Internal units: **metres**  
> Integrity: SHA-256 checksums for every file listed in `manifest.json`

## 1. Archive Layout

```text
<scan-slug>.aeroscan
├── manifest.json           # Required — scan metadata, file inventory, SHA-256 hashes
├── preview.jpg             # Optional — thumbnail for Scan Library
├── model.glb               # Optional — reconstructed mesh (glTF 2.0 binary)
├── pointcloud.ply          # Optional — live depth or dense point cloud (binary LE PLY)
├── notes.json              # Optional — structured measurements (mm/cm/m) & freeform notes
├── images/                 # Optional — original photographs for Mode B/C
│   ├── image_0001.jpg
│   └── image_0002.jpg
├── depth/                  # Optional — raw/processed depth frames + confidence maps
│   ├── frame_0001.depth
│   └── frame_0001.conf
├── calibration/            # Optional — camera intrinsics, extrinsics, distortion
│   └── camera.json
└── metadata/               # Optional — capture log, device telemetry, processing notes
    └── scan.json
```

Only files relevant to the scan mode need to be present (`manifest.json` is always required).

## 2. Coordinate Systems & Units

All internal AeroScan geometry (`model.glb`, `pointcloud.ply`, viewer, and stored poses) uses **one locked convention**:

| Component | Handedness | Up axis | Forward axis | Units |
|---|---|---|---|---|
| **AeroScan canonical / `.aeroscan`** | Right-handed | **+Y up** | **-Z forward** (+X right) | **metres** |
| **ARCore (Android)** | Right-handed | **+Y up** | **-Z forward** (+X right) | **metres** |
| **Three.js / glTF 2.0 (`model.glb`)** | Right-handed | **+Y up** | **-Z forward** (+X right, camera looks -Z) | **metres** |
| **COLMAP** | Right-handed | **+Y down** | **+Z forward** (+X right) | arbitrary (unscaled until aligned) |

### COLMAP ↔ AeroScan Conversion

To convert a point or camera-space vector from **COLMAP** (`+X right, +Y down, +Z forward`) to **AeroScan / ARCore / Three.js** (`+X right, +Y up, -Z forward`), rotate **180° about the X axis**:

$$
\begin{bmatrix} x' \\ y' \\ z' \end{bmatrix}
=
\begin{bmatrix}
1 & 0 & 0 \\
0 & -1 & 0 \\
0 & 0 & -1
\end{bmatrix}
\begin{bmatrix} x \\ y \\ z \end{bmatrix}
=
\begin{bmatrix} x \\ -y \\ -z \end{bmatrix}
$$

- The matrix `diag(1, -1, -1)` is orthogonal with determinant `+1` (proper rotation, preserves handedness) and is its own inverse.
- Never assume COLMAP reconstruction output is metric scale without explicit alignment against a known reference or validated ARCore trajectory.
- Always record the source convention in `calibration/camera.json` and `manifest.json` (`coordinate_system`).

## 3. `manifest.json` Schema (v1)

```json
{
  "schema_version": 1,
  "scan_id": "550e8400-e29b-41d4-a716-446655440000",
  "name": "Example Object",
  "scan_mode": "hybrid",
  "source_device": "Samsung Galaxy S25 Ultra",
  "created_at": "2026-12-19T14:25:00Z",
  "coordinate_system": "right_handed_y_up_neg_z_forward",
  "units": "metres",
  "reconstruction": {
    "status": "none",
    "engine": "colmap",
    "profile": null,
    "completed_at": null
  },
  "files": [
    {
      "path": "pointcloud.ply",
      "size_bytes": 1048576,
      "sha256": "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
    }
  ]
}
```

### Allowed `scan_mode` values
- `live_depth` — Mode A (ARCore Depth / Raw Depth live capture)
- `photogrammetry` — Mode B (photo set reconstructed on desktop via COLMAP)
- `hybrid` — Mode C (both stored separately until calibration & scale are validated)

### Allowed `reconstruction.status` values
- `none`, `queued`, `running`, `completed`, `failed`, `cancelled`

## 4. Security & Validation Rules

When importing or receiving a `.aeroscan` archive, the desktop app must reject:
- Corrupt or truncated ZIP archives.
- Missing or invalid `manifest.json` or unsupported `schema_version`.
- Absolute paths, `..` segments, or path traversal entries.
- Unexpected file paths/types outside the declared layout.
- Files exceeding configured size limits.
- SHA-256 mismatches against `manifest.json`.
- Duplicate `scan_id` overwrites without explicit confirmation or versioning.

Large binary assets are always stored on disk inside the configured storage directory on `D:`; SQLite stores metadata and file paths only.
