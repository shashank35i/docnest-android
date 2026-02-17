package com.docnest.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Base64
import android.util.Base64OutputStream
import android.util.Log
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.docnest.app.databinding.ActivityShareSuccessBinding
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.database.FirebaseDatabase
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID

class ShareSuccessActivity : AppCompatActivity() {

    private lateinit var binding: ActivityShareSuccessBinding
    private val connections: ConnectionsClient by lazy { Nearby.getConnectionsClient(this) }
    private val TAG = "ShareSuccess"
    private var qrBitmap: Bitmap? = null

    private var sourceUri: Uri? = null
    private var shareToken: String = ""
    private var metaJsonFinal: String = ""

    private var connectedEndpointId: String? = null
    private var sentFile: Boolean = false
    private var advertising: Boolean = false

    // ✅ temp file used for Payload.fromFile(File) (reliable for receiver)
    private var sourceTempFile: File? = null

    private var qrText: String = ""

    // ✅ PIN protection (do NOT embed PIN, only hash)
    private var pinPlain: String? = null
    private var pinSaltB64: String? = null
    private var pinHashB64: String? = null
    private var pinDialogShown: Boolean = false

    private var pendingNeedPerms: Array<String> = emptyArray()

    companion object {
        private const val SERVICE_ID: String = "com.docnest.app.NEARBY_SHARE_V1"
        private val STRATEGY: Strategy = Strategy.P2P_POINT_TO_POINT
    }

    // ✅ Explicit launcher type to avoid recursive inference
    private val requestNearbyPerms: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _: Map<String, Boolean> ->
            if (hasAllNearbyPermissions()) {
                startAdvertising()
                return@registerForActivityResult
            }

            val need: List<String> = nearbyPerms().filter { !isGranted(it) }
            val permanentlyDenied: Boolean = need.any { p -> !shouldShowRequestPermissionRationale(p) }

            if (permanentlyDenied) {
                showGoToSettingsDialog("Nearby permissions are required to share files.")
            } else {
                showPermissionDialog(
                    title = "Nearby permission required",
                    msg = "DocNest uses Nearby Connections (Bluetooth/Wi-Fi Direct) to share files. Allow permission to continue.",
                    allow = { launchNearbyPerms(need) }
                )
            }
        }

    private fun launchNearbyPerms(need: List<String>) {
        pendingNeedPerms = need.toTypedArray()
        requestNearbyPerms.launch(pendingNeedPerms)
    }

    // ✅ Explicit callback types (prevents type-check recursion)
    private val payloadCb: PayloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) = Unit

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            if (update.status == PayloadTransferUpdate.Status.SUCCESS) {
                binding.tvSubtitle.text = "Sent ✅"
            }
        }
    }

    private val lifecycleCb: ConnectionLifecycleCallback = object : ConnectionLifecycleCallback() {

        override fun onConnectionInitiated(endpointId: String, connectionInfo: ConnectionInfo) {
            connectedEndpointId = endpointId
            connections.acceptConnection(endpointId, payloadCb)
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            if (!result.status.isSuccess) {
                toast("Connection failed")
                connectedEndpointId = null
                return
            }
            if (sentFile) return

            // 1) Send meta bytes first
            val metaPayload: Payload = Payload.fromBytes(metaJsonFinal.toByteArray(Charsets.UTF_8))
            connections.sendPayload(endpointId, metaPayload)

            // 2) Send file using java.io.File (receiver can read reliably)
            val uri: Uri = sourceUri ?: run {
                toast("Missing file")
                return
            }

            val name: String = queryName(uri).ifBlank { "Document" }
            val mime: String = (contentResolver.getType(uri) ?: guessMimeFromUri(uri)).ifBlank {
                "application/octet-stream"
            }

            val ext: String = buildExt(name, mime) // includes dot or empty

            val tempDir: File = File(cacheDir, "nearby_share").apply { mkdirs() }
            val tempFile: File = File(tempDir, "tx_${System.currentTimeMillis()}$ext")
            sourceTempFile = tempFile

            val prepared: Boolean = copyUriToFile(uri, tempFile)
            if (!prepared) {
                toast("Unable to prepare file for sending")
                return
            }

            val filePayload: Payload = Payload.fromFile(tempFile)

            connections.sendPayload(endpointId, filePayload)
                .addOnSuccessListener {
                    sentFile = true
                    binding.tvSubtitle.text = "Sending… keep this screen open"
                }
                .addOnFailureListener { e ->
                    toast("Send failed: ${e.message ?: "Unknown"}")
                }
        }

        override fun onDisconnected(endpointId: String) {
            connectedEndpointId = null
            // keep advertising while screen is open
            startAdvertising()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityShareSuccessBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnSuccessDone.setOnClickListener { finish() }
        binding.btnSuccessDone.setOnLongClickListener {
            shareFileViaBluetooth()
            true
        }

        val rawPayload: String =
            intent.getStringExtra(ShareDocumentActivity.EXTRA_PAYLOAD_JSON)
                ?: intent.getStringExtra(SharePasswordActivity.EXTRA_PAYLOAD_JSON)
                ?: JSONObject().apply {
                    put("docId", "")
                    put("title", "Document")
                    put("expiresAt", JSONObject.NULL)
                    put("v", 1)
                }.toString()

        sourceUri = extractSourceUri()
        if (sourceUri == null) {
            toast("Missing file to share")
            finish()
            return
        }

        shareToken = UUID.randomUUID().toString().replace("-", "").take(10)

        val base: JSONObject = try {
            JSONObject(rawPayload)
        } catch (_: Exception) {
            JSONObject()
        }

        val expiresOverride: Long? =
            intent.getLongExtra(SharePasswordActivity.EXTRA_EXPIRES_AT_MILLIS, -1L).takeIf { it > 0L }
        val expiresAtMillis: Long? = expiresOverride ?: parseExpiresAtMillis(base.opt("expiresAt"))

        val name: String = queryName(sourceUri!!).ifBlank { "Document" }
        val mime: String = (contentResolver.getType(sourceUri!!) ?: guessMimeFromUri(sourceUri!!))

        val restrictScreenshots: Boolean =
            intent.getBooleanExtra(
                SharePasswordActivity.EXTRA_RESTRICT_SCREENSHOTS,
                base.optBoolean("restrictScreenshots", true)
            )
        val oneTimeView: Boolean =
            intent.getBooleanExtra(
                SharePasswordActivity.EXTRA_ONE_TIME_VIEW,
                base.optBoolean("oneTimeView", false)
            )

        val passwordProtectionOn: Boolean =
            intent.getStringExtra(SharePasswordActivity.EXTRA_PASSWORD_HASH)?.isNotBlank() == true ||
                    base.optBoolean("passwordProtection", true)

        val passwordFromIntent: String? =
            intent.getStringExtra(SharePasswordActivity.EXTRA_PASSWORD)?.takeIf { it.isNotBlank() }
        val saltFromIntent: String? = intent.getStringExtra(SharePasswordActivity.EXTRA_PASSWORD_SALT)
        val hashFromIntent: String? = intent.getStringExtra(SharePasswordActivity.EXTRA_PASSWORD_HASH)

        val saltFromPayload: String = base.optString("pinSaltB64", "")
        val hashFromPayload: String = base.optString("pinHashB64", "")
        val algoFromPayload: String = base.optString("pinAlgo", "SHA-256")

        // ✅ Generate PIN + hash ONLY if protection ON (do NOT embed PIN itself)
        if (passwordProtectionOn) {
            val chosenSalt = listOfNotNull(
                saltFromIntent,
                saltFromPayload.takeIf { it.isNotBlank() }
            ).firstOrNull()
            val chosenHash = listOfNotNull(
                hashFromIntent,
                hashFromPayload.takeIf { it.isNotBlank() }
            ).firstOrNull()

            val pinFromSender: String? = passwordFromIntent?.takeIf { it.length == 6 && it.all { c -> c.isDigit() } }

            if (!chosenSalt.isNullOrBlank() && !chosenHash.isNullOrBlank() && pinFromSender != null) {
                pinPlain = pinFromSender
                pinSaltB64 = chosenSalt
                pinHashB64 = chosenHash
            } else {
                val pin: String = SharePinCrypto.generatePin6()
                val pack: SharePinCrypto.HashPack = SharePinCrypto.hashPin(pin)
                pinPlain = pin
                pinSaltB64 = pack.saltB64
                pinHashB64 = pack.hashB64
            }
        } else {
            pinPlain = null
            pinSaltB64 = null
            pinHashB64 = null
        }

        val meta: JSONObject = JSONObject().apply {
            put("v", 4)
            put("token", shareToken)
            put("expiresAtMillis", expiresAtMillis ?: JSONObject.NULL)
            put("name", name)
            put("mime", mime)
            put("docId", base.optString("docId", ""))
            put("title", base.optString("title", name).ifBlank { name })

            // share controls
            put("oneTimeView", oneTimeView)
            put("restrictScreenshots", restrictScreenshots)
            put("passwordProtection", passwordProtectionOn)

            // ✅ PIN hash fields (NO PIN value)
            if (passwordProtectionOn) {
                put("pinAlgo", algoFromPayload.ifBlank { "SHA-256" })
                put("pinSaltB64", pinSaltB64 ?: JSONObject.NULL)
                put("pinHashB64", pinHashB64 ?: JSONObject.NULL)
            } else {
                put("pinAlgo", JSONObject.NULL)
                put("pinSaltB64", JSONObject.NULL)
                put("pinHashB64", JSONObject.NULL)
            }
        }

        metaJsonFinal = meta.toString()

        qrText = buildIntentQr(metaJsonFinal)
        qrBitmap = generateQrBitmap(qrText, 820)
        val bmp: Bitmap? = qrBitmap
        if (bmp != null) binding.ivQr.setImageBitmap(bmp) else toast(getString(R.string.qr_failed))

        binding.tvSubtitle.text = "Scan or share this QR on the receiver device"
        binding.rootLayoutSuccess.setOnClickListener { }
        binding.cardQr.setOnClickListener { shareQrImage(preferWhatsApp = false) }
        binding.cardQr.setOnLongClickListener {
            shareQrImage(preferWhatsApp = true)
            true
        }

        // ✅ Show PIN dialog to sender (ONLY ONCE)
        if (passwordProtectionOn) {
            pinPlain?.takeIf { it.isNotBlank() }?.let { showPinDialogOnce(it, "Share password") }
        }

        pushShareToFirebase(meta, sourceUri!!)
        ensureNearbyPermissionsThenAdvertise()
    }

    override fun onStop() {
        super.onStop()
        stopAll()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopAll()
    }

    private fun ensureNearbyPermissionsThenAdvertise() {
        if (hasAllNearbyPermissions()) {
            startAdvertising()
            return
        }

        val need: List<String> = nearbyPerms().filter { !isGranted(it) }
        val shouldShow: Boolean = need.any { shouldShowRequestPermissionRationale(it) }

        if (shouldShow) {
            showPermissionDialog(
                title = "Nearby permission required",
                msg = "DocNest uses Nearby Connections (Bluetooth/Wi-Fi Direct) to share files. Allow permission to continue.",
                allow = { launchNearbyPerms(need) }
            )
        } else {
            requestNearbyPerms.launch(need.toTypedArray())
        }
    }

    private fun startAdvertising() {
        if (advertising) return
        advertising = true

        sentFile = false
        connectedEndpointId = null

        val options: AdvertisingOptions = AdvertisingOptions.Builder().setStrategy(STRATEGY).build()

        connections.startAdvertising(
            /* endpointName = */ shareToken,
            /* serviceId = */ SERVICE_ID,
            /* connectionLifecycleCallback = */ lifecycleCb,
            /* advertisingOptions = */ options
        ).addOnSuccessListener {
            binding.tvSubtitle.text = "Waiting for receiver to connect…"
        }.addOnFailureListener { e ->
            advertising = false
            toast("Nearby advertise failed: ${e.message ?: "Unknown"}")
        }
    }

    private fun pushShareToFirebase(meta: JSONObject, uri: Uri) {
        lifecycleScope.launch {
            val base64Data = encodeFileToBase64(uri)
            if (base64Data.isNullOrBlank()) {
                toast("Cloud save failed")
                return@launch
            }

            val expiresObj = meta.opt("expiresAtMillis")
            val expiresForDb: Any? = when (expiresObj) {
                null, JSONObject.NULL -> null
                is Number -> expiresObj
                is String -> expiresObj.toLongOrNull()
                else -> null
            }
            val pinAlgoClean = meta.opt("pinAlgo")?.takeIf { it != JSONObject.NULL }?.toString().orEmpty()

            val payload: MutableMap<String, Any?> = mutableMapOf(
                "token" to shareToken,
                "title" to meta.optString("title", ""),
                "name" to meta.optString("name", ""),
                "mime" to meta.optString("mime", ""),
                "expiresAtMillis" to (expiresForDb ?: ""),
                "oneTimeView" to meta.optBoolean("oneTimeView", false),
                "restrictScreenshots" to meta.optBoolean("restrictScreenshots", true),
                "passwordProtection" to meta.optBoolean("passwordProtection", false),
                "pinAlgo" to pinAlgoClean,
                "pinSaltB64" to (pinSaltB64 ?: ""),
                "pinHashB64" to (pinHashB64 ?: ""),
                "compressed" to true,
                "base64Data" to base64Data,
                "createdAt" to System.currentTimeMillis()
            )

            FirebaseDatabase.getInstance()
                .getReference("shares")
                .child(shareToken)
                .setValue(payload)
                .addOnSuccessListener {
                    binding.tvSubtitle.text = "Share or scan this QR"
                    Log.d(TAG, "RTDB save success for token=$shareToken size=${base64Data.length}")
                }
                .addOnFailureListener { e ->
                    Log.e(TAG, "RTDB save failed for token=$shareToken", e)
                    toast("Cloud save failed: ${e.message ?: "Unknown"}")
                }
        }
    }

    private suspend fun encodeFileToBase64(uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            val input = contentResolver.openInputStream(uri) ?: return@withContext null
            val baos = ByteArrayOutputStream()
            Base64OutputStream(baos, Base64.NO_WRAP).use { b64 ->
                java.util.zip.DeflaterOutputStream(b64).use { deflater ->
                    val buffer = ByteArray(16 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        deflater.write(buffer, 0, read)
                    }
                }
            }
            baos.toString(Charsets.UTF_8.name())
        } catch (_: Exception) {
            null
        }
    }

    private fun shareQrImage(preferWhatsApp: Boolean) {
        val bmp = qrBitmap ?: run {
            toast("QR not ready")
            return
        }
        val cacheDir = File(cacheDir, "qr_share").apply { mkdirs() }
        val file = File(cacheDir, "qr_${System.currentTimeMillis()}.png")
        runCatching {
            FileOutputStream(file).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }.onFailure {
            toast("Unable to prepare QR")
            return
        }

        val uri = androidx.core.content.FileProvider.getUriForFile(
            this,
            "${packageName}.fileprovider",
            file
        )

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (preferWhatsApp) {
                `package` = "com.whatsapp"
            }
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            startActivity(Intent.createChooser(intent, "Share QR"))
        }
    }

    private fun shareFileViaBluetooth() {
        val uri = sourceUri ?: run {
            toast("Missing file to share")
            return
        }
        val mime = contentResolver.getType(uri) ?: guessMimeFromUri(uri)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            `package` = "com.android.bluetooth"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent.createChooser(intent, "Send via Bluetooth"))
            } catch (_: Exception) {
                toast("Bluetooth share not available")
            }
        }
    }

    private fun stopAll() {
        advertising = false
        runCatching { connections.stopAdvertising() }
        runCatching { connections.stopAllEndpoints() }
        connectedEndpointId = null

        // ✅ cleanup temp file
        runCatching { sourceTempFile?.delete() }
        sourceTempFile = null
    }

    private fun showPinDialogOnce(pin: String, title: String = "Sharing PIN") {
        if (pinDialogShown) return
        pinDialogShown = true

        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMessage("Receiver must enter this password to open the file:\n\n$pin")
            .setPositiveButton("OK", null)
            .setCancelable(false)
            .show()
    }

    private fun extractSourceUri(): Uri? {
        val s: String? =
            intent.getStringExtra(ShareDocumentActivity.EXTRA_FILE_URI)
                ?: intent.getStringExtra("SAVED_URI")
                ?: intent.getStringExtra("FILE_URI")
                ?: intent.getStringExtra("uri")
        return if (!s.isNullOrBlank()) {
            try { Uri.parse(s) } catch (_: Exception) { null }
        } else null
    }

    private fun parseExpiresAtMillis(v: Any?): Long? {
        if (v == null || v == JSONObject.NULL) return null
        val s: String = v.toString().trim()
        if (s.isBlank()) return null
        val n: Long = s.toLongOrNull() ?: return null
        return if (n < 2_000_000_000L) n * 1000L else n
    }

    private fun buildIntentQr(metaJson: String): String {
        val encoded: String = SharePayloadCodec.encode(metaJson)
        return "intent://share?payload=$encoded#Intent;scheme=docnest;package=$packageName;end"
    }

    private fun generateQrBitmap(text: String, size: Int): Bitmap? {
        return try {
            val writer = QRCodeWriter()
            val bitMatrix = writer.encode(text, BarcodeFormat.QR_CODE, size, size)
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            for (x in 0 until size) for (y in 0 until size) {
                bmp.setPixel(x, y, if (bitMatrix[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
            }
            bmp
        } catch (_: Exception) {
            null
        }
    }

    private fun queryName(uri: Uri): String {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                val idx: Int = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) c.getString(idx) else ""
            } ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun guessMimeFromUri(uri: Uri): String {
        val s: String = uri.toString().lowercase(Locale.US)
        return when {
            s.endsWith(".pdf") -> "application/pdf"
            s.endsWith(".png") -> "image/png"
            s.endsWith(".webp") -> "image/webp"
            s.endsWith(".jpg") || s.endsWith(".jpeg") -> "image/jpeg"
            else -> "application/octet-stream"
        }
    }

    private fun isGranted(p: String): Boolean {
        return ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasAllNearbyPermissions(): Boolean {
        val perms: List<String> = nearbyPerms()
        for (p in perms) if (!isGranted(p)) return false
        return true
    }

    private fun nearbyPerms(): List<String> {
        return when {
            Build.VERSION.SDK_INT >= 33 -> listOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.NEARBY_WIFI_DEVICES
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> listOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE
            )
            else -> listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    private fun showPermissionDialog(title: String, msg: String, allow: () -> Unit) {
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMessage(msg)
            .setNegativeButton("Cancel") { _, _ -> finish() }
            .setPositiveButton("Allow") { _, _ -> allow() }
            .show()
    }

    private fun showGoToSettingsDialog(message: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Enable permission in Settings")
            .setMessage(message)
            .setNegativeButton("Cancel") { _, _ -> finish() }
            .setPositiveButton("Open Settings") { _, _ ->
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$packageName")
                })
            }
            .show()
    }

    private fun buildExt(name: String, mime: String): String {
        val fromName: String = if (name.contains('.')) name.substringAfterLast('.', "").trim() else ""
        val safeFromName: String = if (fromName.length in 2..5) fromName else ""

        val fromMime: String = when {
            mime.contains("pdf", ignoreCase = true) -> "pdf"
            mime.startsWith("image/", ignoreCase = true) -> mime.substringAfter("image/", "jpg").trim()
            else -> ""
        }

        val chosen: String = if (safeFromName.isNotBlank()) safeFromName else fromMime
        return if (chosen.isBlank()) "" else ".$chosen"
    }

    private fun copyUriToFile(uri: Uri, outFile: File): Boolean {
        return try {
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return false

            outFile.exists() && outFile.length() > 0L
        } catch (_: Exception) {
            false
        }
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }
}
