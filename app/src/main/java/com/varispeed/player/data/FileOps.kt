package com.varispeed.player.data

import java.io.File

/** Delete, rename, move and create on the real files. Callers update playlists and rescan the media store from [Out]. */
object FileOps {
    class Out(val message: String, val scan: List<String> = emptyList(), val repaths: List<Pair<String, String>> = emptyList())

    private fun clean(name: String) = name.replace('/', '-').replace('\u0000', ' ').trim().trim('.')

    private fun lrc(f: File) = File(f.parentFile, f.nameWithoutExtension + ".lrc").takeIf { it.isFile }

    private fun relocate(src: File, target: File): Boolean {
        if (target.exists()) return false
        if (src.renameTo(target)) return true
        // Across storage volumes renameTo fails, so copy and then remove.
        return runCatching {
            if (src.isDirectory) { src.copyRecursively(target, overwrite = false) && src.deleteRecursively() }
            else { src.copyTo(target, overwrite = false); src.delete() }
        }.getOrDefault(false)
    }

    fun underFolder(songs: List<Song>, dir: String) = songs.filter { !it.isOnline && (it.folder == dir || it.folder.startsWith("$dir/")) }

    fun delete(songs: List<Song>): Out {
        val local = songs.filter { !it.isOnline }
        val scan = ArrayList<String>()
        var n = 0
        for (s in local) {
            val f = File(s.path)
            val side = lrc(f)
            if (f.delete()) { n++; scan += s.path; side?.delete() }
        }
        return Out(if (n == local.size) "Deleted $n song${if (n == 1) "" else "s"}" else "Deleted $n of ${local.size}; the rest couldn't be removed", scan)
    }

    fun renameSong(s: Song, newBase: String): Out {
        val f = File(s.path)
        val base = clean(newBase)
        if (base.isEmpty()) return Out("Name can't be empty")
        val target = File(f.parentFile, if (f.extension.isEmpty()) base else "$base.${f.extension}")
        if (target.path == f.path) return Out("Name unchanged")
        if (target.exists()) return Out("A file with that name already exists")
        val side = lrc(f)
        if (!f.renameTo(target)) return Out("Couldn't rename the file")
        side?.renameTo(File(f.parentFile, "$base.lrc"))
        return Out("Renamed to ${target.name}", listOf(s.path, target.path), listOf(s.path to target.path))
    }

    fun moveSongs(songs: List<Song>, dest: File): Out {
        val scan = ArrayList<String>()
        val re = ArrayList<Pair<String, String>>()
        var n = 0
        var skipped = 0
        for (s in songs.filter { !it.isOnline }) {
            val f = File(s.path)
            val t = File(dest, f.name)
            if (t.path == f.path) continue
            val side = lrc(f)
            if (relocate(f, t)) {
                n++; scan += s.path; scan += t.path; re += s.path to t.path
                side?.let { relocate(it, File(dest, it.name)) }
            } else skipped++
        }
        return Out("Moved $n song${if (n == 1) "" else "s"}" + if (skipped > 0) "; $skipped skipped (name already taken)" else "", scan, re)
    }

    private fun relocateDir(dir: File, target: File, songs: List<Song>): Out {
        if (target.path == dir.path) return Out("Name unchanged")
        if (target.path.startsWith(dir.path + "/")) return Out("Can't move a folder into itself")
        if (target.exists()) return Out("A folder with that name already exists there")
        val under = underFolder(songs, dir.path)
        if (!relocate(dir, target)) return Out("Couldn't move the folder")
        val re = under.map { it.path to target.path + it.path.removePrefix(dir.path) }
        return Out("Moved ${dir.name} to ${target.parent}", re.flatMap { listOf(it.first, it.second) }, re)
    }

    fun renameFolder(path: String, newName: String, songs: List<Song>): Out {
        val dir = File(path)
        val name = clean(newName)
        if (name.isEmpty()) return Out("Name can't be empty")
        val o = relocateDir(dir, File(dir.parentFile, name), songs)
        return if (o.repaths.isNotEmpty() || o.message.startsWith("Moved")) Out("Renamed to $name", o.scan, o.repaths) else o
    }

    fun moveFolder(path: String, dest: File, songs: List<Song>): Out {
        val dir = File(path)
        return relocateDir(dir, File(dest, dir.name), songs)
    }

    fun deleteFolder(path: String, songs: List<Song>): Out {
        val dir = File(path)
        val scan = underFolder(songs, path).map { it.path }
        return if (dir.deleteRecursively()) Out("Deleted ${dir.name}", scan) else Out("Some files in ${dir.name} couldn't be removed", scan)
    }

    fun newFolder(parent: String, name: String): Out {
        val n = clean(name)
        if (n.isEmpty()) return Out("Name can't be empty")
        val d = File(parent, n)
        if (d.exists()) return Out("That folder already exists")
        return Out(if (d.mkdirs()) "Created $n" else "Couldn't create the folder")
    }

    /** Number of files (not folders) inside, for confirmation texts. */
    fun fileCount(path: String): Int = File(path).walkTopDown().count { it.isFile }
}
