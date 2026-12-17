package com.example.babysleep

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.babysleep.ui.theme.BabySleepTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

class MainActivity : ComponentActivity() {
    private var notificationsEnabled by mutableStateOf(false)
    private var permissionRequested by mutableStateOf(false)
    private var exporting = false
    private val preferences by lazy { getSharedPreferences("notification_permission", MODE_PRIVATE) }
    private val requestPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        refresh()
    }
    private val createExportDocument = registerForActivityResult(
        ActivityResultContracts.CreateDocument(SleepExport.MIME_TYPE),
    ) { uri ->
        if (uri != null) exportDiary(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        permissionRequested = preferences.getBoolean("requested", false)
        enableEdgeToEdge()
        setContent {
            val state by SleepTracker.state.collectAsStateWithLifecycle()
            BabySleepTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { insets ->
                    Box(
                        modifier = Modifier.fillMaxSize().padding(insets),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        SleepScreen(
                            state = state,
                            notificationsEnabled = notificationsEnabled,
                            canRequestNotifications = canRequestNotifications(),
                            onSwitch = ::switchMode,
                            onEnableNotifications = ::enableNotifications,
                            onRetry = ::refresh,
                            onChange = { expected, change ->
                                SleepTracker.change(this@MainActivity, expected, change)
                            },
                            onClearDiary = { cutoff ->
                                SleepTracker.clearDiary(this@MainActivity, cutoff)
                            },
                            onShareJson = { exportDiary() },
                            onSaveJson = ::chooseExportFile,
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun switchMode(intervalId: Long) {
        SleepTracker.switch(this, intervalId, onSwitched = {
            runOnUiThread {
                val view = window.decorView
                if (view.hasWindowFocus()) {
                    val feedback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        HapticFeedbackConstants.CONFIRM
                    } else HapticFeedbackConstants.VIRTUAL_KEY
                    view.performHapticFeedback(feedback)
                }
            }
        })
    }

    private fun refresh() {
        notificationsEnabled = SleepNotification.isEnabled(this)
        SleepTracker.refresh(this, initialize = true)
    }

    private fun chooseExportFile() {
        if (exporting) return
        try {
            val fileName = SleepExport.fileName(System.currentTimeMillis(), ZoneId.systemDefault())
            createExportDocument.launch(fileName)
        } catch (error: ActivityNotFoundException) {
            showExportError(error)
        }
    }

    private fun exportDiary(destination: Uri? = null) {
        if (exporting) return
        exporting = true
        lifecycleScope.launch {
            try {
                val snapshot = SleepTracker.exportSnapshot(this@MainActivity)
                if (destination != null) {
                    withContext(Dispatchers.IO) {
                        val output = checkNotNull(contentResolver.openOutputStream(destination))
                        snapshot.writeTo(output)
                    }
                    Toast.makeText(this@MainActivity, R.string.json_saved, Toast.LENGTH_SHORT).show()
                } else {
                    val uri = withContext(Dispatchers.IO) { snapshot.prepareShare(this@MainActivity) }
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = SleepExport.MIME_TYPE
                        putExtra(Intent.EXTRA_STREAM, uri)
                        clipData = ClipData.newRawUri(snapshot.fileName, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(share, null))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                showExportError(error)
            } finally {
                exporting = false
            }
        }
    }

    private fun showExportError(error: Exception) {
        Log.w("SleepExport", "Could not export sleep diary", error)
        Toast.makeText(this, R.string.error_export, Toast.LENGTH_SHORT).show()
    }

    private fun canRequestNotifications(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val permission = Manifest.permission.POST_NOTIFICATIONS
        val permissionMissing =
            ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED
        return permissionMissing &&
            (!permissionRequested || shouldShowRequestPermissionRationale(permission))
    }

    private fun enableNotifications() {
        if (canRequestNotifications()) {
            permissionRequested = true
            preferences.edit().putBoolean("requested", true).apply()
            requestPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startActivity(SleepNotification.settingsIntent(this))
        }
    }
}
