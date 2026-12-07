package com.varispeed.player.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.varispeed.player.app
import com.varispeed.player.audio.EQ_FREQS
import com.varispeed.player.data.AppSettings
import kotlin.math.roundToInt

private class EqPreset(val name: String, val gains: IntArray, val bass: Int)

private val EQ_PRESETS = listOf(
    EqPreset("Flat", intArrayOf(0, 0, 0, 0, 0), 0),
    EqPreset("Bass boost", intArrayOf(4, 2, 0, 0, 0), 5),
    EqPreset("Treble", intArrayOf(0, 0, 0, 3, 5), 0),
    EqPreset("Vocal", intArrayOf(-2, 0, 3, 3, 0), 0),
    EqPreset("Rock", intArrayOf(4, 2, -2, 2, 4), 0),
    EqPreset("Loudness", intArrayOf(5, 1, -1, 2, 5), 3),
)

private class ReverbPreset(val name: String, val mix: Int, val size: Int, val decay: Int, val damp: Int, val pre: Int)

private val REVERB_PRESETS = listOf(
    ReverbPreset("Room", 18, 30, 40, 50, 5),
    ReverbPreset("Plate", 22, 45, 60, 15, 0),
    ReverbPreset("Hall", 25, 60, 65, 40, 20),
    ReverbPreset("Cathedral", 30, 90, 85, 30, 35),
)

private fun freqLabel(hz: Int) = if (hz >= 1000) "${(hz / 1000.0 * 10).roundToInt() / 10.0} kHz" else "$hz Hz"

@Composable
internal fun FxSlider(label: String, value: Int, range: IntRange, unit: String, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(76.dp), style = MaterialTheme.typography.bodySmall)
        AppSlider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            modifier = Modifier.weight(1f),
        )
        Text(
            (if (value > 0 && range.first < 0) "+" else "") + "$value$unit",
            Modifier.width(60.dp), style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun push(settings: AppSettings, app: com.varispeed.player.VarispeedApp) = app.effects.load(settings)

/** Input gain, equalizer and bass boost controls (no surrounding card). */
@Composable
fun EqControls() {
    val app = LocalContext.current.app
    val s = app.settings
    val upd = { push(s, app) }
    FxSlider("Input gain (boost)", s.inGainDb, -12..24, " dB") { s.inGainDb = it; upd() }
    Text("Applied before the equalizer. Lower it if boosted bands clip.", style = MaterialTheme.typography.bodySmall)
    ToggleRow("Equalizer", s.eqOn, { s.eqOn = it; upd() })
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        EQ_PRESETS.forEach { p ->
            AppChoice(p.name, false, {
                s.eq0 = p.gains[0]; s.eq1 = p.gains[1]; s.eq2 = p.gains[2]; s.eq3 = p.gains[3]; s.eq4 = p.gains[4]
                s.bassDb = p.bass; s.eqOn = p.name != "Flat" || s.bassDb != 0; upd()
            })
        }
    }
    val vals = listOf(s.eq0, s.eq1, s.eq2, s.eq3, s.eq4)
    for (i in 0 until 5) {
        FxSlider(freqLabel(EQ_FREQS[i]), vals[i], -12..12, " dB") { v ->
            when (i) { 0 -> s.eq0 = v; 1 -> s.eq1 = v; 2 -> s.eq2 = v; 3 -> s.eq3 = v; else -> s.eq4 = v }
            if (!s.eqOn) s.eqOn = true
            upd()
        }
    }
    FxSlider("Bass boost", s.bassDb, 0..12, " dB") { s.bassDb = it; upd() }
    Text("Bass boost is a shelf under 110 Hz and works even when the equalizer is off.", style = MaterialTheme.typography.bodySmall)
}

@Composable
fun ReverbControls() {
    val app = LocalContext.current.app
    val s = app.settings
    val upd = { push(s, app) }
    ToggleRow("Reverb", s.reverbOn, { s.reverbOn = it; upd() })
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        REVERB_PRESETS.forEach { p ->
            AppChoice(p.name, false, {
                s.revMix = p.mix; s.revSize = p.size; s.revDecay = p.decay; s.revDamp = p.damp; s.revPre = p.pre
                s.reverbOn = true; upd()
            })
        }
    }
    FxSlider("Mix", s.revMix, 0..100, "%") { s.revMix = it; upd() }
    FxSlider("Room size", s.revSize, 0..100, "%") { s.revSize = it; upd() }
    FxSlider("Decay", s.revDecay, 0..100, "%") { s.revDecay = it; upd() }
    FxSlider("Damping", s.revDamp, 0..100, "%") { s.revDamp = it; upd() }
    FxSlider("Pre-delay", s.revPre, 0..100, " ms") { s.revPre = it; upd() }
    Text(
        "Room size and pre-delay briefly clear the reverb tail when changed. Effects use some extra CPU.",
        style = MaterialTheme.typography.bodySmall,
    )
}

private val OUT_MODES = listOf("Off", "Limiter", "Hard clip")

@Composable
fun OutputControls() {
    val app = LocalContext.current.app
    val s = app.settings
    val upd = { push(s, app) }
    Text("After all effects", style = MaterialTheme.typography.bodyMedium)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OUT_MODES.forEachIndexed { i, label -> AppChoice(label, s.outMode == i, { s.outMode = i; upd() }) }
    }
    if (s.outMode != 0) FxSlider("Ceiling", s.ceilingDb, -12..0, " dB") { s.ceilingDb = it; upd() }
    if (s.outMode == 1) FxSlider("Release", s.limRelease, 20..1000, " ms") { s.limRelease = it; upd() }
    Text(
        when (s.outMode) {
            1 -> "Smoothly turns loud peaks down so nothing goes over the ceiling (2 ms look-ahead)."
            2 -> "Cuts peaks off at the ceiling. Louder and edgier than the limiter."
            else -> "No output processing."
        },
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
fun EffectsTab() {
    Section("Input gain, equalizer and bass") { EqControls() }
    Section("Volume levelling (ReplayGain)") { ReplayGainControls() }
    Section("Reverb") { ReverbControls() }
    Section("Output") { OutputControls() }
}

/** ReplayGain mode, pre-amp and the gain for songs without tags. */
@Composable
fun ReplayGainControls() {
    val app = LocalContext.current.app
    val s = app.settings
    val rg = app.replayGain
    var mode by remember { androidx.compose.runtime.mutableIntStateOf(s.rgMode) }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("Off", "Track", "Album").forEachIndexed { i, label ->
            AppChoice(label, mode == i, { mode = i; s.rgMode = i; rg.refresh() })
        }
    }
    if (mode != 0) {
        var pre by remember { androidx.compose.runtime.mutableIntStateOf(s.rgPreampDb) }
        var fb by remember { androidx.compose.runtime.mutableIntStateOf(s.rgFallbackDb) }
        FxSlider("Pre-amp", pre, -12..12, " dB") { pre = it; s.rgPreampDb = it; rg.refresh() }
        FxSlider("No tags", fb, -12..6, " dB") { fb = it; s.rgFallbackDb = it; rg.refresh() }
        Text(
            when {
                rg.untagged -> "This song has no ReplayGain tags, so the \"No tags\" gain is used."
                rg.appliedDb != null -> "Applied to this song: %+.1f dB".format(rg.appliedDb)
                else -> "Reads the song's own ReplayGain tags (MP3, FLAC, Ogg, M4A)."
            },
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (mode != 0) {
        val sc = app.loudnessScanner
        Text(
            if (sc.running) "Scanning: ${sc.done} of ${sc.total}" + (if (sc.failed > 0) " (${sc.failed} unreadable)" else "")
            else "${sc.scannedCount} songs measured" + (if (sc.failed > 0) ", ${sc.failed} unreadable" else ""),
            style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (sc.running) AppButton(onClick = { sc.cancel() }) { Text("Stop scan") }
            else AppButton(onClick = { sc.start() }) { Text("Scan library") }
            if (!sc.running && sc.scannedCount > 0) AppButton(onClick = { sc.clear() }, tonal = true) { Text("Clear scan") }
        }
        Text("Measures songs by decoding them in the background (about a second or two per song; keep the app open). Tags in the file are used first; the scan fills in songs without tags. Results are kept, so a later scan only does new songs.", style = MaterialTheme.typography.bodySmall)
    }
    Text(
        "Evens out loudness between songs using tags written by a tool such as foobar2000 or rsgain. Track gain levels each song; album gain keeps an album's own dynamics. Boosts are caught by the limiter so they don't clip.",
        style = MaterialTheme.typography.bodySmall,
    )
}
