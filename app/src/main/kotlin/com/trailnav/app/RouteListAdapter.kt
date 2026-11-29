package com.trailnav.app

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import java.util.Locale

internal class RouteListAdapter(
    private val context: Context,
    val items: MutableList<SavedRoute>,
) : BaseAdapter() {
    var selectedUri: String? = null
    var onRouteClick: ((SavedRoute) -> Unit)? = null
    var onMenuClick: ((View, SavedRoute) -> Unit)? = null

    override fun getCount(): Int = items.size
    override fun getItem(position: Int): SavedRoute = items[position]
    override fun getItemId(position: Int): Long = items[position].addedAt

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val row = (convertView as? LinearLayout)?.takeIf { it.tag is RowHolder } ?: createRow()
        val holder = row.tag as RowHolder
        val route = getItem(position)
        val readable = RouteCatalog.isReadable(context, route)
        val selected = isSelectedRoute(route, selectedUri)
        holder.indicator.setImageResource(if (selected) R.drawable.ic_select_on else R.drawable.ic_select_off)
        holder.title.text = route.displayName
        holder.title.maxLines = 1
        holder.title.ellipsize = TextUtils.TruncateAt.END
        holder.length.text = String.format(Locale.US, "%.1f km", route.lengthMeters / 1_000.0)
        holder.unreadable.visibility = if (readable) View.GONE else View.VISIBLE
        holder.unreadable.text = context.getString(R.string.route_row_unreadable)
        holder.menu.contentDescription = context.getString(R.string.route_row_actions_description, route.displayName)
        row.background = UiKit.cardBackground(context, selected)
        row.contentDescription = listOfNotNull(
            route.displayName,
            holder.length.text.toString(),
            if (readable) null else context.getString(R.string.route_row_unreadable),
        ).joinToString(", ")
        row.setOnClickListener { onRouteClick?.invoke(route) }
        holder.menu.setOnClickListener { onMenuClick?.invoke(holder.menu, route) }
        return row
    }

    private fun createRow(): LinearLayout {
        val indicator = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = null
        }
        val title = TextView(context).apply { UiKit.applyText(this, UiKit.TextRole.LIST_NAME) }
        val length = TextView(context).apply {
            UiKit.applyText(this, UiKit.TextRole.DESCRIPTION, R.color.tn_text_sub)
        }
        val unreadable = TextView(context).apply {
            UiKit.applyText(this, UiKit.TextRole.DESCRIPTION, R.color.tn_danger_text)
            setPadding(dp(8f), 0, 0, 0)
        }
        val details = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(length, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(unreadable, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        val textColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(details, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        val menu = ImageView(context).apply {
            setImageResource(R.drawable.ic_more_vert)
            imageTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(context, R.color.tn_text),
            )
            scaleType = ImageView.ScaleType.CENTER
            isClickable = true
            isFocusable = true
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            minimumHeight = dp(64f)
            addView(indicator, LinearLayout.LayoutParams(dp(32f), dp(48f)))
            addView(textColumn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(menu, LinearLayout.LayoutParams(dp(48f), dp(48f)))
            tag = RowHolder(indicator, title, length, unreadable, menu)
        }
    }

    private fun dp(value: Float): Int = (value * context.resources.displayMetrics.density).toInt()

    private data class RowHolder(
        val indicator: ImageView,
        val title: TextView,
        val length: TextView,
        val unreadable: TextView,
        val menu: ImageView,
    )
}

internal fun isSelectedRoute(route: SavedRoute, selectedUri: String?): Boolean = route.uri == selectedUri
