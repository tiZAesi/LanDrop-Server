package com.tizaesi.landropserver

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.tizaesi.landropserver.databinding.ActivityLicenseBinding

class LicenseActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLicenseBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLicenseBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_github) {
                openRepo()
                true
            } else {
                false
            }
        }

        binding.repoLink.setOnClickListener { openRepo() }
        binding.licenseText.text = loadLicense()
    }

    private fun loadLicense(): String = try {
        assets.open("licenses/GPL-3.0.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }
    } catch (e: Exception) {
        getString(R.string.license_missing)
    }

    private fun openRepo() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(OpenSource.REPO_URL)))
        } catch (_: Exception) {
        }
    }
}
