// ActiveShareActivity.kt
package com.docnest.app

import android.os.Bundle
import android.os.CountDownTimer
import androidx.appcompat.app.AppCompatActivity
import com.docnest.app.databinding.ActivityActiveShareBinding

class ActiveShareActivity : AppCompatActivity() {

    private lateinit var binding: ActivityActiveShareBinding
    private val totalSeconds = 3600
    private var timer: CountDownTimer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityActiveShareBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        // ✅ USE THE CORRECT ID FROM XML
        binding.circularTimer.max = totalSeconds
        startCountdown()

        binding.btnRevoke.setOnClickListener {
            timer?.cancel()
            finish()
        }
    }

    private fun startCountdown() {
        timer = object : CountDownTimer(totalSeconds * 1000L, 1000) {

            override fun onTick(millisUntilFinished: Long) {
                val secondsLeft = (millisUntilFinished / 1000).toInt()
                binding.circularTimer.progress = secondsLeft
                binding.tvTimer.text = formatTime(secondsLeft)
            }

            override fun onFinish() {
                binding.circularTimer.progress = 0
                binding.tvTimer.text = "00:00:00"
            }
        }.start()
    }

    private fun formatTime(seconds: Int): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return String.format("%02d:%02d:%02d", h, m, s)
    }

    override fun onDestroy() {
        timer?.cancel()
        super.onDestroy()
    }
}
