package com.example.babysleep

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private enum class DataSettingsPage { MENU, CLEAR_BEFORE, RESET }

@Composable
internal fun DataSettingsDialog(
    timeline: SleepTimeline,
    labels: SleepDateLabels,
    onClearDiary: suspend (Long?) -> HistoryError?,
    onShareJson: () -> Unit,
    onSaveJson: () -> Unit,
    onDismiss: () -> Unit,
    onCleared: (reset: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val now = System.currentTimeMillis()
    var page by rememberSaveable { mutableStateOf(DataSettingsPage.MENU) }
    var cutoff by rememberSaveable {
        mutableLongStateOf(localDay(now, labels.zone).startMillis(labels.zone))
    }
    var invalidTime by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<HistoryError?>(null) }

    val firstRecordedAt = minOf(
        timeline.history.firstOrNull()?.startedAt ?: timeline.active.startedAt,
        timeline.active.startedAt,
    )
    val reset = page == DataSettingsPage.RESET
    val error = when {
        saveError == HistoryError.STORAGE -> R.string.error_clear_diary
        reset -> null
        invalidTime -> R.string.error_clock_gap
        cutoff > now || saveError == HistoryError.FUTURE -> R.string.error_future
        cutoff <= firstRecordedAt -> R.string.no_records_before
        else -> null
    }
    val goBack: () -> Unit = {
        if (!saving) {
            if (page == DataSettingsPage.MENU) onDismiss()
            else {
                page = DataSettingsPage.MENU
                saveError = null
            }
        }
    }
    AlertDialog(
        onDismissRequest = goBack,
        title = {
            Text(
                stringResource(
                    when (page) {
                        DataSettingsPage.MENU -> R.string.data_settings
                        DataSettingsPage.CLEAR_BEFORE -> R.string.clear_before_title
                        DataSettingsPage.RESET -> R.string.reset_diary_title
                    },
                ),
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (page) {
                    DataSettingsPage.MENU -> {
                        OutlinedButton(onClick = onShareJson, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.share_json))
                        }
                        OutlinedButton(onClick = onSaveJson, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.save_json))
                        }
                        OutlinedButton(
                            onClick = { page = DataSettingsPage.CLEAR_BEFORE },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.clear_before_menu)) }
                        OutlinedButton(
                            onClick = { page = DataSettingsPage.RESET },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                        ) { Text(stringResource(R.string.reset_diary)) }
                    }
                    DataSettingsPage.CLEAR_BEFORE -> {
                        Text(stringResource(R.string.clear_before_explanation))
                        IntervalTimeField(R.string.keep_records_from, cutoff, labels, !saving) { value ->
                            invalidTime = value == null
                            if (value != null) cutoff = value
                            saveError = null
                        }
                    }
                    DataSettingsPage.RESET -> Text(stringResource(R.string.reset_diary_explanation))
                }
                if (page != DataSettingsPage.MENU && error != null) {
                    Text(
                        text = stringResource(error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            if (page == DataSettingsPage.MENU) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
            } else {
                Button(
                    enabled = !saving && (error == null || saveError == HistoryError.STORAGE),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    onClick = {
                        if (!saving) {
                            saving = true
                            scope.launch {
                                val result = onClearDiary(if (reset) null else cutoff)
                                saving = false
                                saveError = result
                                if (result == null) {
                                    val message = if (reset) R.string.diary_reset else R.string.old_records_deleted
                                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                                    onCleared(reset)
                                }
                            }
                        }
                    },
                ) {
                    Text(
                        stringResource(
                            when {
                                saving -> R.string.saving
                                reset -> R.string.confirm_reset_diary
                                else -> R.string.confirm_delete
                            },
                        ),
                    )
                }
            }
        },
        dismissButton = {
            if (page != DataSettingsPage.MENU) {
                TextButton(onClick = goBack, enabled = !saving) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}
