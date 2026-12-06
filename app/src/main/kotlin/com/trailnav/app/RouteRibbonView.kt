package com.trailnav.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.trailnav.core.ProgressDirection
import kotlin.math.abs
import kotlin.math.max

/** Compact, glanceable route-relative status view for the active navigation screen. */
class RouteRibbonView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val boundaryPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pointOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val offRoutePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val simpleBoxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val accuracyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
    }
    private var state: RouteRibbonState? = null
    private var preparationStage = RoutePreparationStage.PREPARING
    private var showIdleLabel = true
    private var phase = RibbonDisplayPhase.PREPARATION
    var detailed: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    init {
        backgroundPaint.color = Color.rgb(24, 28, 36)
        isFocusable = false
        contentDescription = context.getString(R.string.guidance_waiting)
    }

    fun update(newState: RouteRibbonState?) {
        state = newState
        phase = RibbonDisplayPhase.ROUTE
        showIdleLabel = false
        if (newState != null) preparationStage = RoutePreparationStage.DIRECTION_CONFIRMED
        invalidate()
    }

    fun updatePreparation(stage: RoutePreparationStage) {
        state = null
        phase = RibbonDisplayPhase.PREPARATION
        showIdleLabel = false
        preparationStage = stage
        contentDescription = context.getString(stage.labelRes)
        invalidate()
    }

    fun updateApproaching() {
        state = null
        phase = RibbonDisplayPhase.APPROACHING
        showIdleLabel = false
        contentDescription = context.getString(R.string.guide_ribbon_approach_hint)
        invalidate()
    }

    fun updateArrived() {
        state = null
        phase = RibbonDisplayPhase.ARRIVED
        showIdleLabel = false
        contentDescription = context.getString(R.string.guide_ribbon_arrived_legend)
        invalidate()
    }

    fun reset() {
        state = null
        phase = RibbonDisplayPhase.PREPARATION
        preparationStage = RoutePreparationStage.PREPARING
        showIdleLabel = true
        contentDescription = context.getString(R.string.guidance_waiting)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (detailed) canvas.drawColor(backgroundPaint.color)
        val left = paddingLeft.toFloat()
        val top = paddingTop.toFloat()
        val right = width - paddingRight.toFloat()
        val bottom = height - paddingBottom.toFloat()
        if (right <= left || bottom <= top) return

        val current = state
        if (current == null) {
            if (detailed) {
                drawText(canvas, if (showIdleLabel) context.getString(R.string.guidance_waiting) else context.getString(preparationStage.labelRes), left + dp(12f), top + dp(40f), 22f)
            } else {
                when (phase) {
                    RibbonDisplayPhase.ARRIVED -> drawSimpleArrived(canvas, left, top, right, bottom)
                    else -> drawSimplePreparation(canvas, left, top, right, bottom)
                }
            }
            return
        }

        if (!detailed) {
            drawSimple(canvas, current, left, top, right, bottom)
            return
        }

        val centerX = (left + right) / 2f
        // Keep the route offset row and the band labels on separate baselines.
        // The previous 6dp gap caused e.g. "오른쪽 · 경로에서 21m" and
        // "진입 20m" to collide on compact screens.
        val ribbonTop = top + dp(78f)
        val ribbonBottom = bottom - dp(30f)
        val maximumBand = max(current.enterBandMeters, 1.0)
        val usableHalfWidth = ((right - left) * 0.40f).coerceAtLeast(dp(30f))
        val scale = usableHalfWidth / maximumBand.toFloat()
        val exitHalfWidth = (current.exitBandMeters.toFloat() * scale).coerceAtLeast(dp(2f))
        val enterHalfWidth = (current.enterBandMeters.toFloat() * scale).coerceAtLeast(exitHalfWidth)

        // Paint the entire ribbon from edge to edge in three discrete blue
        // stages.  Hard color changes and boundary lines keep the recovery
        // and enter thresholds visible at a glance.
        val ribbonWidth = (right - left).coerceAtLeast(1f)
        val halfWidth = ribbonWidth / 2f
        val boundedExitHalfWidth = exitHalfWidth.coerceIn(0f, halfWidth)
        val boundedEnterHalfWidth = enterHalfWidth.coerceIn(boundedExitHalfWidth, halfWidth)
        val outerBlue = Color.rgb(34, 72, 118)
        val enterBlue = Color.rgb(74, 139, 202)
        val recoveryBlue = Color.rgb(31, 96, 164)
        bandPaint.color = outerBlue
        canvas.drawRect(left, ribbonTop, right, ribbonBottom, bandPaint)
        bandPaint.color = enterBlue
        canvas.drawRect(
            centerX - boundedEnterHalfWidth,
            ribbonTop,
            centerX + boundedEnterHalfWidth,
            ribbonBottom,
            bandPaint,
        )
        bandPaint.color = recoveryBlue
        canvas.drawRect(
            centerX - boundedExitHalfWidth,
            ribbonTop,
            centerX + boundedExitHalfWidth,
            ribbonBottom,
            bandPaint,
        )
        boundaryPaint.color = Color.argb(220, 190, 225, 255)
        boundaryPaint.strokeWidth = dp(1.5f)
        canvas.drawLine(centerX - boundedEnterHalfWidth, ribbonTop, centerX - boundedEnterHalfWidth, ribbonBottom, boundaryPaint)
        canvas.drawLine(centerX + boundedEnterHalfWidth, ribbonTop, centerX + boundedEnterHalfWidth, ribbonBottom, boundaryPaint)
        canvas.drawLine(centerX - boundedExitHalfWidth, ribbonTop, centerX - boundedExitHalfWidth, ribbonBottom, boundaryPaint)
        canvas.drawLine(centerX + boundedExitHalfWidth, ribbonTop, centerX + boundedExitHalfWidth, ribbonBottom, boundaryPaint)
        axisPaint.color = Color.WHITE
        axisPaint.strokeWidth = dp(2f)
        canvas.drawLine(centerX, ribbonTop, centerX, ribbonBottom, axisPaint)

        val pointX = (centerX + current.signedOffsetMeters.toFloat() * scale)
            .coerceIn(left + dp(8f), right - dp(8f))
        val pointY = (ribbonTop + ribbonBottom) / 2f
        val accuracyRadius = (current.accuracyRadiusMeters.toFloat() * scale)
            .coerceIn(dp(5f), (right - left) * 0.46f)
        accuracyPaint.color = if (current.accuracyRadiusMeters > current.enterBandMeters) {
            Color.argb(230, 255, 193, 7)
        } else {
            Color.argb(220, 180, 220, 255)
        }
        canvas.drawCircle(pointX, pointY, accuracyRadius, accuracyPaint)
        pointPaint.color = if (current.offRoute) Color.rgb(255, 82, 82) else Color.rgb(80, 220, 120)
        canvas.drawCircle(pointX, pointY, dp(7f), pointPaint)

        val direction = GuidancePhrases.routeDirectionLabel(
            current.direction,
            current.closedRoute,
            current.roundTripLeg?.let { it == RibbonRoundTripLeg.RETURN },
        )
        val status = if (current.offRoute) context.getString(R.string.ribbon_off_route) else context.getString(R.string.ribbon_on_route)
        drawText(canvas, context.getString(R.string.ribbon_status_direction, status, direction), left + dp(12f), top + dp(25f), 20f)
        val side = when (current.side) {
            RibbonSide.LEFT -> context.getString(R.string.ribbon_left)
            RibbonSide.RIGHT -> context.getString(R.string.ribbon_right)
            RibbonSide.CENTER -> context.getString(R.string.ribbon_center)
        }
        drawText(canvas, context.getString(R.string.ribbon_side_distance, side, formatMeters(current.perpendicularDistanceMeters)), left + dp(12f), top + dp(52f), 14f, Color.LTGRAY)
        roundTripLegLabel(current)?.let {
            drawText(canvas, it, right - dp(12f), top + dp(52f), 14f, Color.LTGRAY, Paint.Align.RIGHT)
        }
        drawText(canvas, context.getString(R.string.ribbon_forward_direction), centerX + dp(8f), ribbonTop + dp(16f), 12f, Color.WHITE)
        drawText(canvas, context.getString(R.string.ribbon_traversed_route), centerX + dp(8f), ribbonBottom - dp(4f), 12f, Color.LTGRAY)
        drawText(canvas, context.getString(R.string.ribbon_enter_distance, formatMeters(current.enterBandMeters)), left + dp(10f), ribbonTop + dp(22f), 14f, Color.LTGRAY)
        drawText(canvas, context.getString(R.string.ribbon_return_distance, formatMeters(current.exitBandMeters)), right - dp(10f), ribbonTop + dp(22f), 14f, Color.LTGRAY, Paint.Align.RIGHT)
        drawText(canvas, ribbonDistanceLabel(current), left + dp(10f), ribbonBottom - dp(12f), 14f, Color.WHITE)
        drawText(canvas, context.getString(R.string.ribbon_gps_accuracy, formatMeters(current.accuracyRadiusMeters)), right - dp(10f), ribbonBottom - dp(12f), 13f, Color.LTGRAY, Paint.Align.RIGHT)
        current.nextTurn?.let { next ->
            val sideText = if (next.side == RibbonTurnSide.LEFT) context.getString(R.string.ribbon_left) else context.getString(R.string.ribbon_right)
            drawText(
                canvas,
                context.getString(R.string.ribbon_next_turn, formatMeters(next.distanceMeters), sideText),
                centerX,
                top + dp(68f),
                14f,
                Color.rgb(180, 225, 255),
                Paint.Align.CENTER,
            )
        }
    }

    private fun drawSimple(
        canvas: Canvas,
        current: RouteRibbonState,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
    ) {
        val centerX = (left + right) / 2f
        val width = (right - left).coerceAtLeast(1f)
        val maximumBand = max(current.enterBandMeters, 1.0)
        val scale = width * 0.40f / maximumBand.toFloat()
        val bandHalfWidth = (current.enterBandMeters.toFloat() * scale).coerceAtLeast(dp(2f))
        simpleBoxPaint.color = token(R.color.tn_ribbon_box)
        canvas.drawRoundRect(left, top, right, bottom, dp(14f), dp(14f), simpleBoxPaint)
        bandPaint.color = token(R.color.tn_ribbon_band)
        canvas.drawRect(centerX - bandHalfWidth, top, centerX + bandHalfWidth, bottom, bandPaint)
        axisPaint.color = token(R.color.tn_primary)
        axisPaint.strokeWidth = dp(4f)
        canvas.drawLine(centerX, top, centerX, bottom, axisPaint)

        val dotRadius = dp(14f)
        val pointX = ribbonPointX(
            centerX = centerX,
            signedOffsetMeters = current.signedOffsetMeters.toFloat(),
            scale = scale,
            bandHalfWidth = bandHalfWidth,
            dotRadius = dotRadius,
            offRoute = current.offRoute,
            left = ribbonPointBounds(left, right, dotRadius).left,
            right = ribbonPointBounds(left, right, dotRadius).right,
        )
        val centerY = (top + bottom) / 2f
        pointOutlinePaint.color = token(R.color.tn_surface)
        canvas.drawCircle(pointX, centerY, dotRadius, pointOutlinePaint)
        pointPaint.color = token(if (current.offRoute) R.color.tn_warn else R.color.tn_primary)
        canvas.drawCircle(pointX, centerY, (dotRadius - dp(3f)).coerceAtLeast(0f), pointPaint)

        if (current.offRoute) {
            ribbonOffRouteSegment(
                pointX = pointX,
                pointRadius = dotRadius,
                centerX = centerX,
                bandHalfWidth = bandHalfWidth,
                left = left,
                right = right,
            )?.let { (startX, endX) ->
                offRoutePaint.color = token(R.color.tn_warn)
                offRoutePaint.strokeWidth = dp(1.5f)
                offRoutePaint.pathEffect = DashPathEffect(floatArrayOf(dp(6f), dp(4f)), 0f)
                canvas.drawLine(startX, centerY, endX, centerY, offRoutePaint)
                offRoutePaint.pathEffect = null
            }
        }

        drawText(
            canvas,
            context.getString(R.string.ribbon_forward_direction_simple),
            right - dp(12f),
            top + dp(20f),
            13f,
            token(R.color.tn_text_sub2),
            Paint.Align.RIGHT,
        )
    }

    private fun drawSimplePreparation(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float) {
        simpleBoxPaint.color = token(R.color.tn_ribbon_box)
        canvas.drawRoundRect(left, top, right, bottom, dp(14f), dp(14f), simpleBoxPaint)
        val centerX = (left + right) / 2f
        val width = (right - left).coerceAtLeast(1f)
        val bandHalfWidth = (width * 0.20f).coerceAtLeast(dp(12f))
        bandPaint.color = token(R.color.tn_ribbon_band)
        canvas.drawRect(centerX - bandHalfWidth, top, centerX + bandHalfWidth, bottom, bandPaint)
        axisPaint.color = token(R.color.tn_primary)
        axisPaint.strokeWidth = dp(4f)
        canvas.drawLine(centerX, top, centerX, bottom, axisPaint)
        val label = when (phase) {
            RibbonDisplayPhase.APPROACHING -> context.getString(R.string.guide_ribbon_approach_hint)
            else -> if (showIdleLabel) context.getString(R.string.guidance_waiting) else context.getString(preparationStage.labelRes)
        }
        textPaint.textSize = sp(13f)
        textPaint.typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        val pillWidth = textPaint.measureText(label) + dp(24f)
        val pillHeight = dp(28f)
        val pillLeft = (centerX - pillWidth / 2f).coerceAtLeast(left + dp(4f))
        val pillRight = (centerX + pillWidth / 2f).coerceAtMost(right - dp(4f))
        val centerY = (top + bottom) / 2f
        simpleBoxPaint.color = token(R.color.tn_card_dark)
        canvas.drawRoundRect(pillLeft, centerY - pillHeight / 2f, pillRight, centerY + pillHeight / 2f, pillHeight / 2f, pillHeight / 2f, simpleBoxPaint)
        drawText(
            canvas,
            label,
            centerX,
            centerY + dp(4f),
            13f,
            token(R.color.tn_surface),
            Paint.Align.CENTER,
        )
    }

    private fun drawSimpleArrived(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float) {
        simpleBoxPaint.color = token(R.color.tn_ribbon_box)
        canvas.drawRoundRect(left, top, right, bottom, dp(14f), dp(14f), simpleBoxPaint)
        val centerX = (left + right) / 2f
        val bandHalfWidth = ((right - left) * 0.20f).coerceAtLeast(dp(12f))
        bandPaint.color = token(R.color.tn_ribbon_band)
        canvas.drawRect(centerX - bandHalfWidth, top, centerX + bandHalfWidth, bottom, bandPaint)
        axisPaint.color = token(R.color.tn_primary)
        axisPaint.strokeWidth = dp(4f)
        canvas.drawLine(centerX, top, centerX, bottom, axisPaint)
        val centerY = (top + bottom) / 2f
        pointOutlinePaint.color = token(R.color.tn_surface)
        canvas.drawCircle(centerX, centerY, dp(14f), pointOutlinePaint)
        pointPaint.color = token(R.color.tn_primary)
        canvas.drawCircle(centerX, centerY, dp(11f), pointPaint)
    }

    private fun ribbonPointBounds(left: Float, right: Float, dotRadiusPx: Float): GuideCardLayout.RibbonPointBounds {
        val density = resources.displayMetrics.density
        val boundsDp = GuideCardLayout.ribbonPointBounds(left / density, right / density, dotRadiusPx / density)
        return GuideCardLayout.RibbonPointBounds(boundsDp.left * density, boundsDp.right * density)
    }
    private fun drawText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        sizeSp: Float,
        color: Int = androidx.core.content.ContextCompat.getColor(context, android.R.color.white),
        align: Paint.Align = Paint.Align.LEFT,
        bold: Boolean = true,
    ) {
        textPaint.textSize = sp(sizeSp)
        textPaint.color = color
        textPaint.textAlign = align
        textPaint.typeface = android.graphics.Typeface.create(
            android.graphics.Typeface.DEFAULT,
            if (bold) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL,
        )
        canvas.drawText(text, x, y, textPaint)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
    private fun sp(value: Float): Float = value * resources.displayMetrics.scaledDensity
    private fun token(colorRes: Int): Int = ContextCompat.getColor(context, colorRes)
}

internal enum class RibbonLegend { ON_ROUTE, OFF_ROUTE_BAND_RIGHT, OFF_ROUTE_BAND_LEFT }

private enum class RibbonDisplayPhase { PREPARATION, APPROACHING, ROUTE, ARRIVED }

internal fun ribbonLegendFor(state: RouteRibbonState): RibbonLegend = when {
    !state.offRoute -> RibbonLegend.ON_ROUTE
    state.signedOffsetMeters < 0.0 -> RibbonLegend.OFF_ROUTE_BAND_RIGHT
    else -> RibbonLegend.OFF_ROUTE_BAND_LEFT
}

internal fun ribbonOffRouteSegment(
    pointX: Float,
    pointRadius: Float,
    centerX: Float,
    bandHalfWidth: Float,
    left: Float,
    right: Float,
): Pair<Float, Float>? {
    val bandLeft = (centerX - bandHalfWidth).coerceAtLeast(left)
    val bandRight = (centerX + bandHalfWidth).coerceAtMost(right)
    val pointLeft = (pointX - pointRadius).coerceAtLeast(left)
    val pointRight = (pointX + pointRadius).coerceAtMost(right)
    return when {
        pointRight < bandLeft -> pointRight to bandLeft
        pointLeft > bandRight -> bandRight to pointLeft
        else -> null
    }
}

internal fun ribbonPointX(
    centerX: Float,
    signedOffsetMeters: Float,
    scale: Float,
    bandHalfWidth: Float,
    dotRadius: Float,
    offRoute: Boolean,
    left: Float,
    right: Float,
): Float {
    val rawX = centerX + signedOffsetMeters * scale
    val clearDistance = bandHalfWidth + dotRadius
    val separatedX = if (offRoute && abs(rawX - centerX) < clearDistance) {
        val sign = if (rawX - centerX < 0f) -1f else 1f
        centerX + sign * clearDistance
    } else {
        rawX
    }
    return separatedX.coerceIn(left, right)
}
