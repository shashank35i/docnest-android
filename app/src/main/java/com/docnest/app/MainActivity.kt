package com.docnest.app

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationManagerCompat
import androidx.fragment.app.Fragment
import com.docnest.app.databinding.ActivityMainBinding
import com.docnest.app.fragments.DocumentsFragment
import com.docnest.app.fragments.HomeFragment
import com.docnest.app.fragments.RemindersFragment
import com.docnest.app.fragments.SettingsFragment

class MainActivity : LockedActivity() {

    private lateinit var binding: ActivityMainBinding
    private val runtimePrompts by lazy { getSharedPreferences("dn_runtime_prompts", Context.MODE_PRIVATE) }

    private val cameraPerm = android.Manifest.permission.CAMERA
    private val notifPerm = android.Manifest.permission.POST_NOTIFICATIONS

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) showPermissionBlockedDialog()
        }

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) showNotificationsBlockedDialog()
        }

    override fun onCreate(savedInstanceState: Bundle?) {

        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)

        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        requestCameraPermissionIfNeeded()
        requestNotificationPermissionIfNeeded()
        ensureExactAlarmsIfNeeded()

        if (savedInstanceState == null) {
            loadFragment(HomeFragment())
            binding.bottomNavigation.selectedItemId = R.id.nav_home
        }

        setupBottomNavigation()
    }

    private fun setupBottomNavigation() {
        binding.bottomNavigation.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_home -> loadFragment(HomeFragment())
                R.id.nav_documents -> loadFragment(DocumentsFragment())
                R.id.nav_reminders -> loadFragment(RemindersFragment())
                R.id.nav_settings -> loadFragment(SettingsFragment())
                else -> return@setOnItemSelectedListener false
            }
            true
        }
    }

    private fun loadFragment(fragment: Fragment) {
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, fragment)
            .commit()
    }

    private fun requestCameraPermissionIfNeeded() {
        val granted = ContextCompat.checkSelfPermission(this, cameraPerm) == PackageManager.PERMISSION_GRANTED
        if (!granted) permissionLauncher.launch(cameraPerm)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(this, notifPerm) == PackageManager.PERMISSION_GRANTED
            val askedBefore = runtimePrompts.getBoolean("asked_notif_permission", false)
            if (!granted && !askedBefore) {
                runtimePrompts.edit().putBoolean("asked_notif_permission", true).apply()
                notifPermissionLauncher.launch(notifPerm)
            } else if (!granted) {
                showNotificationsBlockedDialog()
            }
            return
        }

        // Pre-Android 13: prompt user to enable channel if globally disabled
        val enabled = NotificationManagerCompat.from(this).areNotificationsEnabled()
        val askedSettings = runtimePrompts.getBoolean("asked_notif_settings", false)
        if (!enabled && !askedSettings) {
            runtimePrompts.edit().putBoolean("asked_notif_settings", true).apply()
            showNotificationsBlockedDialog()
        }
    }

    /**
     * For Android 12+ we rely on exact alarms to deliver day-level reminders on time.
     * If the user has denied the special permission, guide them to the settings page once.
     */
    private fun ensureExactAlarmsIfNeeded() {
        if (Build.VERSION.SDK_INT < 31) return
        val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val canExact = runCatching { am.canScheduleExactAlarms() }.getOrDefault(false)
        val alreadyPrompted = runtimePrompts.getBoolean("asked_exact_alarm", false)
        if (!canExact && !alreadyPrompted) {
            AlertDialog.Builder(this)
                .setTitle("Allow Remainders")
                .setMessage("Enable it so reminder notifications fire on time, even in battery saver.")
                .setPositiveButton("Open settings") { _, _ ->
                    runtimePrompts.edit().putBoolean("asked_exact_alarm", true).apply()
                    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                    startActivity(intent)
                }
                .setNegativeButton("Later") { d, _ -> d.dismiss() }
                .show()
        }
    }

    private fun showPermissionBlockedDialog() {
        AlertDialog.Builder(this)
            .setTitle("Camera permission required")
            .setMessage("DocNest needs Camera access to scan documents. Please allow it in Settings.")
            .setCancelable(false)
            .setPositiveButton("Open Settings") { _, _ -> openAppSettings() }
            .setNegativeButton("Cancel") { d, _ -> d.dismiss() }
            .show()
    }

    private fun showNotificationsBlockedDialog() {
        AlertDialog.Builder(this)
            .setTitle("Turn on notifications")
            .setMessage("DocNest needs notification permission to alert you about document expiries and reminders.")
            .setPositiveButton("Open Settings") { _, _ -> openAppSettings() }
            .setNegativeButton("Cancel") { d, _ -> d.dismiss() }
            .show()
    }

    private fun openAppSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        }
        startActivity(intent)
    }
}
