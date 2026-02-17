package com.docnest.app

import android.content.Context
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import com.docnest.app.databinding.ActivitySettingsThemeBinding
import com.docnest.app.databinding.ItemThemeOptionBinding

class SettingsThemeActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsThemeBinding

    private val prefs by lazy {
        getSharedPreferences("theme_prefs", Context.MODE_PRIVATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsThemeBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbarTheme)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbarTheme.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        setupThemeItems()
        restoreSavedTheme()
    }

    // ---------------- SETUP ----------------

    private fun setupThemeItems() {

        // Light
        binding.itemLight.tvTitle.text = "Light"
        binding.itemLight.ivIcon.setImageResource(R.drawable.ic_sun)
        binding.itemLight.root.setOnClickListener {
            applyTheme(AppCompatDelegate.MODE_NIGHT_NO)
            selectLight()
        }

        // Dark
        binding.itemDark.tvTitle.text = "Dark"
        binding.itemDark.ivIcon.setImageResource(R.drawable.ic_moon)
        binding.itemDark.root.setOnClickListener {
            applyTheme(AppCompatDelegate.MODE_NIGHT_YES)
            selectDark()
        }

        // System Default
        binding.itemSystem.tvTitle.text = "System Default"
        binding.itemSystem.ivIcon.setImageResource(R.drawable.ic_phone)
        binding.itemSystem.root.setOnClickListener {
            applyTheme(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
            selectSystem()
        }
    }

    // ---------------- THEME HANDLING ----------------

    private fun applyTheme(mode: Int) {
        AppCompatDelegate.setDefaultNightMode(mode)
        prefs.edit().putInt("theme_mode", mode).apply()
    }

    private fun restoreSavedTheme() {
        val savedMode = prefs.getInt(
            "theme_mode",
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        )

        when (savedMode) {
            AppCompatDelegate.MODE_NIGHT_NO -> selectLight()
            AppCompatDelegate.MODE_NIGHT_YES -> selectDark()
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM -> selectSystem()
        }
    }

    // ---------------- UI SELECTION ----------------

    private fun resetSelection() {
        clearItem(binding.itemLight)
        clearItem(binding.itemDark)
        clearItem(binding.itemSystem)
    }

    private fun clearItem(item: ItemThemeOptionBinding) {
        item.ivCheck.visibility = View.GONE
    }

    private fun selectLight() {
        resetSelection()
        highlight(binding.itemLight)
    }

    private fun selectDark() {
        resetSelection()
        highlight(binding.itemDark)
    }

    private fun selectSystem() {
        resetSelection()
        highlight(binding.itemSystem)
    }

    private fun highlight(item: ItemThemeOptionBinding) {
        item.ivCheck.visibility = View.VISIBLE
    }
}
