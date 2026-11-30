package com.trailnav.app

import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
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
import androidx.core.widget.ImageViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.graphics.Typeface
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
    private lateinit var mapHeading: TextView
    private lateinit var lastSpokenPanel: LinearLayout
    private lateinit var lastSpokenLine: TextView
    private lateinit var returnButton: Button
    private lateinit var toneButton: Button
    private lateinit var standardControls: LinearLayout
    private lateinit var arrivalEndButton: Button
    private var lastServiceState: String? = null
    private var lastRibbonState: RouteRibbonState? = null
    private var lastRouteProgressState: RouteProgressState? = null
    private var lastStatusWaiting = false
    private var lastStatusStartupPending = true
    private var lastStatusBroadcastReceived = false
    private var lastWaitingDistanceMeters: Double? = null
    private var lastStatusReturnAvailable = false
    private var lastStatusArrived = false
    private var lastStatusArrivedAtStart = false
    private var lastStatusElapsedMillis: Long? = null
    private var lastSpokenText: String? = null

    private val serviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: Intent) {
            when (intent.action) {
                TrailForegroundService.ACTION_SERVICE_STATE_UPDATE -> applyServiceState(
                    intent.getStringExtra(TrailForegroundService.EXTRA_SERVICE_STATE)
                        ?: NavigationPreferences.STATE_IDLE,
                )
                TrailForegroundService.ACTION_ROUTE_PREPARATION_UPDATE -> routeRibbon.updatePreparation(
                    RoutePreparationStage.fromWire(
                        intent.getStringExtra(TrailForegroundService.EXTRA_ROUTE_PREPARATION_STAGE),
                    ),
                )
                TrailForegroundService.ACTION_GPS_SIGNAL_UPDATE -> updateGpsIndicator(
                    intent.getDoubleExtra(TrailForegroundService.EXTRA_GPS_ACCURACY_METERS, 0.0),
                )
                TrailForegroundService.ACTION_ROUTE_RIBBON_UPDATE -> {
                    val state = routeRibbonStateFromIntent(intent)
                    lastRibbonState = state
                    routeRibbon.update(state)
                    updateGpsIndicator(state.accuracyRadiusMeters)
                    renderGuideStatus()
                }
                TrailForegroundService.ACTION_GUIDE_PROGRESS_UPDATE -> {
                    lastRouteProgressState = routeProgressStateFromIntent(intent)
                    routeProgressBar.updateProgress(lastRouteProgressState)
                    progressWalkedLine.text = lastRouteProgressState?.let { resolveGuideText(progressWalkedText(it)) }.orEmpty()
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
                    lastStatusWaiting = waiting
                    lastStatusStartupPending = intent.getBooleanExtra(
                        TrailForegroundService.EXTRA_STATUS_STARTUP_PENDING,
                        false,
                    )
                    lastStatusReturnAvailable = intent.getBooleanExtra(
                        TrailForegroundService.EXTRA_STATUS_RETURN_AVAILABLE,
                        false,
                    )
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
            setPadding(dp(20), dp(20), dp(20), dp(20))
            background = roundedBackground(R.color.tn_card_dark, UiMetrics.RADIUS_STATUS_CARD_DP.toFloat())
        }
        routeProgressBar = RouteProgressBarView(this)
        progressSection = createProgressSection()
        mapHeading = TextView(this).apply {
            text = getString(R.string.guide_map_heading)
            UiKit.applyText(this, UiKit.TextRole.BODY, R.color.tn_text_sub2)
            typeface = android.graphics.Typeface.create(typeface, Typeface.BOLD)
        }
        routeRibbon = RouteRibbonView(this).apply {
            detailed = false
            minimumHeight = dp(110)
        }
        returnButton = createReturnButton()
        lastSpokenPanel = createLastSpokenPanel()
        standardControls = createStandardControls()
        arrivalEndButton = Button(this).apply {
            text = getString(R.string.guidance_end)
            UiKit.styleButton(this, UiKit.ButtonStyle.PRIMARY, UiMetrics.ButtonSize.LARGE)
            contentDescription = getString(R.string.guidance_end)
            setOnClickListener { sendServiceAction(TrailForegroundService.ACTION_END_GUIDANCE) }
            visibility = View.GONE
        }

        root.addView(headerRow, marginParams(bottom = 12))
        root.addView(statusCard, marginParams(bottom = 12))
        root.addView(progressSection, marginParams(bottom = 12))
        root.addView(mapHeading, marginParams(top = 2, bottom = 8))
        root.addView(routeRibbon, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(110)).apply {
            bottomMargin = dp(12)
        })
        root.addView(returnButton, marginParams(bottom = 12))
        root.addView(lastSpokenPanel, marginParams(bottom = 12))
        root.addView(View(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(standardControls, marginParams(top = 8))
        root.addView(arrivalEndButton, marginParams(top = 8))
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        setContentView(scroll)

        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val safeInsets = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(0, safeInsets.top, 0, safeInsets.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(scroll)
        if (intent.getBooleanExtra(EXTRA_START_WITH_PREPARING, false)) {
            routeRibbon.updatePreparation(RoutePreparationStage.PREPARING)
        }
        updateRouteHeader()
        updateToneButton()
        renderGuideStatus()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                moveTaskToBack(true)
            }
        })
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
        unregisterReceiver(serviceReceiver)
        super.onStop()
    }

    private fun applyServiceState(state: String) {
        if (shouldResetRibbon(lastServiceState, state)) {
            routeRibbon.reset()
            routeProgressBar.updateProgress(null)
            lastRibbonState = null
            lastRouteProgressState = null
            progressWalkedLine.text = ""
            lastStatusWaiting = false
            lastStatusStartupPending = true
            lastStatusBroadcastReceived = false
            lastWaitingDistanceMeters = null
            lastStatusReturnAvailable = false
            lastStatusArrived = false
            lastStatusArrivedAtStart = false
            lastStatusElapsedMillis = null
            updateGpsIndicator(0.0)
            renderGuideStatus()
        }
        lastServiceState = state
        if (state != NavigationPreferences.STATE_RUNNING) {
            routeProgressBar.updateProgress(null)
            lastRouteProgressState = null
            lastStatusArrived = false
            lastStatusArrivedAtStart = false
            lastStatusElapsedMillis = null
            lastStatusReturnAvailable = false
            lastSpokenText = null
            renderLastSpokenText()
            renderGuideStatus()
            finish()
        }
        updateRouteHeader()
        updateToneButton()
    }

    private fun renderGuideStatus() {
        val values = GuideStatusValues(
            ribbon = lastRibbonState,
            waiting = lastStatusWaiting,
            startupPending = if (lastStatusBroadcastReceived) lastStatusStartupPending else true,
            waitingDistanceMeters = lastWaitingDistanceMeters,
            returnAvailable = lastStatusReturnAvailable,
            arrived = lastStatusArrived,
            arrivedAtStart = lastStatusArrivedAtStart,
            elapsedMillis = lastStatusElapsedMillis,
        )
        val presentation = GuideStatusText.present(values)
        renderStatusCard(presentation)
        val arrived = presentation.kind == GuideStatusKind.ARRIVED
        val offRoute = presentation.kind == GuideStatusKind.OFF_ROUTE
        progressSection.visibility = if (!offRoute && lastRouteProgressState != null) View.VISIBLE else View.GONE
        mapHeading.visibility = if (arrived || offRoute) View.GONE else View.VISIBLE
        routeRibbon.visibility = if (arrived) View.GONE else View.VISIBLE
        returnButton.visibility = if (offRoute && lastStatusReturnAvailable) View.VISIBLE else View.GONE
        standardControls.visibility = if (arrived) View.GONE else View.VISIBLE
        arrivalEndButton.visibility = if (arrived) View.VISIBLE else View.GONE
        lastSpokenPanel.visibility = if (lastSpokenText == null) View.GONE else View.VISIBLE
        updateRouteHeader()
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
            GuideStatusKind.WAITING, GuideStatusKind.DIRECTION_CONFIRMING -> R.color.tn_text_sub
        }
        val badgeText = when (presentation.kind) {
            GuideStatusKind.ON_ROUTE -> R.string.guide_status_on_route
            GuideStatusKind.OFF_ROUTE -> R.string.ribbon_off_route
            GuideStatusKind.WAITING -> R.string.guide_status_waiting
            GuideStatusKind.DIRECTION_CONFIRMING -> R.string.guide_status_direction_confirming
            GuideStatusKind.ARRIVED -> R.string.guide_badge_arrived
        }
        val badgeIcon = when (presentation.kind) {
            GuideStatusKind.ON_ROUTE, GuideStatusKind.ARRIVED -> R.drawable.ic_check
            GuideStatusKind.OFF_ROUTE -> R.drawable.ic_priority_high
            GuideStatusKind.WAITING, GuideStatusKind.DIRECTION_CONFIRMING -> null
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
        heading.addView(badge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)))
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

        createStatusMiddle(presentation)?.let { middle ->
            statusCard.addView(middle, marginParams(top = 14))
        }

        val footer = createStatusFooter(presentation)
        if (footer != null) {
            val divider = View(this).apply {
                setBackgroundColor(ContextCompat.getColor(this@GuideActivity, R.color.tn_card_dark_divider))
            }
            statusCard.addView(divider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                topMargin = dp(14)
                bottomMargin = dp(14)
            })
            statusCard.addView(footer)
        }
    }

    private fun createStatusMiddle(presentation: GuideStatusPresentation): View? {
        return when (presentation.kind) {
            GuideStatusKind.ON_ROUTE -> {
                val value = presentation.nextTurnValue ?: return null
                val side = presentation.nextTurnSide ?: return null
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
                    addView(arrow, LinearLayout.LayoutParams(dp(88), dp(88)))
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
                addView(textView(getString(R.string.guide_off_route_label), UiKit.TextRole.BODY, R.color.tn_card_dark_sub))
                presentation.offRouteValue?.let { value ->
                    addView(textView(resolveGuideText(value), UiKit.TextRole.KEY_NUMBER, R.color.tn_surface).apply {
                        maxLines = 1
                        typeface = android.graphics.Typeface.create(typeface, Typeface.BOLD)
                    }, marginParams(top = 2))
                }
            }
            GuideStatusKind.WAITING -> LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                presentation.waitingDistance?.let { distance ->
                    addView(textView(getString(R.string.guide_waiting_distance_label), UiKit.TextRole.DESCRIPTION, R.color.tn_card_dark_sub))
                    addView(textView(resolveGuideText(distance), UiKit.TextRole.KEY_NUMBER, R.color.tn_surface).apply {
                        maxLines = 1
                        typeface = android.graphics.Typeface.create(typeface, Typeface.BOLD)
                    }, marginParams(top = 2))
                }
                presentation.auxiliary?.let { auxiliary ->
                    addView(textView(resolveGuideText(auxiliary), UiKit.TextRole.BODY, R.color.tn_card_dark_sub), marginParams(top = 8))
                }
            }
            GuideStatusKind.DIRECTION_CONFIRMING -> presentation.auxiliary?.let { auxiliary ->
                textView(resolveGuideText(auxiliary), UiKit.TextRole.BODY, R.color.tn_card_dark_sub)
            }
            GuideStatusKind.ARRIVED -> textView(
                getString(if (presentation.arrivedAtStart) R.string.guide_arrived_at_start else R.string.guide_arrived),
                UiKit.TextRole.KEY_NUMBER,
                R.color.tn_surface,
            ).apply {
                maxLines = 2
                typeface = android.graphics.Typeface.create(typeface, Typeface.BOLD)
            }
        }
    }
    private fun createStatusFooter(presentation: GuideStatusPresentation): View? {
        val left = when (presentation.kind) {
            GuideStatusKind.ON_ROUTE -> {
                val subject = presentation.remainingSubject
                val distance = presentation.remainingDistance
                if (subject == null || distance == null) null else getString(subject.resourceId, *subject.arguments.map { arg ->
                    if (arg is GuideText) resolveGuideText(arg) else arg
                }.toTypedArray()) to resolveGuideText(distance)
            }
            GuideStatusKind.ARRIVED -> {
                lastRouteProgressState?.let { progress ->
                    getString(R.string.guide_arrived_walked_label) to resolveGuideText(
                        GuideStatusText.formatDistance(walkedMeters(progress)),
                    )
                }
            }
            else -> null
        }
        val right = when (presentation.kind) {
            GuideStatusKind.ON_ROUTE -> presentation.remainingEta?.let {
                getString(R.string.guide_remaining_eta_label) to resolveGuideText(it)
            }
            GuideStatusKind.ARRIVED -> presentation.arrivedElapsed?.let {
                getString(R.string.guide_arrived_elapsed_label) to resolveGuideText(it)
            }
            else -> null
        }
        if (left == null && right == null) return null
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            left?.let { pair ->
                addView(
                    statusFooterColumn(pair.first, pair.second, Gravity.START),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, if (right == null) 1f else 1f),
                )
            }
            right?.let { pair ->
                addView(
                    statusFooterColumn(pair.first, pair.second, Gravity.END),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, if (left == null) 1f else 1f),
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

    private fun createProgressSection(): LinearLayout {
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
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(10))
            background = UiKit.cardBackground(this@GuideActivity, selected = false)
            addView(heading)
            addView(routeProgressBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)).apply {
                topMargin = dp(4)
            })
            visibility = View.GONE
        }
    }

    private fun createReturnButton(): Button = Button(this).apply {
        UiKit.styleButton(this, UiKit.ButtonStyle.WARN, UiMetrics.ButtonSize.RETURN)
        text = twoLineLabel(
            title = getString(R.string.guide_return_button),
            hint = getString(R.string.guide_return_button_hint),
            titleSp = 24f,
            hintSp = 14f,
            baseSp = 24f,
            hintColor = R.color.tn_surface,
        )
        textSize = 24f
        maxLines = 2
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(4), dp(16), dp(4))
        compoundDrawablePadding = dp(12)
        setCompoundDrawablesRelative(iconDrawable(R.drawable.ic_undo, R.color.tn_surface, 28), null, null, null)
        contentDescription = getString(R.string.guide_return_button_accessibility)
        visibility = View.GONE
        setOnClickListener { sendServiceAction(TrailForegroundService.ACTION_RETURN_GUIDANCE) }
    }

    private fun createLastSpokenPanel(): LinearLayout {
        lastSpokenLine = TextView(this).apply {
            UiKit.applyText(this, UiKit.TextRole.BODY, R.color.tn_text)
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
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
                    typeface = android.graphics.Typeface.create(typeface, Typeface.BOLD)
                })
            }
            addView(titleRow)
            addView(lastSpokenLine, marginParams(top = 6))
            visibility = View.GONE
        }
    }

    private fun createStandardControls(): LinearLayout {
        val onDemandButton = Button(this).apply {
            text = getString(R.string.guide_on_demand_short)
            UiKit.styleButton(this, UiKit.ButtonStyle.OUTLINE, UiMetrics.ButtonSize.LARGE)
            maxLines = 2
            setPadding(dp(4), dp(4), dp(4), dp(4))
            compoundDrawablePadding = dp(2)
            setTopIcon(R.drawable.ic_volume_up, R.color.tn_primary)
            setOnClickListener { sendServiceAction(TrailForegroundService.ACTION_ON_DEMAND_NOW) }
        }
        toneButton = Button(this).apply {
            UiKit.styleButton(this, UiKit.ButtonStyle.NEUTRAL_OUTLINE, UiMetrics.ButtonSize.LARGE)
            maxLines = 2
            setPadding(dp(4), dp(4), dp(4), dp(4))
            compoundDrawablePadding = dp(2)
            setOnClickListener { showToneSheet() }
        }
        val endButton = Button(this).apply {
            UiKit.styleButton(this, UiKit.ButtonStyle.GRAY, UiMetrics.ButtonSize.LARGE)
            text = twoLineLabel(
                getString(R.string.guidance_end),
                getString(R.string.guide_end_long_press),
                titleSp = 16f,
                hintSp = 13f,
                baseSp = 16f,
                hintColor = R.color.tn_text_sub,
            )
            textSize = 16f
            maxLines = 2
            contentDescription = getString(R.string.guide_end_long_press_accessibility)
            setOnClickListener { }
            setOnLongClickListener {
                sendServiceAction(TrailForegroundService.ACTION_END_GUIDANCE)
                true
            }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(onDemandButton, buttonParams())
            addView(toneButton, buttonParams(start = 6, end = 6))
            addView(endButton, buttonParams())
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

    private fun Button.setTopIcon(drawableRes: Int, tintRes: Int) {
        setCompoundDrawablesRelative(null, iconDrawable(drawableRes, tintRes, 20), null, null)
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
        return RouteProgressState(total, progress, start, turnaround, marks)
    }
    private fun renderLastSpokenText() {
        if (!::lastSpokenPanel.isInitialized) return
        lastSpokenLine.text = lastSpokenText.orEmpty()
        lastSpokenPanel.visibility = if (lastSpokenText == null) View.GONE else View.VISIBLE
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
        toneButton.text = resolveGuideText(GuideStatusText.toneSelection(interval).buttonLabel)
        toneButton.setTopIcon(
            if (interval > 0L) R.drawable.ic_notifications else R.drawable.ic_notifications_off,
            R.color.tn_text,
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
        dialog.setOnShowListener {
            UiKit.applyBottomSheet(dialog)
        }
        dialog.show()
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
    }
}
