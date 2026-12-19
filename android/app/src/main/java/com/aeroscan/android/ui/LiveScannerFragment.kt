package com.aeroscan.android.ui

import android.Manifest
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.aeroscan.android.R
import com.aeroscan.android.ar.ArCoreCapabilityChecker
import com.aeroscan.android.databinding.DialogSaveScanBinding
import com.aeroscan.android.databinding.FragmentLiveScannerBinding
import com.aeroscan.android.gl.LiveTelemetry
import com.aeroscan.android.gl.LiveViewMode
import com.aeroscan.android.gl.MeshDisplayMode
import com.aeroscan.android.gl.ScanPreviewRenderer
import com.aeroscan.android.scan.CaptureState
import com.aeroscan.android.scan.DepthFramePayload
import com.aeroscan.android.scan.MeasurementEntry
import com.aeroscan.android.scan.QualityPreset
import com.aeroscan.android.scan.ScanAccumulator
import com.aeroscan.android.scan.ScanStats
import com.aeroscan.android.storage.ScanStorage
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class LiveScannerFragment : Fragment(), DisplayManager.DisplayListener {

    private var _binding: FragmentLiveScannerBinding? = null
    private val binding get() = _binding!!

    private lateinit var renderer: ScanPreviewRenderer
    private val accumulator = ScanAccumulator(QualityPreset.STANDARD)
    private val scanExecutor = Executors.newSingleThreadExecutor()
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val frameInFlight = AtomicBoolean(false)

    private var session: Session? = null
    private var depthApiSupported = false
    private var rawDepthApiSupported = false
    private var currentMode: LiveViewMode = LiveViewMode.CAMERA
    private var currentPreset: QualityPreset = QualityPreset.STANDARD
    private var captureState: CaptureState = CaptureState.IDLE
    private var meshOverlayState: Int = 0 // 0=Wire, 1=Solid, 2=Points, 3=Off
    private var lastSubmittedVersion = -1L
    private var latestStats = ScanStats()

    private val displayManager: DisplayManager
        get() = requireContext().getSystemService(Context.DISPLAY_SERVICE) as DisplayManager

    private val requestCameraPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && isResumed) {
            startOrResumeArSession()
        }
        updatePermissionButton()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentLiveScannerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        renderer = ScanPreviewRenderer(
            onTelemetry = { telemetry ->
                activity?.runOnUiThread {
                    if (_binding != null) renderTelemetry(telemetry)
                }
            },
            onDepthFrameForScan = { payload ->
                enqueueDepthIntegration(payload)
            }
        )
        binding.scanSurfaceView.attachRenderer(renderer)
        renderer.updateDisplayRotation(currentDisplayRotation())

        binding.btnModeCamera.setOnClickListener { selectMode(LiveViewMode.CAMERA) }
        binding.btnModeDepth.setOnClickListener { selectMode(LiveViewMode.DEPTH) }
        binding.btnModeRawDepth.setOnClickListener { selectMode(LiveViewMode.RAW_DEPTH) }
        binding.btnModeGrid.setOnClickListener { selectMode(LiveViewMode.GRID) }
        binding.btnMeshStyle.setOnClickListener { cycleMeshOverlayStyle() }

        binding.btnPresetLow.setOnClickListener { selectPreset(QualityPreset.LOW) }
        binding.btnPresetStd.setOnClickListener { selectPreset(QualityPreset.STANDARD) }
        binding.btnPresetDetailed.setOnClickListener { selectPreset(QualityPreset.DETAILED) }

        binding.btnStartScan.setOnClickListener { onStartOrResumeScan() }
        binding.btnPauseScan.setOnClickListener { onPauseScan() }
        binding.btnStopSave.setOnClickListener { onStopAndSavePrompt() }

        binding.btnRequestCamera.setOnClickListener {
            if (!ArCoreCapabilityChecker.hasCameraPermission(requireContext())) {
                requestCameraPermission.launch(Manifest.permission.CAMERA)
            } else {
                startOrResumeArSession()
            }
        }

        updateModeButtonStates()
        updatePresetButtons()
        updateCaptureButtons()
        updatePermissionButton()
    }

    override fun onResume() {
        super.onResume()
        displayManager.registerDisplayListener(this, null)
        renderer.updateDisplayRotation(currentDisplayRotation())
        binding.scanSurfaceView.onResume()

        if (ArCoreCapabilityChecker.hasCameraPermission(requireContext())) {
            startOrResumeArSession()
        } else {
            binding.badgeTracking.text = "Camera permission required"
        }
        updatePermissionButton()
    }

    override fun onPause() {
        displayManager.unregisterDisplayListener(this)
        if (captureState == CaptureState.SCANNING) {
            captureState = CaptureState.PAUSED
            renderer.setCaptureActive(false, preferRawDepth())
            updateCaptureButtons()
        }
        // Per ARCore docs: pause GLSurfaceView BEFORE pausing Session.
        binding.scanSurfaceView.onPause()
        session?.let { s ->
            try {
                s.pause()
            } catch (_: Throwable) {
                // Safe pause
            }
        }
        super.onPause()
    }

    override fun onDestroyView() {
        renderer.setCaptureActive(false, false)
        renderer.setSession(null)
        session?.let { s ->
            try {
                s.close()
            } catch (_: Throwable) {
                // Safe close
            }
        }
        session = null
        scanExecutor.shutdownNow()
        ioExecutor.shutdown()
        super.onDestroyView()
        _binding = null
    }

    override fun onDisplayAdded(displayId: Int) = Unit
    override fun onDisplayRemoved(displayId: Int) = Unit
    override fun onDisplayChanged(displayId: Int) {
        if (_binding != null) {
            renderer.updateDisplayRotation(currentDisplayRotation())
        }
    }

    private fun startOrResumeArSession() {
        val ctx = context ?: return
        val availability = try {
            ArCoreApk.getInstance().checkAvailability(ctx)
        } catch (_: Throwable) {
            ArCoreApk.Availability.UNKNOWN_ERROR
        }

        if (availability != ArCoreApk.Availability.SUPPORTED_INSTALLED) {
            binding.badgeTracking.text = "ARCore: ${availability.name}"
            binding.textLiveNotes.text =
                "Google Play Services for AR is required for live scanning."
            return
        }

        try {
            if (session == null) {
                val created = Session(ctx)
                depthApiSupported = created.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
                rawDepthApiSupported = created.isDepthModeSupported(Config.DepthMode.RAW_DEPTH_ONLY)
                session = created
                applySessionConfig(created, currentMode, currentPreset)
                renderer.setSession(created)
                updateModeButtonStates()
            } else {
                applySessionConfig(session!!, currentMode, currentPreset)
            }
            session?.resume()
            renderer.updateDisplayRotation(currentDisplayRotation())
        } catch (e: Exception) {
            binding.badgeTracking.text = "ARCore error"
            binding.textLiveNotes.text = "Unable to start ARCore session: ${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private fun preferRawDepth(): Boolean {
        if (!rawDepthApiSupported) return false
        return currentMode == LiveViewMode.RAW_DEPTH || currentPreset == QualityPreset.DETAILED
    }

    private fun selectPreset(preset: QualityPreset) {
        if (captureState == CaptureState.SCANNING) return
        currentPreset = preset
        accumulator.setPreset(preset)
        updatePresetButtons()

        val activeSession = session
        if (activeSession != null && currentMode != LiveViewMode.GRID) {
            binding.scanSurfaceView.queueEvent {
                try {
                    applySessionConfig(activeSession, currentMode, preset)
                } catch (_: Exception) {
                }
            }
        }
        binding.textLiveNotes.text = String.format(
            Locale.US,
            "%s: %.1f cm voxel · step %dpx · edge ≤ %.1f cm",
            preset.label,
            preset.voxelSizeM * 100f,
            preset.pixelStep,
            preset.maxEdgeJumpM * 100f
        )
    }

    private fun onStartOrResumeScan() {
        if (!ArCoreCapabilityChecker.hasCameraPermission(requireContext())) {
            requestCameraPermission.launch(Manifest.permission.CAMERA)
            return
        }
        if (session == null) {
            startOrResumeArSession()
        }
        if (!depthApiSupported && !rawDepthApiSupported) {
            binding.textLiveNotes.text = "This device does not support ARCore Depth or Raw Depth."
            return
        }

        if (captureState == CaptureState.IDLE) {
            accumulator.reset()
            lastSubmittedVersion = -1L
            latestStats = ScanStats()
            renderer.submitLiveMesh(null)
            updateMeshStatsBadge(latestStats)
        }

        captureState = CaptureState.SCANNING
        if (currentMode == LiveViewMode.GRID) {
            selectMode(if (preferRawDepth()) LiveViewMode.RAW_DEPTH else LiveViewMode.DEPTH)
        } else {
            val activeSession = session
            if (activeSession != null) {
                binding.scanSurfaceView.queueEvent {
                    try {
                        applySessionConfig(activeSession, currentMode, currentPreset)
                    } catch (_: Exception) {
                    }
                }
            }
        }
        renderer.setCaptureActive(true, preferRawDepth())
        updatePresetButtons()
        updateCaptureButtons()
    }

    private fun onPauseScan() {
        if (captureState != CaptureState.SCANNING) return
        captureState = CaptureState.PAUSED
        renderer.setCaptureActive(false, preferRawDepth())
        updatePresetButtons()
        updateCaptureButtons()
    }

    private fun onStopAndSavePrompt() {
        captureState = CaptureState.PAUSED
        renderer.setCaptureActive(false, preferRawDepth())
        updatePresetButtons()
        updateCaptureButtons()

        val snapshot = accumulator.buildSnapshot()
        val stats = accumulator.getStats()
        if (snapshot.isEmpty) {
            Toast.makeText(
                requireContext(),
                "No depth geometry captured yet. Move around an object while scanning.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val dialogBinding = DialogSaveScanBinding.inflate(layoutInflater)
        dialogBinding.textSaveSummary.text = String.format(
            Locale.US,
            "%s · %d frames · %,d verts · %,d faces",
            currentPreset.label,
            stats.capturedFrames,
            snapshot.vertexCount,
            snapshot.faceCount
        )

        val unitAdapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            listOf("cm", "mm", "m")
        )
        dialogBinding.spinnerDimUnit.adapter = unitAdapter

        val pendingMeasurements = ArrayList<MeasurementEntry>()
        fun rebuildMeasurementRows() {
            val host = dialogBinding.containerMeasurements
            host.removeAllViews()
            for (m in pendingMeasurements) {
                val row = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 4, 0, 4)
                }
                val tv = TextView(requireContext()).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    text = "${m.label}: ${m.value} ${m.unit}"
                    setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary))
                    textSize = 12f
                }
                val removeTv = TextView(requireContext()).apply {
                    text = "Remove"
                    setTextColor(ContextCompat.getColor(requireContext(), R.color.status_danger))
                    textSize = 11f
                    setPadding(16, 2, 4, 2)
                    setOnClickListener {
                        pendingMeasurements.removeAll { it.id == m.id }
                        rebuildMeasurementRows()
                    }
                }
                row.addView(tv)
                row.addView(removeTv)
                host.addView(row)
            }
        }

        dialogBinding.btnAddMeasurement.setOnClickListener {
            val label = dialogBinding.inputDimLabel.text.toString().trim()
            val valStr = dialogBinding.inputDimValue.text.toString().trim()
            val value = valStr.toDoubleOrNull()
            if (label.isEmpty() || value == null) {
                Toast.makeText(requireContext(), "Enter label and numeric value.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val unit = dialogBinding.spinnerDimUnit.selectedItem?.toString() ?: "cm"
            pendingMeasurements.add(MeasurementEntry(UUID.randomUUID().toString(), label, value, unit))
            dialogBinding.inputDimLabel.setText("")
            dialogBinding.inputDimValue.setText("")
            rebuildMeasurementRows()
        }

        AlertDialog.Builder(requireContext())
            .setTitle("Save .aeroscan Package")
            .setView(dialogBinding.root)
            .setNegativeButton("Keep Scanning", null)
            .setNeutralButton("Discard") { _, _ ->
                accumulator.reset()
                captureState = CaptureState.IDLE
                latestStats = ScanStats()
                lastSubmittedVersion = -1L
                renderer.submitLiveMesh(null)
                updateMeshStatsBadge(latestStats)
                updatePresetButtons()
                updateCaptureButtons()
            }
            .setPositiveButton("Save .aeroscan") { _, _ ->
                val scanName = dialogBinding.inputScanName.text.toString()
                val freeformNotes = dialogBinding.inputFreeformNotes.text.toString().trim()
                val ctx = requireContext().applicationContext
                val presetSnapshot = currentPreset
                val measSnapshot = pendingMeasurements.toList()

                binding.textLiveNotes.text = "Exporting model.glb, pointcloud.ply & manifest.json…"
                ioExecutor.execute {
                    val result = runCatching {
                        ScanStorage.saveScan(
                            context = ctx,
                            name = scanName,
                            scanMode = "live_depth",
                            preset = presetSnapshot,
                            stats = stats,
                            mesh = snapshot,
                            initialNotes = freeformNotes,
                            initialMeasurements = measSnapshot
                        )
                    }
                    activity?.runOnUiThread {
                        if (_binding == null) return@runOnUiThread
                        result.onSuccess { saved ->
                            Toast.makeText(
                                requireContext(),
                                "Saved \"${saved.name}\" (${saved.faces} faces)",
                                Toast.LENGTH_LONG
                            ).show()
                            captureState = CaptureState.IDLE
                            updatePresetButtons()
                            updateCaptureButtons()
                            binding.textLiveNotes.text = "Saved to Scan Review: ${saved.name}.aeroscan"
                        }.onFailure { err ->
                            Toast.makeText(
                                requireContext(),
                                "Save failed: ${err.message}",
                                Toast.LENGTH_LONG
                            ).show()
                            binding.textLiveNotes.text = "Save failed: ${err.message}"
                        }
                    }
                }
            }
            .show()
    }

    private fun enqueueDepthIntegration(payload: DepthFramePayload) {
        if (captureState != CaptureState.SCANNING) return
        if (!frameInFlight.compareAndSet(false, true)) return

        scanExecutor.execute {
            try {
                val stats = accumulator.integrateFrame(payload)
                val ver = accumulator.getDirtyVersion()
                latestStats = stats
                if (ver != lastSubmittedVersion) {
                    val mesh = accumulator.buildSnapshot()
                    lastSubmittedVersion = ver
                    renderer.submitLiveMesh(mesh)
                }
                activity?.runOnUiThread {
                    if (_binding != null) updateMeshStatsBadge(stats)
                }
            } finally {
                frameInFlight.set(false)
            }
        }
    }

    private fun updateMeshStatsBadge(stats: ScanStats) {
        val limitNote = if (stats.hitLimit) " (MAX)" else ""
        binding.badgeMeshStats.text = String.format(
            Locale.US,
            "%d frames · %,d verts · %,d faces · %.0f MB%s",
            stats.capturedFrames,
            stats.vertexCount,
            stats.faceCount,
            stats.usedMemoryMb,
            limitNote
        )
    }

    private fun cycleMeshOverlayStyle() {
        meshOverlayState = (meshOverlayState + 1) % 4
        when (meshOverlayState) {
            0 -> {
                renderer.setShowLiveMesh(true)
                renderer.setMeshDisplayMode(MeshDisplayMode.WIREFRAME)
                binding.btnMeshStyle.text = "Wire"
            }
            1 -> {
                renderer.setShowLiveMesh(true)
                renderer.setMeshDisplayMode(MeshDisplayMode.SOLID)
                binding.btnMeshStyle.text = "Solid"
            }
            2 -> {
                renderer.setShowLiveMesh(true)
                renderer.setMeshDisplayMode(MeshDisplayMode.POINTS)
                binding.btnMeshStyle.text = "Pts"
            }
            else -> {
                renderer.setShowLiveMesh(false)
                binding.btnMeshStyle.text = "Off"
            }
        }
    }

    private fun selectMode(mode: LiveViewMode) {
        if (mode == LiveViewMode.DEPTH && session != null && !depthApiSupported) {
            binding.textLiveNotes.text = "Depth API (AUTOMATIC) is not supported on this device."
            return
        }
        if (mode == LiveViewMode.RAW_DEPTH && session != null && !rawDepthApiSupported) {
            binding.textLiveNotes.text = "Raw Depth API is not supported on this device."
            return
        }

        currentMode = mode
        if (mode == LiveViewMode.GRID) {
            renderer.resetOrbit()
        }
        updateModeButtonStates()

        val activeSession = session
        if (activeSession != null && mode != LiveViewMode.GRID) {
            binding.scanSurfaceView.queueEvent {
                try {
                    applySessionConfig(activeSession, mode, currentPreset)
                } catch (_: Exception) {
                }
                renderer.setMode(mode)
                renderer.setCaptureActive(captureState == CaptureState.SCANNING, preferRawDepth())
            }
        } else {
            renderer.setMode(mode)
            renderer.setCaptureActive(captureState == CaptureState.SCANNING && mode != LiveViewMode.GRID, preferRawDepth())
        }
    }

    private fun applySessionConfig(
        arSession: Session,
        mode: LiveViewMode,
        preset: QualityPreset
    ) {
        val config = arSession.config
        config.focusMode = Config.FocusMode.AUTO
        config.updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
        val wantRaw = (mode == LiveViewMode.RAW_DEPTH) || (preset == QualityPreset.DETAILED)
        config.depthMode = when {
            wantRaw && rawDepthApiSupported -> Config.DepthMode.RAW_DEPTH_ONLY
            depthApiSupported -> Config.DepthMode.AUTOMATIC
            rawDepthApiSupported -> Config.DepthMode.RAW_DEPTH_ONLY
            else -> Config.DepthMode.DISABLED
        }
        arSession.configure(config)
    }

    private fun updateModeButtonStates() {
        val b = _binding ?: return
        val accent = ContextCompat.getColor(requireContext(), R.color.accent)
        val surface = ContextCompat.getColor(requireContext(), R.color.bg_surface)
        val darkText = 0xFF09111B.toInt()
        val lightText = ContextCompat.getColor(requireContext(), R.color.text_primary)
        val mutedText = ContextCompat.getColor(requireContext(), R.color.text_muted)

        val buttons = listOf(
            Triple(b.btnModeCamera, LiveViewMode.CAMERA, true),
            Triple(b.btnModeDepth, LiveViewMode.DEPTH, session == null || depthApiSupported),
            Triple(b.btnModeRawDepth, LiveViewMode.RAW_DEPTH, session == null || rawDepthApiSupported),
            Triple(b.btnModeGrid, LiveViewMode.GRID, true)
        )
        for ((btn, mode, enabled) in buttons) {
            val active = mode == currentMode
            btn.isEnabled = enabled
            btn.setBackgroundColor(if (active) accent else surface)
            btn.setTextColor(
                when {
                    !enabled -> mutedText
                    active -> darkText
                    else -> lightText
                }
            )
        }
    }

    private fun updatePresetButtons() {
        val b = _binding ?: return
        val accentSoft = ContextCompat.getColor(requireContext(), R.color.accent)
        val surface = ContextCompat.getColor(requireContext(), R.color.bg_surface)
        val darkText = 0xFF09111B.toInt()
        val lightText = ContextCompat.getColor(requireContext(), R.color.text_secondary)
        val locked = captureState == CaptureState.SCANNING

        val items = listOf(
            b.btnPresetLow to QualityPreset.LOW,
            b.btnPresetStd to QualityPreset.STANDARD,
            b.btnPresetDetailed to QualityPreset.DETAILED
        )
        for ((btn, preset) in items) {
            val active = preset == currentPreset
            btn.isEnabled = !locked
            btn.setBackgroundColor(if (active) accentSoft else surface)
            btn.setTextColor(if (active) darkText else lightText)
            btn.alpha = if (locked && !active) 0.45f else 1.0f
        }
    }

    private fun updateCaptureButtons() {
        val b = _binding ?: return
        when (captureState) {
            CaptureState.IDLE -> {
                b.badgeScanState.text = "READY"
                b.badgeScanState.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary))
                b.btnStartScan.text = "Start Scan"
                b.btnStartScan.isEnabled = true
                b.btnPauseScan.isEnabled = false
                b.btnStopSave.isEnabled = false
            }
            CaptureState.SCANNING -> {
                b.badgeScanState.text = "SCANNING"
                b.badgeScanState.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_ok))
                b.btnStartScan.text = "Scanning…"
                b.btnStartScan.isEnabled = false
                b.btnPauseScan.isEnabled = true
                b.btnStopSave.isEnabled = true
            }
            CaptureState.PAUSED -> {
                b.badgeScanState.text = "PAUSED"
                b.badgeScanState.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_warn))
                b.btnStartScan.text = "Resume"
                b.btnStartScan.isEnabled = true
                b.btnPauseScan.isEnabled = false
                b.btnStopSave.isEnabled = true
            }
        }
    }

    private fun updatePermissionButton() {
        val b = _binding ?: return
        val granted = ArCoreCapabilityChecker.hasCameraPermission(requireContext())
        b.btnRequestCamera.visibility = if (granted) View.GONE else View.VISIBLE
    }

    private fun renderTelemetry(t: LiveTelemetry) {
        val b = _binding ?: return
        b.textGlVersion.text = t.glVersion

        val trackingLabel = when (t.trackingState) {
            TrackingState.TRACKING -> "TRACKING"
            TrackingState.PAUSED -> "PAUSED"
            TrackingState.STOPPED -> "STOPPED"
            null -> if (t.mode == LiveViewMode.GRID) "3D GRID" else "IDLE"
        }
        b.badgeTracking.text = "AR: $trackingLabel"
        val trackingColor = when (t.trackingState) {
            TrackingState.TRACKING -> R.color.status_ok
            TrackingState.PAUSED, TrackingState.STOPPED -> R.color.status_warn
            null -> R.color.text_secondary
        }
        b.badgeTracking.setTextColor(ContextCompat.getColor(requireContext(), trackingColor))

        if (t.depthResolution != null && t.validDepthPercent != null) {
            b.badgeDepthStats.visibility = View.VISIBLE
            b.badgeDepthStats.text = "Depth: ${t.depthResolution} · ${t.validDepthPercent}% valid"
        } else {
            b.badgeDepthStats.visibility = View.GONE
        }

        if (t.poseSummary != null) {
            b.badgePose.visibility = View.VISIBLE
            b.badgePose.text = t.poseSummary
        } else {
            b.badgePose.visibility = View.GONE
        }

        val failureWarning = formatFailureReason(t.trackingFailureReason)
        if (failureWarning != null) {
            b.textLiveNotes.text = failureWarning
        } else if (t.statusMessage != null) {
            b.textLiveNotes.text = t.statusMessage
        } else if (captureState == CaptureState.SCANNING) {
            b.textLiveNotes.text = "Move steadily around the subject to accumulate real depth faces."
        }
    }

    private fun formatFailureReason(reason: TrackingFailureReason?): String? = when (reason) {
        null, TrackingFailureReason.NONE -> null
        TrackingFailureReason.BAD_STATE -> "Tracking paused: ARCore bad internal state."
        TrackingFailureReason.INSUFFICIENT_LIGHT -> "Low light: move to a brighter area."
        TrackingFailureReason.EXCESSIVE_MOTION -> "Moving too fast: slow down."
        TrackingFailureReason.INSUFFICIENT_FEATURES -> "Low texture: point at more visual detail."
        TrackingFailureReason.CAMERA_UNAVAILABLE -> "Camera unavailable: close other camera apps."
    }

    @Suppress("DEPRECATION")
    private fun currentDisplayRotation(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity?.display?.rotation ?: Surface.ROTATION_0
        } else {
            activity?.windowManager?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        }
    }
}
