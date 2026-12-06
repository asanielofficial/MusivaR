package com.varispeed.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.varispeed.player.data.AppSettings
import com.varispeed.player.playback.SleepEnd
import com.varispeed.player.playback.SleepTimer

private val MINUTES = listOf(5, 10, 15, 30, 45, 60, 90, 120)

@Composable
fun SleepTimerDialog(timer: SleepTimer, settings: AppSettings, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sleep timer") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (timer.active) {
                    Text(
                        if (timer.endMode != null) "Stops at the end of ${timer.endMode?.label}."
                        else "Stops in ${formatTime(timer.remainingMs)}.",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (!timer.endOfSong) {
                        androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                            AppButton(onClick = { timer.extend(5) }) { Text("+5 min") }
                            AppButton(onClick = { timer.extend(15) }) { Text("+15 min") }
                        }
                    }
                    AppButton(onClick = { timer.cancel(); onDismiss() }, Modifier.fillMaxWidth()) { Text("Cancel timer") }
                }
                Text("Stop after", style = MaterialTheme.typography.bodyMedium)
                MINUTES.chunked(4).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { m ->
                            AppChoice(
                                if (m >= 60 && m % 60 == 0) "${m / 60} h" else "$m min",
                                selected = timer.active && !timer.endOfSong && settings.sleepMinutes == m,
                                onClick = { settings.sleepMinutes = m; timer.startMinutes(m); onDismiss() },
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SleepEnd.entries.forEach { m ->
                        AppChoice("End of ${m.label.removePrefix("this ").removePrefix("the ")}", timer.endMode == m, { timer.startEnd(m); onDismiss() })
                    }
                }
                val ctx = androidx.compose.ui.platform.LocalContext.current
                AppButton(onClick = {
                    val now = java.util.Calendar.getInstance()
                    android.app.TimePickerDialog(
                        ctx, { _, h, m -> timer.startAtClock(h, m); onDismiss() },
                        now.get(java.util.Calendar.HOUR_OF_DAY), now.get(java.util.Calendar.MINUTE),
                        android.text.format.DateFormat.is24HourFormat(ctx),
                    ).show()
                }, Modifier.fillMaxWidth()) { Text("At a time of day…") }
                ToggleRow("Fade out", settings.sleepFade, { settings.sleepFade = it })
                if (settings.sleepFade) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(3, 5, 10, 20, 30).forEach { s ->
                            AppChoice("$s s", settings.sleepFadeSeconds == s, { settings.sleepFadeSeconds = s })
                        }
                    }
                }
            }
        },
        confirmButton = { AppButton(onClick = onDismiss) { Text("Close") } },
    )
}
