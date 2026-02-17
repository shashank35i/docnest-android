package com.docnest.app.ui

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

class PdfPagesAdapter(
    private val scope: CoroutineScope
) : RecyclerView.Adapter<PdfPagesAdapter.PageVH>() {

    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private var pageCount: Int = 0

    fun setPdf(newPfd: ParcelFileDescriptor) {
        close()
        pfd = newPfd
        renderer = PdfRenderer(newPfd)
        pageCount = renderer?.pageCount ?: 0
        notifyDataSetChanged()
    }

    fun close() {
        runCatching { renderer?.close() }
        renderer = null
        pageCount = 0
        runCatching { pfd?.close() }
        pfd = null
    }

    override fun getItemCount(): Int = pageCount

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageVH {
        val root = FrameLayout(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val iv = ZoomableImageView(parent.context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ).apply { gravity = Gravity.CENTER }

            adjustViewBounds = false
            setScaleLimits(1f, 8f)
        }

        root.addView(iv)
        return PageVH(root, iv)
    }

    override fun onViewAttachedToWindow(holder: PageVH) {
        super.onViewAttachedToWindow(holder)

        val rv = holder.itemView.parent as? RecyclerView
        val h = rv?.height ?: 0
        if (h > 0) {
            val lp = holder.itemView.layoutParams
            if (lp.height != h) {
                lp.height = h
                holder.itemView.layoutParams = lp
                holder.itemView.requestLayout()
            }
        }
    }

    override fun onBindViewHolder(holder: PageVH, position: Int) {
        holder.bind(position, renderer, scope)
    }

    override fun onViewRecycled(holder: PageVH) {
        super.onViewRecycled(holder)
        holder.clear()
    }

    class PageVH(
        itemView: View,
        private val iv: ZoomableImageView
    ) : RecyclerView.ViewHolder(itemView) {

        private var job: Job? = null
        private var token: Int = 0

        fun bind(index: Int, renderer: PdfRenderer?, scope: CoroutineScope) {
            token++
            val localToken = token

            iv.setImageDrawable(null)
            iv.resetToFit()

            job?.cancel()
            if (renderer == null) return

            job = scope.launch(Dispatchers.Main) {
                val bmp = withContext(Dispatchers.IO) {
                    renderPage(renderer, index)
                } ?: return@launch

                if (localToken != token) {
                    bmp.recycle()
                    return@launch
                }

                iv.setImageBitmap(bmp)

                // ✅ IMPORTANT: fit after layout pass so it really becomes full-screen fit
                iv.post {
                    if (localToken == token) {
                        iv.resetToFit()
                    }
                }
            }
        }

        fun clear() {
            token++
            job?.cancel()
            job = null
            iv.setImageDrawable(null)
        }

        private fun renderPage(renderer: PdfRenderer, index: Int): Bitmap? {
            return try {
                renderer.openPage(index).use { page ->
                    val srcW = page.width
                    val srcH = page.height

                    val maxSideTarget = 2200
                    val maxSideCap = 3200

                    val srcMax = max(srcW, srcH)
                    val desired = min(maxSideTarget, maxSideCap)
                    val scaleF = max(2f, desired.toFloat() / srcMax.toFloat())

                    val outW = min((srcW * scaleF).toInt(), maxSideCap)
                    val outH = min((srcH * scaleF).toInt(), maxSideCap)

                    val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            } catch (_: Exception) {
                null
            }
        }
    }
}
