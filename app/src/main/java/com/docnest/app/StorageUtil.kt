package com.docnest.app

import android.content.Context
import android.view.View
import android.widget.TextView
import java.io.File
import kotlin.math.roundToInt

object StorageUtil {

    fun getAppStorageBytes(ctx: Context): Long {
        var total = 0L
        total += dirSize(ctx.filesDir)
        total += dirSize(ctx.cacheDir)
        ctx.getExternalFilesDir(null)?.let { total += dirSize(it) }
        ctx.externalCacheDir?.let { total += dirSize(it) }
        return total
    }

    private fun dirSize(f: File?): Long {
        if (f == null || !f.exists()) return 0L
        if (f.isFile) return f.length()
        val children = f.listFiles() ?: return 0L
        var sum = 0L
        for (c in children) sum += dirSize(c)
        return sum
    }
}

data class StorageBreakdown(
    val totalUsedBytes: Long,
    val documentsBytes: Long,
    val imagesBytes: Long,
    val otherBytes: Long,
    val documentsPct: Int,
    val imagesPct: Int,
    val otherPct: Int,
) {
    companion object {
        fun compute(ctx: Context): StorageBreakdown {
            val roots = arrayListOf<File>().apply {
                add(ctx.filesDir)
                add(ctx.cacheDir)
                ctx.getExternalFilesDir(null)?.let { add(it) }
                ctx.externalCacheDir?.let { add(it) }
            }

            var docs = 0L
            var imgs = 0L
            var other = 0L

            fun walk(f: File?) {
                if (f == null || !f.exists()) return
                if (f.isFile) {
                    val name = f.name.lowercase()
                    val len = f.length()
                    when {
                        name.endsWith(".pdf") || name.endsWith(".doc") || name.endsWith(".docx") ||
                                name.endsWith(".ppt") || name.endsWith(".pptx") ||
                                name.endsWith(".xls") || name.endsWith(".xlsx") ||
                                name.endsWith(".txt") -> docs += len

                        name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png") ||
                                name.endsWith(".webp") || name.endsWith(".heic") -> imgs += len

                        else -> other += len
                    }
                    return
                }
                f.listFiles()?.forEach { walk(it) }
            }

            roots.forEach { walk(it) }

            val total = docs + imgs + other
            val safeTotal = if (total <= 0L) 1L else total

            fun pct(x: Long): Int = ((x * 100.0) / safeTotal).roundToInt().coerceIn(0, 100)

            return StorageBreakdown(
                totalUsedBytes = total,
                documentsBytes = docs,
                imagesBytes = imgs,
                otherBytes = other,
                documentsPct = pct(docs),
                imagesPct = pct(imgs),
                otherPct = pct(other)
            )
        }
    }
}

object StorageBreakdownUi {
    fun setAvailableLabel(root: View, text: String) {
        val tvs = ArrayList<TextView>()
        fun dfs(v: View) {
            if (v is TextView) tvs.add(v)
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) dfs(v.getChildAt(i))
            }
        }
        dfs(root)

        // update the first TextView that contains "available"
        for (tv in tvs) {
            val t = tv.text?.toString() ?: ""
            if (t.contains("available", ignoreCase = true)) {
                tv.text = text
                return
            }
        }
        // fallback: do nothing if not found
    }
}
