/*
 * Copyright (c) 2026 Auxio Project
 * FavoritesRepository.kt is part of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
 
package org.oxycblt.auxio.smart

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import org.oxycblt.musikr.Music

/** Pure JSON codec for persisting favorite song UIDs and their added timestamps. */
object FavoritesCodec {
    fun encode(map: Map<String, Long>): String {
        val json = JSONObject()
        for ((uid, timestampMs) in map) {
            json.put(uid, timestampMs)
        }
        return json.toString()
    }

    fun decode(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val json = JSONObject(raw)
            val result = LinkedHashMap<String, Long>(json.length())
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = json.optLong(key, -1L)
                if (key.isNotBlank() && value >= 0L) {
                    result[key] = value
                }
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }
}

/** Stores and observes user-favorited songs mapped to the epoch ms when they were starred. */
interface FavoritesRepository {
    val favoriteAddedMs: StateFlow<Map<Music.UID, Long>>

    fun isFavorite(uid: Music.UID): Boolean

    fun toggle(uid: Music.UID): Boolean
}

class FavoritesRepositoryImpl @Inject constructor(@ApplicationContext context: Context) :
    FavoritesRepository {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()
    private val _favoriteAddedMs = MutableStateFlow(loadInitial())
    override val favoriteAddedMs: StateFlow<Map<Music.UID, Long>> = _favoriteAddedMs

    override fun isFavorite(uid: Music.UID): Boolean = uid in _favoriteAddedMs.value

    override fun toggle(uid: Music.UID): Boolean {
        val added: Boolean
        val snapshot: Map<Music.UID, Long>
        synchronized(lock) {
            val updated = LinkedHashMap(_favoriteAddedMs.value)
            if (uid in updated) {
                updated.remove(uid)
                added = false
            } else {
                updated[uid] = System.currentTimeMillis()
                added = true
            }
            snapshot = updated.toMap()
            _favoriteAddedMs.value = snapshot
            val stringMap = LinkedHashMap<String, Long>(snapshot.size)
            for ((key, ts) in snapshot) {
                stringMap[key.toString()] = ts
            }
            prefs.edit { putString(KEY_FAVORITES, FavoritesCodec.encode(stringMap)) }
        }
        return added
    }

    private fun loadInitial(): Map<Music.UID, Long> {
        val decoded = FavoritesCodec.decode(prefs.getString(KEY_FAVORITES, null))
        val result = LinkedHashMap<Music.UID, Long>(decoded.size)
        for ((rawUid, ts) in decoded) {
            val uid = Music.UID.fromString(rawUid) ?: continue
            result[uid] = ts
        }
        return result
    }

    private companion object {
        const val PREFS_NAME = "auxio_favorites"
        const val KEY_FAVORITES = "favorite_added_ms"
    }
}
