package com.solwhalelabs.phonescanner.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.provider.Settings
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator

class ScanRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#1C1C1E")
    }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }

    private val innerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#0A0A0A")
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }

    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8E8E96")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }

    private val arcRect = RectF()
    private var sweepAngle = 360f
    private var startAngle = -90f
    private var isScanning = false
    private var centerText = "—"
    private var subLabel = "READY"
    private var animator: ValueAnimator? = null

    fun setIdle() {
        stopAnim()
        isScanning = false
        ringPaint.color = Color.parseColor("#52525B")
        sweepAngle = 360f
        startAngle = -90f
        centerText = "●"
        subLabel = "OFFLINE"
        invalidate()
    }

    fun startScanning() {
        stopAnim()
        isScanning = true
        ringPaint.color = Color.WHITE
        sweepAngle = 95f
        centerText = "…"
        subLabel = "SCANNING"
        val animatorScale = Settings.Global.getFloat(
            context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f
        )
        if (animatorScale == 0f) {
            // Reduced motion: show a static scanning arc instead of spinning.
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 1100L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                startAngle = (it.animatedValue as Float) - 90f
                invalidate()
            }
            start()
        }
    }

    fun setResult(threatCount: Int, reviewCount: Int) {
        stopAnim()
        isScanning = false
        startAngle = -90f
        sweepAngle = 360f
        when {
            threatCount > 0 -> {
                ringPaint.color = Color.parseColor("#EF4444")
                centerText = threatCount.toString()
                subLabel = if (threatCount == 1) "THREAT" else "THREATS"
            }
            reviewCount > 0 -> {
                ringPaint.color = Color.parseColor("#F59E0B")
                centerText = reviewCount.toString()
                subLabel = "REVIEW"
            }
            else -> {
                ringPaint.color = Color.parseColor("#10B981")
                centerText = "0"
                subLabel = "THREATS"
            }
        }
        invalidate()
    }

    private fun stopAnim() {
        animator?.cancel()
        animator = null
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopAnim()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width, height).toFloat()
        val stroke = size * 0.055f
        trackPaint.strokeWidth = stroke
        ringPaint.strokeWidth = stroke

        val pad = stroke + 6f * resources.displayMetrics.density
        val left = (width - size) / 2f + pad
        val top = (height - size) / 2f + pad
        val right = left + size - pad * 2f
        val bottom = top + size - pad * 2f
        arcRect.set(left, top, right, bottom)

        val cx = width / 2f
        val cy = height / 2f
        canvas.drawCircle(cx, cy, (size - pad * 2f) / 2f, innerFillPaint)
        canvas.drawArc(arcRect, 0f, 360f, false, trackPaint)
        canvas.drawArc(arcRect, startAngle, sweepAngle, false, ringPaint)

        textPaint.textSize = size * 0.27f
        subTextPaint.textSize = size * 0.095f
        canvas.drawText(centerText, cx, cy + textPaint.textSize * 0.22f, textPaint)
        canvas.drawText(subLabel, cx, cy + textPaint.textSize * 0.72f, subTextPaint)
    }
}
