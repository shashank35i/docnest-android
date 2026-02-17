package com.docnest.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.docnest.app.databinding.ActivityAddDocumentBinding
import com.docnest.app.databinding.ItemAddOptionBinding
import java.io.File

class AddDocumentActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAddDocumentBinding

    private var lastClickAt = 0L
    private var pendingCameraUri: Uri? = null

    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) launchCameraCapture()
            else toast("Camera permission required to take photo")
        }

    private val takePictureLauncher =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
            if (!ok) return@registerForActivityResult
            val uri = pendingCameraUri ?: return@registerForActivityResult
            pendingCameraUri = null
            createPendingAndEdit(uri)
        }

    private val galleryLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri ?: return@registerForActivityResult
            createPendingAndEdit(uri)
        }

    private val browseLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri ?: return@registerForActivityResult
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}
            createPendingAndEdit(uri)
        }

    private val editLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            if (res.resultCode == RESULT_OK) {
                val docId = res.data?.getStringExtra("DOC_ID")
                setResult(RESULT_OK, Intent().putExtra("DOC_ID", docId))
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAddDocumentBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbarAddDocument)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbarAddDocument.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        setupOptions()
    }

    private fun setupOptions() {
        setupOption(binding.optionTakePhoto, R.drawable.ic_camera, "Take Photo", "Capture document with camera") {
            safeClick { onTakePhoto() }
        }

        setupOption(binding.optionGallery, R.drawable.ic_gallery, "Choose from Gallery", "Select existing photo") {
            safeClick { onChooseGallery() }
        }

        setupOption(binding.optionBrowse, R.drawable.ic_folder, "Browse Files", "Import PDF or image files") {
            safeClick { onBrowseFiles() }
        }

        setupOption(binding.optionScan, R.drawable.ic_scan, "Scan with OCR", "Auto-extract bill details") {
            safeClick { startActivity(Intent(this, OcrScanActivity::class.java)) }
        }
    }

    private fun setupOption(
        optionBinding: ItemAddOptionBinding,
        icon: Int,
        title: String,
        desc: String,
        onClick: () -> Unit
    ) {
        optionBinding.ivIcon.setImageResource(icon)
        optionBinding.tvTitle.text = title
        optionBinding.tvDesc.text = desc
        optionBinding.root.setOnClickListener { onClick() }
    }

    private fun onTakePhoto() {
        val has = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (has) launchCameraCapture() else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun launchCameraCapture() {
        try {
            val cacheDir = File(cacheDir, "camera").apply { mkdirs() }
            val f = File(cacheDir, "capture_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", f)
            pendingCameraUri = uri
            takePictureLauncher.launch(uri)
        } catch (_: Exception) {
            toast("Unable to open camera")
        }
    }

    private fun onChooseGallery() {
        galleryLauncher.launch("image/*")
    }

    private fun onBrowseFiles() {
        browseLauncher.launch(arrayOf("application/pdf", "image/*"))
    }

    private fun createPendingAndEdit(sourceUri: Uri) {
        try {
            val pendingId = DocumentStore.createPendingFromUri(this, sourceUri)

            val i = Intent(this, EditDocumentActivity::class.java).apply {
                putExtra(EditDocumentActivity.EXTRA_PENDING_ID, pendingId)
            }
            editLauncher.launch(i)
        } catch (e: Exception) {
            toast(e.message ?: "Failed to import file")
        }
    }

    private fun safeClick(action: () -> Unit) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastClickAt < 450) return
        lastClickAt = now
        action()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
