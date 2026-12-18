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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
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

    fun importFavorites(incoming: Map<Music.UID, Long>): Int
}

class FavoritesRepositoryImpl @Inject constructor(@ApplicationContext context: Context) :
    FavoritesRepository {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val _favoriteAddedMs = MutableStateFlow<Map<Music.UID, Long>>(emptyMap())
    override val favoriteAddedMs: StateFlow<Map<Music.UID, Long>> = _favoriteAddedMs

    private var loaded = false
    private val pendingAdded = LinkedHashMap<Music.UID, Long>()
    private val pendingRemoved = LinkedHashSet<Music.UID>()

    init {
        scope.launch {
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val diskMap = loadFromPrefs(prefs)
            synchronized(lock) {
                val merged = LinkedHashMap(diskMap)
                var mutated = false
                for ((uid, ts) in pendingAdded) {
                    merged[uid] = ts
                    mutated = true
                }
                for (uid in pendingRemoved) {
                    if (merged.remove(uid) != null) {
                        mutated = true
                    }
                }
                pendingAdded.clear()
                pendingRemoved.clear()
                loaded = true
                val finalSnapshot = merged.toMap()
                _favoriteAddedMs.value = finalSnapshot
                if (mutated) {
                    persistSnapshot(prefs, finalSnapshot)
                }
            }
        }
    }

    override fun isFavorite(uid: Music.UID): Boolean = uid in _favoriteAddedMs.value

    override fun toggle(uid: Music.UID): Boolean {
        val added: Boolean
        synchronized(lock) {
            val updated = LinkedHashMap(_favoriteAddedMs.value)
            if (uid in updated) {
                updated.remove(uid)
                added = false
                if (!loaded) {
                    pendingAdded.remove(uid)
                    pendingRemoved += uid
                }
            } else {
                val now = System.currentTimeMillis()
                updated[uid] = now
                added = true
                if (!loaded) {
                    pendingRemoved.remove(uid)
                    pendingAdded[uid] = now
                }
            }
            val snapshot = updated.toMap()
            _favoriteAddedMs.value = snapshot
            if (loaded) {
                val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                persistSnapshot(prefs, snapshot)
            }
        }
        return added
    }

    override fun importFavorites(incoming: Map<Music.UID, Long>): Int {
        if (incoming.isEmpty()) return 0
        var addedCount = 0
        synchronized(lock) {
            val updated = LinkedHashMap(_favoriteAddedMs.value)
            for ((uid, ts) in incoming) {
                if (uid !in updated) {
                    updated[uid] = ts
                    addedCount++
                    if (!loaded) {
                        pendingRemoved.remove(uid)
                        pendingAdded[uid] = ts
                    }
                }
            }
            val snapshot = updated.toMap()
            if (addedCount > 0) {
                _favoriteAddedMs.value = snapshot
                if (loaded) {
                    val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    persistSnapshot(prefs, snapshot)
                }
            }
        }
        return addedCount
    }

    private fun persistSnapshot(
        prefs: android.content.SharedPreferences,
        snapshot: Map<Music.UID, Long>,
    ) {
        val stringMap = LinkedHashMap<String, Long>(snapshot.size)
        for ((key, ts) in snapshot) {
            stringMap[key.toString()] = ts
        }
        prefs.edit { putString(KEY_FAVORITES, FavoritesCodec.encode(stringMap)) }
    }

    private fun loadFromPrefs(prefs: android.content.SharedPreferences): Map<Music.UID, Long> {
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
