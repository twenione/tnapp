package com.trailnav.app

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable

internal data class HoldToConfirmFrame(
    val progress: Float,
    val completedNow: Boolean,
)

internal data class HoldFillBounds(val left: Float, val right: Float)

internal class HoldToConfirmState(
    private val durationMillis: Long = UiMetrics.GUIDANCE_END_HOLD_DURATION_MILLIS,
) {
    init {
        require(durationMillis > 0L)
    }

    private var pressedAtMillis: Long? = null
    private var completionConsumed = false
    var progress: Float = 0f
        private set

    val isActive: Boolean
        get() = pressedAtMillis != null && !completionConsumed

    val isCompleted: Boolean
        get() = completionConsumed

    fun begin(nowMillis: Long) {
        pressedAtMillis = nowMillis
        completionConsumed = false
        progress = 0f
    }

    fun advance(nowMillis: Long): HoldToConfirmFrame {
        if (completionConsumed) return HoldToConfirmFrame(progress = 1f, completedNow = false)
        val pressedAt = pressedAtMillis ?: return HoldToConfirmFrame(progress = 0f, completedNow = false)
        val elapsedMillis = (nowMillis - pressedAt).coerceAtLeast(0L)
        if (elapsedMillis >= durationMillis) {
            progress = 1f
            completionConsumed = true
            return HoldToConfirmFrame(progress = 1f, completedNow = true)
        }
        progress = (elapsedMillis.toDouble() / durationMillis.toDouble()).toFloat().coerceIn(0f, 1f)
        return HoldToConfirmFrame(progress = progress, completedNow = false)
    }

    fun cancel(): HoldToConfirmFrame {
        pressedAtMillis = null
        completionConsumed = false
        progress = 0f
        return HoldToConfirmFrame(progress = 0f, completedNow = false)
    }
}

internal fun holdFillBounds(width: Float, progress: Float): HoldFillBounds {
    val safeWidth = if (width.isFinite()) width.coerceAtLeast(0f) else 0f
    val fraction = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f
    return HoldFillBounds(left = safeWidth * (1f - fraction), right = safeWidth)
}

internal class HoldToConfirmBackgroundDrawable(
    private val base: Drawable,
    private val fillColor: Int,
    private val cornerRadiusPx: Float,
) : Drawable(), Drawable.Callback {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var progress = 0f

    init {
        base.callback = this
        base.bounds = bounds
        base.state = state
        base.level = level
    }

    fun setProgress(value: Float) {
        progress = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        base.bounds = bounds
        base.draw(canvas)
        if (progress <= 0f || bounds.isEmpty) return

        val rect = RectF(bounds)
        val radius = cornerRadiusPx.coerceAtMost(minOf(rect.width(), rect.height()) / 2f)
        path.reset()
        path.addRoundRect(rect, radius, radius, Path.Direction.CW)
        val fill = holdFillBounds(rect.width(), progress)
        val left = rect.left + fill.left
        val save = canvas.save()
        canvas.clipPath(path)
        canvas.clipRect(left, rect.top, rect.right, rect.bottom)
        paint.color = fillColor
        canvas.drawRect(rect, paint)
        canvas.restoreToCount(save)
    }

    override fun onBoundsChange(bounds: Rect) {
        base.bounds = bounds
    }

    override fun isStateful(): Boolean = base.isStateful

    override fun onStateChange(state: IntArray): Boolean {
        val changed = base.setState(state)
        if (changed) invalidateSelf()
        return changed
    }

    override fun onLevelChange(level: Int): Boolean {
        val changed = base.setLevel(level)
        if (changed) invalidateSelf()
        return changed
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        base.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        base.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun invalidateDrawable(who: Drawable) {
        invalidateSelf()
    }

    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) {
        scheduleSelf(what, `when`)
    }

    override fun unscheduleDrawable(who: Drawable, what: Runnable) {
        unscheduleSelf(what)
    }
}
