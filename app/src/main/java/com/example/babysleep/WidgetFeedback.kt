package com.example.babysleep

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.util.Log

@Suppress("DEPRECATION")
internal fun confirmWidgetSwitch(context: Context) {
    val vibrator = context.getSystemService(Vibrator::class.java) ?: return
    try {
        val touchEnabled = Settings.System.getInt(
            context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1,
        ) != 0
        if (!touchEnabled || !vibrator.hasVibrator()) return

        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK), attributes)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ->
                vibrator.vibrate(VibrationEffect.createOneShot(16, VibrationEffect.DEFAULT_AMPLITUDE), attributes)
            else -> vibrator.vibrate(16, attributes)
        }
    } catch (error: RuntimeException) {
        Log.w("SleepWidget", "Could not play switch feedback", error)
    }
}
