package com.aeroscan.android

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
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
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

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
