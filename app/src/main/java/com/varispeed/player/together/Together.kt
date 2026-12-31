package com.varispeed.player.together

import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.varispeed.player.VarispeedApp
import com.varispeed.player.data.EXTRA_ALBUM_ID
import com.varispeed.player.data.EXTRA_STATS_KEY
import com.varispeed.player.data.Song
import com.varispeed.player.data.statsKeyOf
import com.varispeed.player.playback.QueueOps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/** Marks a queue item that came from the shared queue. */
private const val EXTRA_SHARED = "lt_k"
private const val WINDOW_STEP = 25
private const val WINDOW_SIZE = 125
private const val VERSION = 1

/** A song as it travels between phones: enough to find the same one, never the audio. */
private data class Shared(val title: String, val artist: String, val album: String, val durMs: Long, val online: String) {
    val key get() = statsKeyOf(title, artist)

    fun json(): JSONObject = JSONObject().put("t", title).put("a", artist).put("l", album).put("d", durMs).put("o", online)

    companion object {
        fun of(item: MediaItem): Shared {
            val md = item.mediaMetadata
            val id = item.mediaId
            return Shared(
                md.title?.toString().orEmpty(), md.artist?.toString().orEmpty(), md.albumTitle?.toString().orEmpty(),
                md.durationMs ?: 0L, if (id.startsWith("ytm:")) id.removePrefix("ytm:") else "",
            )
        }

        fun list(a: JSONArray?): List<Shared> = if (a == null) emptyList() else (0 until a.length().coerceAtMost(WINDOW_SIZE)).map {
            val o = a.getJSONObject(it)
            Shared(o.optString("t").take(300), o.optString("a").take(300), o.optString("l").take(300), o.optLong("d"), o.optString("o").take(500))
        }
    }
}

private data class HostState(val rev: Int, val index: Int, val pos: Long, val rate: Float, val playing: Boolean, val sentAt: Long)

/**
 * Listen together. The host's player is the truth: it sends what plays, where and how fast, and each listener's own
 * player follows with its own copy of the song. Only song names and positions travel between phones.
 */
@UnstableApi
class Together(private val app: VarispeedApp) {
    enum class Role { None, Host, Guest }

    var role by mutableStateOf(Role.None)
        private set
    var code by mutableStateOf("")
        private set
    var status by mutableStateOf("")
        private set
    /** Listeners (host) or everyone in the room (listener). */
    var members by mutableStateOf(listOf<String>())
        private set
    var everyoneControls by mutableStateOf(false)
        private set
    var sharedQueue by mutableStateOf(true)
        private set
    var showDialog by mutableStateOf(false)

    val isGuest get() = role == Role.Guest
    val active get() = role != Role.None

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sender = Executors.newSingleThreadExecutor()
    private var seal: Seal? = null
    private var links = listOf<Link>()
    private var job: Job? = null
    /** Bumped whenever a session starts or ends, so late callbacks from an old one are ignored. */
    private var session = 0
    private var myId = ""
    private var myName = ""
    private var busy = false // the engine itself is changing the player

    private val player get() = app.player

    // ---- host
    private var order = listOf<Int>()
    private var orderDirty = true
    private var slice = listOf<Int>() // window indices of the queue items last sent
    private var sent = listOf<Shared>()
    private var rev = 0
    private var seq = 0
    private var lastSend = 0L
    private val seen = LinkedHashMap<String, Pair<String, Long>>() // listener id to name and last contact

    // ---- listener
    private var offset = 0L // host clock minus ours
    private var bestRtt = Long.MAX_VALUE
    private var rttAge = 0
    private var latest: HostState? = null
    private var queueRev = -1
    private var lastHeard = 0L
    private var localPause = false
    private var holdUntil = 0L // our own command is on its way: don't fight it
    private var seekSettle = 0L
    private var seekCost = 250L
    private var nudging = false
    private var previousQueue = 0L
    private var sharedQueueId = 0L
    private var previousRate = 1f
    private var failed = HashSet<String>()

    private val listener = object : Player.Listener {
        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            orderDirty = true
            if (role == Role.Guest && !busy && reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) scope.launch { guestQueueEdited() }
            if (role == Role.Host) scope.launch { hostPush() }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            orderDirty = true
            if (role == Role.Host) scope.launch { hostPush() }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (role == Role.Host) scope.launch { hostPush() }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (role == Role.Host) scope.launch { hostPush() }
            if (role != Role.Guest || busy) return
            val tapped = reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
            if (tapped && everyoneControls) {
                localPause = false
                command(if (playWhenReady) "play" else "pause")
            } else {
                // Stopped on this phone only (not allowed to control, or headphones pulled out): stay stopped until played again.
                localPause = !playWhenReady
                seekSettle = 0L
            }
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (reason != Player.DISCONTINUITY_REASON_SEEK) return
            if (role == Role.Host) scope.launch { hostPush() }
            if (role != Role.Guest || busy) return
            if (!everyoneControls) { toast("Only the host can do that"); return }
            val item = player.currentMediaItem ?: return
            val k = item.mediaMetadata.extras?.getString(EXTRA_SHARED) ?: return
            if (newPosition.mediaItemIndex != oldPosition.mediaItemIndex) command("jump") { put("k", k).put("n", newPosition.mediaItemIndex) }
            else command("seek") { put("k", k).put("pos", newPosition.positionMs) }
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            if (role == Role.Guest) player.currentMediaItem?.mediaId?.let { failed.add(it); toast("Couldn't get this song here") }
        }
    }

    // ---- starting and leaving ------------------------------------------------------------------

    private fun begin(r: Role, room: String, name: String) {
        myId = java.util.UUID.randomUUID().toString().take(12)
        myName = name.trim().take(30).ifEmpty { if (r == Role.Host) "Host" else "Listener" }
        app.settings.ltName = name.trim().take(30)
        role = r
        code = room
        status = "Connecting…"
        members = emptyList()
        everyoneControls = false
        sharedQueue = true
        player.addListener(listener)
        player.setWakeMode(C.WAKE_MODE_NETWORK)
    }

    fun host(name: String) {
        if (active) return
        val relay = (0 until RELAYS.size).random()
        val room = RoomCode.make(relay)
        begin(Role.Host, room, name)
        seen.clear()
        orderDirty = true
        sent = emptyList()
        rev = 0
        val mine = ++session
        job = scope.launch {
            val s = withContext(Dispatchers.Default) { Seal(room) }
            if (mine != session) return@launch
            seal = s
            val made = ArrayList<Link>()
            val receive = { data: ByteArray -> incoming(mine, s, data) }
            runCatching { made.add(LanHost(app, s.topic, receive)) }
            if (!app.settings.offlineMode) {
                made.add(
                    RelayLink(relay, "musivar/lt/${s.topic}/up", "musivar/lt/${s.topic}/down", receive) { up ->
                        scope.launch { if (mine == session) status = if (up) "Ready: share the code" else "Relay lost, reconnecting…" }
                    },
                )
            }
            links = made
            if (app.settings.offlineMode) status = "Offline mode: same Wi-Fi only"
            while (isActive) {
                hostTick()
                delay(500)
            }
        }
    }

    fun join(typed: String, name: String) {
        if (active) return
        val room = RoomCode.parse(typed) ?: return toast("That code doesn't look right (8 characters)")
        previousQueue = app.queues.currentId
        previousRate = player.playbackParameters.speed
        begin(Role.Guest, room, name)
        bestRtt = Long.MAX_VALUE
        latest = null
        queueRev = -1
        localPause = false
        holdUntil = 0L
        seekSettle = 0L
        nudging = false
        failed = HashSet()
        lastHeard = 0L
        busy = true
        app.queues.create("Listening together")
        sharedQueueId = app.queues.currentId
        player.shuffleModeEnabled = false
        busy = false
        app.tracker.onUserRate = { r -> if (everyoneControls) command("rate") { put("v", r) } else toast("Only the host can change the speed") }
        val mine = ++session
        job = scope.launch {
            val s = withContext(Dispatchers.Default) { Seal(room) }
            if (mine != session) return@launch
            seal = s
            val receive = { data: ByteArray -> incoming(mine, s, data) }
            status = "Looking on this Wi-Fi…"
            val lan = withContext(Dispatchers.IO) {
                LanGuest.find(s.topic, receive) { scope.launch { if (mine == session) lostWifi(s, room, mine) } }
            }
            if (mine != session) { lan?.close(); return@launch }
            if (lan != null) {
                links = listOf(lan)
                status = "Connected over Wi-Fi"
            } else if (!app.settings.offlineMode) {
                useRelay(s, room, mine)
            } else {
                leave("Not found on this Wi-Fi (offline mode is on)")
                return@launch
            }
            var n = 0
            while (isActive) {
                // Frequent clock checks at first, then every few seconds; they also tell the host we are still here.
                if (n < 6 || n % 6 == 0) send("ping") { put("t0", SystemClock.elapsedRealtime()) }
                if (queueRev < 0 && n % 4 == 0) send("hello")
                n++
                guestTick()
                delay(500)
            }
        }
    }

    private fun useRelay(s: Seal, room: String, mine: Int) {
        status = "Connecting through the internet…"
        links = listOf(
            RelayLink(RoomCode.relayOf(room), "musivar/lt/${s.topic}/down", "musivar/lt/${s.topic}/up", { incoming(mine, s, it) }) { up ->
                scope.launch {
                    if (mine != session) return@launch
                    status = if (up) "Connected over the internet" else "Relay lost, reconnecting…"
                    if (up) send("hello")
                }
            },
        )
    }

    private fun lostWifi(s: Seal, room: String, mine: Int) {
        links.forEach { it.close() }
        links = emptyList()
        if (app.settings.offlineMode) leave("The Wi-Fi connection was lost") else useRelay(s, room, mine)
    }

    fun leave(why: String? = null) {
        if (!active) return
        val was = role
        if (was == Role.Host) send("end") else send("bye")
        val closing = links
        // Let the goodbye go out before the connections close.
        sender.execute { Thread.sleep(300); closing.forEach { it.close() } }
        session++
        job?.cancel()
        links = emptyList()
        seal = null
        player.removeListener(listener)
        player.setWakeMode(C.WAKE_MODE_LOCAL)
        app.tracker.onUserRate = null
        role = Role.None
        status = ""
        members = emptyList()
        latest = null
        if (was == Role.Guest) {
            player.pause()
            // Back to the queue from before, and throw the shared one away.
            if (app.queues.currentId == sharedQueueId) {
                app.queues.switchTo(previousQueue)
                player.pause()
            }
            app.queues.delete(sharedQueueId)
            player.setPlaybackSpeed(previousRate)
        }
        why?.let { toast(it) }
    }

    fun setEveryone(on: Boolean) { if (role == Role.Host) { everyoneControls = on; hostPush(force = true) } }
    fun setShared(on: Boolean) { if (role == Role.Host) { sharedQueue = on; hostPush(force = true) } }

    // ---- messages ------------------------------------------------------------------------------

    private fun send(type: String, to: String? = null, fill: JSONObject.() -> Unit = {}) {
        val s = seal ?: return
        val o = JSONObject().put("v", VERSION).put("y", type).put("from", myId).put("name", myName)
        if (to != null) o.put("to", to)
        o.fill()
        val targets = links
        if (targets.isEmpty()) return
        sender.execute {
            val data = s.seal(o.toString().toByteArray())
            targets.forEach { it.send(data) }
        }
    }

    /** Called on a network thread. */
    private fun incoming(mine: Int, s: Seal, data: ByteArray) {
        val o = runCatching { JSONObject(String(s.open(data) ?: return)) }.getOrNull() ?: return
        scope.launch {
            if (mine != session || o.optInt("v") != VERSION || o.optString("from") == myId) return@launch
            val to = o.optString("to")
            if (to.isNotEmpty() && to != myId) return@launch
            runCatching { if (role == Role.Host) hostReceive(o) else if (role == Role.Guest) guestReceive(o) }
        }
    }

    // ---- host ----------------------------------------------------------------------------------

    private fun hostReceive(o: JSONObject) {
        val from = o.optString("from")
        val name = o.optString("name").take(30)
        val now = SystemClock.elapsedRealtime()
        val isNew = from !in seen
        if (o.optString("y") == "bye") {
            seen.remove(from)
            updateMembers()
            return
        }
        if (isNew && seen.size >= 30) return
        seen[from] = name to now
        if (isNew) { updateMembers(); toast("$name joined") }
        when (o.optString("y")) {
            "ping" -> send("pong", from) { put("t0", o.optLong("t0")).put("t1", SystemClock.elapsedRealtime()) }
            "hello" -> { sent = emptyList(); hostPush(force = true) }
            "cmd" -> if (everyoneControls) hostCommand(o)
            "add" -> if (sharedQueue || everyoneControls) hostAdd(o, name)
        }
    }

    private fun updateMembers() {
        members = seen.values.map { it.first }
    }

    private fun hostCommand(o: JSONObject) {
        val k = o.optString("k")
        val n = o.optInt("n", -1)
        fun at(): Int? = slice.getOrNull(n)?.takeIf { it < player.mediaItemCount && sent.getOrNull(n)?.key == k }
        when (o.optString("c")) {
            "play" -> player.play()
            "pause" -> player.pause()
            "seek" -> if (player.currentMediaItem?.let { Shared.of(it).key } == k) player.seekTo(o.optLong("pos").coerceAtLeast(0))
            "jump" -> at()?.let { player.seekTo(it, 0L) }
            "rate" -> o.optDouble("v").takeIf { it > 0 }?.let { app.tracker.applyRate(it); app.tracker.persistRate() }
            "remove" -> at()?.let { player.removeMediaItem(it) }
        }
        hostPush(force = true)
    }

    private fun hostAdd(o: JSONObject, name: String) {
        val songs = Shared.list(o.optJSONArray("items")).take(50)
        if (songs.isEmpty()) return
        val items = songs.map { itemFor(it, shared = false) }
        val next = o.optBoolean("next")
        val at = player.currentMediaItemIndex
        QueueOps.insert(player, items, next)
        if (o.optBoolean("now") && everyoneControls && player.mediaItemCount > at + 1) {
            val i = (0 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it) == items[0] }
            if (i != null) { player.seekTo(i, 0L); player.play() }
        }
        toast(if (songs.size == 1) "$name added ${songs[0].title}" else "$name added ${songs.size} songs")
        hostPush(force = true)
    }

    private fun hostTick() {
        val now = SystemClock.elapsedRealtime()
        if (seen.values.removeAll { now - it.second > 20_000 }) updateMembers()
        if (now - lastSend >= 2000) hostPush(force = true)
    }

    /** Sends the queue around the playing song (when it changed) and what the player is doing. */
    private fun hostPush(force: Boolean = false) {
        if (role != Role.Host) return
        val count = player.mediaItemCount
        if (orderDirty) {
            order = if (player.shuffleModeEnabled) QueueOps.shuffleOrder(player) else (0 until count).toList()
            orderDirty = false
        }
        val cur = player.currentMediaItemIndex
        val pos = order.indexOf(cur).coerceAtLeast(0)
        val base = ((pos / WINDOW_STEP - 1) * WINDOW_STEP).coerceAtLeast(0)
        slice = order.subList(base.coerceAtMost(order.size), (base + WINDOW_SIZE).coerceAtMost(order.size)).filter { it < count }
        val songs = slice.map { Shared.of(player.getMediaItemAt(it)) }
        val changed = songs != sent
        if (changed) {
            sent = songs
            rev++
        }
        if (changed || force) {
            // With the state every two seconds the queue is repeated too now and then, in case one was lost.
            if (changed || seq % 5 == 0) send("queue") { put("rev", rev).put("items", JSONArray(sent.map { it.json() })) }
        }
        lastSend = SystemClock.elapsedRealtime()
        seq++
        send("state") {
            put("rev", rev).put("i", slice.indexOf(cur)).put("pos", player.currentPosition).put("rate", player.playbackParameters.speed.toDouble())
            put("playing", player.isPlaying).put("at", SystemClock.elapsedRealtime())
            put("everyone", everyoneControls).put("shared", sharedQueue)
            put("members", JSONArray(listOf(myName) + members))
        }
    }

    // ---- listener ------------------------------------------------------------------------------

    private fun guestReceive(o: JSONObject) {
        when (o.optString("y")) {
            "pong" -> {
                val t0 = o.optLong("t0")
                val t2 = SystemClock.elapsedRealtime()
                val rtt = t2 - t0
                // The quickest round trip gives the best estimate; old estimates are let go so a clock can be corrected.
                if (rtt in 0..10_000 && (rtt <= bestRtt || rttAge++ > 20)) {
                    bestRtt = rtt
                    rttAge = 0
                    offset = o.optLong("t1") - (t0 + t2) / 2
                }
                lastHeard = t2
            }
            "queue" -> {
                val r = o.optInt("rev")
                if (r != queueRev) { applyQueue(Shared.list(o.optJSONArray("items"))); queueRev = r }
                lastHeard = SystemClock.elapsedRealtime()
            }
            "state" -> {
                lastHeard = SystemClock.elapsedRealtime()
                everyoneControls = o.optBoolean("everyone")
                sharedQueue = o.optBoolean("shared")
                o.optJSONArray("members")?.let { a -> members = (0 until a.length().coerceAtMost(31)).map { a.getString(it) } }
                latest = HostState(o.optInt("rev"), o.optInt("i"), o.optLong("pos"), o.optDouble("rate", 1.0).toFloat(), o.optBoolean("playing"), o.optLong("at"))
                if (latest!!.rev != queueRev) send("hello")
                guestTick()
            }
            "end" -> leave("The host ended the session")
        }
    }

    /** Changes the listener's queue to match, leaving the playing song alone where possible. */
    private fun applyQueue(songs: List<Shared>) {
        busy = true
        try {
            val cur = player.currentMediaItem
            val curKey = cur?.mediaMetadata?.extras?.getString(EXTRA_SHARED)
            val wantIndex = latest?.index ?: 0
            var keep = songs.indices.filter { songs[it].key == curKey }.minByOrNull { kotlin.math.abs(it - wantIndex) } ?: -1
            val items = songs.map { itemFor(it, shared = true) }
            if (keep >= 0) {
                val at = player.currentMediaItemIndex
                if (at + 1 < player.mediaItemCount) player.removeMediaItems(at + 1, player.mediaItemCount)
                if (at > 0) player.removeMediaItems(0, at)
                if (keep > 0) player.addMediaItems(0, items.subList(0, keep))
                if (keep + 1 < items.size) player.addMediaItems(items.subList(keep + 1, items.size))
            } else {
                player.setMediaItems(items, wantIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)), 0L)
                player.prepare()
            }
        } finally {
            busy = false
        }
    }

    private fun guestTick() {
        val now = SystemClock.elapsedRealtime()
        val st = latest
        if (st == null) {
            if (status.startsWith("Connected") && lastHeard == 0L) status = "$status, waiting for the host…"
            return
        }
        if (now - lastHeard > 15_000) { status = "Nothing from the host for a while…"; return }
        status = status.substringBefore(", waiting").let { if (it.startsWith("Nothing")) "Connected again" else it }
        if (st.rev != queueRev || st.index < 0 || st.index >= player.mediaItemCount || now < holdUntil) return
        val item = player.getMediaItemAt(st.index)
        if (item.mediaId in failed) return
        busy = true
        try {
            val play = st.playing && !localPause
            val delayMs = app.settings.ltDelayMs.toLong()
            fun target() = Sync.target(st.pos + if (st.playing) (delayMs * st.rate).toLong() else 0L, st.sentAt, SystemClock.elapsedRealtime() + offset, st.rate, st.playing)
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            // This phone reached the end of the song a moment before the host's "next song" arrived: don't jump back.
            val length = item.mediaMetadata.durationMs
            if (play && player.currentMediaItemIndex == st.index + 1 && length != null && target() > length - 2000) return
            if (player.currentMediaItemIndex != st.index) {
                player.seekTo(st.index, target() + if (play) seekCost else 0L)
                seekSettle = now + 2500
                nudging = false
            }
            if (player.playWhenReady != play) player.playWhenReady = play
            var speed = st.rate
            if (play && player.playbackState == Player.STATE_READY && now >= seekSettle) {
                val drift = player.currentPosition - target()
                if (kotlin.math.abs(drift) > Sync.SEEK_MS) {
                    // Learn how long this phone takes to start again after a jump, and jump that much further next time.
                    if (seekSettle > 0 && kotlin.math.abs(drift) < 4000) seekCost = (seekCost - drift / 2).coerceIn(0, 2000)
                    player.seekTo((target() + seekCost).coerceAtLeast(0))
                    seekSettle = now + 2500
                    nudging = false
                } else {
                    val f = Sync.nudge(drift, nudging)
                    nudging = f != 1f
                    speed = st.rate * f
                }
            } else if (!play && player.playbackState == Player.STATE_READY && kotlin.math.abs(player.currentPosition - target()) > 400 && !localPause) {
                player.seekTo(target())
            } else if (nudging) {
                speed = player.playbackParameters.speed
            }
            if (kotlin.math.abs(player.playbackParameters.speed - speed) > 0.0004f) player.setPlaybackSpeed(speed)
        } finally {
            busy = false
        }
    }

    private fun command(c: String, fill: JSONObject.() -> Unit = {}) {
        holdUntil = SystemClock.elapsedRealtime() + 1500
        send("cmd") { put("c", c); fill() }
    }

    /** The listener added or removed songs with the app's usual buttons: pass that on to the host. */
    private fun guestQueueEdited() {
        if (role != Role.Guest || busy) return
        val items = List(player.mediaItemCount) { player.getMediaItemAt(it) }
        val added = items.withIndex().filter { it.value.mediaMetadata.extras?.getString(EXTRA_SHARED) == null }
        if (added.isNotEmpty()) {
            val next = added.first().index == player.currentMediaItemIndex + 1
            busy = true
            added.reversed().forEach { player.removeMediaItem(it.index) }
            busy = false
            guestAdd(added.map { it.value }, next, playNow = false)
        }
        queueRev = -1 // ask for the host's queue again, which undoes anything we are not allowed to change
        send("hello")
    }

    private fun guestAdd(items: List<MediaItem>, next: Boolean, playNow: Boolean) {
        if (!sharedQueue && !everyoneControls) return toast("The host has turned off the shared queue")
        send("add") { put("items", JSONArray(items.take(50).map { Shared.of(it).json() })).put("next", next).put("now", playNow) }
        toast(if (items.size == 1) "Added to the shared queue" else "${items.size.coerceAtMost(50)} songs added to the shared queue")
    }

    /** A listener tapped a song to play it: it goes into the shared queue instead. */
    fun onGuestPlay(items: List<MediaItem>, index: Int) {
        val item = items.getOrNull(index) ?: return
        guestAdd(listOf(item), next = true, playNow = true)
    }

    // ---- finding the song on this phone --------------------------------------------------------

    private var library: Map<String, List<Song>> = emptyMap()
    private var librarySource: Any? = null

    /** This phone's copy of the song; else its known online version; else a search made when it is about to play. */
    private fun itemFor(s: Shared, shared: Boolean): MediaItem {
        val songs = app.queues.library
        if (songs !== librarySource) {
            librarySource = songs
            library = songs.values.filter { !it.isOnline }.groupBy { it.statsKey }
        }
        val mine = library[s.key]?.minByOrNull { kotlin.math.abs(it.durationMs - s.durMs) }
        val base = if (mine != null) mine.toMediaItem() else {
            val extras = Bundle().apply { putString(EXTRA_STATS_KEY, s.key); putLong(EXTRA_ALBUM_ID, -1L) }
            val uri = if (s.online.isNotEmpty()) "ytm:${s.online}" else "ltq:" + Uri.encode("${s.artist} ${s.title}".trim()) + "#" + (s.durMs / 1000)
            MediaItem.Builder()
                .setMediaId(if (s.online.isNotEmpty()) "ytm:${s.online}" else "ltq:${s.key}")
                .setUri(Uri.parse(uri))
                .setMediaMetadata(
                    MediaMetadata.Builder().setTitle(s.title).setArtist(s.artist).setAlbumTitle(s.album)
                        .also { if (s.durMs > 0) it.setDurationMs(s.durMs) }
                        .also { if (s.online.isNotEmpty()) it.setArtworkUri(Uri.parse(com.varispeed.player.ytdl.Stream.thumbFor(s.online))) }
                        .setExtras(extras).build(),
                )
                .build()
        }
        if (!shared) return base
        val extras = Bundle(base.mediaMetadata.extras ?: Bundle()).apply { putString(EXTRA_SHARED, s.key) }
        return base.buildUpon().setMediaMetadata(base.mediaMetadata.buildUpon().setExtras(extras).build()).build()
    }

    private fun toast(text: String) = Toast.makeText(app, text, Toast.LENGTH_SHORT).show()
}
