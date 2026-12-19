package com.aeroscan.android.ui

import android.Manifest
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import com.aeroscan.android.AeroScanApp
import com.aeroscan.android.ar.ArCoreCapabilityChecker
import com.aeroscan.android.ar.DepthSupportState
import com.aeroscan.android.databinding.FragmentLiveScannerBinding
import com.aeroscan.android.gl.ScanPreviewRenderer

class LiveScannerFragment : Fragment() {

    private var _binding: FragmentLiveScannerBinding? = null
    private val binding get() = _binding!!

    private lateinit var renderer: ScanPreviewRenderer

    private val requestCameraPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        refreshCapabilityStatus()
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
        renderer = ScanPreviewRenderer { version ->
            activity?.runOnUiThread {
                _binding?.textGlVersion?.text = version
            }
        }
        binding.scanSurfaceView.attachRenderer(renderer)

        binding.textConvention.text =
            "${AeroScanApp.COORDINATE_SYSTEM} · ${AeroScanApp.UNITS}"

        binding.btnRequestCamera.setOnClickListener {
            if (!ArCoreCapabilityChecker.hasCameraPermission(requireContext())) {
                requestCameraPermission.launch(Manifest.permission.CAMERA)
            } else {
                refreshCapabilityStatus()
            }
        }

        refreshCapabilityStatus()
    }

    override fun onResume() {
        super.onResume()
        binding.scanSurfaceView.onResume()
        refreshCapabilityStatus()
    }

    override fun onPause() {
        binding.scanSurfaceView.onPause()
        super.onPause()
    }

    private fun refreshCapabilityStatus() {
        ArCoreCapabilityChecker.checkAsync(requireContext()) { caps ->
            val b = _binding ?: return@checkAsync
            b.badgeArCore.text = "ARCore: ${caps.availability.name}"
            b.badgeDepth.text = "Depth: ${shortDepthLabel(caps.depthApiSupport)}"
            b.badgeRawDepth.text = "Raw Depth: ${shortDepthLabel(caps.rawDepthApiSupport)}"
            b.textLiveNotes.text = caps.notes
            b.btnRequestCamera.visibility =
                if (caps.cameraPermissionGranted) View.GONE else View.VISIBLE
        }
    }

    private fun shortDepthLabel(state: DepthSupportState): String = when (state) {
        DepthSupportState.SUPPORTED -> "Yes"
        DepthSupportState.UNSUPPORTED -> "No"
        DepthSupportState.REQUIRES_CAMERA_PERMISSION -> "Need cam"
        DepthSupportState.REQUIRES_ARCORE -> "No ARCore"
        DepthSupportState.UNKNOWN -> "Unknown"
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
