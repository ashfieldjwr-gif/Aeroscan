package com.aeroscan.android.ar

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.ar.core.ArCoreApk
import com.google.ar.core.CameraConfigFilter
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.exceptions.UnavailableApkTooOldException
import com.google.ar.core.exceptions.UnavailableArcoreNotInstalledException
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException
import com.google.ar.core.exceptions.UnavailableSdkTooOldException

enum class DepthSupportState {
    SUPPORTED,
    UNSUPPORTED,
    REQUIRES_CAMERA_PERMISSION,
    REQUIRES_ARCORE,
    UNKNOWN
}

data class ArCoreCapabilities(
    val deviceModel: String,
    val androidVersion: String,
    val cameraPermissionGranted: Boolean,
    val availability: ArCoreApk.Availability,
    val depthApiSupport: DepthSupportState,
    val rawDepthApiSupport: DepthSupportState,
    val rearCameraConfigCount: Int?,
    val maxCameraResolution: String?,
    val notes: String
)

/**
 * Performs genuine runtime checks for ARCore availability, Depth API,
 * Raw Depth API, camera permission, and available rear camera configs.
 * Never assumes a device supports Depth or Raw Depth without querying ARCore.
 */
object ArCoreCapabilityChecker {
    private const val MAX_TRANSIENT_RETRIES = 6
    private const val RETRY_DELAY_MS = 250L

    fun hasCameraPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun checkAsync(
        context: Context,
        onResult: (ArCoreCapabilities) -> Unit
    ) {
        val appContext = context.applicationContext
        val handler = Handler(Looper.getMainLooper())
        pollAvailability(appContext, handler, 0, onResult)
    }

    private fun pollAvailability(
        context: Context,
        handler: Handler,
        attempt: Int,
        onResult: (ArCoreCapabilities) -> Unit
    ) {
        val availability = try {
            ArCoreApk.getInstance().checkAvailability(context)
        } catch (_: Throwable) {
            ArCoreApk.Availability.UNKNOWN_ERROR
        }

        if (availability.isTransient && attempt < MAX_TRANSIENT_RETRIES) {
            handler.postDelayed(
                { pollAvailability(context, handler, attempt + 1, onResult) },
                RETRY_DELAY_MS
            )
            return
        }

        onResult(evaluateWithAvailability(context, availability))
    }

    private fun evaluateWithAvailability(
        context: Context,
        availability: ArCoreApk.Availability
    ): ArCoreCapabilities {
        val deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}"
        val androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        val hasCamera = hasCameraPermission(context)

        if (availability != ArCoreApk.Availability.SUPPORTED_INSTALLED) {
            val state = when (availability) {
                ArCoreApk.Availability.UNSUPPORTED_DEVICE_NOT_CAPABLE -> DepthSupportState.UNSUPPORTED
                else -> DepthSupportState.REQUIRES_ARCORE
            }
            val note = when (availability) {
                ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD ->
                    "Google Play Services for AR needs an update before Depth APIs can be queried."
                ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED ->
                    "Google Play Services for AR is supported on this device but not installed."
                ArCoreApk.Availability.UNSUPPORTED_DEVICE_NOT_CAPABLE ->
                    "This device is not reported as ARCore-capable."
                ArCoreApk.Availability.UNKNOWN_CHECKING ->
                    "ARCore availability check timed out while checking remotely."
                ArCoreApk.Availability.UNKNOWN_TIMED_OUT ->
                    "ARCore availability check timed out."
                else ->
                    "Unable to verify ARCore availability on this device."
            }
            return ArCoreCapabilities(
                deviceModel = deviceModel,
                androidVersion = androidVersion,
                cameraPermissionGranted = hasCamera,
                availability = availability,
                depthApiSupport = state,
                rawDepthApiSupport = state,
                rearCameraConfigCount = null,
                maxCameraResolution = null,
                notes = note
            )
        }

        if (!hasCamera) {
            return ArCoreCapabilities(
                deviceModel = deviceModel,
                androidVersion = androidVersion,
                cameraPermissionGranted = false,
                availability = availability,
                depthApiSupport = DepthSupportState.REQUIRES_CAMERA_PERMISSION,
                rawDepthApiSupport = DepthSupportState.REQUIRES_CAMERA_PERMISSION,
                rearCameraConfigCount = null,
                maxCameraResolution = null,
                notes = "Grant Camera permission to open an ARCore session and verify Depth / Raw Depth support."
            )
        }

        var session: Session? = null
        return try {
            session = Session(context)

            val depthSupported = session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
            val rawDepthSupported = session.isDepthModeSupported(Config.DepthMode.RAW_DEPTH_ONLY)

            val filter = CameraConfigFilter(session)
            val configs = session.getSupportedCameraConfigs(filter)
            val maxConfig = configs.maxByOrNull { it.imageSize.width * it.imageSize.height }
            val maxRes = maxConfig?.let {
                "${it.imageSize.width}x${it.imageSize.height}"
            }

            ArCoreCapabilities(
                deviceModel = deviceModel,
                androidVersion = androidVersion,
                cameraPermissionGranted = true,
                availability = availability,
                depthApiSupport = if (depthSupported) DepthSupportState.SUPPORTED else DepthSupportState.UNSUPPORTED,
                rawDepthApiSupport = if (rawDepthSupported) DepthSupportState.SUPPORTED else DepthSupportState.UNSUPPORTED,
                rearCameraConfigCount = configs.size,
                maxCameraResolution = maxRes,
                notes = "Verified directly via live ARCore Session query."
            )
        } catch (e: UnavailableArcoreNotInstalledException) {
            errorResult(deviceModel, androidVersion, availability, DepthSupportState.REQUIRES_ARCORE, "ARCore is not installed: ${e.message}")
        } catch (e: UnavailableApkTooOldException) {
            errorResult(deviceModel, androidVersion, availability, DepthSupportState.REQUIRES_ARCORE, "Google Play Services for AR is too old: ${e.message}")
        } catch (e: UnavailableSdkTooOldException) {
            errorResult(deviceModel, androidVersion, availability, DepthSupportState.REQUIRES_ARCORE, "ARCore SDK in this build is too old: ${e.message}")
        } catch (e: UnavailableDeviceNotCompatibleException) {
            errorResult(deviceModel, androidVersion, availability, DepthSupportState.UNSUPPORTED, "Device not compatible with ARCore: ${e.message}")
        } catch (e: Exception) {
            errorResult(deviceModel, androidVersion, availability, DepthSupportState.UNKNOWN, "ARCore session check failed: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            try {
                session?.close()
            } catch (_: Throwable) {
                // Safe close
            }
        }
    }

    private fun errorResult(
        deviceModel: String,
        androidVersion: String,
        availability: ArCoreApk.Availability,
        state: DepthSupportState,
        note: String
    ): ArCoreCapabilities {
        return ArCoreCapabilities(
            deviceModel = deviceModel,
            androidVersion = androidVersion,
            cameraPermissionGranted = true,
            availability = availability,
            depthApiSupport = state,
            rawDepthApiSupport = state,
            rearCameraConfigCount = null,
            maxCameraResolution = null,
            notes = note
        )
    }
}
