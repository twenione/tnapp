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
    private var displayedProgressMeters: Double? = null
    private var traversedIntervals: List<TraversedInterval> = emptyList()
    private var markerMeters: Double? = null
    private var markerColor = ProgressMarkerColor.PRIMARY
    private var phaseHint: String? = null
    private var emptyTrack = false
    private var hideEndpointLabels = false

    init {
        minimumHeight = dp(58f).roundToInt()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        labelPaint.textSize = sp(13f)
        val metrics = labelPaint.fontMetrics
        val barBottom = paddingTop.toFloat() + dp(16f)
        val labelTop = barBottom + dp(20f + GuideCardLayout.PROGRESS_LABEL_GAP_DP)
        val contentBottom = labelTop - metrics.ascent + metrics.descent + dp(4f) + paddingBottom
        val desiredHeight = maxOf(minimumHeight, contentBottom.roundToInt())
        setMeasuredDimension(
            resolveSize(suggestedMinimumWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec),
        )
    }

    fun updateProgress(value: RouteProgressState?) {
        progress = value
        displayedProgressMeters = value?.progressMeters
        traversedIntervals = value?.traversed.orEmpty()
        markerMeters = value?.progressMeters
        markerColor = ProgressMarkerColor.PRIMARY
        phaseHint = null
        emptyTrack = value == null
        hideEndpointLabels = value == null
        visibility = VISIBLE
        contentDescription = value?.let {
            val percent = (it.progressMeters / it.totalMeters * 100.0).roundToInt().coerceIn(0, 100)
            context.getString(R.string.guide_progress_accessibility, percent)
        } ?: context.getString(R.string.guide_progress_accessibility, 0)
        invalidate()
    }

    fun updateGuideState(
        value: RouteProgressState?,
        displayedMeters: Double?,
        traversed: List<TraversedInterval> = value?.traversed.orEmpty(),
        markerMeters: Double? = displayedMeters,
        markerColor: ProgressMarkerColor = ProgressMarkerColor.PRIMARY,
        phaseHint: String? = null,
        emptyTrack: Boolean = false,
        hideEndpointLabels: Boolean = false,
        displayedPercent: Int? = null,
    ) {
        progress = value
        displayedProgressMeters = displayedMeters
        traversedIntervals = traversed
        this.markerMeters = markerMeters
        this.markerColor = markerColor
        this.phaseHint = phaseHint
        this.emptyTrack = emptyTrack
        this.hideEndpointLabels = hideEndpointLabels
        visibility = VISIBLE
        val percent = displayedPercent ?: if (value != null && value.totalMeters.isFinite() && value.totalMeters > 0.0) {
            ((displayedMeters ?: 0.0) / value.totalMeters * 100.0).roundToInt().coerceIn(0, 100)
        } else {
            0
        }
        contentDescription = context.getString(R.string.guide_progress_accessibility, percent)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = paddingLeft.toFloat() + dp(12f)
        val right = width - paddingRight.toFloat() - dp(12f)
        if (right <= left) return
        val widthPx = right - left
        val current = progress
        val total = current?.totalMeters?.takeIf { it.isFinite() && it > 0.0 }
        val barTop = paddingTop.toFloat() + dp(8f)
        val barBottom = barTop + dp(8f)
        val corner = dp(4f)
        trackPaint.color = token(R.color.tn_ribbon_box)
        fillPaint.color = token(R.color.tn_primary)
        canvas.drawRoundRect(left, barTop, right, barBottom, corner, corner, trackPaint)
        if (phaseHint != null || emptyTrack || total == null || current == null) {
            if (total != null && markerMeters != null) {
                val markerX = left + (markerMeters!! / total).toFloat().coerceIn(0f, 1f) * widthPx
                val centerY = (barTop + barBottom) / 2f
                dotOuterPaint.color = token(R.color.tn_surface)
                dotInnerPaint.color = token(
                    if (markerColor == ProgressMarkerColor.WARNING) R.color.tn_warn else R.color.tn_primary,
                )
                canvas.drawCircle(markerX, centerY, dp(10f), dotOuterPaint)
                canvas.drawCircle(markerX, centerY, dp(7f), dotInnerPaint)
            }
            phaseHint?.let { hint ->
                labelPaint.textSize = sp(13f)
                labelPaint.color = token(R.color.tn_text_sub)
                labelPaint.textAlign = Paint.Align.CENTER
                labelPaint.typeface = android.graphics.Typeface.DEFAULT
                canvas.drawText(hint, (left + right) / 2f, barBottom + dp(34f), labelPaint)
                labelPaint.textAlign = Paint.Align.LEFT
            }
            return
        }

        GuideCardLayout.progressFillRanges(traversedIntervals, total, left, widthPx).forEach { range ->
            if (range.right > range.left) {
                canvas.drawRoundRect(range.left, barTop, range.right, barBottom, corner, corner, fillPaint)
            }
        }

        val centerY = (barTop + barBottom) / 2f
        if (markerMeters != null) {
            val markerX = left + (markerMeters!! / total).toFloat().coerceIn(0f, 1f) * widthPx
            dotOuterPaint.color = token(R.color.tn_surface)
            dotInnerPaint.color = token(
                if (markerColor == ProgressMarkerColor.WARNING) R.color.tn_warn else R.color.tn_primary,
            )
            canvas.drawCircle(markerX, centerY, dp(10f), dotOuterPaint)
            canvas.drawCircle(markerX, centerY, dp(7f), dotInnerPaint)
        }

        if (hideEndpointLabels) return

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
        val tickTop = barBottom + dp(2f)
        val tickBottom = barBottom + dp(20f)
        val labelY = barBottom + dp(20f + GuideCardLayout.PROGRESS_LABEL_GAP_DP) - labelPaint.fontMetrics.ascent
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
