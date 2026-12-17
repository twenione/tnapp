package com.trailnav.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.trailnav.core.Compass8
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.roundToInt

internal data class ReturnCompassStatus(
    val returnAvailable: Boolean = false,
    val bearingDegrees: Double? = null,
    val straightMeters: Int? = null,
    val compass: Compass8? = null,
    val declinationDegrees: Double? = null,
) {
    val canOpen: Boolean
        get() = returnAvailable && bearingDegrees?.isFinite() == true && straightMeters != null && compass != null
}

internal class ReturnCompassSheet(
    private val activity: AppCompatActivity,
    initialStatus: ReturnCompassStatus,
    private val onDismissed: () -> Unit,
) {
    private val sensorManager = activity.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val rotationSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private var status = initialStatus
    private var accuracy: Int? = null
    private var smoothedMagneticHeadingDegrees: Double? = null
    private var sensorRegistered = false
    private val dial = ReturnCompassDialView(activity)
    private val subtitle = bodyText()
    private val value = TextView(activity).apply {
        UiKit.applyText(this, UiKit.TextRole.SHEET_TITLE, R.color.tn_text)
        textSize = 38f
        typeface = Typeface.create(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        maxLines = 2
    }
    private val warningBox = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }
    private val warningIcon = TextView(activity).apply {
        text = "!"
        textSize = 20f
        typeface = Typeface.create(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        minimumWidth = dp(28)
        contentDescription = null
    }
    private val warningText = bodyText()
    private val content = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), dp(20))
    }
    private val scroll = CappedScrollView(activity, (activity.resources.displayMetrics.heightPixels * 0.9f).roundToInt())
    private val dialog: AlertDialog

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR || event.values.size < 3) return
            accuracy = event.accuracy
            val rotationMatrix = FloatArray(9)
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
            val orientation = FloatArray(3)
            SensorManager.getOrientation(rotationMatrix, orientation)
            val magneticHeading = ReturnCompassMath.normalizeDegrees(Math.toDegrees(orientation[0].toDouble()))
            smoothedMagneticHeadingDegrees = ReturnCompassMath.smoothAngle(
                smoothedMagneticHeadingDegrees,
                magneticHeading,
            )
            updateDirection()
        }

        override fun onAccuracyChanged(sensor: Sensor, sensorAccuracy: Int) {
            if (sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
                accuracy = sensorAccuracy
                updateDirection()
            }
        }
    }

    init {
        content.addView(UiKit.sheetHandle(activity))
        content.addView(TextView(activity).apply {
            text = activity.getString(R.string.return_compass_title)
            UiKit.applyText(this, UiKit.TextRole.SHEET_TITLE, R.color.tn_text)
            gravity = Gravity.CENTER
        }, fullWidth())
        content.addView(subtitle, fullWidth().apply { topMargin = dp(8) })
        content.addView(dial, LinearLayout.LayoutParams(dp(MAX_DIAMETER_DP), dp(MAX_DIAMETER_DP)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(12)
            bottomMargin = dp(8)
        })
        content.addView(TextView(activity).apply {
            text = activity.getString(R.string.return_compass_distance_label)
            UiKit.applyText(this, UiKit.TextRole.DESCRIPTION, R.color.tn_text_sub)
            gravity = Gravity.CENTER
        }, fullWidth())
        content.addView(value, fullWidth())

        warningBox.addView(warningIcon, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(10) })
        warningBox.addView(warningText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        content.addView(warningBox, fullWidth().apply {
            topMargin = dp(12)
            bottomMargin = dp(12)
        })

        val close = Button(activity).apply {
            text = activity.getString(R.string.return_compass_close)
            UiKit.styleButton(this, UiKit.ButtonStyle.NEUTRAL_OUTLINE, UiMetrics.ButtonSize.LARGE)
            setOnClickListener { dialog.dismiss() }
        }
        content.addView(close, fullWidth().apply { height = dp(UiMetrics.ButtonSize.LARGE.heightDp) })
        scroll.isFillViewport = false
        scroll.addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        dialog = AlertDialog.Builder(activity).setView(scroll).create()
        UiKit.applyBottomSheet(dialog)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnShowListener {
            startSensor()
            content.post(::resizeDialForAvailableHeight)
        }
        dialog.setOnDismissListener {
            stopSensor()
            onDismissed()
        }
        update(status)
    }

    val isShowing: Boolean
        get() = dialog.isShowing

    fun show() {
        UiKit.showBottomSheet(dialog)
    }

    fun update(nextStatus: ReturnCompassStatus) {
        status = nextStatus
        val compassText = status.compass?.let { activity.getString(directionResource(it)) }
            ?: activity.getString(R.string.guide_value_unavailable)
        val distanceText = status.straightMeters?.let { activity.getString(R.string.return_compass_distance_meters, it) }
            ?: activity.getString(R.string.guide_value_unavailable)
        value.text = activity.getString(R.string.return_compass_value, distanceText, compassText)
        val accessibleDirection = compassText
        val accessibleDistance = status.straightMeters ?: 0
        dial.contentDescription = activity.getString(
            R.string.return_compass_accessibility,
            accessibleDirection,
            accessibleDistance,
        )
        updateDirection()
    }

    fun dismiss() {
        if (dialog.isShowing) dialog.dismiss() else stopSensor()
    }

    fun onHostStop() {
        stopSensor()
        dismiss()
    }

    fun onHostDestroy() {
        stopSensor()
        dismiss()
    }

    private fun startSensor() {
        val manager = sensorManager ?: return
        val sensor = rotationSensor ?: return
        accuracy = null
        smoothedMagneticHeadingDegrees = null
        sensorRegistered = manager.registerListener(sensorListener, sensor, SensorManager.SENSOR_DELAY_UI)
        updateDirection()
    }

    private fun stopSensor() {
        val manager = sensorManager
        if (sensorRegistered && manager != null) manager.unregisterListener(sensorListener)
        sensorRegistered = false
        accuracy = null
        smoothedMagneticHeadingDegrees = null
        updateDirection()
    }

    private fun updateDirection() {
        val relativeBearing = ReturnCompassMath.arrowRelativeBearing(
            targetBearingDegrees = status.bearingDegrees,
            magneticHeadingDegrees = smoothedMagneticHeadingDegrees,
            declinationDegrees = status.declinationDegrees,
            accuracy = accuracy,
            hasSensor = rotationSensor != null && sensorRegistered,
        )
        val trueHeading = ReturnCompassMath.trueHeadingDegrees(
            smoothedMagneticHeadingDegrees,
            status.declinationDegrees,
        )
        val arrowVisible = relativeBearing != null
        subtitle.text = activity.getString(
            if (arrowVisible) R.string.return_compass_normal_subtitle else R.string.return_compass_low_accuracy_subtitle,
        )
        dial.setDirection(trueHeading, relativeBearing)
        configureWarning(arrowVisible)
    }

    private fun configureWarning(arrowVisible: Boolean) {
        val background = if (arrowVisible) Color.rgb(255, 244, 237) else Color.WHITE
        val border = if (arrowVisible) Color.rgb(243, 196, 166) else Color.rgb(213, 219, 211)
        val foreground = if (arrowVisible) Color.rgb(138, 45, 10) else Color.rgb(56, 68, 61)
        warningBox.background = GradientDrawable().apply {
            setColor(background)
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), border)
        }
        warningIcon.setTextColor(if (arrowVisible) Color.rgb(194, 65, 12) else foreground)
        warningText.setTextColor(foreground)
        warningText.text = activity.getString(
            if (arrowVisible) R.string.return_compass_warning else R.string.return_compass_accuracy_notice,
        )
    }

    private fun resizeDialForAvailableHeight() {
        val maxSheetHeight = (activity.resources.displayMetrics.heightPixels * 0.9f).roundToInt()
        val otherContentHeight = content.measuredHeight - dial.measuredHeight
        val available = maxSheetHeight - otherContentHeight
        val diameter = available.coerceIn(dp(MIN_DIAMETER_DP), dp(MAX_DIAMETER_DP))
        dial.layoutParams = dial.layoutParams.apply {
            width = diameter
            height = diameter
        }
    }

    private fun directionResource(compass: Compass8): Int = when (compass) {
        Compass8.N -> R.string.return_compass_direction_north
        Compass8.NE -> R.string.return_compass_direction_northeast
        Compass8.E -> R.string.return_compass_direction_east
        Compass8.SE -> R.string.return_compass_direction_southeast
        Compass8.S -> R.string.return_compass_direction_south
        Compass8.SW -> R.string.return_compass_direction_southwest
        Compass8.W -> R.string.return_compass_direction_west
        Compass8.NW -> R.string.return_compass_direction_northwest
    }

    private fun bodyText() = TextView(activity).apply {
        UiKit.applyText(this, UiKit.TextRole.DESCRIPTION, R.color.tn_text_sub)
        textSize = 16f
        gravity = Gravity.CENTER
        setLineSpacing(dp(3).toFloat(), 1f)
    }

    private fun fullWidth() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    )

    private fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density).roundToInt()

    private class CappedScrollView(context: Context, private val maxHeight: Int) : ScrollView(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val parentMode = MeasureSpec.getMode(heightMeasureSpec)
            val parentHeight = MeasureSpec.getSize(heightMeasureSpec)
            val availableHeight = if (parentMode == MeasureSpec.UNSPECIFIED) maxHeight else min(maxHeight, parentHeight)
            val cappedHeight = MeasureSpec.makeMeasureSpec(availableHeight, MeasureSpec.AT_MOST)
            super.onMeasure(widthMeasureSpec, cappedHeight)
        }
    }

    private companion object {
        const val MAX_DIAMETER_DP = 260
        const val MIN_DIAMETER_DP = 160
    }
}

internal class ReturnCompassDialView(context: Context) : View(context) {
    private var trueHeadingDegrees: Double? = null
    private var relativeBearingDegrees: Double? = null
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(194, 65, 12)
        style = Paint.Style.FILL
    }
    private val infinityPath = Path()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun setDirection(phoneTrueHeadingDegrees: Double?, arrowRelativeDegrees: Double?) {
        trueHeadingDegrees = phoneTrueHeadingDegrees
        relativeBearingDegrees = arrowRelativeDegrees
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val diameter = min(width, height).toFloat()
        if (diameter <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        val radius = diameter / 2f - dp(3)
        val arrowVisible = relativeBearingDegrees != null && trueHeadingDegrees != null
        fillPaint.color = if (arrowVisible) Color.WHITE else Color.rgb(238, 240, 237)
        canvas.drawCircle(cx, cy, radius, fillPaint)
        strokePaint.color = Color.rgb(213, 219, 211)
        strokePaint.strokeWidth = dp(2)
        strokePaint.pathEffect = if (arrowVisible) null else android.graphics.DashPathEffect(floatArrayOf(dp(6), dp(6)), 0f)
        canvas.drawCircle(cx, cy, radius, strokePaint)
        strokePaint.pathEffect = null

        if (!arrowVisible) {
            drawCalibrationHint(canvas, cx, cy, radius)
            return
        }
        drawCompassMarks(canvas, cx, cy, radius, trueHeadingDegrees ?: 0.0)
        drawArrow(canvas, cx, cy, radius, relativeBearingDegrees ?: 0.0)
        fillPaint.color = Color.rgb(25, 36, 30)
        canvas.drawCircle(cx, cy, dp(5), fillPaint)
    }

    private fun drawCompassMarks(canvas: Canvas, cx: Float, cy: Float, radius: Float, heading: Double) {
        val save = canvas.save()
        canvas.rotate(-heading.toFloat(), cx, cy)
        for (degrees in listOf(0, 90, 180, 270)) {
            val north = degrees == 0
            strokePaint.color = if (north) Color.rgb(25, 36, 30) else Color.rgb(155, 165, 157)
            strokePaint.strokeWidth = dp(if (north) 3 else 2)
            val outer = radius * 0.94f
            val inner = radius * if (north) 0.84f else 0.89f
            val angle = Math.toRadians(degrees.toDouble())
            val x = sin(angle).toFloat()
            val y = -cos(angle).toFloat()
            canvas.drawLine(cx + x * inner, cy + y * inner, cx + x * outer, cy + y * outer, strokePaint)
            if (north) {
                textPaint.color = Color.rgb(25, 36, 30)
                textPaint.textSize = dp(18)
                canvas.drawText(context.getString(R.string.return_compass_north_marker), cx, cy - radius * 0.68f, textPaint)
            }
        }
        canvas.restoreToCount(save)
    }

    private fun drawArrow(canvas: Canvas, cx: Float, cy: Float, radius: Float, angleDegrees: Double) {
        val save = canvas.save()
        canvas.rotate(angleDegrees.toFloat(), cx, cy)
        val path = Path().apply {
            moveTo(cx, cy - radius * 0.68f)
            lineTo(cx - radius * 0.15f, cy - radius * 0.17f)
            lineTo(cx - radius * 0.045f, cy - radius * 0.20f)
            lineTo(cx - radius * 0.16f, cy + radius * 0.38f)
            lineTo(cx + radius * 0.16f, cy + radius * 0.38f)
            lineTo(cx + radius * 0.045f, cy - radius * 0.20f)
            lineTo(cx + radius * 0.15f, cy - radius * 0.17f)
            close()
        }
        canvas.drawPath(path, arrowPaint)
        canvas.restoreToCount(save)
    }

    private fun drawCalibrationHint(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
        val loop = Path().apply {
            moveTo(cx - radius * 0.4f, cy)
            cubicTo(cx - radius * 0.4f, cy - radius * 0.26f, cx - radius * 0.05f, cy - radius * 0.26f, cx, cy)
            cubicTo(cx + radius * 0.05f, cy + radius * 0.26f, cx + radius * 0.4f, cy + radius * 0.26f, cx + radius * 0.4f, cy)
            cubicTo(cx + radius * 0.4f, cy - radius * 0.26f, cx + radius * 0.05f, cy - radius * 0.26f, cx, cy)
            cubicTo(cx - radius * 0.05f, cy + radius * 0.26f, cx - radius * 0.4f, cy + radius * 0.26f, cx - radius * 0.4f, cy)
        }
        strokePaint.color = Color.rgb(64, 78, 70)
        strokePaint.strokeWidth = dp(4)
        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.style = Paint.Style.STROKE
        canvas.drawPath(loop, strokePaint)
        textPaint.color = Color.rgb(64, 78, 70)
        textPaint.textSize = dp(16)
        canvas.drawText(context.getString(R.string.return_compass_calibration_label), cx, cy + radius * 0.48f, textPaint)
    }

    private fun dp(value: Int): Float = value * resources.displayMetrics.density
}
