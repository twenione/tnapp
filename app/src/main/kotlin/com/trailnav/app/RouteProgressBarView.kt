package com.trailnav.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

internal class RouteProgressBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
    }
    private val dotOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var progress: RouteProgressState? = null

    init {
        minimumHeight = dp(58f).roundToInt()
    }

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
        val total = current.totalMeters
        if (!total.isFinite() || total <= 0.0) return

        val startX = left + (current.startMeters / total).toFloat() * widthPx
        val progressX = left + (current.progressMeters / total).toFloat() * widthPx
        val barTop = paddingTop.toFloat() + dp(10f)
        val barBottom = barTop + dp(8f)
        val corner = dp(4f)
        trackPaint.color = token(R.color.tn_ribbon_box)
        fillPaint.color = token(R.color.tn_primary)
        canvas.drawRoundRect(left, barTop, right, barBottom, corner, corner, trackPaint)
        if (progressX > startX) {
            canvas.drawRoundRect(startX, barTop, progressX, barBottom, corner, corner, fillPaint)
        }

        val centerY = (barTop + barBottom) / 2f
        dotOuterPaint.color = token(R.color.tn_surface)
        dotInnerPaint.color = token(R.color.tn_primary)
        canvas.drawCircle(progressX, centerY, dp(10f), dotOuterPaint)
        canvas.drawCircle(progressX, centerY, dp(7f), dotInnerPaint)

        labelPaint.textSize = sp(13f)
        labelPaint.color = token(R.color.tn_text_sub)
        labelPaint.strokeWidth = dp(2f)
        labelPaint.typeface = android.graphics.Typeface.DEFAULT
        markerPaint.color = token(R.color.tn_text_sub2)
        markerPaint.strokeWidth = dp(2f)

        val startLabel = context.getString(R.string.guide_progress_start)
        val endLabel = context.getString(R.string.guide_progress_end)
        val turnaroundName = current.turnaroundMeters?.let { context.getString(R.string.guide_progress_turnaround) }
        val marks = buildList {
            if (current.turnaroundMeters != null && turnaroundName != null) {
                add(ProgressMark(current.turnaroundMeters, turnaroundName))
            }
            addAll(current.marks)
        }
        val placed = layoutProgressMarksWithEndpoints(
            marks = marks,
            widthPx = widthPx,
            labelWidthPx = labelPaint::measureText,
            gapPx = dp(8f),
            totalMeters = total,
            startLabelWidthPx = labelPaint.measureText(startLabel),
            endLabelWidthPx = labelPaint.measureText(endLabel),
            turnaroundMeters = current.turnaroundMeters,
        )
        val tickTop = barBottom + dp(1f)
        val tickBottom = barBottom + dp(14f)
        val labelY = barBottom + dp(31f)
        placed.forEach { mark ->
            val x = left + mark.x
            canvas.drawLine(x, tickTop, x, tickBottom, markerPaint)
            mark.nameOrNull?.let { canvas.drawText(it, x, labelY, labelPaint) }
        }
        canvas.drawText(startLabel, left, labelY, labelPaint)
        labelPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(endLabel, right, labelY, labelPaint)
        labelPaint.textAlign = Paint.Align.LEFT
    }

    private fun token(colorRes: Int): Int = ContextCompat.getColor(context, colorRes)
    private fun dp(value: Float): Float = value * resources.displayMetrics.density
    private fun sp(value: Float): Float = value * resources.displayMetrics.scaledDensity
}

internal fun layoutProgressMarksWithEndpoints(
    marks: List<ProgressMark>,
    widthPx: Float,
    labelWidthPx: (String) -> Float,
    gapPx: Float,
    totalMeters: Double,
    startLabelWidthPx: Float,
    endLabelWidthPx: Float,
    turnaroundMeters: Double? = null,
): List<PlacedMark> {
    if (!totalMeters.isFinite() || totalMeters <= 0.0 || !widthPx.isFinite() || widthPx <= 0f) return emptyList()
    val valid = marks.withIndex()
        .filter { (_, mark) -> mark.meters.isFinite() && mark.meters in 0.0..totalMeters }
        .sortedWith(compareBy<IndexedValue<ProgressMark>> { it.value.meters }.thenBy { it.index })
    if (valid.isEmpty()) return emptyList()

    val safe = valid.filter { entry ->
        val x = (entry.value.meters / totalMeters * widthPx).toFloat()
        val end = x + labelWidthPx(entry.value.name).coerceAtLeast(0f)
        !intervalsOverlap(x, end, 0f, startLabelWidthPx.coerceAtLeast(0f), gapPx) &&
            !intervalsOverlap(
                x,
                end,
                (widthPx - endLabelWidthPx.coerceAtLeast(0f)).coerceAtLeast(0f),
                widthPx,
                gapPx,
            )
    }
    val safePlaced = layoutProgressMarks(
        marks = safe.map { it.value },
        widthPx = widthPx,
        labelWidthPx = labelWidthPx,
        gapPx = gapPx,
        totalMeters = totalMeters,
        turnaroundMeters = turnaroundMeters,
    )
    val visibleNames = safe.mapIndexedNotNull { index, entry ->
        safePlaced[index].nameOrNull?.let { entry.index to it }
    }.toMap()
    return valid.map { entry ->
        PlacedMark(
            x = (entry.value.meters / totalMeters * widthPx).toFloat(),
            nameOrNull = visibleNames[entry.index],
        )
    }
}

private fun intervalsOverlap(
    firstStart: Float,
    firstEnd: Float,
    secondStart: Float,
    secondEnd: Float,
    gap: Float,
): Boolean = firstStart < secondEnd + gap && secondStart < firstEnd + gap
