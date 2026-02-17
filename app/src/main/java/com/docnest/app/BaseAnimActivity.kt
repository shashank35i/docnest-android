package com.docnest.app

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

open class BaseAnimActivity : AppCompatActivity() {

    // Override this in activities that should NOT animate (Splash / Lock)
    protected open fun enableActivityAnimation(): Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        if (enableActivityAnimation()) {
            overridePendingTransition(
                R.anim.sv_activity_open_enter,
                R.anim.sv_activity_open_exit
            )
        }
        super.onCreate(savedInstanceState)
    }

    override fun finish() {
        super.finish()
        if (enableActivityAnimation()) {
            overridePendingTransition(
                R.anim.sv_activity_close_enter,
                R.anim.sv_activity_close_exit
            )
        }
    }

    override fun onBackPressed() {
        super.onBackPressed()
        if (enableActivityAnimation()) {
            overridePendingTransition(
                R.anim.sv_activity_close_enter,
                R.anim.sv_activity_close_exit
            )
        }
    }
}
