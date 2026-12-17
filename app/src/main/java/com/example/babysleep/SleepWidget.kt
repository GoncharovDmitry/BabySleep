package com.example.babysleep

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.view.View
import android.widget.RemoteViews

class SleepWidget : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        SleepTracker.refresh(context, initialize = true, onComplete = goAsync()::finish)
    }

    companion object {
        internal fun update(context: Context, active: ActiveInterval, elapsedBase: Long) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, SleepWidget::class.java))
            if (ids.isEmpty()) return

            val awake = active.mode == SleepMode.AWAKE
            val accent = context.getColor(if (awake) R.color.widget_awake else R.color.widget_accent)
            val views = RemoteViews(context.packageName, R.layout.sleep_widget).apply {
                setTextViewText(R.id.widget_state, context.getString(active.mode.label))
                setTextColor(R.id.widget_state, accent)
                setViewVisibility(R.id.widget_awake_fill, if (awake) View.VISIBLE else View.INVISIBLE)
                setChronometer(R.id.widget_duration, elapsedBase, null, true)
                setTextViewText(R.id.widget_action, context.getString(active.mode.action))
                setOnClickPendingIntent(R.id.widget_status, openTrackerIntent(context))
                setOnClickPendingIntent(
                    R.id.widget_action,
                    SleepActionReceiver.switchIntent(context, active.id, fromWidget = true),
                )
            }
            manager.updateAppWidget(ids, views)
        }
    }
}
