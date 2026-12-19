package com.aeroscan.android

import android.app.Application

class AeroScanApp : Application() {
    companion object {
        // Locked canonical convention matching docs/DATA_FORMAT.md
        const val COORDINATE_SYSTEM = "right_handed_y_up_neg_z_forward"
        const val UNITS = "metres"
        const val SCHEMA_VERSION = 1
    }
}
