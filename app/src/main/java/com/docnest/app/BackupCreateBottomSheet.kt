package com.docnest.app

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.os.bundleOf
import com.docnest.app.databinding.LayoutBottomSheetBackupCreateBinding
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

class BackupCreateBottomSheet : BottomSheetDialogFragment() {

    private var _binding: LayoutBottomSheetBackupCreateBinding? = null
    private val binding get() = _binding!!

    private val handler = Handler(Looper.getMainLooper())
    private var workerThread: Thread? = null
    private var tickerThread: Thread? = null

    @Volatile private var isCancelled = false
    private val done = AtomicBoolean(false)

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = LayoutBottomSheetBackupCreateBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Initial UI
        binding.circularProgressIndicator.progress = 0
        binding.tvProgressPercentage.text = "0%"
        binding.tvProgressStatus.text = "Preparing backup…"
        binding.tvProgressSize.text = "Estimating size…"

        binding.btnCancelBackup.setOnClickListener {
            isCancelled = true
            dismissAllowingStateLoss()
        }

        startRealBackup()
    }

    private fun startRealBackup() {
        workerThread = Thread {
            val ctx = activity?.applicationContext ?: return@Thread

            try {
                SecurityCore.init(ctx)
            } catch (_: Throwable) {}

            val docCount = try { BackupManager.countBackupDocs(ctx) } catch (_: Throwable) { 0 }
            val estimateBytes = try { BackupManager.estimateBackupBytes(ctx) } catch (_: Throwable) { 0L }

            handler.post {
                _binding?.let {
                    it.tvProgressStatus.text = "Preparing files…"
                    it.tvProgressSize.text =
                        "Estimated: ${android.text.format.Formatter.formatShortFileSize(ctx, estimateBytes)} • $docCount items"
                }
            }

            startTicker(maxCap = 88)

            try {
                handler.post { _binding?.tvProgressStatus?.text = "Encrypting & saving… (offline)" }

                val backup = BackupManager.createEncryptedBackup(ctx)

                done.set(true)

                if (isCancelled) {
                    try { backup.file.delete() } catch (_: Throwable) {}
                    return@Thread
                }

                SecurityCore.setLastBackupMeta(
                    SecurityCore.BackupMeta(
                        timestampMs = backup.timestampMs,
                        sizeBytes = backup.sizeBytes,
                        docCount = docCount,
                        fileName = backup.file.name
                    )
                )

                handler.post {
                    _binding?.let {
                        it.circularProgressIndicator.progress = 100
                        it.tvProgressPercentage.text = "100%"
                        it.tvProgressStatus.text = "Backup created"
                        it.tvProgressSize.text =
                            "Saved: ${android.text.format.Formatter.formatShortFileSize(ctx, backup.sizeBytes)} • $docCount items"
                    }
                }

                handler.post {
                    parentFragmentManager.setFragmentResult(
                        RESULT_BACKUP_CREATED,
                        bundleOf(
                            "fileName" to backup.file.name,
                            "sizeBytes" to backup.sizeBytes,
                            "docCount" to docCount,
                            "timestampMs" to backup.timestampMs
                        )
                    )
                }

                handler.postDelayed({
                    if (!isCancelled) {
                        Toast.makeText(requireContext(), "Backup created", Toast.LENGTH_SHORT).show()
                        dismissAllowingStateLoss()
                    }
                }, 450)

            } catch (_: Throwable) {
                done.set(true)
                if (isCancelled) return@Thread

                handler.post {
                    dismissAllowingStateLoss()
                    activity?.startActivity(Intent(requireContext(), BackupFailedActivity::class.java))
                }
            }
        }

        workerThread?.start()
    }

    private fun startTicker(maxCap: Int) {
        tickerThread?.interrupt()
        tickerThread = Thread {
            var p = 0
            while (!done.get() && !isCancelled) {
                p = min(p + 1, maxCap)
                handler.post {
                    _binding?.let {
                        it.circularProgressIndicator.progress = p
                        it.tvProgressPercentage.text = "$p%"
                    }
                }
                try { Thread.sleep(55) } catch (_: InterruptedException) { break }
            }
        }
        tickerThread?.start()
    }

    override fun onDestroyView() {
        isCancelled = true
        done.set(true)

        tickerThread?.interrupt()
        tickerThread = null

        workerThread?.interrupt()
        workerThread = null

        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val TAG = "BackupCreateBottomSheet"
        const val RESULT_BACKUP_CREATED = "backup_created_result"
    }
}
