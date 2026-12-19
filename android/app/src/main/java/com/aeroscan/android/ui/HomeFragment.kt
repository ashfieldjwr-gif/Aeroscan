package com.aeroscan.android.ui

import android.Manifest
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.aeroscan.android.MainActivity
import com.aeroscan.android.R
import com.aeroscan.android.ar.ArCoreCapabilities
import com.aeroscan.android.ar.ArCoreCapabilityChecker
import com.aeroscan.android.ar.DepthSupportState
import com.aeroscan.android.databinding.FragmentHomeBinding

class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private val requestCameraPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        refreshCapabilities()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.btnOpenLive.setOnClickListener {
            (activity as? MainActivity)?.navigateTo(R.id.nav_live)
        }
        binding.btnOpenDetailed.setOnClickListener {
            (activity as? MainActivity)?.navigateTo(R.id.nav_detailed)
        }
        binding.btnRecheckAr.setOnClickListener {
            if (!ArCoreCapabilityChecker.hasCameraPermission(requireContext())) {
                requestCameraPermission.launch(Manifest.permission.CAMERA)
            } else {
                refreshCapabilities()
            }
        }
        refreshCapabilities()
    }

    override fun onResume() {
        super.onResume()
        refreshCapabilities()
    }

    private fun refreshCapabilities() {
        binding.valueArAvailability.text = getString(R.string.status_checking)
        binding.valueDepthApi.text = getString(R.string.status_checking)
        binding.valueRawDepthApi.text = getString(R.string.status_checking)

        ArCoreCapabilityChecker.checkAsync(requireContext()) { caps ->
            if (_binding == null) return@checkAsync
            bindCapabilities(caps)
        }
    }

    private fun bindCapabilities(caps: ArCoreCapabilities) {
        binding.valueDevice.text = caps.deviceModel
        binding.valueOs.text = caps.androidVersion
        binding.valuePermission.text = if (caps.cameraPermissionGranted) "Granted" else "Not granted"
        binding.valuePermission.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                if (caps.cameraPermissionGranted) R.color.status_ok else R.color.status_warn
            )
        )

        binding.valueArAvailability.text = caps.availability.name
        binding.valueDepthApi.text = formatDepthState(caps.depthApiSupport)
        binding.valueRawDepthApi.text = formatDepthState(caps.rawDepthApiSupport)

        binding.valueDepthApi.setTextColor(colorForDepthState(caps.depthApiSupport))
        binding.valueRawDepthApi.setTextColor(colorForDepthState(caps.rawDepthApiSupport))

        binding.valueCameraConfigs.text = if (caps.rearCameraConfigCount != null) {
            "${caps.rearCameraConfigCount} (${caps.maxCameraResolution ?: "unknown max"})"
        } else {
            "—"
        }
        binding.textCapabilityNotes.text = caps.notes

        binding.btnRecheckAr.text = if (caps.cameraPermissionGranted) {
            getString(R.string.action_recheck_arcore)
        } else {
            getString(R.string.action_grant_camera_verify)
        }
    }

    private fun formatDepthState(state: DepthSupportState): String = when (state) {
        DepthSupportState.SUPPORTED -> "Supported"
        DepthSupportState.UNSUPPORTED -> "Unsupported"
        DepthSupportState.REQUIRES_CAMERA_PERMISSION -> "Needs Camera"
        DepthSupportState.REQUIRES_ARCORE -> "Needs ARCore"
        DepthSupportState.UNKNOWN -> "Unknown"
    }

    private fun colorForDepthState(state: DepthSupportState): Int {
        val colorRes = when (state) {
            DepthSupportState.SUPPORTED -> R.color.status_ok
            DepthSupportState.UNSUPPORTED -> R.color.status_danger
            else -> R.color.status_warn
        }
        return ContextCompat.getColor(requireContext(), colorRes)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
