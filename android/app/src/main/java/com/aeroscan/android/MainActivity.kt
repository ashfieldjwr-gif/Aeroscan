package com.aeroscan.android

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import com.aeroscan.android.databinding.ActivityMainBinding
import com.aeroscan.android.ui.ConnectionManagerFragment
import com.aeroscan.android.ui.DetailedScannerFragment
import com.aeroscan.android.ui.HomeFragment
import com.aeroscan.android.ui.LiveScannerFragment
import com.aeroscan.android.ui.ScanReviewFragment

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applySystemBarInsets()

        binding.bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_home -> showFragment(HomeFragment())
                R.id.nav_live -> showFragment(LiveScannerFragment())
                R.id.nav_detailed -> showFragment(DetailedScannerFragment())
                R.id.nav_review -> showFragment(ScanReviewFragment())
                R.id.nav_connect -> showFragment(ConnectionManagerFragment())
                else -> false
            }
        }

        if (savedInstanceState == null) {
            binding.bottomNav.selectedItemId = R.id.nav_home
        }
    }

    private fun applySystemBarInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, windowInsets ->
            val bars = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            // Keep all 5 fragments cleanly below the status bar / camera cutout.
            binding.fragmentContainer.updatePadding(
                left = bars.left,
                top = bars.top,
                right = bars.right,
                bottom = 0
            )
            // Extend bottom nav bar background under the gesture bar while padding icons above it.
            binding.bottomNav.updatePadding(
                left = bars.left,
                right = bars.right,
                bottom = bars.bottom
            )
            // Also match status bar top background via spacer view height.
            binding.statusBarBackdrop.layoutParams = binding.statusBarBackdrop.layoutParams.apply {
                height = bars.top
            }
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    fun navigateTo(itemId: Int) {
        binding.bottomNav.selectedItemId = itemId
    }

    private fun showFragment(fragment: Fragment): Boolean {
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, fragment)
            .commit()
        return true
    }
}
