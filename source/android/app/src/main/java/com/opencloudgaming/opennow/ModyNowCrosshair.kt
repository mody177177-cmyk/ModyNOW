package com.opencloudgaming.opennow

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

/**
 * Static custom crosshair overlay. This is a plain center marker the player
 * configures (style, color, size) — it does not detect, track, or aim at
 * anything. Default off.
 */
internal class ModyNowCrosshairView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var style = 0
    private var sizeScale = 1f

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        isClickable = false
        elevation = 23f
        visibility = GONE
        refreshFromPrefs()
    }

    fun refreshFromPrefs() {
        val enabled = ModyNowPrefs.crosshairEnabled(context)
        style = ModyNowPrefs.crosshairStyle(context)
        sizeScale = ModyNowPrefs.crosshairSize(context)
        val color = when (ModyNowPrefs.crosshairColor(context)) {
            1 -> Color.rgb(0, 255, 90)
            2 -> Color.rgb(0, 229, 255)
            3 -> Color.rgb(255, 0, 200)
            else -> Color.WHITE
        }
        paint.color = color
        dotPaint.color = color
        visibility = if (enabled) VISIBLE else GONE
        if (enabled) invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val density = resources.displayMetrics.density
        val gap = 5f * density * sizeScale
        val len = 11f * density * sizeScale
        paint.strokeWidth = 2f * density
        // Dark outline pass first so the marker stays readable on bright scenes.
        val mainColor = paint.color
        paint.color = Color.argb(160, 0, 0, 0)
        paint.strokeWidth = 3.6f * density
        drawShape(canvas, cx, cy, gap, len)
        paint.color = mainColor
        paint.strokeWidth = 2f * density
        drawShape(canvas, cx, cy, gap, len)
        dotPaint.color = mainColor
        canvas.drawCircle(cx, cy, 1.8f * density * sizeScale, dotPaint)
    }

    private fun drawShape(canvas: Canvas, cx: Float, cy: Float, gap: Float, len: Float) {
        when (style) {
            1 -> Unit // dot only
            2 -> canvas.drawCircle(cx, cy, gap + len * 0.7f, paint)
            else -> {
                canvas.drawLine(cx - gap - len, cy, cx - gap, cy, paint)
                canvas.drawLine(cx + gap, cy, cx + gap + len, cy, paint)
                canvas.drawLine(cx, cy - gap - len, cx, cy - gap, paint)
                canvas.drawLine(cx, cy + gap, cx, cy + gap + len, paint)
            }
        }
    }
}
