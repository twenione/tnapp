package com.trailnav.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.widget.TextViewCompat
import kotlin.math.roundToInt

internal object UiKit {
    enum class TextRole(val sizeSp: Int, val weight: Int) {
        SCREEN_TITLE(UiMetrics.TEXT_SCREEN_TITLE_SP, 800),
        SCREEN_TITLE_WITH_BACK(UiMetrics.TEXT_SCREEN_TITLE_WITH_BACK_SP, 800),
        SHEET_TITLE(UiMetrics.TEXT_SHEET_TITLE_SP, Typeface.BOLD),
        KEY_NUMBER(UiMetrics.TEXT_KEY_NUMBER_SP, 800),
        REMAINING(UiMetrics.TEXT_REMAINING_SP, Typeface.BOLD),
        LIST_NAME(UiMetrics.TEXT_LIST_NAME_SP, 700),
        BODY(UiMetrics.TEXT_BODY_SP, Typeface.NORMAL),
        DESCRIPTION(UiMetrics.TEXT_DESC_SP, Typeface.NORMAL),
        SMALL(UiMetrics.TEXT_SMALL_SP, Typeface.NORMAL),
    }

    enum class ButtonStyle { PRIMARY, OUTLINE, NEUTRAL_OUTLINE, GRAY, WARN }

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).roundToInt()

    fun dp(context: Context, value: Float): Int =
        (value * context.resources.displayMetrics.density).roundToInt()

    fun applyText(view: TextView, role: TextRole, colorRes: Int = R.color.tn_text) {
        view.textSize = role.sizeSp.toFloat()
        view.setTextColor(ContextCompat.getColor(view.context, colorRes))
        view.typeface = weightedTypeface(view.typeface, role.weight)
        view.setHorizontallyScrolling(false)
        if (role == TextRole.KEY_NUMBER || role == TextRole.REMAINING) {
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                view,
                20,
                role.sizeSp,
                1,
                TypedValue.COMPLEX_UNIT_SP,
            )
        }
    }

    fun backHeader(activity: AppCompatActivity, titleRes: Int, onBack: () -> Unit): LinearLayout =
        LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(activity, UiMetrics.SCREEN_HEADER_HEIGHT_DP)
            addView(ImageButton(activity).apply {
                setImageResource(R.drawable.ic_arrow_back)
                imageTintList = ContextCompat.getColorStateList(activity, R.color.tn_text)
                background = null
                contentDescription = activity.getString(R.string.route_detail_close)
                setOnClickListener { onBack() }
            }, LinearLayout.LayoutParams(dp(activity, 48), dp(activity, 48)))
            addView(TextView(activity).apply {
                text = activity.getString(titleRes)
                applyText(this, TextRole.SCREEN_TITLE_WITH_BACK)
            }, LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(activity, 8)
            })
        }

    fun styleButton(button: Button, style: ButtonStyle, size: UiMetrics.ButtonSize) {
        val context = button.context
        val shapeRadius = dp(context, size.radiusDp).toFloat()
        val primary = color(context, R.color.tn_primary)
        val primaryDark = color(context, R.color.tn_primary_dark)
        val primaryTint = color(context, R.color.tn_primary_tint)
        val surface = color(context, R.color.tn_surface)
        val border = color(context, R.color.tn_border)
        val text = color(context, R.color.tn_text)
        val gray = color(context, R.color.tn_button_gray)
        val disabled = color(context, R.color.tn_switch_off)
        val warn = color(context, R.color.tn_warn)
        val warnPressed = color(context, R.color.tn_warn_text)
        val white = color(context, R.color.tn_surface)

        val backgroundColors = when (style) {
            ButtonStyle.PRIMARY -> BackgroundColors(primary, primaryDark, disabled, 0, 0)
            ButtonStyle.OUTLINE -> BackgroundColors(surface, primaryTint, surface, primary, disabled)
            ButtonStyle.NEUTRAL_OUTLINE -> BackgroundColors(surface, color(context, R.color.tn_divider), surface, border, disabled)
            ButtonStyle.GRAY -> BackgroundColors(gray, border, disabled, 0, 0)
            ButtonStyle.WARN -> BackgroundColors(warn, warnPressed, disabled, 0, 0)
        }
        val defaultText = when (style) {
            ButtonStyle.PRIMARY, ButtonStyle.WARN -> white
            ButtonStyle.OUTLINE -> primary
            ButtonStyle.NEUTRAL_OUTLINE, ButtonStyle.GRAY -> text
        }
        val disabledText = when (style) {
            ButtonStyle.PRIMARY, ButtonStyle.WARN -> white
            else -> disabled
        }
        val strokeWidth = when (style) {
            ButtonStyle.OUTLINE -> dp(context, UiMetrics.BORDER_ACCENT_DP_F)
            ButtonStyle.NEUTRAL_OUTLINE -> dp(context, UiMetrics.BORDER_DP)
            else -> 0
        }
        val stateBackground = StateListDrawable().apply {
            addState(
                intArrayOf(-android.R.attr.state_enabled),
                roundedShape(backgroundColors.disabled, backgroundColors.disabledStroke, strokeWidth, shapeRadius),
            )
            addState(
                intArrayOf(android.R.attr.state_pressed),
                roundedShape(backgroundColors.pressed, backgroundColors.stroke, strokeWidth, shapeRadius),
            )
            addState(
                intArrayOf(),
                roundedShape(backgroundColors.normal, backgroundColors.stroke, strokeWidth, shapeRadius),
            )
        }

        button.stateListAnimator = null
        button.elevation = 0f
        button.isAllCaps = false
        button.backgroundTintList = null
        button.background = stateBackground
        button.minHeight = dp(context, size.heightDp)
        button.minimumHeight = dp(context, size.heightDp)
        button.setPadding(dp(context, 16), button.paddingTop, dp(context, 16), button.paddingBottom)
        button.textSize = size.textSp.toFloat()
        button.typeface = weightedTypeface(button.typeface, Typeface.BOLD)
        button.setTextColor(
            ColorStateList(
                arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                intArrayOf(disabledText, defaultText),
            ),
        )
        button.gravity = Gravity.CENTER
    }

    fun styleChip(button: Button, selected: Boolean) {
        val context = button.context
        val height = dp(context, UiMetrics.CHIP_HEIGHT_DP)
        val radius = dp(context, UiMetrics.RADIUS_BUTTON_SMALL_DP).toFloat()
        val primary = color(context, R.color.tn_primary)
        val primaryDark = color(context, R.color.tn_primary_dark)
        val primaryTint = color(context, R.color.tn_primary_tint)
        val surface = color(context, R.color.tn_surface)
        val background = color(context, R.color.tn_bg)
        val border = color(context, R.color.tn_border)
        val text = color(context, R.color.tn_text)
        val disabled = color(context, R.color.tn_switch_off)
        val normal = if (selected) {
            roundedShape(primaryTint, primary, dp(context, UiMetrics.BORDER_SELECTED_DP), radius)
        } else {
            roundedShape(surface, border, dp(context, UiMetrics.BORDER_DP), radius)
        }
        val pressed = roundedShape(primaryTint, primaryDark, dp(context, UiMetrics.BORDER_SELECTED_DP), radius)
        val states = StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled), roundedShape(background, disabled, dp(context, UiMetrics.BORDER_DP), radius))
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(intArrayOf(), normal)
        }
        button.stateListAnimator = null
        button.elevation = 0f
        button.isAllCaps = false
        button.backgroundTintList = null
        button.background = states
        button.minHeight = height
        button.minimumHeight = height
        button.setPadding(dp(context, 12), button.paddingTop, dp(context, 12), button.paddingBottom)
        button.textSize = UiMetrics.TEXT_BODY_SP.toFloat()
        button.typeface = weightedTypeface(button.typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
        button.setTextColor(
            ColorStateList(
                arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                intArrayOf(disabled, if (selected) primaryDark else text),
            ),
        )
        button.gravity = Gravity.CENTER
    }

    fun cardBackground(context: Context, selected: Boolean): GradientDrawable = roundedShape(
        fill = color(context, if (selected) R.color.tn_primary_tint else R.color.tn_surface),
        stroke = color(context, if (selected) R.color.tn_primary else R.color.tn_border),
        strokeWidth = dp(
            context,
            if (selected) UiMetrics.BORDER_SELECTED_DP else UiMetrics.BORDER_DP,
        ),
        radius = dp(context, UiMetrics.RADIUS_CARD_DP).toFloat(),
    )

    fun applyBottomSheet(dialog: AlertDialog) {
        dialog.window?.apply {
            val radius = dp(dialog.context, UiMetrics.RADIUS_SHEET_TOP_DP).toFloat()
            val background = GradientDrawable().apply {
                setColor(color(dialog.context, R.color.tn_bg))
                cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
            }
            setBackgroundDrawable(background)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.6f)
            setGravity(Gravity.BOTTOM)
            setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
            )
        }
    }

    fun showBottomSheet(dialog: AlertDialog) {
        checkNotNull(dialog.window) { "Bottom sheet dialog window was unavailable before show" }
        applyBottomSheet(dialog)
        dialog.show()
    }

    fun sheetHandle(context: Context): View = View(context).apply {
        background = roundedShape(
            color(context, R.color.tn_switch_off),
            0,
            0,
            dp(context, 2).toFloat(),
        )
        layoutParams = android.widget.LinearLayout.LayoutParams(dp(context, 40), dp(context, 4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(context, 8)
        }
    }

    fun styleSwitch(switch: SwitchCompat) {
        val active = color(switch.context, R.color.tn_primary)
        val off = color(switch.context, R.color.tn_switch_off)
        val white = color(switch.context, R.color.tn_surface)
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        switch.trackTintList = ColorStateList(states, intArrayOf(active, off))
        switch.thumbTintList = ColorStateList(states, intArrayOf(white, white))
    }

    private fun weightedTypeface(typeface: Typeface?, weight: Int): Typeface =
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P && weight > Typeface.BOLD) {
            Typeface.create(typeface, weight, false)
        } else {
            Typeface.create(typeface, if (weight >= Typeface.BOLD) Typeface.BOLD else Typeface.NORMAL)
        }

    private fun color(context: Context, colorRes: Int): Int = ContextCompat.getColor(context, colorRes)

    private fun roundedShape(fill: Int, stroke: Int, strokeWidth: Int, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = radius
            if (strokeWidth > 0) setStroke(strokeWidth, stroke)
        }

    private data class BackgroundColors(
        val normal: Int,
        val pressed: Int,
        val disabled: Int,
        val stroke: Int,
        val disabledStroke: Int,
    )
}
