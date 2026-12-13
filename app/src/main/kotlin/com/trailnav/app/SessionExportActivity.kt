package com.trailnav.app

import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.content.FileProvider
import java.io.File

/** User-driven, read-only sharing screen for completed session streams. */
class SessionExportActivity : AppCompatActivity() {
    private lateinit var status: TextView
    private lateinit var deleteButton: Button
    private lateinit var shareButton: Button
    private lateinit var adapter: SessionListAdapter
    private val sessions = mutableListOf<ExportableSession>()
    private val selectedIds = mutableSetOf<Long>()
    private val routes = mutableListOf<SavedRoute>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        SessionExportCatalog.cleanupExports(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(UiMetrics.SCREEN_SIDE_MARGIN_DP), 0, dp(UiMetrics.SCREEN_SIDE_MARGIN_DP), dp(UiMetrics.SCREEN_BOTTOM_PADDING_DP))
        }
        val title = UiKit.backHeader(this, R.string.settings_open_records) { finish() }
        status = TextView(this).apply {
            text = getString(R.string.export_sessions_prompt)
            UiKit.applyText(this, UiKit.TextRole.DESCRIPTION, R.color.tn_text_sub)
        }
        adapter = SessionListAdapter(this, sessions, routes) { id -> id in selectedIds }
        val list = ListView(this).apply {
            adapter = this@SessionExportActivity.adapter
            choiceMode = ListView.CHOICE_MODE_MULTIPLE
            divider = ColorDrawable(0)
            dividerHeight = UiKit.dp(this@SessionExportActivity, UiMetrics.GAP_DP)
            setOnItemClickListener { _, _, position, _ ->
                val id = adapter.getItemId(position)
                if (!selectedIds.add(id)) selectedIds.remove(id)
                this@SessionExportActivity.adapter.notifyDataSetChanged()
                updateShareButton()
            }
        }
        deleteButton = Button(this).apply {
            text = getString(R.string.export_sessions_delete)
            UiKit.styleButton(this, UiKit.ButtonStyle.OUTLINE, UiMetrics.ButtonSize.LARGE)
            isEnabled = false
            setOnClickListener { confirmAndDelete() }
        }
        shareButton = Button(this).apply {
            text = getString(R.string.export_sessions_share)
            UiKit.styleButton(this, UiKit.ButtonStyle.PRIMARY, UiMetrics.ButtonSize.LARGE)
            isEnabled = false
            setOnClickListener { confirmAndShare() }
        }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(deleteButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f))
            addView(shareButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 3f).apply {
                marginStart = dp(10)
            })
        }

        root.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(UiMetrics.SCREEN_HEADER_CONTENT_GAP_DP) })
        root.addView(status)
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(actions)
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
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
        ViewCompat.requestApplyInsets(root)
        loadSessions()
    }

    private fun loadSessions(onLoaded: (() -> Unit)? = null) {
        status.text = getString(R.string.export_sessions_loading)
        deleteButton.isEnabled = false
        shareButton.isEnabled = false
        selectedIds.clear()
        Thread {
            val loaded = SessionExportCatalog.scan(this)
            val loadedRoutes = RouteCatalog.load(this)
            runOnUiThread {
                sessions.clear()
                sessions.addAll(loaded)
                routes.clear()
                routes.addAll(loadedRoutes)
                adapter.notifyDataSetChanged()
                if (onLoaded != null) onLoaded() else {
                    status.text = if (sessions.isEmpty()) getString(R.string.export_sessions_none) else getString(R.string.export_sessions_prompt)
                }
            }
        }.start()
    }

    private fun updateShareButton() {
        val hasSelection = selectedIds.isNotEmpty()
        deleteButton.isEnabled = hasSelection
        shareButton.isEnabled = hasSelection
        status.text = if (selectedIds.isEmpty()) getString(R.string.export_sessions_prompt) else getString(R.string.export_sessions_selected_count, selectedIds.size)
    }

    private fun confirmAndDelete() {
        val chosen = sessions.filter { it.selectionId in selectedIds }
        if (chosen.isEmpty()) return
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(getString(R.string.export_sessions_delete_title))
            .setMessage(getString(R.string.export_sessions_delete_message, chosen.size))
            .setNegativeButton(getString(R.string.common_cancel), null)
            .setPositiveButton(getString(R.string.export_sessions_delete)) { _, _ -> delete(chosen) }
            .show()
    }

    private fun delete(chosen: List<ExportableSession>) {
        deleteButton.isEnabled = false
        shareButton.isEnabled = false
        status.text = getString(R.string.export_sessions_loading)
        val sessionsRoot = File(filesDir, "sessions")
        val activeSessionId = NavigationPreferences.activeSessionId(this)
        Thread {
            val result = SessionExportCatalog.deleteSessions(sessionsRoot, chosen, activeSessionId)
            val message = buildList {
                add(getString(R.string.export_sessions_deleted, result.deleted))
                if (result.failed > 0) add(getString(R.string.export_sessions_delete_failed, result.failed))
            }.joinToString("\n")
            runOnUiThread { loadSessions { status.text = message } }
        }.start()
    }

    private fun confirmAndShare() {
        val chosen = sessions.filter { it.selectionId in selectedIds }
        if (chosen.isEmpty()) return
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(getString(R.string.export_sessions_share_title))
            .setMessage(getString(R.string.export_sessions_privacy_warning))
            .setNegativeButton(getString(R.string.common_cancel), null)
            .setPositiveButton(getString(R.string.common_share)) { _, _ -> share(chosen) }
            .show()
    }

    private fun share(chosen: List<ExportableSession>) {
        try {
            val zip = SessionArchiveBuilder.zipFile(this, chosen)
            val uri = FileProvider.getUriForFile(this, "${BuildConfig.APPLICATION_ID}.fileprovider", zip)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData.newRawUri("", uri)
            }
            startActivity(Intent.createChooser(send, getString(R.string.export_sessions_share_title)))
        } catch (_: Exception) {
            status.text = getString(R.string.export_sessions_unavailable)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
