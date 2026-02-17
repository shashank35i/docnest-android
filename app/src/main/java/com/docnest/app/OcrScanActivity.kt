package com.docnest.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Surface
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.docnest.app.databinding.ActivityOcrScanBinding
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class OcrScanActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOcrScanBinding

    private var cameraProvider: ProcessCameraProvider? = null
    private var imageCapture: ImageCapture? = null
    private lateinit var cameraExecutor: ExecutorService

    private val askCameraPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera()
            else showPermissionBlockedDialog()
        }

    private val pickDoc =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let {
                // ✅ persist permission (for OpenDocument Uris)
                try {
                    contentResolver.takePersistableUriPermission(
                        it,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {}
                openOcrProcessing(it)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOcrScanBinding.inflate(layoutInflater)
        setContentView(binding.root)

        cameraExecutor = Executors.newSingleThreadExecutor()

        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        binding.btnGallery.setOnClickListener {
            pickDoc.launch(arrayOf("application/pdf", "image/*"))
        }

        binding.btnCapture.setOnClickListener {
            captureAndOpenProcessing()
        }

        ensureCameraPermissionAndStart()
    }

    override fun onResume() {
        super.onResume()
        // if user came back from settings and permission granted -> start camera
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        if (granted && cameraProvider == null) startCamera()
    }

    override fun onDestroy() {
        super.onDestroy()
        try { cameraExecutor.shutdown() } catch (_: Exception) {}
        cameraProvider?.unbindAll()
        cameraProvider = null
    }

    private fun ensureCameraPermissionAndStart() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        if (granted) startCamera() else askCameraPermission.launch(Manifest.permission.CAMERA)
    }

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            cameraProvider = providerFuture.get()
            bindUseCases()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindUseCases() {
        val provider = cameraProvider ?: return
        provider.unbindAll()

        val preview = Preview.Builder().build().also {
            it.setSurfaceProvider(binding.previewView.surfaceProvider)
        }

        val rotation = binding.previewView.display?.rotation ?: Surface.ROTATION_0

        imageCapture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setJpegQuality(95)
            .setTargetRotation(rotation)
            // keep it flexible across devices (avoid hard resolution)
            .setTargetAspectRatio(AspectRatio.RATIO_4_3)
            .build()

        val selector = CameraSelector.DEFAULT_BACK_CAMERA

        try {
            provider.bindToLifecycle(this, selector, preview, imageCapture)
        } catch (e: Exception) {
            imageCapture = null
            showCameraErrorDialog("Camera failed to start: ${e.message ?: "Unknown"}")
        }
    }

    private fun captureAndOpenProcessing() {
        val cap = imageCapture ?: run {
            showCameraErrorDialog("Camera is not ready yet.")
            return
        }

        val outFile = File(cacheDir, "ocr_capture_${System.currentTimeMillis()}.jpg")

        val outputOptions = ImageCapture.OutputFileOptions.Builder(outFile).build()

        cap.takePicture(
            outputOptions,
            cameraExecutor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    val uri: Uri = try {
                        FileProvider.getUriForFile(
                            this@OcrScanActivity,
                            "$packageName.fileprovider",
                            outFile
                        )
                    } catch (_: Exception) {
                        Uri.fromFile(outFile)
                    }

                    runOnUiThread { openOcrProcessing(uri) }
                }

                override fun onError(exception: ImageCaptureException) {
                    runOnUiThread {
                        showCameraErrorDialog(
                            "Capture failed: ${exception.message ?: exception.toString()}"
                        )
                    }
                }
            }
        )
    }

    private fun openOcrProcessing(uri: Uri) {
        val i = Intent(this, OcrProcessingActivity::class.java).apply {
            putExtra("IMAGE_URI", uri.toString())
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(i)
    }

    private fun showPermissionBlockedDialog() {
        AlertDialog.Builder(this)
            .setTitle("Camera permission required")
            .setMessage("DocNest needs Camera access to scan documents. Please allow it in Settings.")
            .setCancelable(false)
            .setPositiveButton("Open Settings") { _, _ ->
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$packageName")
                })
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showCameraErrorDialog(msg: String) {
        AlertDialog.Builder(this)
            .setTitle("Camera error")
            .setMessage(msg)
            .setPositiveButton("OK", null)
            .show()
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
