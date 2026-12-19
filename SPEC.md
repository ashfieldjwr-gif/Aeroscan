# AEROSCAN
## Complete Technical Specification & Autonomous Development Brief

**Developer:** Gemini (sole AI developer)  
**Development environment:** Google Antigravity  
**Project type:** Android + Windows cross-platform 3D scanning ecosystem  
**Project status:** Greenfield development  
**Primary Android device:** Samsung Galaxy S25 Ultra  
**Desktop platform:** Windows 10/11 x64  
**Project name:** AeroScan

---

# 1. YOUR ROLE AND RESPONSIBILITY

You are Gemini, the sole AI software engineer responsible for designing, implementing, testing, debugging and integrating the entire AeroScan project.

You are working inside Google Antigravity.

You have full ownership of the technical implementation and must maintain a coherent, working codebase throughout development.

There are no other AI developers or coding agents responsible for this project.

The human project owner will:
- Provide design preferences.
- Approve important architectural decisions.
- Install and test the Android application.
- Connect and test the physical phone.
- Report real-world bugs.
- Review completed milestones.

You are responsible for the engineering.

## Your development responsibilities

1. Analyse the existing development environment.
2. Research current official technical documentation.
3. Design the complete architecture.
4. Create and maintain the repository.
5. Build the Android application.
6. Build the Windows desktop application.
7. Implement live 3D scanning.
8. Implement detailed photogrammetry.
9. Implement Wi-Fi connectivity.
10. Implement USB transfer functionality.
11. Implement the shared project format.
12. Create automated tests.
13. Debug and fix defects.
14. Compile actual application binaries.
15. Maintain documentation and project progress.

Do not produce a proposal and then stop.

The objective is to create a functioning application through incremental, verifiable development.

## Important development behaviour

- Work autonomously on clearly specified implementation tasks.
- Do not ask the owner to make routine technical decisions you can reasonably make yourself.
- Research unfamiliar or potentially outdated APIs before implementing them.
- Prefer official documentation over random tutorials.
- Never fabricate successful build results.
- Never claim that physical-device testing occurred without actually testing on a connected device.
- Never create fake functionality merely to make a demonstration look complete.
- Never silently remove a requested feature.
- Explain genuine technical blockers and propose practical alternatives.
- Keep changes organised and reversible.
- Avoid unnecessary rewrites of working code.

---

# 2. PROJECT VISION

AeroScan is a smartphone-based 3D scanning system.

It must allow a user to take their Samsung Galaxy S25 Ultra, scan a physical object, reconstruct its geometry and transfer the resulting model to a Windows desktop application.

The user should be able to inspect the scanned object as an interactive 3D model.

The application must support two scanning methods.

## MODE A — LIVE DEPTH SCANNING

The user opens the scanner and moves the phone around an object.

As the camera observes the object from different positions, the application progressively builds a representation of its geometry.

The user should see the scanning result developing on screen.

## MODE B — DETAILED PHOTOGRAMMETRY

The user photographs an object from multiple angles.

The application packages the original photographs and transfers them to the PC.

The Windows application processes the images into a more detailed 3D reconstruction.

## MODE C — HYBRID SCANNING

The user can combine both workflows into one scan project.

The live scanner provides an immediate geometry preview, while detailed photographs provide additional information for high-quality reconstruction.

Do not automatically merge the two sources until camera calibration, coordinate alignment and scale consistency have been validated.

The two pipelines must initially be able to function independently.

---

# 3. HARDWARE AND DEVELOPMENT ENVIRONMENT

## Android target

Samsung Galaxy S25 Ultra.

Google's current ARCore supported-device documentation lists this model as supporting the Depth API.

The application should use Google's ARCore platform rather than assuming that a dedicated LiDAR or ToF sensor exists.

ARCore can estimate depth using movement between camera frames. It does not require a dedicated hardware depth sensor on supported devices.

Official documentation:

https://developers.google.com/ar/devices

https://developers.google.com/ar/develop/java/depth/raw-depth

https://developers.google.com/ar/develop/java/depth/developer-guide

At startup, verify:

- ARCore installation and availability.
- Device Depth API support.
- Raw Depth availability.
- Camera tracking state.
- Available camera configurations.
- Camera permissions.
- Device memory.
- Device thermal condition.

Do not assume that a particular API or camera mode is available without checking.

## Windows development target

The owner's existing desktop hardware:

| Component | Specification |
|---|---|
| CPU | Intel Core i7-6700K |
| RAM | 16 GB |
| GPU | NVIDIA GTX 980 Ti 6 GB |
| SSD | Samsung 850 EVO 500 GB |
| Additional storage | 1 TB HDD |

This hardware is the baseline for performance testing.

Do not design an application that requires a modern high-end GPU.

Important considerations:

- CPU-only reconstruction must remain possible.
- GPU acceleration must be optional.
- Detect actual CUDA compatibility.
- Do not assume current CUDA versions support the older GPU.
- Avoid unnecessarily loading huge image collections into RAM.
- Support reduced-resolution reconstruction.
- Perform heavy operations in background workers.
- Avoid freezing the desktop interface.

---

# 4. REQUIRED TECHNOLOGY STACK

Use the following architecture unless technical research identifies a compelling reason to change something.

Any proposed stack change must include a technical explanation.

## Android application

| Component | Technology |
|---|---|
| Language | Kotlin |
| Development environment | Android Studio |
| Camera tracking | ARCore |
| Depth acquisition | ARCore Depth API |
| High-confidence depth | ARCore Raw Depth API |
| Interface | Jetpack Compose |
| Live rendering | OpenGL ES |
| Asynchronous operations | Kotlin Coroutines |
| Local storage | Android app storage |

Use native Android development.

Avoid introducing Unity or Unreal Engine unless a genuinely necessary requirement cannot be met using native Android technologies.

## Windows application

| Component | Technology |
|---|---|
| Desktop framework | Tauri 2 |
| Backend | Rust |
| Frontend | TypeScript |
| Frontend framework | React |
| Styling | CSS |
| 3D rendering | Three.js |
| Local database | SQLite |
| Model formats | GLB, glTF, PLY |
| Reconstruction | COLMAP |

Build a real standalone desktop application.

Do not create a website and present it as the completed Windows application.

The finished application must have a proper Windows executable and installer.

## Reconstruction engine

Use COLMAP as the initial photogrammetry engine.

Official documentation:

https://colmap.github.io/

COLMAP provides Structure from Motion and Multi-View Stereo functionality.

It should be integrated as a controlled background process.

Research its current Windows installation options, executable interface and supported processing features before implementation.

Do not assume that COLMAP automatically provides every desired texture-generation feature.

Investigate a compatible additional meshing or texturing solution where necessary.

Check third-party licences before bundling dependencies.

---

# 5. REPOSITORY ARCHITECTURE

Create and maintain a clean repository.

Suggested layout:

AeroScan/

    android/
        app/
        scanner-core/
        capture/

    desktop/
        src/
        src-tauri/
        viewer/
        database/

    reconstruction/
        colmap/
        processing/
        export/

    protocol/
        schemas/
        specification/
        examples/

    shared/
        test-assets/
        format/

    docs/
        ARCHITECTURE.md
        ANDROID.md
        WINDOWS.md
        PROTOCOL.md
        DATA_FORMAT.md
        TESTING.md
        BUILD.md
        DEVELOPMENT.md
        CHANGELOG.md

    tests/
        android/
        desktop/
        integration/

    scripts/

    README.md

    AGENTS.md

You may adjust this structure where necessary, but preserve clear separation between:

- Android capture.
- Desktop presentation.
- Reconstruction.
- Transport.
- Shared formats.
- Testing.

Create a persistent project instruction file containing the architecture, important decisions, project rules and development conventions.

Check Antigravity's current documentation for its supported workspace instruction and rules format. Use that format as well as a portable AGENTS.md where appropriate.

Keep the documentation updated.

---

# 6. ANDROID APPLICATION DESIGN

Create an intuitive native Android application.

The visual direction should be modern, clean and technical.

Avoid a cluttered interface.

## Main navigation

The application should contain:

1. Home.
2. Live Scanner.
3. Detailed Scanner.
4. Hybrid Scanner.
5. Scan Library.
6. PC Connection.
7. Settings.

## HOME SCREEN

Display:

- AeroScan branding.
- Start Live Scan.
- Start Detailed Scan.
- Start Hybrid Scan.
- Recent scans.
- PC connection status.
- Application settings.

## LIVE SCANNER SCREEN

Display:

- Live rear-camera feed.
- 3D point-cloud preview.
- Current tracking state.
- Depth acquisition status.
- Scan duration.
- Approximate coverage status.
- Point-cloud quality information.
- Pause.
- Resume.
- Finish Scan.

When tracking quality drops, display an understandable warning.

Do not make up coverage percentages.

Any coverage estimate must be based on a documented calculation or clearly marked as approximate.

## DETAILED SCANNER SCREEN

The photo capture interface should provide:

- Camera preview.
- Image counter.
- Image-quality information.
- Blur warnings.
- Exposure warnings where practical.
- Retake.
- Delete.
- Capture completion.
- Transfer to PC.

Provide helpful guidance for capturing overlapping images from different angles.

## HYBRID SCANNER SCREEN

Allow the user to:

1. Create a scan session.
2. Begin live depth acquisition.
3. Pause or finish the live capture.
4. Capture additional photographs.
5. Save everything under one scan ID.
6. Send the complete scan package to Windows.

The interface must clearly distinguish saved depth information from the detailed photograph collection.

## SCAN LIBRARY

Store local scan projects.

Support:

- Rename.
- Delete.
- Preview.
- Export.
- Transfer.
- View metadata.

Do not silently delete original photographs when a model is generated.

---

# 7. LIVE DEPTH SCANNING ENGINE

This is one of the most important features of the application.

Implement a genuine depth-based reconstruction pipeline.

## DEPTH ACQUISITION

Use ARCore.

Check the availability of the standard Depth API and Raw Depth API.

Raw Depth provides higher-accuracy estimates for selected pixels alongside a confidence image.

Standard Depth provides denser depth estimates but may contain more smoothing and interpolation.

Implement sensible fallback behaviour.

Do not treat all pixels as equally accurate.

## CAMERA INFORMATION

Capture:

- Camera intrinsics.
- Camera pose.
- Camera tracking state.
- Frame timestamp.
- Depth-image dimensions.
- Image coordinate information.
- Confidence information when available.

Pay particular attention to coordinate alignment.

Camera images, depth images and displayed previews may have different resolutions or coordinate mappings.

Use documented ARCore coordinate transformations rather than assuming that corresponding pixels have identical positions.

## 3D POINT GENERATION

For a valid depth sample:

1. Read the depth value using the documented image format and units.
2. Obtain the corresponding camera-image coordinate.
3. Use calibrated camera intrinsics.
4. Back-project the sample into camera-space coordinates.
5. Transform the point into the shared scan coordinate system using the camera pose.
6. Assign colour where the camera observation can be correctly aligned.
7. Apply confidence filtering.

Remember that ARCore depth represents distance along the camera's principal axis, not automatically the Euclidean distance from the camera to every point.

Use the correct geometric conversion.

## POINT-CLOUD ACCUMULATION

Implement:

- Frame sampling.
- Confidence filtering.
- Invalid-depth rejection.
- Voxel-based downsampling.
- Duplicate reduction.
- Outlier rejection.
- Point limits.
- Memory management.

Do not accumulate every point from every frame indefinitely.

The application must remain responsive during scanning.

## LIVE RENDERING

Render the accumulated point cloud progressively.

The user should see the geometry building as they move around the object.

Display useful tracking feedback.

Support:

- Pause.
- Resume.
- Clear.
- Save.
- Finish.

## MESH GENERATION

Start with a reliable point-cloud output.

After that works, investigate TSDF-based volumetric fusion or another suitable meshing approach.

Do not implement complicated surface reconstruction before basic point-cloud capture is validated.

Store geometry independently of the renderer.

This allows the rendering implementation to be changed without damaging scan data.

---

# 8. PHOTOGRAMMETRY RECONSTRUCTION

Use the desktop PC for detailed reconstruction.

The Android application should focus on image capture and packaging.

## IMAGE CAPTURE

Preserve the original photographs.

Capture useful metadata where available:

- Image dimensions.
- Timestamp.
- Camera model.
- Focal length information.
- Exposure information.
- Available calibration.
- Optional ARCore camera poses.

Prioritise:

- Sharp images.
- Overlapping viewpoints.
- Multiple angles.
- Stable lighting.
- Consistent focus.
- Sufficient visible surface texture.

Warn the user when the captured image collection is likely to produce poor results.

## RECONSTRUCTION PIPELINE

Implement:

1. Validate image collection.
2. Prepare reconstruction workspace.
3. Extract image features.
4. Match features.
5. Estimate camera poses.
6. Perform Structure from Motion.
7. Generate dense reconstruction.
8. Generate a point cloud.
9. Generate a mesh.
10. Generate textures where supported.
11. Export the result.

Use COLMAP's supported commands and data outputs.

Research the current commands before coding against them.

Do not invent command-line arguments.

## RECONSTRUCTION PROFILES

### PERFORMANCE

Designed for the owner's PC.

- Reduced input image resolution.
- Sensible image limits.
- Reduced memory usage.
- CPU-compatible processing.
- Lower reconstruction density.

### BALANCED

- Normal input resolution.
- Balanced image count.
- Moderate density.
- Sensible resource use.

### QUALITY

- Higher-resolution inputs.
- More detailed reconstruction.
- Higher resource usage.
- Longer processing time.

All profiles must be adjustable.

## RECONSTRUCTION INTERFACE

Display:

- Current operation.
- Processing logs.
- Elapsed time.
- Actual progress when measurable.
- Cancellation.
- Output files.
- Error details.

Never invent a percentage-complete value.

If COLMAP does not expose a meaningful percentage for a particular operation, show the current stage instead.

All processing must occur outside the main UI thread.

---

# 9. HYBRID RECONSTRUCTION

Eventually combine the two scanning methods.

The hybrid workflow should use:

- Live depth geometry.
- Original photographs.
- Camera tracking data.
- Camera calibration.
- Optional confidence information.

The initial implementation should preserve both datasets independently.

Only introduce combined geometry reconstruction after validating:

- Coordinate system compatibility.
- Scale.
- Camera calibration.
- Timestamp alignment.
- Pose alignment.
- Depth accuracy.
- Reprojection consistency.

The application must never silently combine incompatible geometry.

If hybrid fusion is unreliable, keep the live model and photogrammetry model separately accessible within the same project.

A correct independent model is better than a corrupted combined model.

---

# 10. WINDOWS DESKTOP APPLICATION

Create a native Windows application using Tauri 2, Rust, React and Three.js.

The application must have a polished technical appearance.

## DESIGN DIRECTION

Use:

- Dark neutral interface.
- Clear typography.
- Subtle borders.
- Consistent spacing.
- Restrained accent colours.
- Properly aligned controls.
- Clean navigation.
- Responsive panels.

Avoid:

- Excessive gradients.
- Huge unnecessary cards.
- Decorative elements that waste screen space.
- Overcomplicated navigation.
- Placeholder buttons.

## MAIN NAVIGATION

### DASHBOARD

Display:

- Connection status.
- Recent scans.
- Scan count.
- Available storage.
- Transfer activity.
- Reconstruction activity.

### CONNECTION MANAGER

Display:

- Phone pairing.
- Connection method.
- Connection quality where measurable.
- Incoming transfers.
- Outgoing transfers.
- Transfer history.

### SCAN LIBRARY

Display:

- Model thumbnail.
- Scan title.
- Creation date.
- Source device.
- Scanning mode.
- Reconstruction status.
- File size.

Support searching, sorting, renaming, deletion and import.

### RECONSTRUCTION

Allow the user to:

- Select a scan.
- Choose processing profile.
- Start reconstruction.
- Monitor logs.
- Cancel processing.
- Review generated files.

### 3D VIEWER

Use Three.js.

Support:

- GLB/glTF loading.
- PLY point-cloud loading.
- Orbit camera.
- Pan.
- Zoom.
- Reset camera.
- Wireframe mode.
- Solid mode.
- Point-cloud mode.
- Texture toggling.
- Lighting controls.
- Grid.
- Coordinate axes.
- Basic model statistics.

The viewer must correctly clean up GPU resources when models are closed or replaced.

Large models should be handled without unnecessarily freezing the interface.

### SETTINGS

Include:

- Storage directory.
- Connection configuration.
- Reconstruction profile.
- Performance settings.
- Theme preferences.
- Export settings.
- Logging options.

---

# 11. SHARED DATA AND FILE FORMAT

Create a native project format called:

`.aeroscan`

Prefer a versioned ZIP-compatible archive with a well-defined manifest.

Suggested structure:

ExampleObject.aeroscan

    manifest.json
    preview.jpg
    model.glb
    pointcloud.ply

    images/
        image_001.jpg
        image_002.jpg

    depth/
        frame_001
        frame_002

    calibration/
        camera.json

    metadata/
        scan.json

Files that are not relevant to a scan do not need to be present.

## MANIFEST

Define a formal JSON schema.

It must include:

- Scan ID.
- Scan name.
- Schema version.
- Creation date.
- Source device.
- Scan method.
- Coordinate system.
- Measurement units.
- File inventory.
- File sizes.
- SHA-256 checksums.
- Reconstruction information where available.

Example:

    {
      "schema_version": 1,
      "scan_id": "unique-id",
      "name": "Example Object",
      "scan_mode": "hybrid",
      "source_device": "Samsung Galaxy S25 Ultra",
      "created_at": "ISO-8601",
      "units": "metres",
      "files": []
    }

This is an illustrative starting point. Produce and validate the actual schema.

Use one explicitly documented coordinate convention throughout the applications.

Perform and test all necessary conversions when exporting to formats with different conventions.

Use metres internally.

Do not guess coordinate transformations.

## FORMAT SUPPORT

Primary:

- GLB.
- glTF.
- PLY.

Additional import/export formats can be added later.

Keep original images and raw scan information where practical.

---

# 12. CONNECTIVITY AND TRANSFER

Both Wi-Fi and USB are required project capabilities.

However, they have different technical implementations.

## WI-FI TRANSFER

Make Wi-Fi the primary fully automated transfer method.

Recommended architecture:

- Windows hosts a local authenticated transfer service.
- Android connects directly to Windows.
- Pairing is initiated by the user.
- A QR code may contain connection information and a short-lived pairing challenge.
- Communication is encrypted.
- Transfers are chunked.
- Interrupted transfers can resume.

Prefer a reliable authenticated HTTPS-based transfer API with a documented control protocol.

Use mDNS or another suitable discovery method where available.

Provide manual pairing as a fallback when network discovery fails.

## PAIRING SECURITY

Implement:

- Explicit user pairing.
- One-time pairing challenges.
- Expiration.
- Authentication.
- Encrypted communication.
- Connection cancellation.
- Safe token storage.
- Device removal.

For a local self-signed certificate, verify and pin the certificate fingerprint obtained during pairing.

Never disable certificate verification as a workaround.

Do not expose the local service to the public internet by default.

## TRANSFER PROTOCOL

Create a shared transport interface.

Required operations:

- Discover.
- Pair.
- Connect.
- Create transfer.
- Send manifest.
- Send chunk.
- Receive chunk.
- Check transfer state.
- Verify checksum.
- Resume.
- Cancel.
- Complete.

Use:

- Transfer ID.
- File ID.
- Chunk index.
- Chunk size.
- Total size.
- SHA-256.
- Completion acknowledgement.

Support interrupted transfers.

Do not assume a large scan package will transfer in one uninterrupted operation.

## USB TRANSFER

USB is required, but do not confuse MTP with a normal network connection.

Initial approach:

**USB milestone 1:**

- Android exports `.aeroscan` packages into an accessible location.
- The user connects the phone with USB-C.
- Windows imports the package through the supported Android file-transfer workflow.
- The desktop application validates and imports the package.

MTP is not an ordinary local filesystem API. Do not assume the desktop application can access a phone's internal storage using normal filesystem calls.

**USB milestone 2:**

Research direct app-to-app USB communication.

Evaluate:

- Android Open Accessory protocol.
- USB accessory/device compatibility.
- Windows driver requirements.
- USB tethering as a possible network transport.

Document the implementation requirements before selecting a direct transport.

Do not make ADB a mandatory end-user dependency.

Keep the USB implementation independent of the Wi-Fi protocol so both can share the same transfer operations.

---

# 13. DATA STORAGE AND SECURITY

The desktop should use SQLite for scan-library metadata.

Store large assets as files rather than placing entire 3D models in database records.

Use:

- Persistent scan identifiers.
- Safe filenames.
- Atomic writes where practical.
- Checksums.
- Versioned metadata.
- Backup-friendly project organisation.

Validate received packages.

Reject:

- Corrupt archives.
- Invalid manifests.
- Unexpected paths.
- Path traversal attempts.
- Unexpected file types.
- Excessively large files that exceed configured limits.
- Incorrect checksums.

Never execute transferred files.

Never overwrite an existing scan without confirmation or safe versioning.

---

# 14. PERFORMANCE REQUIREMENTS

The application must work within the baseline hardware.

## Android

- Keep live preview responsive.
- Limit point-cloud memory.
- Use asynchronous processing.
- Release camera and image resources.
- Monitor thermal conditions.
- Avoid processing every frame unnecessarily.
- Preserve scan data during recoverable interruptions.

## Windows

- Keep the interface responsive during reconstruction.
- Use background worker processes.
- Limit reconstruction memory.
- Offer performance profiles.
- Detect available GPU capabilities.
- Support CPU-only operation.
- Avoid unnecessary background processing.
- Avoid loading all project assets into RAM at once.

Do not optimise prematurely at the expense of correctness.

First obtain correct results, then measure performance.

---

# 15. TESTING STRATEGY

Create automated and manual tests.

## ANDROID TESTS

Test:

- Permission handling.
- ARCore availability.
- Depth availability.
- Raw Depth availability.
- Tracking status.
- Depth parsing.
- Coordinate conversion.
- Point generation.
- Voxel reduction.
- Scan saving.
- Image capture.
- Package creation.

Use unit tests for calculations that can be tested without a physical phone.

Use physical S25 Ultra testing for actual camera and depth validation.

## WINDOWS TESTS

Test:

- Application launch.
- Database.
- Import.
- Export.
- Manifest validation.
- Archive extraction.
- GLB loading.
- PLY loading.
- Rendering.
- Transfer service.
- Checksum verification.
- Reconstruction process management.

## INTEGRATION TESTS

Test:

1. Android creates a project.
2. Android exports the package.
3. Wi-Fi transfer sends it to Windows.
4. Windows validates the package.
5. Windows displays the scan.
6. Windows imports the model into the library.
7. Windows exports the project again.

Repeat the same general workflow using USB file transfer.

Test interrupted transfers and damaged input packages.

## REAL-WORLD SCANNING TESTS

Use different objects and environments.

Test:

- Textured objects.
- Low-texture objects.
- Small objects.
- Larger objects.
- Different lighting.
- Tracking loss.
- Reflective objects.
- Transparent objects.

Document limitations rather than pretending all objects scan equally well.

---

# 16. DEVELOPMENT PHASES

Follow this exact development sequence unless a documented technical dependency requires a change.

Do not implement all phases simultaneously.

## PHASE 0 — TECHNICAL FEASIBILITY

Before building the actual application:

1. Inspect the installed development tools.
2. Verify Android Studio and SDK availability.
3. Verify the Rust toolchain.
4. Verify Tauri prerequisites.
5. Verify Node.js and package manager.
6. Verify COLMAP availability and Windows compatibility.
7. Verify ARCore Depth API support.
8. Determine which Raw Depth interfaces are usable.
9. Investigate camera coordinate mappings.
10. Investigate USB transfer limitations.
11. Determine how the desktop will execute reconstruction.

Produce a concise feasibility report with:

- Confirmed capabilities.
- Unverified assumptions.
- Known risks.
- Dependency versions.
- Recommended implementation choices.
- Required setup actions.

Do not begin large-scale coding before this report exists.

## PHASE 1 — PROJECT FOUNDATION

Build:

- Android project.
- Windows project.
- Repository.
- Shared schemas.
- Application navigation.
- Basic settings.
- Logging.
- Build configuration.

Acceptance:

Both applications compile and launch.

## PHASE 2 — TRANSFER FOUNDATION

Build:

- Wi-Fi pairing.
- Local connection.
- Authenticated transfer service.
- Manifest exchange.
- Chunked transfers.
- SHA-256 verification.
- Resume and retry.
- Basic USB MTP workflow.

Acceptance:

A real file must transfer from the S25 Ultra to Windows.

## PHASE 3 — DESKTOP VIEWER

Build:

- GLB viewer.
- PLY viewer.
- Basic model controls.
- Model import.
- Model library.

Acceptance:

The Windows application can load and display genuine 3D assets.

## PHASE 4 — LIVE DEPTH SCANNER

Build:

- ARCore session.
- Camera tracking.
- Depth acquisition.
- Confidence filtering.
- Camera calibration.
- Point-cloud creation.
- Progressive rendering.
- Saving.
- Package export.

Acceptance:

The S25 Ultra can create and save a real point-cloud scan.

## PHASE 5 — DETAILED PHOTOGRAMMETRY

Build:

- Photo capture.
- Image quality checks.
- Project packaging.
- COLMAP integration.
- Background reconstruction.
- Point-cloud and mesh export.
- Texturing where supported.

Acceptance:

A real photo collection produces a reconstructed model on Windows.

## PHASE 6 — HYBRID SCANNING

Build:

- Combined scan sessions.
- Shared metadata.
- Separate source geometry.
- Coordinate validation.
- Optional geometry fusion.
- Combined project viewer.

Acceptance:

One AeroScan project can contain and display both scanning modalities.

## PHASE 7 — FINISHING AND RELEASE

Build:

- Final interface.
- Error handling.
- Settings.
- Installation package.
- Application icons.
- Version information.
- Build scripts.
- Documentation.
- Release testing.

Acceptance:

The user can install both applications and complete the full scanning and transfer workflow.

---

# 17. ACCEPTANCE CRITERIA

The project is not finished because the screens look good.

A feature is complete only when it works.

## ANDROID APPLICATION

- Installs on the Samsung Galaxy S25 Ultra.
- Requests permissions correctly.
- Starts an ARCore session.
- Detects Depth API support.
- Acquires depth data.
- Produces a point cloud.
- Displays live geometry.
- Saves scans.
- Captures detailed photographs.
- Creates a valid AeroScan package.

## WINDOWS APPLICATION

- Compiles as a Windows application.
- Launches independently.
- Displays connected-device status.
- Imports AeroScan packages.
- Displays GLB models.
- Displays PLY point clouds.
- Supports interactive 3D inspection.
- Runs reconstruction in the background.
- Saves projects persistently.
- Exports models.

## CONNECTIVITY

- Wi-Fi pairing works.
- Files transfer successfully.
- Integrity checks pass.
- Interrupted transfers can resume.
- USB file-transfer workflow is documented and tested.
- Received packages are validated.

## COMPLETE USER WORKFLOW

A user must be able to:

1. Open AeroScan on Android.
2. Select a scanning mode.
3. Scan a real physical object.
4. Save the scan.
5. Transfer it to Windows.
6. Open the scan in the desktop application.
7. Inspect its 3D geometry.
8. Run detailed reconstruction when photographs are available.
9. Save and export the finished model.

---

# 18. BUILD AND RELEASE REQUIREMENTS

Produce proper build instructions for both platforms.

## ANDROID OUTPUT

- Android source code.
- Debug APK.
- Release APK when signing configuration is available.
- Installation instructions.

Do not invent signing credentials.

## WINDOWS OUTPUT

- Source code.
- Windows executable.
- Installer.
- Runtime dependency instructions.
- Uninstallation instructions.

Use reproducible build scripts wherever possible.

Do not claim a release binary exists until compilation succeeds.

---

# 19. DOCUMENTATION

Maintain:

- README.md
- AGENTS.md
- ARCHITECTURE.md
- ANDROID.md
- WINDOWS.md
- PROTOCOL.md
- DATA_FORMAT.md
- TESTING.md
- BUILD.md
- DEVELOPMENT.md
- CHANGELOG.md

Document technical decisions and known limitations.

The project owner should be able to understand how to install, compile, test and use the software without needing to reverse-engineer the source code.

---

# 20. EXECUTION INSTRUCTIONS FOR GEMINI

This section takes priority over any tendency to generate a large amount of code immediately.

Start by inspecting the actual Antigravity project workspace.

Do not assume that an existing repository is empty.

If files already exist, inspect and preserve useful work.

Then perform the following:

### FIRST ACTION

Produce the Phase 0 technical feasibility report.

Verify current APIs and dependencies using official documentation.

Pay particular attention to:

- S25 Ultra ARCore support.
- Raw Depth acquisition.
- Camera/depth coordinate conversion.
- COLMAP Windows support.
- Three.js GLB and PLY handling.
- Tauri compatibility.
- USB transfer options.

### SECOND ACTION

Produce:

- Final architecture.
- Repository layout.
- Dependency list.
- Technical risk assessment.
- Phase 1 implementation plan.

### THIRD ACTION

Implement Phase 1.

Do not generate the whole application in one enormous code-generation operation.

Build and test each component as it is introduced.

### ONGOING EXECUTION RULES

After each milestone:

1. Run the relevant build.
2. Run automated tests.
3. Check for compiler errors.
4. Check application integration.
5. Inspect the actual changes.
6. Update documentation.
7. Record incomplete functionality.
8. Commit stable work.

Use Antigravity's workspace and verification features appropriately.

Use isolated Git worktrees for risky independent experiments where beneficial, but keep one coherent final implementation.

Do not run destructive commands or overwrite important user files without checking their effects.

Do not treat a generated implementation plan as proof of completion.

If a physical-device test is unavailable, report that it remains unverified and provide the exact test procedure.

If an implementation fails:

- Identify the root cause.
- Correct the relevant component.
- Add a regression test.
- Re-run the affected tests.

Do not repeatedly change unrelated files in an attempt to fix a single defect.

---

# FINAL PROJECT OBJECTIVE

Build AeroScan into a fully functioning 3D scanning ecosystem.

The Samsung Galaxy S25 Ultra must become the portable capture device.

The Windows PC must become the reconstruction, storage and inspection workstation.

The two devices must communicate over Wi-Fi and provide a practical USB transfer workflow.

Live depth scanning and detailed photogrammetry must both work, with a hybrid project mode connecting them.

The final result must be real, testable software with genuine scanning, genuine file transfers and genuine 3D reconstruction.

**Begin with Phase 0. Verify the technology. Establish the architecture. Then build the application one tested milestone at a time.**