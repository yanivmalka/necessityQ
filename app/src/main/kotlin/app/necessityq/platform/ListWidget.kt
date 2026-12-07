package app.necessityq.platform

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.necessityq.R
import app.necessityq.domain.ListWidgetText

/**
 * The home-screen widget (ROADMAP 0.8): how many items are left on the list and the first of them; a tap opens the
 * app. The app writes what to show whenever the list changes ([publish]), so the widget needs no network of its own.
 */
class ListWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val title = prefs.getString("title", null) ?: "רשימת הקניות"
        val items = prefs.getString("items", null) ?: "פתחו את האפליקציה כדי לטעון את הרשימה"
        ids.forEach { manager.updateAppWidget(it, views(context, title, items)) }
    }

    companion object {
        private const val PREFS = "list_widget"

        private fun views(context: Context, title: String, items: String): RemoteViews {
            val open = Intent(context, app.necessityq.ui.MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val tap = PendingIntent.getActivity(context, 7101, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            return RemoteViews(context.packageName, R.layout.widget_list).apply {
                setTextViewText(R.id.widget_title, title)
                setTextViewText(R.id.widget_items, items)
                setOnClickPendingIntent(R.id.widget_root, tap)
            }
        }

        /** Shows [text] on every placed widget (and keeps it for the next update); nothing when it did not change. */
        fun publish(context: Context, text: ListWidgetText) {
            val app = context.applicationContext
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.getString("title", null) == text.title && prefs.getString("items", null) == text.items) return
            prefs.edit().putString("title", text.title).putString("items", text.items).apply()
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = runCatching { manager.getAppWidgetIds(ComponentName(app, ListWidget::class.java)) }.getOrNull() ?: return
            ids.forEach { manager.updateAppWidget(it, views(app, text.title, text.items)) }
        }
    }
}
