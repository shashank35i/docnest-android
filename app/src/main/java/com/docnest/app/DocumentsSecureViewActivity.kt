package com.docnest.app

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.docnest.app.databinding.ActivityDocumentsSecureViewBinding
import com.docnest.app.ui.PdfPagesAdapter
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max

class DocumentsSecureViewActivity : LockedActivity() {

    private lateinit var binding: ActivityDocumentsSecureViewBinding

    private var docId: String? = null
    private var currentFileUri: Uri? = null

    private var currentTitle: String = "Document"
    private var addedOnIso: String? = null
    private var expiresOnIso: String? = null
    private var category: String? = null

    private var pdfPfd: ParcelFileDescriptor? = null
    private var pdfAdapter: PdfPagesAdapter? = null

    private var pendingId: String? = null

    private val isoFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
    private val prettyFmt = SimpleDateFormat("MMMM dd, yyyy", Locale.US)

    private var detailsVisible = false
    private var detailsScrim: View? = null
    private var detailsSheet: View? = null
    private val editLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { loadDoc() }

    companion object {
        private const val MENU_ID_INFO = 3001
        private const val TAG_DETAILS_SCRIM = "details_scrim"
        private const val TAG_DETAILS_SHEET = "details_sheet"
        private const val STATE_DETAILS_VISIBLE = "state_details_visible"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDocumentsSecureViewBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window.statusBarColor = Color.BLACK
        WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars = false
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            window.decorView.systemUiVisibility =
                window.decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
        }
        detailsVisible = savedInstanceState?.getBoolean(STATE_DETAILS_VISIBLE, false) ?: false

        detailsScrim = binding.root.findViewWithTag(TAG_DETAILS_SCRIM)
        detailsSheet = binding.root.findViewWithTag(TAG_DETAILS_SHEET)

        setupSystemBars()
        setupInsets()

        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
        setupToolbarMenu()

        binding.btnShare.setOnClickListener { openShareFlow() }
        binding.btnEdit.setOnClickListener { openEditFlow() }

        setupPdfRecycler()
        installGestureGuards()

        setDetailsVisible(detailsVisible, animate = false)

        // Incoming extras
        pendingId = intent.getStringExtra(EditDocumentActivity.EXTRA_PENDING_ID)

        docId = intent.getStringExtra("DOC_ID")
            ?: intent.getStringExtra("OPEN_DOC_ID")
                    ?: intent.getStringExtra("docId")

        intent.getStringExtra("SAVED_URI")?.let {
            currentFileUri = runCatching { Uri.parse(it) }.getOrNull()
            if (docId.isNullOrBlank()) {
                docId = parseDocIdFromUri(currentFileUri)
            }
        }

        loadDoc()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_DETAILS_VISIBLE, detailsVisible)
    }

    override fun onDestroy() {
        super.onDestroy()
        closePdf()
    }

    private fun setupSystemBars() {
        // FORCE: black status bar + white icons (do not make it transparent)
        window.statusBarColor = Color.BLACK
        WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars = false

        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            window.decorView.systemUiVisibility =
                window.decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
        }
    }


    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())

            binding.toolbar.setPadding(sys.left, sys.top, sys.right, 0)

            val bottomPad = max(sys.bottom, dp(8))
            binding.bottomBar.setPadding(sys.left, 0, sys.right, bottomPad)

            // Keep PDF list above bottom actions
            val extraBottom = bottomPad + dp(86)
            binding.rvPdfPages.setPadding(
                binding.rvPdfPages.paddingLeft,
                binding.rvPdfPages.paddingTop,
                binding.rvPdfPages.paddingRight,
                max(binding.rvPdfPages.paddingBottom, extraBottom)
            )

            insets
        }
    }

    private fun setupToolbarMenu() {
        val menu = binding.toolbar.menu
        menu.clear()

        val info = menu.add(0, MENU_ID_INFO, 0, "")
        info.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        info.icon = getDrawable(android.R.drawable.ic_menu_info_details)
        info.icon?.setTint(getColor(android.R.color.white))

        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_ID_INFO -> {
                    setDetailsVisible(!detailsVisible, animate = true)
                    true
                }
                else -> false
            }
        }

        detailsScrim?.setOnClickListener { setDetailsVisible(false, animate = true) }
    }

    private fun setDetailsVisible(show: Boolean, animate: Boolean) {
        detailsVisible = show

        val scrim = detailsScrim
        val sheet = detailsSheet
        if (scrim == null || sheet == null) return

        if (!animate) {
            scrim.visibility = if (show) View.VISIBLE else View.GONE
            scrim.alpha = if (show) 1f else 0f

            sheet.visibility = if (show) View.VISIBLE else View.GONE
            sheet.alpha = if (show) 1f else 0f
            sheet.translationY = if (show) 0f else sheet.height.toFloat()
            return
        }

        if (show) {
            scrim.visibility = View.VISIBLE
            scrim.alpha = 0f
            scrim.animate()
                .alpha(1f)
                .setDuration(140)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .start()

            sheet.visibility = View.VISIBLE
            sheet.alpha = 0f
            sheet.post {
                val h = max(sheet.height, dp(320))
                sheet.translationY = h.toFloat()
                sheet.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(220)
                    .setInterpolator(AccelerateDecelerateInterpolator())
                    .start()
            }
        } else {
            scrim.animate()
                .alpha(0f)
                .setDuration(120)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .withEndAction { scrim.visibility = View.GONE }
                .start()

            val h = max(sheet.height, dp(320))
            sheet.animate()
                .translationY(h.toFloat())
                .alpha(0f)
                .setDuration(180)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .withEndAction { sheet.visibility = View.GONE }
                .start()
        }
    }

    // -------------------------------------------------------------------------------------
    // ✅ Critical: stop parents from stealing pinch / pan
    // -------------------------------------------------------------------------------------

    private fun installGestureGuards() {

        fun disallowFrom(v: View, disallow: Boolean) {
            var p = v.parent
            while (p != null) {
                try { p.requestDisallowInterceptTouchEvent(disallow) } catch (_: Exception) {}
                p = p.parent
            }
        }

        binding.ivFileIcon.setOnTouchListener { v, ev ->
            val wants = ev.pointerCount >= 2 ||
                    ev.actionMasked == MotionEvent.ACTION_MOVE ||
                    ev.actionMasked == MotionEvent.ACTION_DOWN

            if (wants) disallowFrom(v, true)
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                disallowFrom(v, false)
            }
            false
        }

        binding.rvPdfPages.setOnTouchListener { v, ev ->
            val wants = ev.pointerCount >= 2 ||
                    ev.actionMasked == MotionEvent.ACTION_MOVE ||
                    ev.actionMasked == MotionEvent.ACTION_DOWN

            if (wants) disallowFrom(v, true)
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                disallowFrom(v, false)
            }
            false
        }
    }

    // -------------------------------------------------------------------------------------
    // PDF
    // -------------------------------------------------------------------------------------

    private fun setupPdfRecycler() {
        binding.rvPdfPages.layoutManager = LinearLayoutManager(this)
        binding.rvPdfPages.setHasFixedSize(false)
        pdfAdapter = PdfPagesAdapter(lifecycleScope)
        binding.rvPdfPages.adapter = pdfAdapter
    }

    private fun closePdf() {
        runCatching { pdfAdapter?.close() }
        runCatching { pdfPfd?.close() }
        pdfPfd = null
    }

    // -------------------------------------------------------------------------------------
    // ✅ Restore previous metadata load behavior (meta file first, then DocumentStore fallback)
    // -------------------------------------------------------------------------------------

    private fun loadDoc() {
        val id = docId

        if (!id.isNullOrBlank()) {
            val metaJson = readMetaFile(id)
            if (metaJson != null) {
                currentTitle = metaJson.optString("title", "Document").ifBlank { "Document" }
                binding.tvDocTitle.text = currentTitle
                binding.toolbar.title = currentTitle

                category = metaJson.optString("category", null)
                    ?.takeIf { it.isNotBlank() && it.lowercase(Locale.US) != "null" }

                val added = metaJson.optString("addedOn", null)
                    ?.takeIf { !it.isNullOrBlank() && it.lowercase(Locale.US) != "null" }

                val expiry = metaJson.optString("expiryDate", null)
                    ?.takeIf { !it.isNullOrBlank() && it.lowercase(Locale.US) != "null" }

                val warranty = metaJson.optString("warrantyExpiry", null)
                    ?.takeIf { !it.isNullOrBlank() && it.lowercase(Locale.US) != "null" }

                addedOnIso = added
                    ?: metaJson.optString("purchaseDate", null)
                        .takeIf { !it.isNullOrBlank() && it.lowercase(Locale.US) != "null" }

                expiresOnIso = expiry ?: warranty

                currentFileUri = resolveFileUriForDocId(id, metaJson) ?: currentFileUri

                binding.tvCategory.text = category ?: guessCategory(metaJson.optString("detailsJson", ""))
                bindDates()
                bindStatusPill()
                bindFileMeta(currentFileUri, pdfPageCount = null)
                bindViewer(currentFileUri)
                return
            }

            val storeMeta = runCatching { DocumentStore.getDoc(this, id) }.getOrNull()
            if (storeMeta != null) {
                currentTitle = storeMeta.title.ifBlank { "Document" }
                binding.tvDocTitle.text = currentTitle
                binding.toolbar.title = currentTitle

                currentFileUri = storeMeta.imageUri

                val o = runCatching { JSONObject(storeMeta.detailsJson) }.getOrNull()
                addedOnIso =
                    o?.optString("addedOn", null).takeIf { !it.isNullOrBlank() && it.lowercase(Locale.US) != "null" }
                        ?: o?.optString("purchaseDate", null).takeIf { !it.isNullOrBlank() && it.lowercase(Locale.US) != "null" }

                expiresOnIso =
                    o?.optString("expiryDate", null).takeIf { !it.isNullOrBlank() && it.lowercase(Locale.US) != "null" }
                        ?: o?.optString("warrantyExpiry", null).takeIf { !it.isNullOrBlank() && it.lowercase(Locale.US) != "null" }

                binding.tvCategory.text = guessCategory(storeMeta.detailsJson)

                bindDates()
                bindStatusPill()
                bindFileMeta(currentFileUri, pdfPageCount = null)
                bindViewer(currentFileUri)
                return
            }
        }

        binding.tvDocTitle.text = currentTitle
        binding.toolbar.title = currentTitle
        binding.tvCategory.text = "Files"
        bindDates()
        bindStatusPill()
        bindFileMeta(currentFileUri, pdfPageCount = null)
        bindViewer(currentFileUri)
    }

    // -------------------------------------------------------------------------------------
    // Viewer binding (full screen, albums-like overlays; no "1/1")
    // -------------------------------------------------------------------------------------

    private fun bindViewer(uri: Uri?) {
        closePdf()
        binding.pbViewer.visibility = View.GONE

        // Always keep toolbar title as document title (per your requirement)
        binding.toolbar.title = currentTitle

        if (uri == null) {
            binding.ivFileIcon.visibility = View.VISIBLE
            binding.rvPdfPages.visibility = View.GONE
            binding.ivFileIcon.setImageResource(R.drawable.ic_file)
            binding.ivFileIcon.setScaleLimits(1f, 8f)
            binding.ivFileIcon.post { binding.ivFileIcon.resetToFit() }
            return
        }

        val mime = (contentResolver.getType(uri) ?: guessMimeFromUri(uri)).lowercase(Locale.US)

        when {
            mime.contains("pdf") -> {
                binding.ivFileIcon.visibility = View.GONE
                binding.rvPdfPages.visibility = View.VISIBLE

                binding.pbViewer.visibility = View.VISIBLE
                val pfd = runCatching { contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
                if (pfd == null) {
                    binding.pbViewer.visibility = View.GONE
                    toast("Unable to open PDF")
                    return
                }

                pdfPfd = pfd
                runCatching { pdfAdapter?.setPdf(pfd) }
                    .onFailure { toast("PDF render failed") }

                binding.pbViewer.visibility = View.GONE

                // Update details meta with page count (without changing toolbar title)
                binding.rvPdfPages.post {
                    val pages = binding.rvPdfPages.adapter?.itemCount?.takeIf { it > 0 }
                    bindFileMeta(uri, pdfPageCount = pages)
                }
            }

            mime.startsWith("image/") || looksLikeImage(uri) -> {
                binding.rvPdfPages.visibility = View.GONE
                binding.ivFileIcon.visibility = View.VISIBLE

                binding.ivFileIcon.setImageURI(null)
                val ok = runCatching { binding.ivFileIcon.setImageURI(uri) }.isSuccess
                if (!ok) {
                    binding.ivFileIcon.setImageResource(R.drawable.ic_image)
                    binding.ivFileIcon.setColorFilter(getColor(R.color.blue_primary))
                } else {
                    binding.ivFileIcon.clearColorFilter()
                }

                binding.ivFileIcon.setScaleLimits(1f, 12f)
                binding.ivFileIcon.post { binding.ivFileIcon.resetToFit() }
            }

            else -> {
                binding.rvPdfPages.visibility = View.GONE
                binding.ivFileIcon.visibility = View.VISIBLE

                val iconRes = when {
                    mime.contains("word") || mime.contains("doc") -> R.drawable.ic_document_blue
                    mime.contains("sheet") || mime.contains("excel") || mime.contains("xls") -> R.drawable.ic_document_blue
                    else -> R.drawable.ic_file
                }
                binding.ivFileIcon.setImageResource(iconRes)
                binding.ivFileIcon.setColorFilter(getColor(R.color.blue_primary))

                binding.ivFileIcon.setScaleLimits(1f, 6f)
                binding.ivFileIcon.post { binding.ivFileIcon.resetToFit() }
            }
        }
    }

    // -------------------------------------------------------------------------------------
    // Status pill (keep your existing behavior)
    // -------------------------------------------------------------------------------------

    private enum class StatusKind { NO_EXPIRY, VALID, EXPIRING_SOON, EXPIRED }

    private data class StatusUi(
        val kind: StatusKind,
        val label: String,
        val iconRes: Int,
        val fgColor: Int,
        val bgTint: Int
    )

    private fun bindStatusPill() {
        val ui = computeStatusUi(expiresOnIso)

        binding.tvStatus.text = ui.label
        binding.tvStatus.setTextColor(ui.fgColor)

        binding.ivStatus.setImageResource(ui.iconRes)
        binding.ivStatus.setColorFilter(ui.fgColor)

        binding.rightStatusWrap.background?.mutate()?.setTint(ui.bgTint)
    }

    private fun computeStatusUi(expiresIso: String?): StatusUi {
        val success = getColor(R.color.color_success)
        val warn = getColor(R.color.colorWarning)
        val err = getColor(R.color.colorError)
        val neutral = getColor(R.color.text_secondary)

        fun soft(color: Int): Int = ColorUtils.setAlphaComponent(color, 28)

        if (expiresIso.isNullOrBlank() || !isValidIso(expiresIso)) {
            return StatusUi(
                kind = StatusKind.NO_EXPIRY,
                label = "No expiry",
                iconRes = R.drawable.ic_clock_18,
                fgColor = neutral,
                bgTint = soft(neutral)
            )
        }

        val days = daysUntilEndOfDay(expiresIso)

        return when {
            days < 0 -> StatusUi(StatusKind.EXPIRED, "Expired", R.drawable.ic_warning_18, err, soft(err))
            days <= 7 -> StatusUi(StatusKind.EXPIRING_SOON, "Expiring", R.drawable.ic_warning_18, warn, soft(warn))
            else -> StatusUi(StatusKind.VALID, "Valid", R.drawable.ic_check_circle_18, success, soft(success))
        }
    }

    private fun daysUntilEndOfDay(iso: String): Int {
        val exp = parseIsoToCalendar(iso) ?: return 0
        exp.set(Calendar.HOUR_OF_DAY, 23)
        exp.set(Calendar.MINUTE, 59)
        exp.set(Calendar.SECOND, 59)
        exp.set(Calendar.MILLISECOND, 999)

        val now = Calendar.getInstance().timeInMillis
        val diffMs = exp.timeInMillis - now
        return (diffMs / (24L * 60L * 60L * 1000L)).toInt()
    }

    private fun parseIsoToCalendar(iso: String): Calendar? {
        return try {
            val d = isoFmt.parse(iso) ?: return null
            Calendar.getInstance().apply { time = d }
        } catch (_: Exception) {
            null
        }
    }

    // -------------------------------------------------------------------------------------
    // File meta / dates
    // -------------------------------------------------------------------------------------

    private fun bindDates() {
        binding.tvAddedOn.text = addedOnIso?.let { isoToPretty(it) } ?: "—"
        binding.tvExpiresOn.text = expiresOnIso?.let { isoToPretty(it) } ?: "—"
    }

    private fun bindFileMeta(uri: Uri?, pdfPageCount: Int?) {
        if (uri == null) {
            binding.tvFileMetaTop.text = "FILE • 0 B"
            binding.tvFileInfo.text = "—"
            return
        }

        val mime = (contentResolver.getType(uri) ?: guessMimeFromUri(uri)).lowercase(Locale.US)
        val sizeBytes = querySize(uri)
        val sizePretty = humanSize(sizeBytes)

        val topType = when {
            mime.contains("pdf") -> "PDF"
            mime.startsWith("image/") -> "IMAGE"
            else -> "FILE"
        }

        val pagesPart = if (mime.contains("pdf") && (pdfPageCount ?: 0) > 0) {
            " • ${String.format(Locale.US, "%,d", pdfPageCount)} pages"
        } else ""

        binding.tvFileMetaTop.text = "$topType • $sizePretty$pagesPart"
        binding.tvFileInfo.text = "$topType • $sizePretty"
    }

    // -------------------------------------------------------------------------------------
    // Share / Edit (NO behavior change)
    // -------------------------------------------------------------------------------------

    private fun openShareFlow() {
        val uri = currentFileUri ?: run {
            val id = docId
            if (id.isNullOrBlank()) null else resolveFileUriForDocId(id, readMetaFile(id))
        }
        currentFileUri = uri

        if (uri == null) {
            toast("No file to share")
            return
        }

        val i = Intent(this, ShareDocumentActivity::class.java).apply {
            putExtra("DOC_ID", docId)
            putExtra("TITLE", currentTitle)
            putExtra("FILE_URI", uri.toString())
            putExtra("SAVED_URI", uri.toString())
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(i)
    }

    private fun openEditFlow() {
        val id = docId ?: parseDocIdFromUri(currentFileUri)

        if (id.isNullOrBlank()) {
            toast("Missing document")
            return
        }

        val i = Intent(this, EditDocumentActivity::class.java).apply {
            putExtra(EditDocumentActivity.EXTRA_DOC_ID, id)
        }
        editLauncher.launch(i)
    }

    // -------------------------------------------------------------------------------------
    // Storage helpers
    // -------------------------------------------------------------------------------------

    private fun readMetaFile(docId: String): JSONObject? {
        return try {
            val dir = File(filesDir, "secure_docs")
            val metaFile = File(dir, "doc_$docId.json")
            if (!metaFile.exists()) return null
            JSONObject(metaFile.readText())
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveFileUriForDocId(docId: String, meta: JSONObject?): Uri? {
        return try {
            val dir = File(filesDir, "secure_docs")
            if (!dir.exists()) return null

            val extFromMeta = meta?.optString("fileExt", null)
                ?.lowercase(Locale.US)
                ?.trim()
                ?.takeIf { it.isNotBlank() && it != "null" }

            fun fileForExt(ext: String) = File(dir, "doc_$docId.$ext")

            val candidates = ArrayList<File>()
            if (!extFromMeta.isNullOrBlank()) candidates.add(fileForExt(extFromMeta))
            candidates.add(fileForExt("jpg"))
            candidates.add(fileForExt("jpeg"))
            candidates.add(fileForExt("png"))
            candidates.add(fileForExt("webp"))
            candidates.add(fileForExt("pdf"))

            val file = candidates.firstOrNull { it.exists() } ?: return null
            FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
        } catch (_: Exception) {
            null
        }
    }

    private fun parseDocIdFromUri(uri: Uri?): String? {
        if (uri == null) return null
        return try {
            val s = uri.toString()
            val seg = uri.lastPathSegment ?: s
            val m = Regex("""doc_([0-9a-fA-F\-]{10,})\.""").find(seg)
                ?: Regex("""doc_([0-9a-fA-F\-]{10,})\.""").find(s)
            m?.groupValues?.getOrNull(1)
        } catch (_: Exception) {
            null
        }
    }

    // -------------------------------------------------------------------------------------
    // Misc helpers
    // -------------------------------------------------------------------------------------

    private fun looksLikeImage(uri: Uri): Boolean {
        val s = uri.toString().lowercase(Locale.US)
        return s.contains(".jpg") || s.contains(".jpeg") || s.contains(".png") || s.contains(".webp")
    }

    private fun guessMimeFromUri(uri: Uri): String {
        val s = uri.toString().lowercase(Locale.US)
        return when {
            s.endsWith(".pdf") -> "application/pdf"
            s.endsWith(".png") -> "image/png"
            s.endsWith(".webp") -> "image/webp"
            s.endsWith(".jpg") || s.endsWith(".jpeg") -> "image/jpeg"
            else -> "application/octet-stream"
        }
    }

    // ✅ FIXED
    private fun querySize(uri: Uri): Long {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && c.moveToFirst()) c.getLong(idx) else -1L
            } ?: -1L
        } catch (_: Exception) {
            -1L
        }
    }

    private fun humanSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.1f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    private fun isoToPretty(iso: String): String? {
        return try {
            val d: Date = isoFmt.parse(iso) ?: return null
            prettyFmt.format(d)
        } catch (_: Exception) { null }
    }

    private fun isValidIso(iso: String): Boolean {
        return try { isoFmt.parse(iso) != null } catch (_: Exception) { false }
    }

    private fun guessCategory(detailsJson: String): String {
        val t = detailsJson.lowercase(Locale.US)
        return when {
            t.contains("passport") || t.contains("aadhaar") || t.contains("pan") || t.contains("id") -> "Id"
            t.contains("certificate") -> "Certificate"
            t.contains("bill") || t.contains("invoice") || t.contains("receipt") || t.contains("college") || t.contains("emi") -> "Bills"
            else -> "Files"
        }
    }

    private fun addSpace(parent: LinearLayout) {
        val v = View(this)
        v.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(10)
        )
        parent.addView(v)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
