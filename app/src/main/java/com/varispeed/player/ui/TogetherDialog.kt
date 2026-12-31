package com.varispeed.player.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.varispeed.player.app
import com.varispeed.player.together.RoomCode
import com.varispeed.player.together.Together

/** Start, join and run a "listen together" session. */
@Composable
fun TogetherHost() {
    val ctx = LocalContext.current
    val app = ctx.app
    val t = app.together
    if (!t.showDialog) return
    var name by remember { mutableStateOf(app.settings.ltName) }
    var code by remember { mutableStateOf("") }
    var delayMs by remember { mutableIntStateOf(app.settings.ltDelayMs) }

    AlertDialog(
        onDismissRequest = { t.showDialog = false },
        title = { Text("Listen together") },
        text = {
            Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!t.active) {
                    Text("Everyone plays in step on their own phone. Only song names and positions are sent.", style = MaterialTheme.typography.bodySmall)
                    AppTextField(name, { name = it.take(30) }, "Your name")
                    AppButton(onClick = { t.host(name) }, tonal = true) { Text("Start a session") }
                    Text("Or join someone:", style = MaterialTheme.typography.titleSmall)
                    AppTextField(code, { code = it.take(11) }, "Room code")
                    AppButton(onClick = { t.join(code, name) }, enabled = RoomCode.parse(code) != null) { Text("Join") }
                } else {
                    Text(RoomCode.pretty(t.code), Modifier.align(androidx.compose.ui.Alignment.CenterHorizontally), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                    Text(t.status, style = MaterialTheme.typography.bodySmall)
                    val people = t.members
                    Text(
                        if (t.role == Together.Role.Host) {
                            if (people.isEmpty()) "No one has joined yet." else "Listening: " + people.joinToString()
                        } else if (people.isEmpty()) "" else "In the room: " + people.joinToString(),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (t.role == Together.Role.Host) {
                        AppButton(onClick = {
                            val i = Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT, "Listen with me in MusivaR. Room code: ${RoomCode.pretty(t.code)}")
                            ctx.startActivity(Intent.createChooser(i, "Share the code"))
                        }) { Text("Share the code") }
                        ToggleRow("Everyone can control", t.everyoneControls, { t.setEveryone(it) }, "Play, pause, seek, skip, speed and removing songs. Off: only you.")
                        ToggleRow("Shared queue", t.sharedQueue, { t.setShared(it) }, "Listeners can add songs.")
                    } else {
                        Text(
                            (if (t.everyoneControls) "Everyone can control playback." else "The host controls playback.") +
                                (if (t.sharedQueue) " Play or add any song to put it in the shared queue." else ""),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text("Headphone delay: $delayMs ms", style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(-50, 50).forEach { step ->
                                AppButton(onClick = { delayMs = (delayMs + step).coerceIn(-500, 1000); app.settings.ltDelayMs = delayMs }) { Text(if (step > 0) "+50" else "−50") }
                            }
                        }
                        Text("If you hear this phone behind the others (common with Bluetooth), raise it.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { AppButton(onClick = { t.showDialog = false }) { Text("Close") } },
        dismissButton = if (!t.active) null else {
            { AppButton(onClick = { t.leave() }, tonal = true) { Text(if (t.role == Together.Role.Host) "End session" else "Leave") } }
        },
    )
}
