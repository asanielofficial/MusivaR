package com.varispeed.player.data

import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLDecoder
import java.util.zip.ZipInputStream
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Reads a Musicolet backup (.zip): its files are Blowfish-ECB encrypted with a fixed key, and inside are SQLite databases
 * (play counts) and JSON (favorites, playlists). The result is a MusivaR backup JSON that [Backup.import] merges as usual.
 */
object MusicoletImport {
    private val KEY = "JSTMUSIC_2".toByteArray()

    fun looksLikeZip(b: ByteArray) = b.size > 4 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()

    private fun decrypt(b: ByteArray): ByteArray? {
        if (b.isEmpty() || b.size % 8 != 0) return null
        val c = Cipher.getInstance("Blowfish/ECB/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(KEY, "Blowfish"))
        val p = c.doFinal(b)
        val pad = p.last().toInt()
        return if (pad in 1..8 && p.size >= pad && (1..pad).all { p[p.size - it].toInt() == pad }) p.copyOf(p.size - pad) else p
    }

    private fun readZip(bytes: ByteArray): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.isDirectory) out[e.name.substringAfterLast('/')] = z.readBytes()
            }
        }
        return out
    }

    /** A Musicolet song address as a file path, so playlists can find the songs. */
    private fun pathOf(u: String): String {
        fun dec(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)
        if (u.startsWith("musicolet://")) {
            val q = u.substringAfter('?').split('&').associate { it.substringBefore('=') to dec(it.substringAfter('=', "")) }
            val vol = q["p_v"] ?: "primary"
            val root = if (vol == "primary") "/storage/emulated/0" else "/storage/$vol"
            return listOf(root, q["p_rp"].orEmpty().trim('/'), q["p_dn"].orEmpty()).filter { it.isNotEmpty() }.joinToString("/")
        }
        if (u.startsWith("content://")) {
            val doc = dec(u.substringAfter("/document/", ""))
            val vol = doc.substringBefore(':')
            val rel = doc.substringAfter(':', "")
            val root = if (vol == "primary") "/storage/emulated/0" else "/storage/$vol"
            return "$root/$rel"
        }
        return u
    }

    fun convert(zip: ByteArray, tmpDir: File): JSONObject {
        val files = readZip(zip)
        val root = JSONObject().put("version", 2)
        val dec = HashMap<String, ByteArray>()
        for ((n, b) in files) if (n != "hash") decrypt(b)?.let { dec[n] = it }
        if (dec.isEmpty()) error("This doesn't look like a Musicolet backup")

        val stats = JSONArray()
        dec["DB_SONGS_LOG"]?.let { db ->
            val f = File(tmpDir, "musicolet-" + System.nanoTime() + ".db")
            try {
                f.writeBytes(db)
                SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY).use { d ->
                    val agg = LinkedHashMap<String, JSONObject>()
                    d.rawQuery("select COL_TITLE, COL_ARTIST, COL_NUM_PLAYED, COL_LAST_PLAYED from TABLE_SONGS where COL_NUM_PLAYED > 0 or COL_LAST_PLAYED > 0", null).use { c ->
                        while (c.moveToNext()) {
                            val t = (c.getString(0) ?: "").trim()
                            if (t.isEmpty()) continue
                            val a = (c.getString(1) ?: "").trim().ifEmpty { "Unknown artist" }
                            val e = agg.getOrPut(t.lowercase() + "\u0000" + a.lowercase()) {
                                JSONObject().put("title", t).put("artist", a).put("playCount", 0).put("lastPlayed", 0L)
                            }
                            e.put("playCount", e.getInt("playCount") + c.getInt(2))
                            e.put("lastPlayed", maxOf(e.getLong("lastPlayed"), c.getLong(3)))
                        }
                    }
                    agg.values.forEach { stats.put(it) }
                }
            } finally {
                f.delete()
            }
        }
        root.put("stats", stats)

        val favs = JSONArray()
        dec["0.favs"]?.let { b ->
            val j = JSONObject(b.decodeToString())
            val t = j.optJSONArray("S_T"); val a = j.optJSONArray("S_AR")
            if (t != null && a != null) for (i in 0 until minOf(t.length(), a.length())) favs.put(JSONArray().put(t.getString(i)).put(a.getString(i)))
        }
        root.put("favoriteSongs", favs)

        val lists = JSONArray()
        for ((n, b) in dec) {
            if (!n.endsWith(".mpl")) continue
            val p = runCatching { JSONObject(b.decodeToString()).optJSONArray("S_P") }.getOrNull() ?: continue
            val paths = JSONArray()
            for (i in 0 until p.length()) paths.put(pathOf(p.getString(i)))
            lists.put(JSONObject().put("name", n.removeSuffix(".mpl")).put("paths", paths))
        }
        root.put("playlists", lists)
        return root
    }
}
