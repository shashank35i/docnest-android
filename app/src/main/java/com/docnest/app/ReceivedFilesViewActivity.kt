package com.docnest.app

import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import com.docnest.app.databinding.ActivityReceivedFilesViewBinding
import java.io.File
import java.util.Locale

class ReceivedFilesViewActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_FILE_URI = "extra_file_uri"
        const val EXTRA_FILE_PATH = "extra_file_path"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_MIME = "extra_mime"
        const val EXTRA_EXPIRES_AT = "extra_expires_at"
        const val EXTRA_ONE_TIME = "extra_one_time"
        const val EXTRA_RESTRICT_SS = "extra_restrict_ss"
    }


    private lateinit var binding: ActivityReceivedFilesViewBinding
    private var timer: CountDownTimer? = null
    private var oneTimeView: Boolean = false
    private var fileAbsPath: String? = null
    private var restrictScreenshots: Boolean = true
    private var viewedOnce: Boolean = false

    private var fileUri: Uri? = null
    private var expiresAt: Long = -1L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityReceivedFilesViewBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window.statusBarColor = Color.BLACK
        WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars = false
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            window.decorView.systemUiVisibility =
                window.decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
        }
        binding.btnClose.setOnClickListener { finishAndDeleteIfTimed() }
        oneTimeView = intent.getBooleanExtra(EXTRA_ONE_TIME, false)
        fileAbsPath = intent.getStringExtra(EXTRA_FILE_PATH)
        restrictScreenshots = intent.getBooleanExtra(EXTRA_RESTRICT_SS, true)

        if (restrictScreenshots) {
            window.setFlags(
                android.view.WindowManager.LayoutParams.FLAG_SECURE,
                android.view.WindowManager.LayoutParams.FLAG_SECURE
            )
        }

        val uriStr = intent.getStringExtra(EXTRA_FILE_URI).orEmpty()
        if (uriStr.isBlank()) {
            toast("Missing file")
            finish()
            return
        }
        fileUri = runCatching { Uri.parse(uriStr) }.getOrNull()
        if (fileUri == null) {
            toast("Invalid file")
            finish()
            return
        }

        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Received" }
        val mime = intent.getStringExtra(EXTRA_MIME).orEmpty().lowercase(Locale.US).ifBlank { "application/octet-stream" }
        expiresAt = intent.getLongExtra(EXTRA_EXPIRES_AT, -1L)

        binding.tvTitle.text = title

        // WhatsApp style: show timer only for timed files
        if (expiresAt > 0L) {
            binding.timerWrap.visibility = View.VISIBLE
            startExpiryCountdown(expiresAt)
        } else {
            binding.timerWrap.visibility = View.GONE
        }

        // render
        when {
            mime.contains("pdf") -> {
                // for now, open your secure viewer for PDFs (best UX without building pdf renderer twice)
                // but still one-time: delete after return if timed
                startActivity(
                    android.content.Intent(this, DocumentsSecureViewActivity::class.java).apply {
                        putExtra("SAVED_URI", fileUri.toString())
                        putExtra("TITLE", title)
                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                )
                // keep this screen as the "one-time container"
                // user returns here -> we auto-close if timed is expired
            }

            mime.startsWith("image/") || looksLikeImage(fileUri!!) -> {
                binding.ivOneTime.visibility = View.VISIBLE
                binding.ivPlaceholder.visibility = View.GONE
                binding.ivOneTime.setImageURI(null)
                val ok = runCatching { binding.ivOneTime.setImageURI(fileUri) }.isSuccess
                if (!ok) {
                    binding.ivOneTime.visibility = View.GONE
                    binding.ivPlaceholder.visibility = View.VISIBLE
                }
            }

            else -> {
                binding.ivOneTime.visibility = View.GONE
                binding.ivPlaceholder.visibility = View.VISIBLE
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // first time user actually opens the viewer
        if (oneTimeView) viewedOnce = true
    }


    override fun onDestroy() {
        super.onDestroy()
        if (oneTimeView && viewedOnce) {
            fileAbsPath?.let { path ->
                runCatching { java.io.File(path).delete() }
            }
        }
    }

    private fun startExpiryCountdown(expiresAtMillis: Long) {
        timer?.cancel()
        val now = System.currentTimeMillis()
        val remaining = (expiresAtMillis - now).coerceAtLeast(0L)

        timer = object : CountDownTimer(remaining, 1000L) {
            override fun onTick(ms: Long) {
                binding.tvTimer.text = formatRemaining(ms)
            }

            override fun onFinish() {
                binding.tvTimer.text = "00:00"
                finishAndDeleteIfTimed()
            }
        }.start()
    }

    private fun formatRemaining(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val m = totalSec / 60
        val s = totalSec % 60
        return String.format(Locale.US, "%02d:%02d", m, s)
    }

    private fun finishAndDeleteIfTimed() {
        if (expiresAt > 0L) {
            deleteBackedFileIfPossible()
        }
        finish()
    }

    private fun deleteBackedFileIfPossible() {
        // receiver saved into filesDir/received_docs via FileProvider; delete that file
        val uri = fileUri ?: return
        runCatching {
            val path = uri.path ?: return
            // FileProvider: /external_files/... or /files/... differs. We only delete if it maps to our internal dir.
            val internalDir = File(filesDir, "received_docs").absolutePath
            val f = File(path)
            if (f.absolutePath.startsWith(internalDir)) {
                f.delete()
            } else {
                // try best effort: delete children in received_docs older (not needed, but safe)
                File(filesDir, "received_docs").listFiles()?.forEach { file ->
                    if (file.isFile && file.name.startsWith("rx_")) { /* no-op */ }
                }
            }
        }
    }

    private fun looksLikeImage(uri: Uri): Boolean {
        val s = uri.toString().lowercase(Locale.US)
        return s.endsWith(".jpg") || s.endsWith(".jpeg") || s.endsWith(".png") || s.endsWith(".webp")
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
