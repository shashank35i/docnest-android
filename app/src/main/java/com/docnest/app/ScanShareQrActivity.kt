package com.docnest.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.util.Log
import android.util.Base64
import android.util.Base64InputStream
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.ExperimentalGetImage
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.docnest.app.databinding.ActivityScanShareQrBinding
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

class ScanShareQrActivity : AppCompatActivity() {

    private lateinit var binding: ActivityScanShareQrBinding
    private val connections: ConnectionsClient by lazy { Nearby.getConnectionsClient(this) }
    private val TAG = "ScanShareQr"
    private val barcodeScanner by lazy { BarcodeScanning.getClient() }
    private val frameBusy = AtomicBoolean(false)
    private val dbSharesRef by lazy { FirebaseDatabase.getInstance().getReference("shares") }

    private val scanningLocked = AtomicBoolean(false)
    private val connected = AtomicBoolean(false)

    private var wantToken: String = ""
    private var endpointIdConnected: String? = null
    private var discoveryStarted = false
    private var cloudFetchInProgress = false

    private var metaJson: JSONObject? = null
    private var filePayload: Payload? = null
    private var filePayloadId: Long? = null
    private var fileTransferDone = AtomicBoolean(false)

    private var pendingResumeDiscovery = false
    private var showingLocationDialog = false
    private var showingPermDialog = false

    companion object {
        private const val SERVICE_ID = "com.docnest.app.NEARBY_SHARE_V1"
        private val STRATEGY = Strategy.P2P_POINT_TO_POINT
    }

    private val requestCameraPerm = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok ->
        if (!ok) {
            toast(getString(R.string.camera_required))
            finish()
        } else startCamera()
    }

    private val requestNearbyPerms = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        // After permission result, ALWAYS re-check (OEM glitches)
        if (hasAllNearbyPermissions()) {
            ensureLocationThenDiscover()
            return@registerForActivityResult
        }

        val need = nearbyPerms().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        val permanentlyDenied = need.any { p ->
            !shouldShowRequestPermissionRationale(p)
        }

        if (permanentlyDenied) showGoToSettingsDialog(
            "Nearby permissions are required to receive files.\n\nEnable Bluetooth permissions in Settings."
        ) else showNearbyRationaleDialog(need)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityScanShareQrBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }

        ensureCameraThenStart()
    }

    override fun onResume() {
        super.onResume()
        // If user returned from Settings (permissions/location), resume automatically
        if (pendingResumeDiscovery && scanningLocked.get() && wantToken.isNotBlank()) {
            pendingResumeDiscovery = false
            ensureNearbyPermissionsAndDiscover()
        }
    }

    override fun onStop() {
        super.onStop()
        stopAll()
    }

    private fun stopAll() {
        runCatching { connections.stopDiscovery() }
        runCatching { connections.stopAllEndpoints() }
        discoveryStarted = false
        endpointIdConnected = null
        connected.set(false)
    }

    private fun ensureCameraThenStart() {
        val ok = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (!ok) requestCameraPerm.launch(Manifest.permission.CAMERA) else startCamera()
    }

    @OptIn(ExperimentalGetImage::class)
    private fun startCamera() {
        CameraXHelper.bind(this, binding.previewView) { imageProxy ->
            if (scanningLocked.get() || frameBusy.get()) {
                imageProxy.close()
                return@bind
            }

            val mediaImage = imageProxy.image ?: run {
                imageProxy.close()
                return@bind
            }

            val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
            frameBusy.set(true)

            barcodeScanner.process(image)
                .addOnSuccessListener { codes ->
                    if (scanningLocked.get()) return@addOnSuccessListener
                    val raw = codes.firstOrNull()?.rawValue
                    if (!raw.isNullOrBlank()) {
                        scanningLocked.set(true) // hard lock immediately
                        Log.i(TAG, "QR decoded, locking scan; length=${raw.length}")
                        handleScanned(raw)
                    }
                }
                .addOnCompleteListener {
                    frameBusy.set(false)
                    imageProxy.close()
                }
        }
    }

    private fun handleScanned(raw: String) {
        val payloadJson = extractPayloadJsonFromQr(raw)
        if (payloadJson.isNullOrBlank()) {
            toast("Invalid QR")
            Log.w(TAG, "Scan decode failed: empty payload")
            scanningLocked.set(false)
            return
        }

        val meta = runCatching { JSONObject(payloadJson) }.getOrNull()
        if (meta == null) {
            toast("Invalid QR payload")
            Log.w(TAG, "Scan decode failed: invalid JSON")
            scanningLocked.set(false)
            return
        }

        val token = meta.optString("token", "").trim()
        if (token.isBlank()) {
            toast("Missing token")
            Log.w(TAG, "Scan decode failed: missing token")
            scanningLocked.set(false)
            return
        }

        wantToken = token
        metaJson = null
        filePayload = null
        filePayloadId = null
        fileTransferDone.set(false)
        connected.set(false)

        Log.i(TAG, "Scan success; token=$token; starting cloud fetch then nearby fallback")
        tryFetchFromFirebase(token, meta)
    }

    private fun tryFetchFromFirebase(token: String, metaFromQr: JSONObject) {
        if (cloudFetchInProgress) return
        cloudFetchInProgress = true

        // Mild UX hint while we try cloud before Nearby
        binding.tvStatus?.text = "Fetching…"
        Log.w(TAG, "RTDB fetch start: token=$token meta=$metaFromQr")

        dbSharesRef
            .child(token)
            .get()
            .addOnSuccessListener { snap ->
                cloudFetchInProgress = false
                val base64 = snap.child("base64Data").getValue(String::class.java)
                Log.w(TAG, "RTDB fetch ok: exists=${snap.exists()} base64Len=${base64?.length ?: 0}")
                if (!snap.exists() || base64.isNullOrBlank()) {
                    binding.tvStatus?.text = "No copy found, switching to nearby"
                    Log.w(TAG, "RTDB miss for token=$token; fallback to Nearby")
                    ensureNearbyPermissionsAndDiscover()
                    return@addOnSuccessListener
                }

                val mergedMeta = mergeMeta(metaFromQr, snap)
                val mime = mergedMeta.optString("mime", "application/octet-stream")
                    .ifBlank { "application/octet-stream" }
                val name = mergedMeta.optString("name", "shared_file").ifBlank { "shared_file" }
                val compressed = mergedMeta.optBoolean("compressed", false)

                val passwordOn = mergedMeta.optBoolean("passwordProtection", false)
                if (passwordOn) {
                    val salt = mergedMeta.optString("pinSaltB64", "")
                    val hash = mergedMeta.optString("pinHashB64", "")
                    if (salt.isBlank() || hash.isBlank()) {
                        ensureNearbyPermissionsAndDiscover()
                        return@addOnSuccessListener
                    }
                }

                lifecycleScope.launch {
                    val saved = decodeBase64ToFile(base64, mime, token, name, compressed)
                    withContext(Dispatchers.Main) {
                        cloudFetchInProgress = false
                        if (saved == null) {
                            binding.tvStatus?.text = "Fetch failed, switching to nearby"
                            Log.w(TAG, "RTDB decode failed for token=$token; fallback to Nearby")
                            ensureNearbyPermissionsAndDiscover()
                            return@withContext
                        }

                        val passwordOn = mergedMeta.optBoolean("passwordProtection", false)
                        if (passwordOn) {
                            promptPinThenOpen(saved.first, saved.second, mergedMeta)
                        } else {
                            binding.tvStatus?.text = "File loaded"
                            Log.w(TAG, "RTDB delivered file for token=$token path=${saved.second}")
                            stopAll()
                            openReceivedViewer(saved.first, saved.second, mergedMeta)
                            finish()
                        }
                    }
                }
            }
            .addOnFailureListener {
                cloudFetchInProgress = false
                binding.tvStatus?.text = "Fetch failed, switching to nearby"
                Log.e(TAG, "RTDB fetch error for token=$token", it)
                ensureNearbyPermissionsAndDiscover()
            }
    }

    private fun mergeMeta(qrMeta: JSONObject, snap: DataSnapshot): JSONObject {
        val merged = JSONObject(qrMeta.toString())

        fun putFromSnap(key: String) {
            if (!snap.hasChild(key)) return
            when (val v = snap.child(key).value) {
                is Boolean -> merged.put(key, v)
                is Number -> merged.put(key, v)
                is String -> merged.put(key, v)
            }
        }

        merged.put("token", snap.child("token").getValue(String::class.java) ?: wantToken)
        putFromSnap("title")
        putFromSnap("name")
        putFromSnap("mime")
        putFromSnap("expiresAtMillis")
        putFromSnap("oneTimeView")
        putFromSnap("restrictScreenshots")
        putFromSnap("passwordProtection")
        putFromSnap("pinAlgo")
        putFromSnap("pinSaltB64")
        putFromSnap("pinHashB64")
        putFromSnap("compressed")

        return merged
    }

    private suspend fun decodeBase64ToFile(
        dataB64: String,
        mime: String,
        token: String,
        name: String,
        compressed: Boolean
    ): Pair<Uri, String>? = withContext(Dispatchers.IO) {
        try {
            val ext = when {
                name.contains('.') -> name.substringAfterLast('.', "").trim()
                mime.contains("pdf", ignoreCase = true) -> "pdf"
                mime.startsWith("image/", ignoreCase = true) -> mime.substringAfter("image/", "jpg")
                else -> "bin"
            }.let { if (it.isBlank()) "bin" else it }

            val outDir = File(filesDir, "received_docs").apply { mkdirs() }
            val outFile = File(outDir, "cloud_${token}_${System.currentTimeMillis()}.$ext")

            val inputStream = Base64InputStream(dataB64.byteInputStream(Charsets.UTF_8), Base64.DEFAULT)
            val inflating = if (compressed) java.util.zip.InflaterInputStream(inputStream) else inputStream

            var wrote = false
            runCatching {
                inflating.use { src ->
                    FileOutputStream(outFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var read: Int
                        while (src.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                        }
                        wrote = true
                    }
                }
            }.onFailure {
                // Fallback: decode fully in-memory to avoid partial stream errors
                val bytes = Base64.decode(dataB64, Base64.DEFAULT)
                val finalBytes = if (compressed) {
                    java.util.zip.InflaterInputStream(bytes.inputStream()).use { it.readBytes() }
                } else bytes
                FileOutputStream(outFile).use { it.write(finalBytes) }
                wrote = true
            }

            if (!wrote || !outFile.exists() || outFile.length() <= 0L) return@withContext null

            val uri = androidx.core.content.FileProvider.getUriForFile(
                this@ScanShareQrActivity,
                "${packageName}.fileprovider",
                outFile
            )
            Pair(uri, outFile.absolutePath)
        } catch (_: Exception) {
            null
        }
    }

    private fun ensureNearbyPermissionsAndDiscover() {
        if (hasAllNearbyPermissions()) {
            ensureLocationThenDiscover()
            return
        }

        val need = nearbyPerms().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (need.isEmpty()) {
            ensureLocationThenDiscover()
            return
        }

        // Show rationale only once
        val shouldShow = need.any { shouldShowRequestPermissionRationale(it) }
        if (shouldShow) showNearbyRationaleDialog(need)
        else requestNearbyPerms.launch(need.toTypedArray())
    }

    private fun ensureLocationThenDiscover() {
        // On many OEMs, Nearby discovery still fails if Location toggle is OFF (even on Android 12+)
        if (!isLocationEnabled()) {
            showLocationRequiredDialog()
            return
        }
        startDiscovery()
    }

    private fun startDiscovery() {
        if (discoveryStarted) return
        discoveryStarted = true

        val opts = DiscoveryOptions.Builder().setStrategy(STRATEGY).build()

        connections.startDiscovery(SERVICE_ID, discoveryCb, opts)
            .addOnSuccessListener { toast("Searching nearby…") }
            .addOnFailureListener { e ->
                discoveryStarted = false

                // Most common: 8034 (missing permission access) when Location toggle is OFF on OEM builds.
                // So we re-check both and guide.
                if (!hasAllNearbyPermissions()) {
                    scanningLocked.set(false)
                    showNearbyRationaleDialog(nearbyPerms())
                    return@addOnFailureListener
                }

                if (!isLocationEnabled()) {
                    showLocationRequiredDialog()
                    return@addOnFailureListener
                }

                toast("Nearby discovery failed: ${e.message ?: "Unknown"}")
                scanningLocked.set(false)
            }
    }

    private val discoveryCb = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            // Sender advertises endpointName == token
            if (info.endpointName == wantToken && !connected.get()) {
                runCatching { connections.stopDiscovery() }
                discoveryStarted = false
                endpointIdConnected = endpointId

                connections.requestConnection(
                    "DocNest Receiver",
                    endpointId,
                    lifecycleCb
                )
            }
        }

        override fun onEndpointLost(endpointId: String) = Unit
    }

    private val lifecycleCb = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, connectionInfo: ConnectionInfo) {
            connections.acceptConnection(endpointId, payloadCb)
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            if (!result.status.isSuccess) {
                toast("Connection failed")
                scanningLocked.set(false)
                stopAll()
                return
            }
            connected.set(true)
            toast("Connected. Receiving…")
        }

        override fun onDisconnected(endpointId: String) {
            // If disconnected before completion, unlock scan
            if (metaJson == null || filePayload == null || !fileTransferDone.get()) {
                scanningLocked.set(false)
            }
        }
    }

    private val payloadCb = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            when (payload.type) {
                Payload.Type.BYTES -> {
                    val s = payload.asBytes()?.toString(Charsets.UTF_8).orEmpty()
                    metaJson = runCatching { JSONObject(s) }.getOrNull()
                    tryFinalizeIfReady()
                }

                Payload.Type.FILE -> {
                    filePayload = payload
                    filePayloadId = payload.id
                }

                else -> Unit
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            if (update.status != PayloadTransferUpdate.Status.SUCCESS) return
            if (filePayloadId != null && update.payloadId == filePayloadId) {
                fileTransferDone.set(true)
                tryFinalizeIfReady()
            }
        }
    }

    private fun tryFinalizeIfReady() {
        val meta = metaJson ?: return
        val fp = filePayload ?: return
        if (!fileTransferDone.get()) return

        val saved = saveReceivedFileWithPath(fp, meta)
        if (saved == null) {
            toast("Save failed")
            stopAll()
            scanningLocked.set(false)
            return
        }

        val fileUri = saved.first
        val absPath = saved.second

        // ✅ If password protection ON → ask PIN first
        val passwordOn = meta.optBoolean("passwordProtection", false)
        if (passwordOn) {
            promptPinThenOpen(fileUri, absPath, meta)
            return
        }

        stopAll()
        openReceivedViewer(fileUri, absPath, meta)
        finish()
    }
    private fun saveReceivedFileWithPath(payload: Payload, meta: JSONObject): Pair<Uri, String>? {
        return try {
            val name = meta.optString("name", "received_file").ifBlank { "received_file" }
            val mime = meta.optString("mime", "application/octet-stream").ifBlank { "application/octet-stream" }

            val ext = when {
                name.contains('.') -> name.substringAfterLast('.', "").trim()
                mime.contains("pdf", ignoreCase = true) -> "pdf"
                mime.startsWith("image/", ignoreCase = true) -> mime.substringAfter("image/", "jpg").trim()
                else -> ""
            }.let { if (it.isBlank()) "" else ".$it" }

            val outDir = File(filesDir, "received_docs").apply { mkdirs() }
            val outFile = File(outDir, "rx_${System.currentTimeMillis()}$ext")

            val pf = payload.asFile() ?: return null

            // ✅ Prefer PFD (most reliable across OEMs)
            val pfd = runCatching { pf.asParcelFileDescriptor() }.getOrNull()
            if (pfd != null) {
                ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                    FileOutputStream(outFile).use { output -> input.copyTo(output) }
                }
            } else {
                val javaFile = runCatching { pf.asJavaFile() }.getOrNull()
                if (javaFile == null || !javaFile.exists() || javaFile.length() <= 0L) return null
                FileInputStream(javaFile).use { input ->
                    FileOutputStream(outFile).use { output -> input.copyTo(output) }
                }
                runCatching { javaFile.delete() }
            }

            if (!outFile.exists() || outFile.length() <= 0L) return null

            val uri = androidx.core.content.FileProvider.getUriForFile(
                this,
                "${packageName}.fileprovider",
                outFile
            )
            Pair(uri, outFile.absolutePath)
        } catch (_: Exception) {
            null
        }
    }
    private fun promptPinThenOpen(fileUri: Uri, absPath: String, meta: JSONObject) {
        val salt = meta.optString("pinSaltB64", "")
        val hash = meta.optString("pinHashB64", "")

        if (salt.isBlank() || hash.isBlank()) {
            toast("PIN data missing")
            stopAll()
            scanningLocked.set(false)
            return
        }

        val input = com.google.android.material.textfield.TextInputEditText(this).apply {
            hint = "Enter 6-digit PIN"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            maxLines = 1
        }

        val wrap = com.google.android.material.textfield.TextInputLayout(this).apply {
            boxBackgroundMode = com.google.android.material.textfield.TextInputLayout.BOX_BACKGROUND_OUTLINE
            addView(input)
            setPadding(12, 6, 12, 0)
        }

        MaterialAlertDialogBuilder(this)
            .setTitle("PIN required")
            .setMessage("Enter the PIN shown on the sender device.")
            .setView(wrap)
            .setCancelable(false)
            .setNegativeButton("Cancel") { _, _ ->
                stopAll()
                scanningLocked.set(false)
                finish()
            }
            .setPositiveButton("Unlock", null)
            .show()
            .also { dlg ->
                dlg.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val pin = input.text?.toString()?.trim().orEmpty()
                    if (pin.length != 6) {
                        wrap.error = "Enter a valid 6-digit PIN"
                        return@setOnClickListener
                    }
                    wrap.error = null

                    val ok = SharePinCrypto.verifyPin(pin, salt, hash)
                    if (!ok) {
                        wrap.error = "Incorrect PIN"
                        return@setOnClickListener
                    }

                    dlg.dismiss()
                    stopAll()
                    openReceivedViewer(fileUri, absPath, meta)
                    finish()
                }
            }
    }


    /**
     * ✅ Reliable save:
     * - Prefer Nearby temp Java file (best)
     * - Fallback to ParcelFileDescriptor if needed
     * - Always returns FileProvider Uri from /files/received_docs/
     */
    private fun saveReceivedFile(payload: Payload, meta: JSONObject): Uri? {
        return try {
            val name = meta.optString("name", "received_file").ifBlank { "received_file" }
            val mime = meta.optString("mime", "application/octet-stream").ifBlank { "application/octet-stream" }

            val ext = when {
                name.contains('.') -> name.substringAfterLast('.', "").trim()
                mime.contains("pdf", ignoreCase = true) -> "pdf"
                mime.startsWith("image/", ignoreCase = true) -> mime.substringAfter("image/", "jpg").trim()
                else -> ""
            }.let { if (it.isBlank()) "" else ".$it" }

            val outDir = File(filesDir, "received_docs").apply { mkdirs() }
            val outFile = File(outDir, "rx_${System.currentTimeMillis()}$ext")

            val pf = payload.asFile()
            if (pf == null) {
                toast("Receive failed: file payload missing")
                return null
            }

            // ✅ MOST RELIABLE: read via ParcelFileDescriptor (works even when javaFile path is inaccessible)
            val pfd: ParcelFileDescriptor? = try {
                pf.asParcelFileDescriptor()
            } catch (_: Exception) {
                null
            }

            if (pfd != null) {
                ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output)
                    }
                }
            } else {
                // ✅ Fallback: java file (only if accessible)
                val javaFile: File? = try {
                    pf.asJavaFile()
                } catch (_: Exception) {
                    null
                }

                if (javaFile == null || !javaFile.exists() || javaFile.length() <= 0L) {
                    toast("Receive failed: cannot access received file")
                    return null
                }

                FileInputStream(javaFile).use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output)
                    }
                }

                runCatching { javaFile.delete() }
            }

            if (!outFile.exists() || outFile.length() <= 0L) {
                toast("Save failed: empty file")
                return null
            }

            androidx.core.content.FileProvider.getUriForFile(
                this,
                "${packageName}.fileprovider",
                outFile
            )
        } catch (e: Exception) {
            toast("Save failed: ${e.message ?: "unknown"}")
            null
        }
    }



    private fun openReceivedViewer(fileUri: Uri, absPath: String, meta: JSONObject) {
        val title = meta.optString("title", meta.optString("name", "Received")).ifBlank { "Received" }
        val mime = meta.optString("mime", "application/octet-stream").ifBlank { "application/octet-stream" }

        val expiresAtMillis: Long = meta.optLong("expiresAtMillis", -1L)
        val oneTimeView: Boolean = meta.optBoolean("oneTimeView", false)
        val restrictScreenshots: Boolean = meta.optBoolean("restrictScreenshots", true)

        startActivity(Intent(this, ReceivedFilesViewActivity::class.java).apply {
            putExtra(ReceivedFilesViewActivity.EXTRA_FILE_URI, fileUri.toString())
            putExtra(ReceivedFilesViewActivity.EXTRA_FILE_PATH, absPath) // ✅ for delete
            putExtra(ReceivedFilesViewActivity.EXTRA_TITLE, title)
            putExtra(ReceivedFilesViewActivity.EXTRA_MIME, mime)
            putExtra(ReceivedFilesViewActivity.EXTRA_EXPIRES_AT, expiresAtMillis)
            putExtra(ReceivedFilesViewActivity.EXTRA_ONE_TIME, oneTimeView)
            putExtra(ReceivedFilesViewActivity.EXTRA_RESTRICT_SS, restrictScreenshots)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
    }


    private fun extractPayloadJsonFromQr(raw: String): String? {
        return try {
            val uri: Uri = if (raw.startsWith("intent://")) {
                val intent = Intent.parseUri(raw, Intent.URI_INTENT_SCHEME)
                intent.data ?: Uri.parse(raw)
            } else {
                Uri.parse(raw)
            }
            val encoded = uri.getQueryParameter("payload") ?: return null
            SharePayloadCodec.decode(encoded)
        } catch (_: Exception) {
            null
        }
    }

    private fun hasAllNearbyPermissions(): Boolean {
        return nearbyPerms().all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun showNearbyRationaleDialog(need: List<String>) {
        if (showingPermDialog) return
        showingPermDialog = true

        MaterialAlertDialogBuilder(this)
            .setTitle("Nearby permission required")
            .setMessage("DocNest uses Nearby Connections (Bluetooth / Wi-Fi Direct) to receive files.\n\nTap Allow to continue.")
            .setCancelable(false)
            .setNegativeButton("Cancel") { _, _ ->
                showingPermDialog = false
                stopAll()
                finish()
            }
            .setPositiveButton("Allow") { _, _ ->
                showingPermDialog = false
                requestNearbyPerms.launch(need.toTypedArray())
            }
            .show()
    }

    private fun showGoToSettingsDialog(message: String) {
        if (showingPermDialog) return
        showingPermDialog = true

        MaterialAlertDialogBuilder(this)
            .setTitle("Enable permission in Settings")
            .setMessage(message)
            .setCancelable(false)
            .setNegativeButton("Cancel") { _, _ ->
                showingPermDialog = false
                stopAll()
                finish()
            }
            .setPositiveButton("Open Settings") { _, _ ->
                showingPermDialog = false
                pendingResumeDiscovery = true
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$packageName")
                })
            }
            .show()
    }

    private fun showLocationRequiredDialog() {
        if (showingLocationDialog) return
        showingLocationDialog = true

        MaterialAlertDialogBuilder(this)
            .setTitle("Turn on Location")
            .setMessage(
                "To discover nearby devices, Location must be ON (required by Android / OEMs for Bluetooth scanning).\n\nTurn on Location and come back."
            )
            .setCancelable(false)
            .setNegativeButton("Cancel") { _, _ ->
                showingLocationDialog = false
                stopAll()
                scanningLocked.set(false)
            }
            .setPositiveButton("Open Location Settings") { _, _ ->
                showingLocationDialog = false
                pendingResumeDiscovery = true
                startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
            .show()
    }

    private fun isLocationEnabled(): Boolean {
        return try {
            val lm = getSystemService(LOCATION_SERVICE) as LocationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lm.isLocationEnabled
            } else {
                @Suppress("DEPRECATION")
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
        } catch (_: Exception) {
            true // don't block if we can't read it
        }
    }

    // Receiver MUST NOT request ADVERTISE (sender uses it)
    private fun nearbyPerms(): List<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
