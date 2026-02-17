package com.docnest.app.ui

import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.appcompat.widget.AppCompatImageView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class ZoomableImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatImageView(context, attrs) {

    private val matrixDraw = Matrix()
    private val matrixBase = Matrix()
    private val matrixTmp = Matrix()
    private val viewRect = RectF()
    private val drawableRect = RectF()

    private var minScale = 1f
    private var maxScale = 5f

    private var lastX = 0f
    private var lastY = 0f
    private var isDragging = false

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val scaleFactor = detector.scaleFactor
            if (scaleFactor.isNaN() || scaleFactor.isInfinite()) return false

            val current = currentScale()
            var target = current * scaleFactor
            target = target.coerceIn(minScale, maxScale)
            val delta = target / current

            matrixDraw.postScale(delta, delta, detector.focusX, detector.focusY)
            fixBounds()
            imageMatrix = matrixDraw
            return true
        }
    })

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            val current = currentScale()
            val target = if (current < (minScale * 1.6f)) min(minScale * 2.5f, maxScale) else minScale
            zoomTo(target, e.x, e.y)
            return true
        }
    })

    init {
        scaleType = ScaleType.MATRIX
        imageMatrix = matrixDraw
        isClickable = true
        isFocusable = true
    }

    fun resetToFit() {
        configureBaseMatrix()
    }

    fun setScaleLimits(min: Float = 1f, max: Float = 5f) {
        minScale = max(1f, min)
        maxScale = max(minScale, max)
        configureBaseMatrix()
    }

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        configureBaseMatrix()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        configureBaseMatrix()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (drawable == null) return super.onTouchEvent(event)

        gestureDetector.onTouchEvent(event)
        scaleDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                lastX = event.x
                lastY = event.y
                isDragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (scaleDetector.isInProgress) return true

                val dx = event.x - lastX
                val dy = event.y - lastY

                if (!isDragging) {
                    isDragging = abs(dx) > 3f || abs(dy) > 3f
                }

                if (isDragging) {
                    matrixDraw.postTranslate(dx, dy)
                    fixBounds()
                    imageMatrix = matrixDraw
                    lastX = event.x
                    lastY = event.y
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                isDragging = false
            }
        }
        return true
    }

    private fun configureBaseMatrix() {
        val d = drawable ?: return
        if (width <= 0 || height <= 0) return

        viewRect.set(0f, 0f, width.toFloat(), height.toFloat())
        drawableRect.set(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())

        matrixBase.reset()

        val scale = min(
            viewRect.width() / drawableRect.width(),
            viewRect.height() / drawableRect.height()
        )

        val dx = (viewRect.width() - drawableRect.width() * scale) / 2f
        val dy = (viewRect.height() - drawableRect.height() * scale) / 2f

        matrixBase.postScale(scale, scale)
        matrixBase.postTranslate(dx, dy)

        minScale = 1f
        matrixDraw.set(matrixBase)
        imageMatrix = matrixDraw
    }

    private fun currentScale(): Float {
        val values = FloatArray(9)
        matrixDraw.getValues(values)
        return values[Matrix.MSCALE_X]
    }

    private fun zoomTo(targetScale: Float, focusX: Float, focusY: Float) {
        val current = currentScale()
        val target = targetScale.coerceIn(minScale, maxScale)
        val delta = target / current
        matrixDraw.postScale(delta, delta, focusX, focusY)
        fixBounds()
        imageMatrix = matrixDraw
    }

    private fun fixBounds() {
        val d = drawable ?: return

        drawableRect.set(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
        matrixTmp.set(matrixDraw)
        matrixTmp.mapRect(drawableRect)

        val dx = computeFixTranslation(drawableRect.left, drawableRect.right, viewRect.width())
        val dy = computeFixTranslation(drawableRect.top, drawableRect.bottom, viewRect.height())

        matrixDraw.postTranslate(dx, dy)
    }

    private fun computeFixTranslation(minEdge: Float, maxEdge: Float, viewSize: Float): Float {
        val contentSize = maxEdge - minEdge
        return if (contentSize <= viewSize) {
            // center
            (viewSize - contentSize) / 2f - minEdge
        } else {
            when {
                minEdge > 0f -> -minEdge
                maxEdge < viewSize -> viewSize - maxEdge
                else -> 0f
            }
        }
    }
}
