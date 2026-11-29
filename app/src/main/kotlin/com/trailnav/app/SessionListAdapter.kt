package com.trailnav.app

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.TextView

internal class SessionListAdapter(
    private val context: Context,
    val items: MutableList<ExportableSession>,
    private val routes: List<SavedRoute>,
    private val isSelected: (Long) -> Boolean,
) : BaseAdapter() {
    override fun getCount(): Int = items.size
    override fun getItem(position: Int): ExportableSession = items[position]
    override fun getItemId(position: Int): Long = items[position].selectionId

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val row = (convertView as? LinearLayout) ?: LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            minimumHeight = dp(76)
            addView(TextView(context).apply {
                UiKit.applyText(this, UiKit.TextRole.LIST_NAME)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            addView(TextView(context).apply { UiKit.applyText(this, UiKit.TextRole.BODY, R.color.tn_text_sub) })
            addView(TextView(context).apply { UiKit.applyText(this, UiKit.TextRole.DESCRIPTION, R.color.tn_text_sub) })
            addView(TextView(context).apply { UiKit.applyText(this, UiKit.TextRole.DESCRIPTION, R.color.tn_text_sub) })
        }
        val session = getItem(position)
        val routeName = when (val route = resolveSessionRoute(session.routeHash, routes)) {
            is SessionRoute.Known -> route.name
            SessionRoute.Deleted -> context.getString(R.string.session_route_deleted)
            SessionRoute.Unknown -> context.getString(R.string.session_route_unknown)
        }
        val selected = isSelected(session.selectionId)
        (row.getChildAt(0) as TextView).text = routeName
        (row.getChildAt(1) as TextView).text = SessionExportCatalog.displayStartTime(session)
        (row.getChildAt(2) as TextView).text = context.getString(
            R.string.session_duration_and_size,
            SessionExportCatalog.displayDuration(session),
            SessionExportCatalog.displaySize(session),
        )
        val status = row.getChildAt(3) as TextView
        status.text = if (session.normalTermination) {
            context.getString(R.string.session_normal_termination)
        } else {
            context.getString(R.string.session_missing_termination)
        }
        status.setTextColor(
            androidx.core.content.ContextCompat.getColor(
                context,
                if (session.normalTermination) R.color.tn_text_sub else R.color.tn_danger_text,
            ),
        )
        row.background = UiKit.cardBackground(context, selected)
        val accessibleRouteName = if (selected) {
            context.getString(R.string.item_selected, routeName)
        } else {
            routeName
        }
        row.contentDescription = listOf(
            accessibleRouteName,
            SessionExportCatalog.displayStartTime(session),
            status.text.toString(),
        ).joinToString(", ")
        return row
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}
