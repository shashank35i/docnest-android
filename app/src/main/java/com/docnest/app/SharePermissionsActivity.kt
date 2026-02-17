package com.docnest.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.switchmaterial.SwitchMaterial

class SharePermissionsActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_RESTRICT_SCREENSHOTS = "restrict_screenshots"
        const val EXTRA_PASSWORD_PROTECTION = "password_protection"
        const val EXTRA_ONE_TIME_VIEW = "one_time_view"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_share_permissions)
        setLightStatusBar()

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        val swRestrict = findViewById<SwitchMaterial>(R.id.swRestrict)
        val swPassword = findViewById<SwitchMaterial>(R.id.swPassword)
        val swOneTime = findViewById<SwitchMaterial>(R.id.swOneTime)
        val btnContinue = findViewById<MaterialButton>(R.id.btnContinue)

        btnContinue.setOnClickListener {
            val out = Intent().apply {
                putExtra(EXTRA_RESTRICT_SCREENSHOTS, swRestrict.isChecked)
                putExtra(EXTRA_PASSWORD_PROTECTION, swPassword.isChecked)
                putExtra(EXTRA_ONE_TIME_VIEW, swOneTime.isChecked)
            }
            setResult(Activity.RESULT_OK, out)
            finish()
        }
    }

    private fun setLightStatusBar() {
        WindowCompat.setDecorFitsSystemWindows(window, true)
        WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars = true
    }
}
