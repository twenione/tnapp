package com.trailnav.app

import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.text.style.ReplacementSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityViewCommand
import androidx.core.widget.ImageViewCompat
import androidx.core.widget.TextViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.graphics.Typeface
import com.trailnav.core.Compass8
import kotlin.math.roundToInt

internal class GuideActivity : AppCompatActivity() {
    private lateinit var routeHeader: TextView
    private lateinit var gpsIndicator: TextView
    private lateinit var gpsIndicatorDot: View
    private lateinit var routeRibbon: RouteRibbonView
    private lateinit var routeProgressBar: RouteProgressBarView
    private lateinit var progressWalkedLine: TextView
    private lateinit var statusCard: LinearLayout
    private lateinit var progressSection: LinearLayout
    private lateinit var ribbonLegend: TextView
    private lateinit var lastSpokenPanel: LinearLayout
    private lateinit var lastSpokenLine: TextView
    private lateinit var toneButton: Button
    private lateinit var standardControls: LinearLayout
    private lateinit var arrivalEndButton: Button
    private lateinit var contentScroll: ScrollView
    private var lastServiceState: String? = null
    private var lastRibbonState: RouteRibbonState? = null
    private var lastRouteProgressState: RouteProgressState? = null
    private var lastOnRouteProgressState: RouteProgressState? = null
    private var lastStatusWaiting = false
    private var lastStatusStartupPending = true
    private var lastStatusBroadcastReceived = false
    private var lastPreparationStage = RoutePreparationStage.PREPARING
    private var lastWaitingDistanceMeters: Double? = null
    private var lastStatusEnteredRoute = true
    private var lastApproachDistanceMeters: Double? = null
    private var lastApproachBearingDegrees: Double? = null
    private var lastStatusReturnAvailable = false
    private var lastReturnCompassStatus = ReturnCompassStatus()
    private var returnCompassSheet: ReturnCompassSheet? = null
    private var restoreReturnCompassSheet = false
    private var lastStatusArrived = false
    private var lastStatusArrivedAtStart = false
    private var lastStatusElapsedMillis: Long? = null
    private var lastSpokenText: String? = null
    private var lastSpokenMeasureKey: String? = null
    private var soundCheckDialog: AlertDialog? = null
    private val endHoldState = HoldToConfirmState()
    private val endHoldHandler = Handler(Looper.getMainLooper())
    private var endHoldBackground: HoldToConfirmBackgroundDrawable? = null
    private var endHoldTick: Runnable? = null
    private var endButtonArrived: Boolean? = null

    private val serviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: Intent) {
            when (intent.action) {
                TrailForegroundService.ACTION_SERVICE_STATE_UPDATE -> applyServiceState(
                    intent.getStringExtra(TrailForegroundService.EXTRA_SERVICE_STATE)
                        ?: NavigationPreferences.STATE_IDLE,
                )
                TrailForegroundService.ACTION_ROUTE_PREPARATION_UPDATE -> {
                    lastPreparationStage = RoutePreparationStage.fromWire(
                        intent.getStringExtra(TrailForegroundService.EXTRA_ROUTE_PREPARATION_STAGE),
                    )
                    renderGuideStatus()
                }
                TrailForegroundService.ACTION_GPS_SIGNAL_UPDATE -> updateGpsIndicator(
                    intent.getDoubleExtra(TrailForegroundService.EXTRA_GPS_ACCURACY_METERS, 0.0),
                )
                TrailForegroundService.ACTION_ROUTE_RIBBON_UPDATE -> {
                    val state = routeRibbonStateFromIntent(intent)
                    lastRibbonState = state
                    if (!state.offRoute) lastOnRouteProgressState = lastRouteProgressState
                    updateGpsIndicator(state.accuracyRadiusMeters)
                    renderGuideStatus()
                }
                TrailForegroundService.ACTION_GUIDE_PROGRESS_UPDATE -> {
                    lastRouteProgressState = routeProgressStateFromIntent(intent)
                    renderGuideStatus()
                }
                TrailForegroundService.ACTION_GUIDE_STATUS_UPDATE -> {
                    val waiting = intent.getBooleanExtra(TrailForegroundService.EXTRA_STATUS_WAITING, false)
                    val distance = intent.getDoubleExtra(
                        TrailForegroundService.EXTRA_STATUS_WAITING_DISTANCE_METERS,
                        -1.0,
                    ).takeIf { it >= 0.0 && it.isFinite() }
                    lastWaitingDistanceMeters = GuideStatusText.retainWaitingDistance(
                        previousMeters = lastWaitingDistanceMeters,
                        waiting = waiting,
                        latestMeters = distance,
                    )
                    lastStatusEnteredRoute = intent.getBooleanExtra(TrailForegroundService.EXTRA_STATUS_ENTERED_ROUTE, true)
                    lastApproachDistanceMeters = intent.getDoubleExtra(
                        TrailForegroundService.EXTRA_STATUS_APPROACH_DISTANCE_METERS,
                        Double.NaN,
                    ).takeIf { it.isFinite() && it >= 0.0 }
                    lastApproachBearingDegrees = intent.getDoubleExtra(
                        TrailForegroundService.EXTRA_STATUS_APPROACH_BEARING_DEGREES,
                        Double.NaN,
                    ).takeIf { it.isFinite() }
                    lastStatusWaiting = waiting
                    lastStatusStartupPending = intent.getBooleanExtra(
                        TrailForegroundService.EXTRA_STATUS_STARTUP_PENDING,
                        false,
                    )
                    lastStatusReturnAvailable = intent.getBooleanExtra(
                        TrailForegroundService.EXTRA_STATUS_RETURN_AVAILABLE,
                        false,
                    )
                    lastReturnCompassStatus = ReturnCompassStatus(
                        returnAvailable = lastStatusReturnAvailable,
                        bearingDegrees = intent.getDoubleExtra(
                            TrailForegroundService.EXTRA_STATUS_RETURN_GUIDE_BEARING_DEGREES,
                            Double.NaN,
                        ).takeIf(Double::isFinite),
                        straightMeters = intent.getIntExtra(
                            TrailForegroundService.EXTRA_STATUS_RETURN_GUIDE_STRAIGHT_METERS,
                            -1,
                        ).takeIf { it >= 0 },
                        compass = intent.getStringExtra(TrailForegroundService.EXTRA_STATUS_RETURN_GUIDE_COMPASS)
                            ?.let { name -> Compass8.values().firstOrNull { it.name == name } },
                        declinationDegrees = intent.getDoubleExtra(
                            TrailForegroundService.EXTRA_STATUS_MAGNETIC_DECLINATION_DEGREES,
                            Double.NaN,
                        ).takeIf(Double::isFinite),
                    )
                    if (!lastStatusReturnAvailable) {
                        restoreReturnCompassSheet = false
                        returnCompassSheet?.dismiss()
                    } else {
                        returnCompassSheet?.update(lastReturnCompassStatus)
                        if (restoreReturnCompassSheet) openReturnCompassSheet()
                    }
                    lastStatusArrived = intent.getBooleanExtra(TrailForegroundService.EXTRA_STATUS_ARRIVED, false)
                    lastStatusArrivedAtStart = intent.getBooleanExtra(
                        TrailForegroundService.EXTRA_STATUS_ARRIVED_AT_START,
                        false,
                    )
                    lastStatusElapsedMillis = intent.getLongExtra(
                        TrailForegroundService.EXTRA_STATUS_ELAPSED_MILLIS,
                        -1L,
                    ).takeIf { it >= 0L }
                    lastStatusBroadcastReceived = true
                    renderGuideStatus()
                }
                TrailForegroundService.ACTION_GUIDE_SPOKEN_UPDATE -> {
                    lastSpokenText = intent.getStringExtra(TrailForegroundService.EXTRA_SPOKEN_TEXT)
                        ?.takeIf(String::isNotBlank)
                    renderLastSpokenText()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restoreReturnCompassSheet = savedInstanceState?.getBoolean(STATE_RETURN_COMPASS_SHEET_OPEN) == true
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setVolumeControlStream(AudioManager.STREAM_MUSIC)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(UiMetrics.SCREEN_SIDE_MARGIN_DP), dp(8), dp(UiMetrics.SCREEN_SIDE_MARGIN_DP), dp(12))
        }
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        routeHeader = TextView(this).apply {
            UiKit.applyText(this, UiKit.TextRole.LIST_NAME, R.color.tn_text_sub)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        gpsIndicator = TextView(this).apply {
            text = getString(R.string.gps_waiting)
            UiKit.applyText(this, UiKit.TextRole.BODY, R.color.tn_text_sub)
            typeface = android.graphics.Typeface.create(typeface, Typeface.BOLD)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            contentDescription = getString(R.string.gps_signal_state_description)
        }
        gpsIndicatorDot = View(this).apply {
            background = roundedBackground(R.color.tn_text_sub, 5f)
        }
        val gpsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(gpsIndicatorDot, LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(6) })
            addView(gpsIndicator)
        }
        headerRow.addView(routeHeader, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(gpsRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(21))
            minimumHeight = dp(GuideCardLayout.STATUS_CARD_HEIGHT_DP)
            background = roundedBackground(R.color.tn_card_dark, UiMetrics.RADIUS_STATUS_CARD_DP.toFloat())
        }
        routeProgressBar = RouteProgressBarView(this)
        progressSection = createProgressSection()
        routeRibbon = RouteRibbonView(this).apply {
            detailed = false
            minimumHeight = dp(GuideCardLayout.RIBBON_HEIGHT_DP)
        }
        ribbonLegend = TextView(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            UiKit.applyText(this, UiKit.TextRole.DESCRIPTION, R.color.tn_text_sub)
            setHorizontallyScrolling(false)
            minimumHeight = dp(GuideCardLayout.RIBBON_LEGEND_MIN_HEIGHT_DP)
        }
        lastSpokenPanel = createLastSpokenPanel()
        standardControls = createStandardControls()
        arrivalEndButton = Button(this).apply {
            text = getString(R.string.guidance_end)
            UiKit.styleButton(this, UiKit.ButtonStyle.PRIMARY, UiMetrics.ButtonSize.LARGE)
            contentDescription = getString(R.string.guidance_end)
            setOnClickListener { sendServiceAction(TrailForegroundService.ACTION_END_GUIDANCE) }
            visibility = View.GONE
        }

        root.addView(headerRow, marginParams(bottom = 8))
        contentScroll = ScrollView(this).apply {
            isFillViewport = false
            addView(LinearLayout(this@GuideActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(statusCard, marginParams(bottom = GuideCardLayout.CARD_GAP_DP))
                addView(progressSection, marginParams(bottom = GuideCardLayout.CARD_GAP_DP))
                addView(routeRibbon, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(GuideCardLayout.RIBBON_HEIGHT_DP)))
                addView(ribbonLegend, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(GuideCardLayout.CARD_GAP_DP)
                })
                addView(lastSpokenPanel, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(GuideCardLayout.LAST_SPOKEN_HEIGHT_DP),
                ))
            }, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        root.addView(contentScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val footerControls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(standardControls, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            arrivalEndButton.minimumHeight = dp(GuideCardLayout.END_BUTTON_HEIGHT_DP)
            addView(arrivalEndButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(GuideCardLayout.CONTROL_ROW_GAP_DP)
            })
        }
        root.addView(footerControls, marginParams(top = 8))
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val safeInsets = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(dp(UiMetrics.SCREEN_SIDE_MARGIN_DP), safeInsets.top + dp(8), dp(UiMetrics.SCREEN_SIDE_MARGIN_DP), safeInsets.bottom + dp(UiMetrics.SCREEN_BOTTOM_PADDING_DP))
            insets
        }
        ViewCompat.requestApplyInsets(root)
        contentScroll.viewTreeObserver.addOnGlobalLayoutListener(::adjustLastSpokenCardForViewport)
        if (intent.getBooleanExtra(EXTRA_START_WITH_PREPARING, false)) {
            lastPreparationStage = RoutePreparationStage.PREPARING
        }
        updateRouteHeader()
        updateToneButton()
        renderGuideStatus()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                moveTaskToBack(true)
            }
        })
        root.post {
            if (SoundCheckPolicy.shouldShow(
                    freshStart = intent.getBooleanExtra(EXTRA_START_WITH_PREPARING, false),
                    restored = savedInstanceState != null,
                    hiddenForever = NavigationPreferences.soundCheckHidden(this),
                ) && !isFinishing && !isDestroyed
            ) {
                soundCheckDialog = SoundCheckSheet.show(this) {
                    NavigationPreferences.saveSoundCheckHidden(this, true)
                }
            }
        }
    }
    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(TrailForegroundService.ACTION_ROUTE_RIBBON_UPDATE).apply {
            addAction(TrailForegroundService.ACTION_GUIDE_PROGRESS_UPDATE)
            addAction(TrailForegroundService.ACTION_GUIDE_STATUS_UPDATE)
            addAction(TrailForegroundService.ACTION_ROUTE_PREPARATION_UPDATE)
            addAction(TrailForegroundService.ACTION_GPS_SIGNAL_UPDATE)
            addAction(TrailForegroundService.ACTION_SERVICE_STATE_UPDATE)
            addAction(TrailForegroundService.ACTION_GUIDE_SPOKEN_UPDATE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(serviceReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(serviceReceiver, filter)
        }
        updateRouteHeader()
        updateToneButton()
        sendServiceAction(TrailForegroundService.ACTION_QUERY_SERVICE_STATE)
    }

    override fun onStop() {
        returnCompassSheet?.onHostStop()
        unregisterReceiver(serviceReceiver)
        super.onStop()
    }

    override fun onDestroy() {
        returnCompassSheet?.onHostDestroy()
        soundCheckDialog?.dismiss()
        soundCheckDialog = null
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(
            STATE_RETURN_COMPASS_SHEET_OPEN,
            restoreReturnCompassSheet || returnCompassSheet?.isShowing == true,
        )
        super.onSaveInstanceState(outState)
    }

    private fun applyServiceState(state: String) {
        if (shouldResetRibbon(lastServiceState, state)) {
            routeRibbon.reset()
            lastRibbonState = null
            lastRouteProgressState = null
            lastOnRouteProgressState = null
            progressWalkedLine.text = ""
            lastStatusWaiting = false
            lastStatusStartupPending = true
            lastStatusBroadcastReceived = false
            lastWaitingDistanceMeters = null
            lastStatusEnteredRoute = true
            lastApproachDistanceMeters = null
            lastApproachBearingDegrees = null
            lastStatusReturnAvailable = false
            lastReturnCompassStatus = ReturnCompassStatus()
            restoreReturnCompassSheet = false
            returnCompassSheet?.dismiss()
            lastStatusArrived = false
            lastStatusArrivedAtStart = false
            lastStatusElapsedMillis = null
            updateGpsIndicator(0.0)
            renderGuideStatus()
        }
        lastServiceState = state
        if (state != NavigationPreferences.STATE_RUNNING) {
            lastRouteProgressState = null
            lastOnRouteProgressState = null
            lastStatusArrived = false
            lastStatusArrivedAtStart = false
            lastStatusElapsedMillis = null
            lastStatusReturnAvailable = false
            lastReturnCompassStatus = ReturnCompassStatus()
            restoreReturnCompassSheet = false
            returnCompassSheet?.dismiss()
            lastSpokenText = null
            renderLastSpokenText()
            renderGuideStatus()
            finish()
        }
        updateRouteHeader()
        updateToneButton()
    }

    private fun renderGuideStatus() {
        if (!::statusCard.isInitialized) return
        val values = GuideStatusValues(
            ribbon = lastRibbonState,
            waiting = lastStatusWaiting,
            startupPending = if (lastStatusBroadcastReceived) lastStatusStartupPending else true,
            waitingDistanceMeters = lastWaitingDistanceMeters,
            enteredRoute = if (lastStatusBroadcastReceived) lastStatusEnteredRoute else true,
            approachDistanceMeters = lastApproachDistanceMeters,
            approachBearingDegrees = lastApproachBearingDegrees,
            returnAvailable = lastStatusReturnAvailable,
            arrived = lastStatusArrived,
            arrivedAtStart = lastStatusArrivedAtStart,
            elapsedMillis = lastStatusElapsedMillis,
            walkedMeters = lastRouteProgressState?.let(::walkedMeters),
            routeName = NavigationPreferences.activeRouteName(this),
        )
        val presentation = GuideStatusText.present(values)
        renderStatusCard(presentation)
        renderProgress(presentation)
        renderRibbon(presentation)
        val arrived = presentation.kind == GuideStatusKind.ARRIVED
        standardControls.visibility = View.VISIBLE
        arrivalEndButton.visibility = View.VISIBLE
        if (endButtonArrived != arrived) {
            configureArrivalEndButton(arrived)
        }
        updateRouteHeader()
    }

    private fun configureArrivalEndButton(arrived: Boolean) {
        cancelEndHold()
        endButtonArrived = arrived
        endHoldBackground = null
        arrivalEndButton.setOnTouchListener(null)
        if (arrived) {
            arrivalEndButton.text = getString(R.string.guidance_end)
            UiKit.styleButton(arrivalEndButton, UiKit.ButtonStyle.PRIMARY, UiMetrics.ButtonSize.LARGE)
            arrivalEndButton.setOnClickListener { sendServiceAction(TrailForegroundService.ACTION_END_GUIDANCE) }
            arrivalEndButton.contentDescription = getString(R.string.guidance_end)
            ViewCompat.replaceAccessibilityAction(
                arrivalEndButton,
                AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
                null,
                null,
            )
        } else {
            arrivalEndButton.text = twoLineLabel(
                getString(R.string.guidance_end),
                getString(R.string.guide_end_long_press),
                titleSp = 16f,
                hintSp = 13f,
                baseSp = 16f,
                hintColor = R.color.tn_text_sub,
            )
            UiKit.styleButton(arrivalEndButton, UiKit.ButtonStyle.GRAY, UiMetrics.ButtonSize.LARGE)
            arrivalEndButton.setOnClickListener { }
            val baseBackground = arrivalEndButton.background.mutate()
            endHoldBackground = HoldToConfirmBackgroundDrawable(
                base = baseBackground,
                fillColor = ContextCompat.getColor(this, R.color.tn_primary_tint),
                cornerRadiusPx = dp(UiMetrics.RADIUS_BUTTON_LARGE_DP).toFloat(),
            ).also { arrivalEndButton.background = it }
            arrivalEndButton.setOnTouchListener(::onEndButtonTouch)
            arrivalEndButton.contentDescription = getString(R.string.guide_end_long_press_accessibility)
            ViewCompat.replaceAccessibilityAction(
                arrivalEndButton,
                AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
                getString(R.string.guide_end_long_press_accessibility),
                AccessibilityViewCommand { _, _ ->
                    sendServiceAction(TrailForegroundService.ACTION_END_GUIDANCE)
                    true
                },
            )
        }
    }

    private fun onEndButtonTouch(view: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                endHoldState.begin(SystemClock.uptimeMillis())
                view.isPressed = true
                endHoldBackground?.setProgress(0f)
                scheduleEndHoldTick()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isInside(view, event.x, event.y)) cancelEndHold()
            }
            MotionEvent.ACTION_UP -> {
                if (!isInside(view, event.x, event.y)) {
                    cancelEndHold()
                } else if (endHoldState.isCompleted) {
                    view.isPressed = false
                    clearEndHoldTick()
                } else {
                    val frame = endHoldState.advance(SystemClock.uptimeMillis())
                    endHoldBackground?.setProgress(frame.progress)
                    if (frame.completedNow) {
                        completeEndHold()
                    } else {
                        cancelEndHold()
                    }
                    view.isPressed = false
                }
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_OUTSIDE, MotionEvent.ACTION_POINTER_DOWN -> cancelEndHold()
        }
        return true
    }

    private fun isInside(view: View, x: Float, y: Float): Boolean =
        x >= 0f && x <= view.width && y >= 0f && y <= view.height

    private fun scheduleEndHoldTick() {
        if (endHoldTick != null) return
        val tick = object : Runnable {
            override fun run() {
                endHoldTick = null
                val frame = endHoldState.advance(SystemClock.uptimeMillis())
                endHoldBackground?.setProgress(frame.progress)
                if (frame.completedNow) {
                    completeEndHold()
                } else if (endHoldState.isActive) {
                    endHoldTick = this
                    endHoldHandler.postDelayed(this, END_HOLD_FRAME_MILLIS)
                }
            }
        }
        endHoldTick = tick
        endHoldHandler.postDelayed(tick, END_HOLD_FRAME_MILLIS)
    }

    private fun completeEndHold() {
        clearEndHoldTick()
        arrivalEndButton.isPressed = false
        sendServiceAction(TrailForegroundService.ACTION_END_GUIDANCE)
    }

    private fun cancelEndHold() {
        clearEndHoldTick()
        endHoldState.cancel()
        endHoldBackground?.setProgress(0f)
        if (::arrivalEndButton.isInitialized) arrivalEndButton.isPressed = false
    }

    private fun clearEndHoldTick() {
        endHoldTick?.let(endHoldHandler::removeCallbacks)
        endHoldTick = null
    }

    private fun renderStatusCard(presentation: GuideStatusPresentation) {
        statusCard.removeAllViews()
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val badgeColor = when (presentation.kind) {
            GuideStatusKind.ON_ROUTE, GuideStatusKind.ARRIVED -> R.color.tn_on_route
            GuideStatusKind.OFF_ROUTE -> R.color.tn_warn
            GuideStatusKind.APPROACHING, GuideStatusKind.DIRECTION_CONFIRMING -> R.color.tn_text_sub
        }
        val badgeText = when (presentation.kind) {
            GuideStatusKind.ON_ROUTE -> R.string.guide_status_on_route
            GuideStatusKind.OFF_ROUTE -> R.string.ribbon_off_route
            GuideStatusKind.APPROACHING -> R.string.guide_status_approaching
            GuideStatusKind.DIRECTION_CONFIRMING -> R.string.guide_status_direction_confirming
            GuideStatusKind.ARRIVED -> R.string.guide_badge_arrived
        }
        val badgeIcon = when (presentation.kind) {
            GuideStatusKind.ON_ROUTE, GuideStatusKind.ARRIVED -> R.drawable.ic_check
            GuideStatusKind.OFF_ROUTE -> R.drawable.ic_priority_high
            GuideStatusKind.APPROACHING, GuideStatusKind.DIRECTION_CONFIRMING -> null
        }
        val badge = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(14), 0, dp(14), 0)
            background = roundedBackground(badgeColor, UiMetrics.CHIP_HEIGHT_DP / 2f)
            minimumHeight = dp(36)
            badgeIcon?.let { icon ->
                addView(iconView(icon, R.color.tn_surface, 18), LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                    marginEnd = dp(6)
                })
            }
            addView(TextView(this@GuideActivity).apply {
                text = getString(badgeText)
                UiKit.applyText(this, UiKit.TextRole.BODY, R.color.tn_surface)
                textSize = 16f
                typeface = android.graphics.Typeface.create(typeface, Typeface.BOLD)
            })
        }
        badge.minimumHeight = dp(36)
        heading.minimumHeight = dp(36)
        heading.addView(badge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        presentation.directionLabel?.let { label ->
            heading.addView(TextView(this).apply {
                text = label
                UiKit.applyText(this, UiKit.TextRole.BODY, R.color.tn_surface)
                textSize = 16f
                typeface = android.graphics.Typeface.create(typeface, Typeface.BOLD)
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                textAlignment = View.TEXT_ALIGNMENT_VIEW_END
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(8)
            })
        }
        statusCard.addView(heading, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        statusCard.addView(createStatusMiddle(presentation).apply { minimumHeight = dp(72) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })
        statusCard.addView(View(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@GuideActivity, R.color.tn_card_dark_divider))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
            topMargin = dp(12)
            bottomMargin = dp(12)
        })
        statusCard.addView(createStatusFooter(presentation).apply { minimumHeight = dp(72) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun createStatusMiddle(presentation: GuideStatusPresentation): View {
        return when (presentation.kind) {
            GuideStatusKind.APPROACHING -> LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                addView(textView(getString(R.string.guide_approach_distance_label), UiKit.TextRole.DESCRIPTION, R.color.tn_card_dark_sub))
                addView(textView(resolveGuideText(presentation.approachDistance!!), UiKit.TextRole.KEY_NUMBER, R.color.tn_surface).apply {
                    textSize = 32f
                    maxLines = 1
                    typeface = android.graphics.Typeface.create(typeface, Typeface.BOLD)
                })
            }
            GuideStatusKind.ON_ROUTE -> {
                val value = presentation.nextTurnValue
                val side = presentation.nextTurnSide
                if (value == null || side == null) {
                    return textView(resolveGuideText(presentation.nextTurnMissing!!), UiKit.TextRole.BODY, R.color.tn_card_dark_sub).apply {
                        textSize = 16f
                        typeface = android.graphics.Typeface.create(typeface, Typeface.BOLD)
                        gravity = Gravity.CENTER_VERTICAL
                    }
                }
                LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    val arrow = FrameLayout(this@GuideActivity).apply {
                        background = roundedBackground(R.color.tn_card_dark_icon, 18f)
                        addView(
                            iconView(
                                if (side == RibbonTurnSide.LEFT) R.drawable.ic_turn_left else R.drawable.ic_turn_right,
                                R.color.tn_surface,
                                44,
                            ),
                            FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER),
                        )
                    }
                    addView(arrow, LinearLayout.LayoutParams(dp(64), dp(64)))
                    addView(LinearLayout(this@GuideActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_VERTICAL
                        addView(textView(getString(R.string.guide_next_turn_label), UiKit.TextRole.DESCRIPTION, R.color.tn_card_dark_sub))
                        addView(textView(resolveGuideText(value), UiKit.TextRole.KEY_NUMBER, R.color.tn_surface).apply {
                            maxLines = 1
                            typeface = android.graphics.Typeface.create(typeface, Typeface.BOLD)
                        }, marginParams(top = 2))
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
                }
            }
            GuideStatusKind.OFF_ROUTE -> LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                addView(textView(getString(R.string.guide_off_route_label), UiKit.TextRole.BODY, R.color.tn_card_dark_sub))
                presentation.offRouteValue?.let { value ->
                    addView(textView(resolveGuideText(value), UiKit.TextRole.KEY_NUMBER, R.color.tn_surface).apply {
                        maxLines = 1
                        typeface = android.graphics.Typeface.create(typeface, Typeface.BOLD)
                    }, marginParams(top = 2))
                }
            }
            GuideStatusKind.DIRECTION_CONFIRMING -> textView(
                resolveGuideText(requireNotNull(presentation.auxiliary)),
                UiKit.TextRole.BODY,
                R.color.tn_surface,
            ).apply {
                    textSize = 22f
                    maxLines = 2
                    typeface = android.graphics.Typeface.create(typeface, Typeface.BOLD)
                    gravity = Gravity.CENTER_VERTICAL
            }
            GuideStatusKind.ARRIVED -> LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                val routeName = presentation.arrivedRouteName.orEmpty()
                addView(textView(routeName, UiKit.TextRole.DESCRIPTION, R.color.tn_card_dark_sub).apply { maxLines = 1 })
                addView(textView(
                    getString(if (presentation.arrivedAtStart) R.string.guide_arrived_at_start else R.string.guide_arrived),
                    UiKit.TextRole.KEY_NUMBER,
                    R.color.tn_surface,
                ).apply { maxLines = 1; typeface = android.graphics.Typeface.create(typeface, Typeface.BOLD) })
            }
        }
    }

    private fun createStatusFooter(presentation: GuideStatusPresentation): View {
        if (presentation.kind == GuideStatusKind.OFF_ROUTE) {
            return if (lastStatusReturnAvailable) createReturnButton() else View(this)
        }
        val left = when (presentation.kind) {
            GuideStatusKind.ON_ROUTE -> {
                val subject = presentation.remainingSubject
                val distance = presentation.remainingDistance
                if (subject == null || distance == null) null else getString(subject.resourceId, *subject.arguments.map { arg ->
                    if (arg is GuideText) resolveGuideText(arg) else arg
                }.toTypedArray()) to resolveGuideText(distance)
            }
            GuideStatusKind.APPROACHING -> getString(R.string.guide_approach_direction_label) to
                resolveGuideText(presentation.approachDirection!!)
            GuideStatusKind.DIRECTION_CONFIRMING -> getString(R.string.guide_confirming_destination_label) to
                resolveGuideText(presentation.remainingDistance!!)
            GuideStatusKind.ARRIVED -> getString(R.string.guide_arrived_walked_label) to
                (presentation.arrivedWalked?.let(::resolveGuideText) ?: getString(R.string.guide_value_unavailable))
            else -> null
        }
        val right = when (presentation.kind) {
            GuideStatusKind.ON_ROUTE -> getString(R.string.guide_remaining_eta_label) to
                (presentation.remainingEta?.let(::resolveGuideText) ?: "")
            GuideStatusKind.DIRECTION_CONFIRMING -> getString(R.string.guide_remaining_eta_label) to
                resolveGuideText(presentation.remainingEta!!)
            GuideStatusKind.ARRIVED -> getString(R.string.guide_arrived_elapsed_label) to
                (presentation.arrivedElapsed?.let(::resolveGuideText) ?: getString(R.string.guide_value_unavailable))
            else -> null
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            left?.let { pair ->
                addView(
                    statusFooterColumn(pair.first, pair.second, Gravity.START),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f),
                )
            }
            right?.let { pair ->
                addView(
                    statusFooterColumn(pair.first, pair.second, Gravity.END),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f),
                )
            }
        }
    }

    private fun statusFooterColumn(label: String, value: String, gravity: Int): LinearLayout {
        val alignment = gravity or Gravity.CENTER_VERTICAL
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            this.gravity = alignment
            addView(TextView(this@GuideActivity).apply {
                text = label
                UiKit.applyText(this, UiKit.TextRole.DESCRIPTION, R.color.tn_card_dark_sub)
                this.gravity = alignment
            })
            addView(TextView(this@GuideActivity).apply {
                text = value
                UiKit.applyText(this, UiKit.TextRole.KEY_NUMBER, R.color.tn_surface)
                textSize = 30f
                maxLines = 1
                typeface = android.graphics.Typeface.create(typeface, Typeface.BOLD)
                this.gravity = gravity
                textAlignment = if (gravity == Gravity.END) View.TEXT_ALIGNMENT_VIEW_END else View.TEXT_ALIGNMENT_VIEW_START
            }, marginParams(top = 2))
        }
    }

    private fun renderProgress(presentation: GuideStatusPresentation) {
        val current = lastRouteProgressState
        val offRoute = presentation.kind == GuideStatusKind.OFF_ROUTE
        val arrived = presentation.kind == GuideStatusKind.ARRIVED
        val waitingForEntry = presentation.kind == GuideStatusKind.APPROACHING
        val confirmingDirection = presentation.kind == GuideStatusKind.DIRECTION_CONFIRMING
        val display = GuideCardLayout.progressDisplay(
            current = current,
            lastOnRoute = lastOnRouteProgressState,
            offRoute = offRoute,
            waitingForEntry = waitingForEntry,
            confirmingDirection = confirmingDirection,
            arrived = arrived,
        )
        progressWalkedLine.text = if (!display.showWalked) {
            getString(R.string.guide_progress_percent, display.percent)
        } else {
            getString(
                R.string.guide_progress_walked,
                resolveGuideText(GuideStatusText.formatDistance(display.walkedMeters)),
                display.percent,
            )
        }
        val hint = when (display.hint) {
            ProgressHint.PRE_ENTRY -> getString(R.string.guide_progress_preentry_hint)
            ProgressHint.DIRECTION -> getString(R.string.guide_progress_direction_hint)
            else -> null
        }
        routeProgressBar.updateGuideState(
            value = display.progress,
            displayedMeters = display.displayedMeters,
            traversed = display.traversed,
            markerMeters = display.markerMeters,
            markerColor = display.markerColor,
            phaseHint = hint,
            emptyTrack = display.emptyTrack,
            hideEndpointLabels = display.hideEndpointLabels,
            displayedPercent = display.percent,
        )
    }

    private fun renderRibbon(presentation: GuideStatusPresentation) {
        when (presentation.kind) {
            GuideStatusKind.APPROACHING -> {
                routeRibbon.updateApproaching()
                ribbonLegend.text = ""
            }
            GuideStatusKind.DIRECTION_CONFIRMING -> {
                routeRibbon.updatePreparation(lastPreparationStage)
                ribbonLegend.text = ""
            }
            GuideStatusKind.ARRIVED -> {
                routeRibbon.updateArrived()
                ribbonLegend.text = getString(R.string.guide_ribbon_arrived_legend)
            }
            GuideStatusKind.OFF_ROUTE, GuideStatusKind.ON_ROUTE -> {
                lastRibbonState?.let(routeRibbon::update)
                val legend = lastRibbonState?.let(::ribbonLegendFor)
                ribbonLegend.text = when (legend) {
                    RibbonLegend.ON_ROUTE -> getString(R.string.ribbon_legend_on_route)
                    RibbonLegend.OFF_ROUTE_BAND_RIGHT -> getString(R.string.ribbon_legend_off_band_right)
                    RibbonLegend.OFF_ROUTE_BAND_LEFT -> getString(R.string.ribbon_legend_off_band_left)
                    null -> ""
                }
            }
        }
    }

    private fun adjustLastSpokenCardForViewport() {
        if (!::contentScroll.isInitialized || !::lastSpokenPanel.isInitialized || contentScroll.childCount == 0) return
        val viewportPx = contentScroll.height
        if (viewportPx <= 0) return
        val scaledDensity = resources.displayMetrics.scaledDensity
        val measureKey = "$viewportPx:$scaledDensity"
        if (measureKey == lastSpokenMeasureKey) return
        lastSpokenMeasureKey = measureKey
        val childHeight = contentScroll.getChildAt(0).height
        val currentHeight = lastSpokenPanel.height.takeIf { it > 0 } ?: dp(GuideCardLayout.LAST_SPOKEN_HEIGHT_DP)
        val atThreeLines = childHeight + dp(GuideCardLayout.LAST_SPOKEN_HEIGHT_DP) - currentHeight
        val linePx = (22f * scaledDensity).roundToInt()
        val lines = GuideCardLayout.lastSpokenLinesFor(viewportPx, atThreeLines, linePx)
        lastSpokenLine.maxLines = lines
        val heightDp = when (lines) {
            3 -> GuideCardLayout.LAST_SPOKEN_HEIGHT_DP
            2 -> 86
            else -> 64
        }
        lastSpokenPanel.minimumHeight = dp(heightDp)
        lastSpokenPanel.layoutParams = lastSpokenPanel.layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }
        lastSpokenPanel.requestLayout()
    }

    private fun createProgressSection(): LinearLayout {
        val mapDescription = getString(R.string.main_view_map)
        progressWalkedLine = TextView(this).apply {
            UiKit.applyText(this, UiKit.TextRole.BODY, R.color.tn_primary_dark)
            textSize = 16f
            typeface = android.graphics.Typeface.create(typeface, Typeface.BOLD)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            maxLines = 1
        }
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(this@GuideActivity).apply {
                text = getString(R.string.guide_progress_title)
                UiKit.applyText(this, UiKit.TextRole.BODY, R.color.tn_text_sub)
                textSize = 16f
                typeface = android.graphics.Typeface.create(typeface, Typeface.BOLD)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(progressWalkedLine)
            addView(
                iconView(R.drawable.ic_map, R.color.tn_primary_dark, 22).apply {
                    contentDescription = mapDescription
                },
                LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(6) },
            )
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(10))
            minimumHeight = dp(GuideCardLayout.PROGRESS_CARD_HEIGHT_DP)
            background = UiKit.cardBackground(this@GuideActivity, selected = false)
            contentDescription = mapDescription
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val selectedUri = RouteCatalog.lastSelectedUri(this@GuideActivity)
                val route = RouteCatalog.load(this@GuideActivity).firstOrNull { it.uri == selectedUri }
                val result = route?.let { openRouteInMapApp(this@GuideActivity, it) }
                    ?: MapOpenResult.FILE_UNREADABLE
                when (result) {
                    MapOpenResult.OPENED -> Unit
                    MapOpenResult.FILE_UNREADABLE -> android.widget.Toast.makeText(
                        this@GuideActivity,
                        getString(R.string.saved_route_permission_missing),
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                    MapOpenResult.NO_APP -> android.widget.Toast.makeText(
                        this@GuideActivity,
                        getString(R.string.map_app_unavailable),
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            addView(heading)
            addView(routeProgressBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4)
            })
        }
    }

    private fun createReturnButton(): Button = Button(this).apply {
        UiKit.styleButton(this, UiKit.ButtonStyle.WARN, UiMetrics.ButtonSize.REGULAR)
        text = twoLineLabel(
            title = getString(R.string.guide_return_button),
            hint = getString(R.string.guide_return_button_hint),
            titleSp = 16f,
            hintSp = 12f,
            baseSp = 16f,
            hintColor = R.color.tn_surface,
        )
        textSize = 16f
        maxLines = 2
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(2), dp(12), dp(2))
        compoundDrawablePadding = dp(8)
        setCompoundDrawablesRelative(iconDrawable(R.drawable.ic_undo, R.color.tn_surface, 20), null, null, null)
        contentDescription = getString(R.string.guide_return_button_accessibility)
        minimumHeight = dp(72)
        setOnClickListener {
            sendServiceAction(TrailForegroundService.ACTION_RETURN_GUIDANCE)
            openReturnCompassSheet()
        }
    }

    private fun openReturnCompassSheet() {
        if (returnCompassSheet != null || !lastReturnCompassStatus.canOpen) return
        restoreReturnCompassSheet = false
        returnCompassSheet = ReturnCompassSheet(
            activity = this,
            initialStatus = lastReturnCompassStatus,
            onDismissed = { returnCompassSheet = null },
        ).also(ReturnCompassSheet::show)
    }

    private fun createLastSpokenPanel(): LinearLayout {
        lastSpokenLine = TextView(this).apply {
            UiKit.applyText(this, UiKit.TextRole.BODY, R.color.tn_text)
            textSize = 15f
            setLineSpacing(dp(4).toFloat(), 1f)
            maxLines = GuideCardLayout.LAST_SPOKEN_MAX_LINES
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            minimumHeight = dp(GuideCardLayout.LAST_SPOKEN_HEIGHT_DP)
            background = UiKit.cardBackground(this@GuideActivity, selected = false)
            val titleRow = LinearLayout(this@GuideActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(iconView(R.drawable.ic_volume_up, R.color.tn_text_sub, 16), LinearLayout.LayoutParams(dp(16), dp(16)).apply {
                    marginEnd = dp(6)
                })
                addView(TextView(this@GuideActivity).apply {
                    text = getString(R.string.guide_last_spoken_title)
                    UiKit.applyText(this, UiKit.TextRole.DESCRIPTION, R.color.tn_text_sub)
                    textSize = 13f
                    typeface = android.graphics.Typeface.create(typeface, Typeface.BOLD)
                })
            }
            addView(titleRow)
            addView(lastSpokenLine, marginParams(top = 4))
            lastSpokenLine.text = getString(R.string.guide_last_spoken_empty)
        }
    }

    private fun createStandardControls(): LinearLayout {
        val onDemandButton = Button(this).apply {
            UiKit.styleButton(this, UiKit.ButtonStyle.OUTLINE, UiMetrics.ButtonSize.REGULAR)
            setIconAndLabel(
                label = getString(R.string.guide_on_demand_short),
                drawableRes = R.drawable.ic_volume_up,
                tintRes = R.color.tn_primary,
            )
            maxLines = 1
            setHorizontallyScrolling(false)
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(4), dp(4), dp(4))
            setOnClickListener { sendServiceAction(TrailForegroundService.ACTION_ON_DEMAND_NOW) }
        }
        toneButton = Button(this).apply {
            UiKit.styleButton(this, UiKit.ButtonStyle.NEUTRAL_OUTLINE, UiMetrics.ButtonSize.REGULAR)
            maxLines = 1
            setHorizontallyScrolling(false)
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(4), dp(4), dp(4))
            setOnClickListener { showToneSheet() }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(GuideCardLayout.CONTROL_ROW_MIN_HEIGHT_DP)
            addView(onDemandButton, buttonParams(end = GuideCardLayout.CONTROL_ROW_GAP_DP))
            addView(toneButton, buttonParams(start = GuideCardLayout.CONTROL_ROW_GAP_DP))
        }
    }

    private fun textView(text: String, role: UiKit.TextRole, colorRes: Int): TextView = TextView(this).apply {
        this.text = text
        UiKit.applyText(this, role, colorRes)
    }

    private fun iconView(drawableRes: Int, tintRes: Int, sizeDp: Int): ImageView = ImageView(this).apply {
        setImageResource(drawableRes)
        ImageViewCompat.setImageTintList(
            this,
            android.content.res.ColorStateList.valueOf(ContextCompat.getColor(this@GuideActivity, tintRes)),
        )
        scaleType = ImageView.ScaleType.FIT_CENTER
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    private fun iconDrawable(drawableRes: Int, tintRes: Int, sizeDp: Int): android.graphics.drawable.Drawable? =
        ContextCompat.getDrawable(this, drawableRes)?.mutate()?.also { drawable ->
            DrawableCompat.setTint(drawable, ContextCompat.getColor(this, tintRes))
            drawable.setBounds(0, 0, dp(sizeDp), dp(sizeDp))
        }

    private fun Button.setIconAndLabel(label: String, drawableRes: Int, tintRes: Int) {
        val icon = iconDrawable(drawableRes, tintRes, CONTROL_BUTTON_ICON_DP)
        val textLabel = controlButtonLabel(label)
        val displayedLabel = if (icon == null) textLabel else SpannableString("\uFFFC$textLabel").apply {
            setSpan(LeadingIconSpan(icon, dp(CONTROL_BUTTON_ICON_GAP_DP)), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        text = displayedLabel
        contentDescription = textLabel
        maxLines = 1
        setHorizontallyScrolling(false)
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            this,
            CONTROL_BUTTON_MIN_TEXT_SP,
            UiMetrics.ButtonSize.REGULAR.textSp,
            1,
            android.util.TypedValue.COMPLEX_UNIT_SP,
        )
    }

    private fun twoLineLabel(title: String, hint: String, titleSp: Float, hintSp: Float, baseSp: Float, hintColor: Int): SpannableString {
        val value = "$title\n$hint"
        return SpannableString(value).apply {
            setSpan(StyleSpan(Typeface.BOLD), 0, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(RelativeSizeSpan(titleSp / baseSp), 0, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val hintStart = title.length + 1
            setSpan(RelativeSizeSpan(hintSp / baseSp), hintStart, value.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(
                ForegroundColorSpan(ContextCompat.getColor(this@GuideActivity, hintColor)),
                hintStart,
                value.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
    }

    private fun roundedBackground(colorRes: Int, radiusDp: Float): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(ContextCompat.getColor(this@GuideActivity, colorRes))
            cornerRadius = dp(radiusDp.roundToInt()).toFloat()
        }

    private fun routeProgressStateFromIntent(intent: Intent): RouteProgressState? {
        if (!intent.getBooleanExtra(TrailForegroundService.EXTRA_PROGRESS_VALID, false)) return null
        val total = intent.getDoubleExtra(TrailForegroundService.EXTRA_PROGRESS_TOTAL_METERS, Double.NaN)
        val progress = intent.getDoubleExtra(TrailForegroundService.EXTRA_PROGRESS_METERS, Double.NaN)
        val start = intent.getDoubleExtra(TrailForegroundService.EXTRA_PROGRESS_START_METERS, Double.NaN)
        val turnaround = intent.getDoubleExtra(TrailForegroundService.EXTRA_PROGRESS_TURNAROUND_METERS, -1.0)
            .takeIf { it >= 0.0 && it.isFinite() }
        val positions = intent.getDoubleArrayExtra(TrailForegroundService.EXTRA_PROGRESS_MARK_METERS) ?: return null
        val names = intent.getStringArrayExtra(TrailForegroundService.EXTRA_PROGRESS_MARK_NAMES) ?: return null
        if (!total.isFinite() || total <= 0.0 || !progress.isFinite() || !start.isFinite() || positions.size != names.size) {
            return null
        }
        val marks = positions.indices.map { index ->
            ProgressMark(positions[index], names[index])
        }
        val traversedStarts = intent.getDoubleArrayExtra(TrailForegroundService.EXTRA_PROGRESS_TRAVERSED_START_METERS)
        val traversedEnds = intent.getDoubleArrayExtra(TrailForegroundService.EXTRA_PROGRESS_TRAVERSED_END_METERS)
        val traversed = if (traversedStarts != null && traversedEnds != null && traversedStarts.size == traversedEnds.size) {
            traversedStarts.indices.map { index -> TraversedInterval(traversedStarts[index], traversedEnds[index]) }
        } else {
            listOf(TraversedInterval(start, progress))
        }
        return RouteProgressState(total, progress, start, turnaround, marks, traversed)
    }
    private fun renderLastSpokenText() {
        if (!::lastSpokenPanel.isInitialized) return
        lastSpokenLine.text = lastSpokenText?.takeIf(String::isNotBlank)
            ?: getString(R.string.guide_last_spoken_empty)
    }

    private fun setVisibleText(view: TextView, text: String?) {
        view.text = text.orEmpty()
        view.visibility = if (text == null) View.GONE else View.VISIBLE
    }

    private fun updateRouteHeader() {
        if (!::routeHeader.isInitialized) return
        val isRoundTrip = NavigationPreferences.roundTripEnabled(this) && lastRibbonState?.closedRoute != true
        val shape = if (isRoundTrip) R.string.guide_route_shape_round_trip else R.string.guide_route_shape_one_way
        val routeName = NavigationPreferences.activeRouteName(this)?.trim()?.takeIf { it.isNotEmpty() }
        routeHeader.text = if (routeName == null) getString(shape) else getString(R.string.guide_route_name_shape, routeName, getString(shape))
    }

    private fun updateToneButton() {
        if (!::toneButton.isInitialized) return
        val interval = NavigationPreferences.voice(this).intervalSeconds
        toneButton.setIconAndLabel(
            label = resolveGuideText(GuideStatusText.toneSelection(interval).buttonLabel),
            drawableRes = if (interval > 0L) R.drawable.ic_notifications else R.drawable.ic_notifications_off,
            tintRes = R.color.tn_text,
        )
    }

    private fun showToneSheet() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(20))
        }
        content.addView(UiKit.sheetHandle(this))
        content.addView(TextView(this).apply {
            text = getString(R.string.guide_tone_sheet_title)
            UiKit.applyText(this, UiKit.TextRole.SHEET_TITLE)
        })
        content.addView(TextView(this).apply {
            text = getString(R.string.guide_tone_sheet_description)
            UiKit.applyText(this, UiKit.TextRole.DESCRIPTION, R.color.tn_text_sub)
        })
        (content.getChildAt(content.childCount - 1).layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(12)
        val currentSeconds = NavigationPreferences.voice(this).intervalSeconds
        lateinit var dialog: AlertDialog
        VoiceSelectionUi.INTERVAL_CHOICES.forEachIndexed { index, (seconds, labelResource) ->
            val selected = VoiceSelectionUi.intervalSelected(currentSeconds, seconds)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(56)
                setPadding(dp(20), 0, dp(20), 0)
                background = UiKit.cardBackground(this@GuideActivity, selected)
                isClickable = true
                isFocusable = true
                val label = getString(labelResource)
                contentDescription = if (selected) getString(R.string.item_selected, label) else label
                addView(TextView(this@GuideActivity).apply {
                    text = label
                    maxLines = 2
                    UiKit.applyText(
                        this,
                        UiKit.TextRole.LIST_NAME,
                        if (selected) R.color.tn_primary_dark else R.color.tn_text,
                    )
                    setTypeface(typeface, if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(ImageView(this@GuideActivity).apply {
                    setImageResource(R.drawable.ic_check)
                    imageTintList = ContextCompat.getColorStateList(this@GuideActivity, R.color.tn_primary)
                    visibility = if (selected) View.VISIBLE else View.GONE
                    layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
                })
                setOnClickListener {
                    val selection = GuideStatusText.toneSelection(seconds)
                    NavigationPreferences.saveVoice(
                        this@GuideActivity,
                        selection.enabled,
                        selection.intervalSeconds,
                        selection.mode,
                    )
                    updateToneButton()
                    sendServiceAction(TrailForegroundService.ACTION_UPDATE_ON_ROUTE_VOICE)
                    dialog.dismiss()
                }
            }
            content.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                if (index < VoiceSelectionUi.INTERVAL_CHOICES.lastIndex) bottomMargin = dp(8)
            })
        }
        val scroll = ScrollView(this).apply { addView(content) }
        dialog = AlertDialog.Builder(this).setView(scroll).create()
        UiKit.showBottomSheet(dialog)
        dialog.setCanceledOnTouchOutside(true)
    }

    private fun updateGpsIndicator(accuracyMeters: Double) {
        if (!accuracyMeters.isFinite() || accuracyMeters <= 0.0) {
            gpsIndicator.text = getString(R.string.gps_waiting)
            setGpsIndicatorColor(R.color.tn_text_sub)
            return
        }
        val rounded = "%.0f".format(accuracyMeters)
        val quality = when {
            accuracyMeters <= 10.0 -> getString(R.string.gps_quality_good)
            accuracyMeters <= 30.0 -> getString(R.string.gps_quality_normal)
            else -> getString(R.string.gps_quality_weak)
        }
        gpsIndicator.text = getString(R.string.gps_accuracy_value, quality, rounded)
        setGpsIndicatorColor(if (accuracyMeters > 30.0) R.color.tn_warn else R.color.tn_primary)
    }

    private fun setGpsIndicatorColor(colorRes: Int) {
        val color = ContextCompat.getColor(this, colorRes)
        gpsIndicator.setTextColor(color)
        gpsIndicatorDot.background = roundedBackground(colorRes, 5f)
    }

    private fun resolveGuideText(text: GuideText): String = getString(
        text.resourceId,
        *text.arguments.map { argument ->
            if (argument is GuideText) resolveGuideText(argument) else argument
        }.toTypedArray(),
    )

    private fun statusTextView(
        role: UiKit.TextRole,
        colorRes: Int = R.color.tn_surface,
    ) = TextView(this).apply {
        UiKit.applyText(this, role, colorRes)
    }

    private fun sendServiceAction(action: String) {
        startService(
            Intent(this, TrailForegroundService::class.java)
                .setAction(action)
                .putExtra(TrailForegroundService.EXTRA_ACTION_SOURCE, "ui"),
        )
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun marginParams(top: Int = 0, bottom: Int = 0) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply {
        topMargin = dp(top)
        bottomMargin = dp(bottom)
    }

    private fun buttonParams(start: Int = 0, end: Int = 0) = LinearLayout.LayoutParams(
        0,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        1f,
    ).apply {
        marginStart = dp(start)
        marginEnd = dp(end)
    }

    companion object {
        const val EXTRA_START_WITH_PREPARING = "guide_start_with_preparing"
        private const val STATE_RETURN_COMPASS_SHEET_OPEN = "return_compass_sheet_open"
        private const val CONTROL_BUTTON_ICON_DP = 24
        private const val CONTROL_BUTTON_ICON_GAP_DP = 6
        private const val CONTROL_BUTTON_MIN_TEXT_SP = 12
        private const val END_HOLD_FRAME_MILLIS = 16L
    }
}

private class LeadingIconSpan(
    private val drawable: Drawable,
    private val gapPx: Int,
) : ReplacementSpan() {
    override fun getSize(
        paint: Paint,
        text: CharSequence,
        start: Int,
        end: Int,
        fontMetricsInt: Paint.FontMetricsInt?,
    ): Int = drawable.bounds.width().coerceAtLeast(0) + gapPx

    override fun draw(
        canvas: Canvas,
        text: CharSequence,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint,
    ) {
        val fontMetrics = paint.fontMetricsInt
        val iconTop = y + (fontMetrics.ascent + fontMetrics.descent - drawable.bounds.height()) / 2
        val save = canvas.save()
        canvas.translate(x, iconTop.toFloat())
        drawable.draw(canvas)
        canvas.restoreToCount(save)
    }
}

internal fun controlButtonLabel(text: String): String = text
