package com.trailnav.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

internal class DeveloperActivity : AppCompatActivity() {
    private lateinit var routeRibbon: RouteRibbonView
    private var receiverRegistered = false

    private val ribbonReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                TrailForegroundService.ACTION_ROUTE_RIBBON_UPDATE ->
                    routeRibbon.update(routeRibbonStateFromIntent(intent))
                TrailForegroundService.ACTION_ROUTE_PREPARATION_UPDATE ->
                    routeRibbon.updatePreparation(
                        RoutePreparationStage.fromWire(
                            intent.getStringExtra(TrailForegroundService.EXTRA_ROUTE_PREPARATION_STAGE),
                        ),
                    )
                TrailForegroundService.ACTION_SERVICE_STATE_UPDATE -> {
                    val state = intent.getStringExtra(TrailForegroundService.EXTRA_SERVICE_STATE)
                    if (state != NavigationPreferences.STATE_RUNNING) routeRibbon.reset()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, 0)
        }
        content.addView(UiKit.backHeader(this, R.string.developer_title) { finish() })
        content.addView(TextView(this).apply {
            text = "버전 " + BuildConfig.VERSION_NAME
            gravity = Gravity.CENTER_VERTICAL
        }, marginParams(top = UiMetrics.SCREEN_HEADER_CONTENT_GAP_DP))
        content.addView(CheckBox(this).apply {
            text = "원 가속도 수집(연구용)"
            isChecked = NavigationPreferences.imuCollectEnabled(this@DeveloperActivity)
            setOnCheckedChangeListener { _, checked ->
                NavigationPreferences.saveImuCollectEnabled(this@DeveloperActivity, checked)
            }
        })
        val savedRoutes = RouteCatalog.load(this)
        content.addView(TextView(this).apply {
            text = "저장된 경로"
            gravity = Gravity.CENTER_VERTICAL
        })
        content.addView(TextView(this).apply {
            text = if (savedRoutes.isEmpty()) "없음" else savedRoutes.joinToString("\n") { route ->
                "%s · sha256:%s · 점 간격 100m 초과 %s곳 · 지점 %s개 · 고도 %s".format(
                    route.displayName,
                    route.sha256.take(12),
                    route.wideGapCount ?: "?",
                    route.waypointCount ?: "?",
                    route.elevationReason ?: "?",
                )
            }
        })
        content.addView(TextView(this).apply {
            text = getString(R.string.developer_ribbon_title)
            gravity = Gravity.CENTER_VERTICAL
        }, marginParams(top = 20, bottom = 8))
        routeRibbon = RouteRibbonView(this).apply {
            detailed = true
            minimumHeight = dp(250)
            reset()
        }
        content.addView(
            routeRibbon,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(250)),
        )
        val scroll = ScrollView(this).apply { addView(content) }
        setContentView(scroll)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val safeInsets = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(
                dp(UiMetrics.SCREEN_SIDE_MARGIN_DP),
                safeInsets.top,
                dp(UiMetrics.SCREEN_SIDE_MARGIN_DP),
                dp(UiMetrics.SCREEN_BOTTOM_PADDING_DP) + safeInsets.bottom,
            )
            insets
        }
        ViewCompat.requestApplyInsets(scroll)
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(TrailForegroundService.ACTION_ROUTE_RIBBON_UPDATE).apply {
            addAction(TrailForegroundService.ACTION_ROUTE_PREPARATION_UPDATE)
            addAction(TrailForegroundService.ACTION_SERVICE_STATE_UPDATE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(ribbonReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(ribbonReceiver, filter)
        }
        receiverRegistered = true
        startService(
            Intent(this, TrailForegroundService::class.java)
                .setAction(TrailForegroundService.ACTION_QUERY_SERVICE_STATE),
        )
    }

    override fun onStop() {
        if (receiverRegistered) {
            unregisterReceiver(ribbonReceiver)
            receiverRegistered = false
        }
        super.onStop()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun marginParams(top: Int = 0, bottom: Int = 0) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply {
        topMargin = dp(top)
        bottomMargin = dp(bottom)
    }
}
