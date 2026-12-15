package com.varispeed.player.data

import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** What a rule looks at. */
enum class RuleField(val label: String, val kind: Int) { // kind: 0 text, 1 number, 2 yes/no
    Title("Title", 0), Artist("Artist", 0), Album("Album", 0), Genre("Genre", 0), Folder("Folder", 0),
    Year("Year", 1), Plays("Play count", 1), LengthMin("Length (minutes)", 1),
    AddedDays("Added (days ago)", 1), PlayedDays("Last played (days ago)", 1),
    Favorite("Favorite", 2), SavedSpeed("Has saved speed", 2),
}

enum class RuleOp(val label: String) {
    Contains("contains"), NotContains("doesn't contain"), Is("is"),
    Gt("more than"), Lt("less than"), Eq("equals"),
    Yes("yes"), No("no");
    companion object {
        fun forKind(kind: Int) = when (kind) {
            0 -> listOf(Contains, NotContains, Is)
            1 -> listOf(Gt, Lt, Eq)
            else -> listOf(Yes, No)
        }
    }
}

data class Rule(val field: RuleField = RuleField.Artist, val op: RuleOp = RuleOp.Contains, val value: String = "")

enum class RuleOrder(val label: String) { Artist("Artist"), Title("Title"), MostPlayed("Most played"), RecentlyPlayed("Recently played"), Newest("Newest added"), Random("Random (stays the same each day)"), Longest("Longest first") }

data class RuleList(
    val id: Long,
    val name: String,
    val matchAll: Boolean = true,
    val rules: List<Rule> = listOf(Rule()),
    val order: RuleOrder = RuleOrder.Artist,
    val limit: Int = 0, // 0 = no limit
)

private const val DAY_MS = 86_400_000L

private fun Rule.matches(s: Song, stats: Map<String, StatsEntity>, favs: Set<String>, now: Long): Boolean {
    val v = value.trim()
    fun text(t: String) = when (op) {
        RuleOp.Contains -> v.isEmpty() || normalizeForSearch(t).contains(normalizeForSearch(v))
        RuleOp.NotContains -> v.isEmpty() || !normalizeForSearch(t).contains(normalizeForSearch(v))
        else -> t.trim().equals(v, true)
    }
    fun num(n: Double): Boolean {
        val x = v.replace(',', '.').toDoubleOrNull() ?: return true // an empty number rule doesn't filter
        return when (op) { RuleOp.Gt -> n > x; RuleOp.Lt -> n < x; else -> n == x }
    }
    fun yn(b: Boolean) = if (op == RuleOp.No) !b else b
    val st = stats[s.statsKey]
    return when (field) {
        RuleField.Title -> text(s.title)
        RuleField.Artist -> text(s.artist)
        RuleField.Album -> text(s.album)
        RuleField.Genre -> text(s.genre)
        RuleField.Folder -> text(s.folder)
        RuleField.Year -> num(s.year.toDouble())
        RuleField.Plays -> num((st?.playCount ?: 0).toDouble())
        RuleField.LengthMin -> num(s.durationMs / 60000.0)
        RuleField.AddedDays -> s.dateAdded > 0 && num((now - s.dateAdded * 1000) / DAY_MS.toDouble())
        // Never played counts as "a very long time ago".
        RuleField.PlayedDays -> num(if ((st?.lastPlayed ?: 0L) <= 0L) 1e9 else (now - st!!.lastPlayed) / DAY_MS.toDouble())
        RuleField.Favorite -> yn(s.statsKey in favs)
        RuleField.SavedSpeed -> yn(st?.rate?.let { kotlin.math.abs(it - 1.0) > 0.0005 } == true)
    }
}

fun ruleListSongs(l: RuleList, songs: List<Song>, stats: Map<String, StatsEntity>, favs: Set<String>, now: Long = System.currentTimeMillis()): List<Song> {
    val active = l.rules
    val hit = songs.filter { s ->
        active.isEmpty() || if (l.matchAll) active.all { it.matches(s, stats, favs, now) } else active.any { it.matches(s, stats, favs, now) }
    }.distinctBy { it.path }
    fun pc(s: Song) = stats[s.statsKey]?.playCount ?: 0
    fun lp(s: Song) = stats[s.statsKey]?.lastPlayed ?: 0L
    val sorted = when (l.order) {
        RuleOrder.Artist -> hit.sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.disc }, { it.trackNo }))
        RuleOrder.Title -> hit.sortedBy { it.title.lowercase() }
        RuleOrder.MostPlayed -> hit.sortedByDescending { pc(it) }
        RuleOrder.RecentlyPlayed -> hit.sortedByDescending { lp(it) }
        RuleOrder.Newest -> hit.sortedByDescending { it.dateAdded }
        RuleOrder.Longest -> hit.sortedByDescending { it.durationMs }
        RuleOrder.Random -> hit.shuffled(java.util.Random(now / DAY_MS + l.id))
    }
    return if (l.limit > 0) sorted.take(l.limit) else sorted
}

fun ruleSummary(l: RuleList): String =
    l.rules.joinToString(if (l.matchAll) " and " else " or ") { r ->
        when (r.field.kind) {
            2 -> "${r.field.label.lowercase()}: ${r.op.label}"
            else -> "${r.field.label.lowercase()} ${r.op.label} ${r.value.trim()}"
        }
    }.ifBlank { "All songs" }

/** User-made smart playlists, kept in one small JSON file. */
class RuleLists(private val file: File) {
    val lists = mutableStateListOf<RuleList>().also { it.addAll(load()) }

    fun byId(id: Long) = lists.firstOrNull { it.id == id }
    fun newId() = (lists.maxOfOrNull { it.id } ?: 0L) + 1

    fun upsert(l: RuleList) {
        val i = lists.indexOfFirst { it.id == l.id }
        if (i >= 0) lists[i] = l else lists.add(l)
        save()
    }

    fun remove(id: Long) { lists.removeAll { it.id == id }; save() }

    private fun save() {
        runCatching {
            val arr = JSONArray()
            lists.forEach { l ->
                arr.put(JSONObject().put("id", l.id).put("name", l.name).put("all", l.matchAll).put("order", l.order.name).put("limit", l.limit)
                    .put("rules", JSONArray().also { ra -> l.rules.forEach { r -> ra.put(JSONObject().put("f", r.field.name).put("o", r.op.name).put("v", r.value)) } }))
            }
            file.writeText(JSONObject().put("version", 1).put("lists", arr).toString())
        }
    }

    private fun load(): List<RuleList> = runCatching {
        if (!file.exists()) return emptyList()
        val arr = JSONObject(file.readText()).getJSONArray("lists")
        (0 until arr.length()).mapNotNull { i ->
            runCatching {
                val o = arr.getJSONObject(i)
                val ra = o.getJSONArray("rules")
                RuleList(
                    o.getLong("id"), o.getString("name"), o.optBoolean("all", true),
                    (0 until ra.length()).mapNotNull { j ->
                        runCatching {
                            val r = ra.getJSONObject(j)
                            Rule(RuleField.valueOf(r.getString("f")), RuleOp.valueOf(r.getString("o")), r.optString("v"))
                        }.getOrNull()
                    },
                    runCatching { RuleOrder.valueOf(o.optString("order")) }.getOrDefault(RuleOrder.Artist), o.optInt("limit", 0),
                )
            }.getOrNull()
        }
    }.getOrDefault(emptyList())
}
