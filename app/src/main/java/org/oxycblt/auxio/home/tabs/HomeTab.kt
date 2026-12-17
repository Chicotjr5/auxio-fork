/*
 * Copyright (c) 2026 Auxio Project
 * HomeTab.kt is part of Auxio.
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
 
package org.oxycblt.auxio.home.tabs

import androidx.annotation.StringRes
import org.oxycblt.auxio.R
import org.oxycblt.auxio.music.MusicType

/**
 * Represents a top-level tab in the home screen ViewPager2.
 *
 * Separated from [MusicType] so non-library sections such as [WRAPPED] do not leak into Search,
 * Detail, or Android Auto.
 */
enum class HomeTab(val musicType: MusicType?, @StringRes val nameRes: Int) {
    SONGS(MusicType.SONGS, R.string.lbl_songs),
    ALBUMS(MusicType.ALBUMS, R.string.lbl_albums),
    ARTISTS(MusicType.ARTISTS, R.string.lbl_artists),
    GENRES(MusicType.GENRES, R.string.lbl_genres),
    PLAYLISTS(MusicType.PLAYLISTS, R.string.lbl_playlists),
    WRAPPED(null, R.string.lbl_wrapped),
    FOLDERS(null, R.string.lbl_folders),
}
