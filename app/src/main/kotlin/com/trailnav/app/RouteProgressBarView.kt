package com.trailnav.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.roundToInt

internal class RouteProgressBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(100, 190, 205, 215) }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = dp(1.5f)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.LEFT
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var progress: RouteProgressState? = null

    fun updateProgress(value: RouteProgressState?) {
        progress = value
        visibility = if (value == null) GONE else VISIBLE
        contentDescription = value?.let {
            val percent = (it.progressMeters / it.totalMeters * 100.0).roundToInt().coerceIn(0, 100)
            context.getString(R.string.guide_progress_accessibility, percent)
        }.orEmpty()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val current = progress ?: return
        val left = paddingLeft.toFloat() + dp(12f)
        val right = width - paddingRight.toFloat() - dp(12f)
        if (right <= left) return
        val widthPx = right - left
        val barTop = paddingTop.toFloat() + dp(8f)
        val barBottom = barTop + dp(12f)
        val total = current.totalMeters
        if (!total.isFinite() || total <= 0.0) return

        val startX = left + (current.startMeters / total).toFloat() * widthPx
        val progressX = left + (current.progressMeters / total).toFloat() * widthPx
        val radius = dp(7f)
        val corner = dp(6f)
        canvas.drawRoundRect(left, barTop, right, barBottom, corner, corner, trackPaint)
        fillPaint.color = GuideActivity.ROUTE_ON_COLOR
        if (progressX > startX) {
            canvas.drawRoundRect(startX, barTop, progressX, barBottom, corner, corner, fillPaint)
        }
        dotPaint.color = GuideActivity.ROUTE_ON_COLOR
        canvas.drawCircle(progressX, (barTop + barBottom) / 2f, radius, dotPaint)

        labelPaint.textSize = sp(12f)
        val turnaroundName = current.turnaroundMeters?.let {
            context.getString(R.string.guide_progress_turnaround)
        }
        val marks = buildList {
            if (current.turnaroundMeters != null && turnaroundName != null) {
                add(ProgressMark(current.turnaroundMeters, turnaroundName))
            }
            addAll(current.marks)
        }
        val placed = layoutProgressMarks(
            marks = marks,
            widthPx = widthPx,
            labelWidthPx = labelPaint::measureText,
            gapPx = dp(8f),
            totalMeters = total,
            turnaroundMeters = current.turnaroundMeters,
        )
        val tickTop = barBottom + dp(1f)
        val tickBottom = barBottom + dp(6f)
        val labelY = barBottom + dp(20f)
        placed.forEach { mark ->
            val x = left + mark.x
            canvas.drawLine(x, tickTop, x, tickBottom, markerPaint)
            mark.nameOrNull?.let { canvas.drawText(it, x, labelY, labelPaint) }
        }

        val walkedText = resolveGuideText(progressWalkedText(current))
        labelPaint.textSize = sp(16f)
        canvas.drawText(walkedText, left, height - paddingBottom.toFloat() - dp(3f), labelPaint)
    }

    private fun resolveGuideText(value: GuideText): String {
        val args = value.arguments.map { argument ->
            if (argument is GuideText) resolveGuideText(argument) else argument
        }.toTypedArray()
        return context.getString(value.resourceId, *args)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
    private fun sp(value: Float): Float = value * resources.displayMetrics.scaledDensity
}
