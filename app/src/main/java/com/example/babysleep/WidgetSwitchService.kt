package com.example.babysleep

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat

class WidgetSwitchService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var foreground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getLongExtra(EXTRA_INTERVAL_ID, -1) ?: -1
        if (id < 0) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (!foreground) {
            try {
                startForeground(SERVICE_NOTIFICATION_ID, SleepNotification.pendingSwitch(this))
                foreground = true
            } catch (error: IllegalStateException) {
                Log.w(TAG, "Cannot enter foreground for widget feedback", error)
            } catch (error: SecurityException) {
                Log.w(TAG, "Cannot enter foreground for widget feedback", error)
            }
        }

        // Saving also runs if the host permits the service start but the system denies promotion.
        SleepTracker.switch(this, id, onSwitched = { confirmWidgetSwitch(this) }, onComplete = {
            // Keep the service eligible until the confirmation pulse has finished.
            handler.postDelayed({ stopSelfResult(startId) }, 150L)
        })
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        // The system removes this notification when the service stops.
        private const val SERVICE_NOTIFICATION_ID = 2
        private const val TAG = "WidgetSwitchService"
        private const val EXTRA_INTERVAL_ID = "intervalId"

        internal fun tryStart(context: Context, intervalId: Long): Boolean {
            val intent = Intent(context, WidgetSwitchService::class.java)
                .putExtra(EXTRA_INTERVAL_ID, intervalId)
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (error: IllegalStateException) {
                Log.w(TAG, "Saving widget switch directly", error)
                false
            } catch (error: SecurityException) {
                Log.w(TAG, "Saving widget switch directly", error)
                false
            }
        }
    }
}
