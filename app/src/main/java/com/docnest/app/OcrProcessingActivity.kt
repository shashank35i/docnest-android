package com.docnest.app

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.lifecycleScope
import com.docnest.app.databinding.ActivityOcrProcessingBinding
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min

class OcrProcessingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOcrProcessingBinding
    private var workJob: Job? = null

    // ✅ new big-app style animation (no rotation)
    private var scanAnimSet: AnimatorSet? = null

    private var isCancelled = false
    private var currentProgress = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOcrProcessingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnCancel.setOnClickListener {
            isCancelled = true
            workJob?.cancel()
            finish()
        }

        val uriStr = intent.getStringExtra("IMAGE_URI")
        if (uriStr.isNullOrBlank()) {
            showErrorAndExit("No file received. Please try again.")
            return
        }

        startScanLightAnimation()
        setStepState(done1 = false, done2 = false, active = 1)

        workJob = lifecycleScope.launch {
            try {
                // 1) Detect / load
                updateSubtitle(getString(R.string.step_detect_document_sub))
                animateTo(15)
                val safeUri = withContext(Dispatchers.IO) { ensureLocalCacheUri(Uri.parse(uriStr)) }
                setStepState(done1 = true, done2 = false, active = 2)

                // 2) OCR extract
                updateSubtitle(getString(R.string.step_extract_text_sub))
                animateTo(45)
                val rawText = recognizeTextWithPreprocess(safeUri)
                if (rawText.isBlank()) throw IllegalStateException("Could not read text. Try a clearer scan.")
                setStepState(done1 = true, done2 = true, active = 3)

                // 3) Identify fields
                updateSubtitle(getString(R.string.step_identify_fields_sub))
                animateTo(75)
                val details = withContext(Dispatchers.Default) {
                    OcrFieldExtractor.extract(rawText)
                }

                // 4) Finalize
                updateSubtitle(getString(R.string.step_process_details_sub))
                animateTo(100)
                setStepState(done1 = true, done2 = true, active = 4, done3 = true, done4 = true)

                openPreview(details, safeUri)

            } catch (_: CancellationException) {
                // cancelled
            } catch (e: Exception) {
                if (!isCancelled) showRetryDialog(e.message ?: "Processing failed. Please try again.")
            }
        }
    }

    override fun onDestroy() {
        scanAnimSet?.cancel()
        scanAnimSet = null
        workJob?.cancel()
        super.onDestroy()
    }

    /**
     * ✅ Big-app style scan animation:
     * - gentle vertical sweep (like scanning light moving)
     * - alpha pulse (light appearing and fading)
     * - tiny scale pulse (premium feel)
     * NO ROTATION.
     */
    private fun startScanLightAnimation() {
        scanAnimSet?.cancel()

        val v = binding.ivScanAnimation
        v.clearAnimation()

        val sweep = ObjectAnimator.ofFloat(v, View.TRANSLATION_Y, 0f, dp(10f), 0f).apply {
            duration = 1100
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = AccelerateDecelerateInterpolator()
        }

        val glow = ObjectAnimator.ofFloat(v, View.ALPHA, 0.35f, 1f, 0.35f).apply {
            duration = 900
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = AccelerateDecelerateInterpolator()
        }

        val scaleX = ObjectAnimator.ofFloat(v, View.SCALE_X, 0.98f, 1.03f, 0.98f).apply {
            duration = 900
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = AccelerateDecelerateInterpolator()
        }

        val scaleY = ObjectAnimator.ofFloat(v, View.SCALE_Y, 0.98f, 1.03f, 0.98f).apply {
            duration = 900
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = AccelerateDecelerateInterpolator()
        }

        scanAnimSet = AnimatorSet().apply {
            playTogether(sweep, glow, scaleX, scaleY)
            start()
        }
    }

    private fun updateSubtitle(text: String) {
        binding.tvSubtitle.text = text
    }

    private fun setUiProgress(p: Int) {
        currentProgress = p.coerceIn(0, 100)
        binding.progressBar.progress = currentProgress
        binding.tvProgressValue.text = "$currentProgress%"
    }

    private fun animateTo(target: Int) {
        val t = target.coerceIn(0, 100)
        ValueAnimator.ofInt(currentProgress, t).apply {
            duration = 450
            addUpdateListener { setUiProgress(it.animatedValue as Int) }
            start()
        }
    }

    private fun setStepState(
        done1: Boolean,
        done2: Boolean,
        active: Int,
        done3: Boolean = false,
        done4: Boolean = false
    ) {
        applyStep(1, done1, active == 1)
        applyStep(2, done2, active == 2)
        applyStep(3, done3, active == 3)
        applyStep(4, done4, active == 4)
    }

    private fun applyStep(step: Int, done: Boolean, isActive: Boolean) {
        val iconContainer = when (step) {
            1 -> binding.step1Icon
            2 -> binding.step2Icon
            3 -> binding.step3Icon
            else -> binding.step4Icon
        }
        val check = when (step) {
            1 -> binding.ivStep1Check
            2 -> binding.ivStep2Check
            3 -> binding.ivStep3Check
            else -> binding.ivStep4Check
        }
        val num = when (step) {
            1 -> binding.tvStep1Num
            2 -> binding.tvStep2Num
            3 -> binding.tvStep3Num
            else -> binding.tvStep4Num
        }
        val label = when (step) {
            1 -> binding.tvStep1Label
            2 -> binding.tvStep2Label
            3 -> binding.tvStep3Label
            else -> binding.tvStep4Label
        }

        if (done) {
            iconContainer.setBackgroundResource(R.drawable.bg_step_circle_done)
            check.visibility = View.VISIBLE
            num.visibility = View.GONE
            label.setTextColor(ContextCompat.getColor(this, R.color.colorTextPrimary))
        } else {
            check.visibility = View.GONE
            num.visibility = View.VISIBLE
            num.text = step.toString()

            if (isActive) {
                iconContainer.setBackgroundResource(R.drawable.bg_step_circle_active)
                label.setTextColor(ContextCompat.getColor(this, R.color.colorTextPrimary))
            } else {
                iconContainer.setBackgroundResource(R.drawable.bg_step_circle_inactive)
                label.setTextColor(ContextCompat.getColor(this, R.color.colorTextSecondary))
            }
        }
    }

    /**
     * ✅ Production OCR:
     * - decode safely
     * - rotate via EXIF
     * - auto-crop whitespace
     * - contrast boost + sharpen
     * - ML Kit OCR
     */
    private suspend fun recognizeTextWithPreprocess(uri: Uri): String = withContext(Dispatchers.Default) {
        val bmp = withContext(Dispatchers.IO) { decodeBitmapSmart(uri) }
            ?: throw IllegalStateException("Unable to open this file.")

        val processed = preprocessForOcr(bmp)
        bmp.recycleSafely()

        val image = InputImage.fromBitmap(processed, 0)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

        try {
            suspendCancellableCoroutine { cont ->
                recognizer.process(image)
                    .addOnSuccessListener { result -> cont.resume(result.text ?: "") }
                    .addOnFailureListener { e -> cont.resumeWithException(e) }
            }
        } finally {
            try { recognizer.close() } catch (_: Exception) {}
            processed.recycleSafely()
        }
    }

    private fun decodeBitmapSmart(uri: Uri): Bitmap? {
        val mime = contentResolver.getType(uri) ?: ""
        val uriStr = uri.toString()
        return if (mime == "application/pdf" || uriStr.endsWith(".pdf", true)) {
            renderPdfFirstPage(uri)
        } else {
            decodeImageWithExif(uri)
        }
    }

    private fun renderPdfFirstPage(uri: Uri): Bitmap? {
        contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (renderer.pageCount <= 0) return null
                val page = renderer.openPage(0)

                val scale = 2
                val width = page.width * scale
                val height = page.height * scale

                val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                Canvas(bmp).drawColor(Color.WHITE)

                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                page.close()
                return bmp
            }
        }
        return null
    }

    private fun decodeImageWithExif(uri: Uri): Bitmap? {
        val maxDim = 2200

        val raw = if (Build.VERSION.SDK_INT >= 28) {
            val src = ImageDecoder.createSource(contentResolver, uri)
            ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val scale = max(w, h).toFloat() / maxDim.toFloat()
                if (scale > 1f) decoder.setTargetSize((w / scale).toInt(), (h / scale).toInt())
                decoder.isMutableRequired = true
            }.copy(Bitmap.Config.ARGB_8888, true)
        } else {
            val optsBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, optsBounds) }
            val w = optsBounds.outWidth
            val h = optsBounds.outHeight
            if (w <= 0 || h <= 0) return null

            var sample = 1
            while ((w / sample) > maxDim || (h / sample) > maxDim) sample *= 2

            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        }

        val rot = readExifRotation(uri)
        return if (rot != 0 && raw != null) rotateBitmap(raw, rot) else raw
    }

    private fun readExifRotation(uri: Uri): Int {
        return try {
            contentResolver.openInputStream(uri)?.use { input ->
                val exif = ExifInterface(input)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        } catch (_: Exception) { 0 }
    }

    private fun rotateBitmap(src: Bitmap, deg: Int): Bitmap {
        val m = Matrix().apply { postRotate(deg.toFloat()) }
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (out != src) src.recycleSafely()
        return out
    }

    private fun preprocessForOcr(src: Bitmap): Bitmap {
        val cropped = autoCropWhitespace(src)
        val contrasted = boostContrast(cropped, contrast = 1.25f, brightness = 8f)
        cropped.recycleIfDifferent(src)

        val sharpened = sharpen(contrasted)
        contrasted.recycleSafely()
        return sharpened
    }

    private fun autoCropWhitespace(src: Bitmap): Bitmap {
        val scanW = 480
        val scale = src.width.toFloat() / scanW.toFloat()
        val scanH = max(1, (src.height / scale).toInt())

        val small = Bitmap.createScaledBitmap(src, scanW, scanH, true)
        val w = small.width
        val h = small.height

        fun isInk(px: Int): Boolean {
            val r = Color.red(px)
            val g = Color.green(px)
            val b = Color.blue(px)
            val y = (0.299 * r + 0.587 * g + 0.114 * b).toInt()
            return y < 245
        }

        var top = 0
        var bottom = h - 1
        var left = 0
        var right = w - 1

        run {
            var y = 0
            while (y < h) {
                var ink = 0
                var x = 0
                while (x < w) {
                    if (isInk(small.getPixel(x, y))) ink++
                    x += 6
                }
                if (ink > 3) break
                y += 2
            }
            top = min(h - 1, y)
        }

        run {
            var y = h - 1
            while (y >= 0) {
                var ink = 0
                var x = 0
                while (x < w) {
                    if (isInk(small.getPixel(x, y))) ink++
                    x += 6
                }
                if (ink > 3) break
                y -= 2
            }
            bottom = max(0, y)
        }

        run {
            var x = 0
            while (x < w) {
                var ink = 0
                var y = 0
                while (y < h) {
                    if (isInk(small.getPixel(x, y))) ink++
                    y += 6
                }
                if (ink > 3) break
                x += 2
            }
            left = min(w - 1, x)
        }

        run {
            var x = w - 1
            while (x >= 0) {
                var ink = 0
                var y = 0
                while (y < h) {
                    if (isInk(small.getPixel(x, y))) ink++
                    y += 6
                }
                if (ink > 3) break
                x -= 2
            }
            right = max(0, x)
        }

        small.recycleSafely()

        if (right - left < 40 || bottom - top < 40) return src.copy(Bitmap.Config.ARGB_8888, true)

        val pad = 12
        val L = max(0, ((left * scale).toInt() - pad))
        val T = max(0, ((top * scale).toInt() - pad))
        val R = min(src.width, ((right * scale).toInt() + pad))
        val B = min(src.height, ((bottom * scale).toInt() + pad))

        val cw = max(1, R - L)
        val ch = max(1, B - T)

        return Bitmap.createBitmap(src, L, T, cw, ch).copy(Bitmap.Config.ARGB_8888, true)
    }

    private fun boostContrast(src: Bitmap, contrast: Float, brightness: Float): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val cm = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, brightness,
                0f, contrast, 0f, 0f, brightness,
                0f, 0f, contrast, 0f, brightness,
                0f, 0f, 0f, 1f, 0f
            )
        )
        paint.colorFilter = ColorMatrixColorFilter(cm)
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    private fun sharpen(src: Bitmap): Bitmap {
        val kernel = floatArrayOf(
            0f, -1f, 0f,
            -1f, 5f, -1f,
            0f, -1f, 0f
        )
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val rs = RenderScriptCompat()
        rs.convolve3x3(src, out, kernel)
        return out
    }

    /**
     * ✅ Convert external uri to cache FileProvider uri for stable reading.
     * - If PDF: return same uri (we render from it)
     * - If already our FileProvider uri: return it
     */
    private fun ensureLocalCacheUri(src: Uri): Uri {
        val srcStr = src.toString()
        if (srcStr.contains(".fileprovider")) return src

        val mime = contentResolver.getType(src) ?: ""
        if (mime == "application/pdf" || srcStr.endsWith(".pdf", true)) return src

        val dstFile = File(cacheDir, "ocr_input_${System.currentTimeMillis()}.jpg")
        contentResolver.openInputStream(src).use { input ->
            if (input == null) throw IllegalStateException("Unable to open selected image.")
            FileOutputStream(dstFile).use { out -> input.copyTo(out) }
        }

        return FileProvider.getUriForFile(this, "$packageName.fileprovider", dstFile)
    }

    private fun openPreview(details: OcrDetails, imageUri: Uri) {
        val i = Intent(this, OcrPreviewActivity::class.java).apply {
            putExtra("OCR_DETAILS_JSON", details.toJson())
            putExtra("IMAGE_URI", imageUri.toString())
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(i)
        finish()
    }

    private fun showRetryDialog(msg: String) {
        AlertDialog.Builder(this)
            .setTitle("Scanning failed")
            .setMessage(msg)
            .setCancelable(false)
            .setPositiveButton("Retry") { _, _ -> recreate() }
            .setNegativeButton("Cancel") { _, _ -> finish() }
            .show()
    }

    private fun showErrorAndExit(msg: String) {
        AlertDialog.Builder(this)
            .setTitle("Error")
            .setMessage(msg)
            .setPositiveButton("OK") { _, _ -> finish() }
            .setCancelable(false)
            .show()
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density

    private fun Bitmap.recycleSafely() {
        try { if (!isRecycled) recycle() } catch (_: Exception) {}
    }

    private fun Bitmap.recycleIfDifferent(original: Bitmap) {
        if (this != original) recycleSafely()
    }
}

/**
 * ✅ Small self-contained CPU convolution helper (no extra files).
 */
private class RenderScriptCompat {

    fun convolve3x3(input: Bitmap, output: Bitmap, k: FloatArray) {
        val w = input.width
        val h = input.height
        val inPix = IntArray(w * h)
        val outPix = IntArray(w * h)
        input.getPixels(inPix, 0, w, 0, 0, w, h)

        fun clamp(v: Int) = v.coerceIn(0, 255)

        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                var r = 0f
                var g = 0f
                var b = 0f
                var idx = 0
                for (ky in -1..1) {
                    for (kx in -1..1) {
                        val px = inPix[(y + ky) * w + (x + kx)]
                        val kr = k[idx++]
                        r += Color.red(px) * kr
                        g += Color.green(px) * kr
                        b += Color.blue(px) * kr
                    }
                }
                outPix[y * w + x] = Color.argb(255, clamp(r.toInt()), clamp(g.toInt()), clamp(b.toInt()))
            }
        }

        // copy edges
        for (x in 0 until w) {
            outPix[x] = inPix[x]
            outPix[(h - 1) * w + x] = inPix[(h - 1) * w + x]
        }
        for (y in 0 until h) {
            outPix[y * w] = inPix[y * w]
            outPix[y * w + (w - 1)] = inPix[y * w + (w - 1)]
        }

        output.setPixels(outPix, 0, w, 0, 0, w, h)
    }
}
