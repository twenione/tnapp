package com.trailnav.app

import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

class SettingsActivity : AppCompatActivity() {
    private val tapCounter = TapCounter(target = 7)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@SettingsActivity, R.color.tn_bg))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(dp(20), systemBars.top + dp(16), dp(20), systemBars.bottom + dp(24))
            insets
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_arrow_back)
            imageTintList = ContextCompat.getColorStateList(this@SettingsActivity, R.color.tn_text)
            background = null
            contentDescription = getString(R.string.route_detail_close)
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        header.addView(TextView(this).apply {
            text = getString(R.string.main_home_settings)
            UiKit.applyText(this, UiKit.TextRole.SCREEN_TITLE)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(8)
        })
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(20))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = false
            addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        ViewCompat.requestApplyInsets(root)

        var currentEventSettings = NavigationPreferences.eventSettings(this)
        addSectionHeading(content, R.string.event_settings_heading, R.string.settings_start_applies, first = true)
        val eventCard = card()
        EventSettingsUi.rows.forEachIndexed { index, eventRow ->
            if (index > 0) eventCard.addView(divider())
            addSwitchRow(
                eventCard,
                getString(eventRow.labelRes),
                EventSettingsUi.rowChecked(currentEventSettings, eventRow),
            ) { enabled ->
                currentEventSettings = EventSettingsUi.withRowEnabled(currentEventSettings, eventRow, enabled)
                NavigationPreferences.saveEventSettings(this, currentEventSettings)
            }
        }
        content.addView(eventCard)

        addSectionHeading(content, R.string.settings_beacon_heading, R.string.settings_beacon_note)
        val voiceControls = OnRouteVoiceControls(
            context = this,
            isGuidanceActive = { NavigationPreferences.state(this) != NavigationPreferences.STATE_IDLE },
            onActiveSelectionChanged = {
                sendServiceAction(TrailForegroundService.ACTION_UPDATE_ON_ROUTE_VOICE, "ui")
            },
        )
        voiceControls.render()
        content.addView(voiceControls.view)

        addSectionHeading(content, R.string.settings_shake_heading, R.string.settings_start_applies)
        val shakeCard = card()
        var selectedMode = NavigationPreferences.onDemandResponseMode(this)
        val modeButtons = mutableListOf<Button>()
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val shakeEnabled = NavigationPreferences.onDemandEnabled(this)
        addSwitchRow(
            shakeCard,
            getString(R.string.settings_shake_toggle),
            shakeEnabled,
        ) { enabled ->
            NavigationPreferences.saveOnDemandEnabled(this, enabled)
            modeButtons.forEach { button ->
                button.isEnabled = enabled
                UiKit.styleChip(button, button.tag == selectedMode)
            }
        }
        shakeCard.addView(divider())
        val modeOptions = listOf(
            DistanceTimeMode.Both to R.string.distance_and_time,
            DistanceTimeMode.DistanceOnly to R.string.distance_only,
            DistanceTimeMode.TimeOnly to R.string.time_only,
        )
        modeOptions.forEachIndexed { index, (mode, labelResource) ->
            val button = Button(this).apply {
                text = getString(labelResource)
                minWidth = 0
                minimumWidth = 0
                tag = mode
                isEnabled = shakeEnabled
                UiKit.styleChip(this, mode == selectedMode)
                setOnClickListener {
                    selectedMode = mode
                    NavigationPreferences.saveOnDemandResponseMode(this@SettingsActivity, mode)
                    modeButtons.forEach { UiKit.styleChip(it, it.tag == selectedMode) }
                }
            }
            modeButtons += button
            modeRow.addView(button, LinearLayout.LayoutParams(0, dp(UiMetrics.CHIP_HEIGHT_DP), 1f).apply {
                if (index < modeOptions.lastIndex) marginEnd = dp(8)
            })
        }
        shakeCard.addView(modeRow)
        content.addView(shakeCard)

        val firstRunCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(16), 0, dp(16), 0)
            background = UiKit.cardBackground(this@SettingsActivity, selected = false)
            isClickable = true
            isFocusable = true
            setOnClickListener { startActivity(Intent(this@SettingsActivity, FirstRunActivity::class.java)) }
            addView(TextView(this@SettingsActivity).apply {
                text = getString(R.string.settings_open_first_run)
                UiKit.applyText(this, UiKit.TextRole.BODY)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(ImageView(this@SettingsActivity).apply {
                setImageResource(R.drawable.ic_chevron_right)
                imageTintList = ContextCompat.getColorStateList(this@SettingsActivity, R.color.tn_text_sub)
            }, LinearLayout.LayoutParams(dp(24), dp(24)))
        }
        content.addView(firstRunCard, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(20) })

        val links = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        links.addView(linkText(
            R.string.settings_open_records,
            R.color.tn_primary,
            Typeface.BOLD,
        ) { startActivity(Intent(this@SettingsActivity, SessionExportActivity::class.java)) },
            LinearLayout.LayoutParams(0, dp(48), 1f),
        )
        links.addView(linkText(
            R.string.settings_reset_defaults,
            R.color.tn_text_sub,
            Typeface.NORMAL,
            ::showResetConfirmation,
        ), LinearLayout.LayoutParams(0, dp(48), 1f).apply { gravity = Gravity.END })
        content.addView(links, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(12) })

        content.addView(TextView(this).apply {
            text = getString(R.string.app_about_version, BuildConfig.VERSION_NAME)
            UiKit.applyText(this, UiKit.TextRole.SMALL, R.color.tn_text_sub)
            minHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener {
                if (tapCounter.tap()) startActivity(Intent(this@SettingsActivity, DeveloperActivity::class.java))
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })
    }

    override fun onStop() {
        tapCounter.reset()
        super.onStop()
    }

    private fun addSectionHeading(content: LinearLayout, heading: Int, note: Int, first: Boolean = false) {
        content.addView(TextView(this).apply {
            text = getString(heading)
            UiKit.applyText(this, UiKit.TextRole.BODY, R.color.tn_text_sub)
            setTypeface(typeface, Typeface.BOLD)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(if (first) 12 else 20)
        })
        content.addView(TextView(this).apply {
            text = getString(note)
            UiKit.applyText(this, UiKit.TextRole.DESCRIPTION, R.color.tn_text_sub)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        })
    }

    private fun addSwitchRow(
        parent: LinearLayout,
        label: String,
        checked: Boolean,
        onChanged: (Boolean) -> Unit,
    ): LinearLayout {
        val switch = SwitchCompat(this).apply {
            isChecked = checked
            UiKit.styleSwitch(this)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(16), 0, dp(16), 0)
            contentDescription = label
            isClickable = true
            isFocusable = true
            addView(TextView(this@SettingsActivity).apply {
                text = label
                UiKit.applyText(this, UiKit.TextRole.BODY)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(switch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            setOnClickListener { switch.isChecked = !switch.isChecked }
        }
        switch.setOnCheckedChangeListener { _, enabled -> onChanged(enabled) }
        parent.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return row
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = UiKit.cardBackground(this@SettingsActivity, selected = false)
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(ContextCompat.getColor(this@SettingsActivity, R.color.tn_divider))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
    }

    private fun linkText(resource: Int, color: Int, weight: Int, action: () -> Unit): TextView = TextView(this).apply {
        text = getString(resource)
        UiKit.applyText(this, UiKit.TextRole.BODY, color)
        setTypeface(typeface, weight)
        paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(48)
        isClickable = true
        isFocusable = true
        setOnClickListener { action() }
    }

    private fun showResetConfirmation() {
        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.settings_reset_defaults))
            .setMessage(getString(R.string.settings_reset_confirm_message))
            .setNegativeButton(getString(R.string.common_cancel), null)
            .setPositiveButton(getString(R.string.settings_reset_confirm_button)) { _, _ ->
                val checked = EventSettingsUi.checkedItems(NavigationPreferences.eventSettings(this))
                val defaults = NavigationSettingsUi.resetToDefaults(checked)
                NavigationPreferences.saveEventSettings(this, EventSettingsUi.settingsFromCheckedItems(checked))
                NavigationPreferences.saveOnDemandEnabled(this, defaults.onDemandEnabled)
                NavigationPreferences.saveOnDemandResponseMode(this, defaults.onDemandResponseMode)
                recreate()
            }
            .create()
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
                setColor(ContextCompat.getColor(this@SettingsActivity, R.color.tn_surface))
                cornerRadius = dp(20).toFloat()
            })
            dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)?.apply {
                textSize = UiMetrics.TEXT_SHEET_TITLE_SP.toFloat()
                setTypeface(typeface, Typeface.BOLD)
            }
            dialog.findViewById<TextView>(android.R.id.message)?.textSize = UiMetrics.TEXT_BODY_SP.toFloat()
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.apply {
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.tn_primary))
                setTypeface(typeface, Typeface.BOLD)
            }
        }
        dialog.show()
    }

    private fun sendServiceAction(action: String, source: String) {
        startService(
            Intent(this, TrailForegroundService::class.java)
                .setAction(action)
                .putExtra(TrailForegroundService.EXTRA_ACTION_SOURCE, source),
        )
    }

    private fun dp(value: Int): Int = UiKit.dp(this, value)
}