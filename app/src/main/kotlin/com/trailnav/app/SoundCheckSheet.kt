package com.trailnav.app

import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

internal object SoundCheckPolicy {
    fun shouldShow(freshStart: Boolean, restored: Boolean, hiddenForever: Boolean): Boolean =
        freshStart && !restored && !hiddenForever
}

internal object SoundCheckSheet {
    fun show(activity: AppCompatActivity, onHideForever: () -> Unit): AlertDialog {
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(activity, 20), dp(activity, 8), dp(activity, 20), dp(activity, 20))
        }
        content.addView(UiKit.sheetHandle(activity))

        val speaker = FrameLayout(activity).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ContextCompat.getColor(activity, R.color.tn_primary_tint))
            }
        }
        speaker.addView(ImageView(activity).apply {
            setImageResource(R.drawable.ic_volume_up)
            imageTintList = ContextCompat.getColorStateList(activity, R.color.tn_primary)
            contentDescription = null
        }, FrameLayout.LayoutParams(dp(activity, 44), dp(activity, 44), Gravity.CENTER))
        content.addView(speaker, LinearLayout.LayoutParams(dp(activity, 88), dp(activity, 88)).apply {
            topMargin = dp(activity, 8)
            bottomMargin = dp(activity, 16)
        })

        content.addView(TextView(activity).apply {
            text = activity.getString(R.string.guide_sound_check_title)
            UiKit.applyText(this, UiKit.TextRole.SHEET_TITLE)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        content.addView(TextView(activity).apply {
            text = activity.getString(R.string.guide_sound_check_body)
            UiKit.applyText(this, UiKit.TextRole.DESCRIPTION, R.color.tn_text_sub)
            gravity = Gravity.CENTER
            maxLines = 2
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(activity, 8)
        })

        val dialog = AlertDialog.Builder(activity).setView(content).create()
        checkNotNull(dialog.window) { "Sound check dialog window was unavailable before show" }
        UiKit.applyBottomSheet(dialog)

        var ttsController: TtsController? = null
        val confirm = Button(activity).apply {
            text = activity.getString(R.string.guide_sound_check_confirm)
            UiKit.styleButton(this, UiKit.ButtonStyle.PRIMARY, UiMetrics.ButtonSize.LARGE)
            setOnClickListener { dialog.dismiss() }
        }
        content.addView(confirm, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(activity, UiMetrics.ButtonSize.LARGE.heightDp),
        ).apply { topMargin = dp(activity, 24) })

        val hide = TextView(activity).apply {
            text = activity.getString(R.string.guide_sound_check_hide)
            UiKit.applyText(this, UiKit.TextRole.BODY, R.color.tn_text_sub)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            minHeight = dp(activity, 56)
            isClickable = true
            isFocusable = true
            val selectable = TypedValue()
            if (activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, selectable, true)) {
                setBackgroundResource(selectable.resourceId)
            }
            setOnClickListener {
                onHideForever()
                dialog.dismiss()
            }
        }
        content.addView(hide, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ))

        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnDismissListener { ttsController?.close() }
        dialog.show()
        ttsController = TtsController(
            context = activity,
            onStatus = {},
            onReady = {
                if (dialog.isShowing) {
                    ttsController?.start(
                        VoiceQueueItem(
                            id = SOUND_CHECK_ITEM_ID,
                            text = activity.getString(R.string.guide_sound_check_sample),
                            priority = VoicePriority.NORMAL,
                            protected = false,
                            source = "ondemand",
                            turnIndex = null,
                            enqueuedAtMillis = System.currentTimeMillis(),
                        ),
                    )
                }
            },
            onInitFailure = {},
            onStarted = {},
            onFinished = { _, _ -> },
        )
        return dialog
    }

    private fun dp(activity: AppCompatActivity, value: Int): Int =
        (value * activity.resources.displayMetrics.density).toInt()

    private const val SOUND_CHECK_ITEM_ID = "sound-check"
}
