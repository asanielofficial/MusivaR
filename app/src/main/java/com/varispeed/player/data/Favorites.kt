package com.varispeed.player.data

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Hearted songs, stored by title+artist key (like play history) so they survive file moves and tag-free renames. */
class Favorites(private val prefs: SharedPreferences) {
    var keys: Set<String> by mutableStateOf(prefs.getStringSet(PREF, emptySet())?.toSet() ?: emptySet())
        private set

    /** Called after every change, e.g. to refresh widgets. */
    var onChange: (() -> Unit)? = null

    fun isFav(key: String) = key in keys

    fun set(key: String, fav: Boolean) = setMany(listOf(key), fav)

    fun toggle(key: String) = set(key, key !in keys)

    fun setMany(list: Collection<String>, fav: Boolean) {
        keys = if (fav) keys + list else keys - list.toSet()
        prefs.edit().putStringSet(PREF, HashSet(keys)).apply()
        onChange?.invoke()
    }

    fun merge(list: Collection<String>) {
        if (list.isNotEmpty()) setMany(list, true)
    }

    private companion object {
        const val PREF = "favorites"
    }
}
