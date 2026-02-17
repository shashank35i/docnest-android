package com.docnest.app

import android.os.Bundle
import android.os.StatFs
import android.text.format.Formatter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.docnest.app.databinding.ActivitySettingsStorageBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

class SettingsStorageActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsStorageBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        runCatching { SecurityCore.init(applicationContext) }

        binding = ActivitySettingsStorageBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbarStorage)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbarStorage.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        binding.btnClearCache.setOnClickListener { clearCacheAndRefresh() }

        loadStorageData()
    }

    private fun loadStorageData() {
        lifecycleScope.launch {
            val breakdown = withContext(Dispatchers.IO) {
                StorageBreakdown.compute(this@SettingsStorageActivity)
            }

            val usedBytes = breakdown.totalUsedBytes
            val availableBytes = getAvailableInternalBytes()

            // center label
            binding.tvStorageUsed.text = formatMb(usedBytes)
            binding.tvStorageUnit.text = "MB Used"

            // below label
            binding.tvStorageAvailable.text =
                "of ${Formatter.formatShortFileSize(this@SettingsStorageActivity, availableBytes)} available"

            // circular progress (0..100)
            // use total = used + available (avoid weird %)
            val denom = max(1L, usedBytes + availableBytes)
            val pct = ((usedBytes * 100.0) / denom).roundToInt().coerceIn(0, 100)
            binding.progressStorage.max = 100
            binding.progressStorage.progress = pct

            // breakdown rows
            bindRow(binding.itemDocuments, "Documents", breakdown.documentsBytes, breakdown.documentsPct)
            bindRow(binding.itemImages, "Images", breakdown.imagesBytes, breakdown.imagesPct)
            bindRow(binding.itemOther, "Other", breakdown.otherBytes, breakdown.otherPct)
        }
    }

    private fun bindRow(
        row: com.docnest.app.databinding.ItemStorageRowBinding,
        title: String,
        bytes: Long,
        pct: Int
    ) {
        row.tvTitle.text = title
        row.tvSize.text = Formatter.formatShortFileSize(this, bytes)
        row.progressBar.max = 100
        row.progressBar.progress = pct.coerceIn(0, 100)
    }

    private fun clearCacheAndRefresh() {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    deleteDirContents(cacheDir)
                    externalCacheDir?.let { deleteDirContents(it) }
                    true
                }.getOrDefault(false)
            }

            if (ok) {
                Toast.makeText(this@SettingsStorageActivity, "Cache cleared", Toast.LENGTH_SHORT).show()
                loadStorageData()
            } else {
                Toast.makeText(this@SettingsStorageActivity, "Failed to clear cache", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun deleteDirContents(dir: File) {
        val files = dir.listFiles() ?: return
        for (f in files) {
            if (f.isDirectory) deleteDirContents(f)
            runCatching { f.delete() }
        }
    }

    private fun getAvailableInternalBytes(): Long {
        return runCatching {
            val stat = StatFs(filesDir.absolutePath)
            stat.availableBytes
        }.getOrDefault(0L)
    }

    private fun formatMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(java.util.Locale.US, "%.1f", mb)
    }
}
