package com.trailnav.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

class FirstRunActivity : AppCompatActivity() {
    private lateinit var locationState: TextView
    private lateinit var locationAction: Button
    private lateinit var notificationState: TextView
    private lateinit var notificationAction: Button
    private lateinit var batteryState: TextView
    private lateinit var batteryAction: Button
    private lateinit var soundState: TextView
    private lateinit var soundListenAction: Button
    private lateinit var soundHeardAction: Button
    private lateinit var soundUnavailable: TextView
    private lateinit var ttsController: TtsController
    private var soundPlayed = false
    private var soundPlaying = false
    private var soundCompleted = false

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        NavigationPreferences.savePermissionAsked(this, NavigationPreferences.PermissionKind.LOCATION)
        refreshRows()
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        NavigationPreferences.savePermissionAsked(this, NavigationPreferences.PermissionKind.NOTIFICATION)
        refreshRows()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setVolumeControlStream(AudioManager.STREAM_MUSIC)
        soundCompleted = savedInstanceState?.getBoolean(KEY_SOUND_COMPLETED, false) ?: false

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        content.addView(TextView(this).apply {
            text = getString(R.string.first_run_title)
            UiKit.applyText(this, UiKit.TextRole.SCREEN_TITLE)
        })
        content.addView(TextView(this).apply {
            text = getString(R.string.first_run_subtitle)
            UiKit.applyText(this, UiKit.TextRole.BODY, R.color.tn_text_sub)
            setPadding(0, dp(8), 0, dp(12))
        })

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        setContentView(scroll)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val safeInsets = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(
                dp(UiMetrics.SCREEN_SIDE_MARGIN_DP) + safeInsets.left,
                dp(16) + safeInsets.top,
                dp(UiMetrics.SCREEN_SIDE_MARGIN_DP) + safeInsets.right,
                dp(24) + safeInsets.bottom,
            )
            insets
        }
        ViewCompat.requestApplyInsets(scroll)

        val locationRow = addRow(
            content = content,
            title = R.string.first_run_location_title,
            description = R.string.first_run_location_desc,
        )
        locationState = locationRow.state
        locationAction = locationRow.action.apply {
            setOnClickListener { handleLocationAction() }
        }

        val notificationRow = addRow(
            content = content,
            title = R.string.first_run_notification_title,
            description = R.string.first_run_notification_desc,
        )
        notificationState = notificationRow.state
        notificationAction = notificationRow.action.apply {
            setOnClickListener { handleNotificationAction() }
        }
        val batteryRow = addRow(
            content = content,
            title = R.string.first_run_battery_title,
            description = R.string.first_run_battery_desc,
        )
        batteryState = batteryRow.state
        batteryAction = batteryRow.action.apply {
            text = getString(R.string.first_run_button_open_settings)
            setOnClickListener { openBatterySettings() }
        }

        val soundRow = addRow(
            content = content,
            title = R.string.first_run_sound_title,
            description = R.string.first_run_sound_desc,
            includeAction = false,
        )
        soundState = soundRow.state
        soundUnavailable = TextView(this).apply {
            text = getString(R.string.first_run_sound_unavailable)
            UiKit.applyText(this, UiKit.TextRole.DESCRIPTION, R.color.tn_text_sub)
            visibility = View.GONE
        }
        soundRow.details.addView(soundUnavailable)
        soundListenAction = Button(this).apply {
            text = getString(R.string.first_run_button_listen)
            UiKit.styleButton(this, UiKit.ButtonStyle.OUTLINE, UiMetrics.ButtonSize.SMALL)
            maxLines = 1
            isEnabled = false
            setOnClickListener { playSample() }
        }
        soundHeardAction = Button(this).apply {
            text = getString(R.string.first_run_button_heard)
            UiKit.styleButton(this, UiKit.ButtonStyle.OUTLINE, UiMetrics.ButtonSize.SMALL)
            visibility = View.GONE
            setOnClickListener {
                soundCompleted = true
                refreshRows()
            }
        }
        soundHeardAction.maxLines = 1
        soundRow.controls.addView(soundListenAction)
        soundRow.controls.addView(soundHeardAction)

        content.addView(TextView(this).apply {
            text = getString(R.string.first_run_lock_screen_note)
            UiKit.applyText(this, UiKit.TextRole.DESCRIPTION, R.color.tn_text_sub)
            setPadding(0, dp(8), 0, dp(8))
        })

        val startButton = Button(this).apply {
            text = getString(R.string.first_run_start)
            UiKit.styleButton(this, UiKit.ButtonStyle.PRIMARY, UiMetrics.ButtonSize.LARGE)
            maxLines = 2
            setOnClickListener {
                NavigationPreferences.saveFirstRunDone(this@FirstRunActivity, true)
                finish()
            }
        }
        content.addView(startButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(60),
        ).apply { topMargin = dp(12) })
        content.addView(TextView(this).apply {
            text = getString(R.string.first_run_consent_note)
            UiKit.applyText(this, UiKit.TextRole.DESCRIPTION, R.color.tn_text_sub)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        })

        ttsController = TtsController(
            context = this,
            onStatus = {},
            onReady = { refreshRows() },
            onInitFailure = {
                soundUnavailable.visibility = View.VISIBLE
                soundListenAction.isEnabled = false
            },
            onStarted = {},
            onFinished = { id, outcome ->
                if (id == SOUND_ITEM_ID) {
                    soundPlaying = false
                    if (outcome == TtsController.OUTCOME_DONE) soundPlayed = true
                    refreshRows()
                }
            },
        )
        refreshRows()
    }

    override fun onResume() {
        super.onResume()
        if (::locationState.isInitialized) refreshRows()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(KEY_SOUND_COMPLETED, soundCompleted)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        if (::ttsController.isInitialized) ttsController.close()
        super.onDestroy()
    }

    private fun addRow(
        content: LinearLayout,
        title: Int,
        description: Int,
        includeAction: Boolean = true,
    ): RowViews {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            minimumHeight = dp(UiMetrics.MIN_TOUCH_DP)
            background = UiKit.cardBackground(this@FirstRunActivity, selected = false)
        }
        val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        details.addView(TextView(this).apply {
            text = getString(title)
            UiKit.applyText(this, UiKit.TextRole.LIST_NAME)
        })
        details.addView(TextView(this).apply {
            text = getString(description)
            UiKit.applyText(this, UiKit.TextRole.DESCRIPTION, R.color.tn_text_sub)
            setPadding(0, dp(2), 0, dp(4))
        })
        val state = TextView(this).apply {
            UiKit.applyText(this, UiKit.TextRole.DESCRIPTION, R.color.tn_primary)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            maxLines = 1
            visibility = View.GONE
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        controls.addView(state)
        val action = Button(this).apply {
            UiKit.styleButton(this, UiKit.ButtonStyle.OUTLINE, UiMetrics.ButtonSize.SMALL)
            maxLines = 1
            visibility = if (includeAction) View.VISIBLE else View.GONE
        }
        if (includeAction) controls.addView(action)
        container.addView(details, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        container.addView(controls, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ))
        content.addView(container, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(UiMetrics.GAP_DP) })
        return RowViews(container, details, controls, state, action)
    }

    private fun handleLocationAction() {
        when (locationPermissionState()) {
            PermissionRowState.GRANTED -> Unit
            PermissionRowState.CAN_REQUEST -> locationPermissionLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            )
            PermissionRowState.NEEDS_SETTINGS -> openAppSettings()
        }
    }

    private fun handleNotificationAction() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        when (notificationPermissionState()) {
            PermissionRowState.GRANTED -> Unit
            PermissionRowState.CAN_REQUEST -> notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            PermissionRowState.NEEDS_SETTINGS -> openAppSettings()
        }
    }

    private fun locationPermissionState(): PermissionRowState {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        return permissionRowState(
            granted = granted,
            askedBefore = NavigationPreferences.permissionAsked(this, NavigationPreferences.PermissionKind.LOCATION),
            shouldShowRationale = shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION),
        )
    }

    private fun notificationPermissionState(): PermissionRowState {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return PermissionRowState.GRANTED
        val permission = Manifest.permission.POST_NOTIFICATIONS
        val granted = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
        return permissionRowState(
            granted = granted,
            askedBefore = NavigationPreferences.permissionAsked(this, NavigationPreferences.PermissionKind.NOTIFICATION),
            shouldShowRationale = shouldShowRequestPermissionRationale(permission),
        )
    }

    private fun refreshRows() {
        updatePermissionRow(
            rowState = locationState,
            action = locationAction,
            state = locationPermissionState(),
        )
        updatePermissionRow(
            rowState = notificationState,
            action = notificationAction,
            state = notificationPermissionState(),
        )
        val batteryExempt = (getSystemService(POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(packageName)
        updateCompletionRow(batteryState, batteryAction, batteryExempt)
        if (soundCompleted) {
            updateCompletionRow(soundState, soundListenAction, true)
            soundListenAction.visibility = View.VISIBLE
            soundListenAction.isEnabled = ttsController.isReady && !soundPlaying
            soundListenAction.text = getString(R.string.first_run_button_listen_again)
            soundHeardAction.visibility = View.GONE
        } else {
            soundState.visibility = View.GONE
            soundListenAction.visibility = View.VISIBLE
            soundListenAction.isEnabled = ttsController.isReady && !soundPlaying
            soundListenAction.text = getString(
                if (soundPlayed) R.string.first_run_button_listen_again else R.string.first_run_button_listen,
            )
            soundHeardAction.visibility = if (soundPlayed) View.VISIBLE else View.GONE
        }
    }

    private fun updatePermissionRow(rowState: TextView, action: Button, state: PermissionRowState) {
        when (state) {
            PermissionRowState.GRANTED -> updateCompletionRow(rowState, action, true)
            PermissionRowState.CAN_REQUEST -> {
                rowState.visibility = View.GONE
                action.visibility = View.VISIBLE
                action.text = getString(R.string.first_run_button_allow)
            }
            PermissionRowState.NEEDS_SETTINGS -> {
                rowState.visibility = View.GONE
                action.visibility = View.VISIBLE
                action.text = getString(R.string.first_run_button_open_settings)
            }
        }
    }

    private fun updateCompletionRow(rowState: TextView, action: Button, complete: Boolean) {
        rowState.text = if (complete) getString(R.string.first_run_state_done) else ""
        rowState.visibility = if (complete) View.VISIBLE else View.GONE
        action.visibility = if (complete) View.GONE else View.VISIBLE
        action.isEnabled = !complete
    }

    private fun openBatterySettings() {
        try {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            openAppSettings()
        }
    }

    private fun openAppSettings() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.first_run_settings_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun playSample() {
        if (!ttsController.isReady || soundPlaying) return
        val item = VoiceQueueItem(
            id = SOUND_ITEM_ID,
            text = getString(R.string.first_run_sound_sample),
            priority = VoicePriority.NORMAL,
            protected = false,
            source = "ondemand",
            turnIndex = null,
            enqueuedAtMillis = System.currentTimeMillis(),
        )
        soundPlaying = ttsController.start(item)
        if (!soundPlaying) refreshRows()
        else soundListenAction.isEnabled = false
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private data class RowViews(
        val container: LinearLayout,
        val details: LinearLayout,
        val controls: LinearLayout,
        val state: TextView,
        val action: Button,
    )

    companion object {
        private const val KEY_SOUND_COMPLETED = "first_run_sound_completed"
        private const val SOUND_ITEM_ID = "first-run-sound"
    }
}
