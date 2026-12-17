/*
 * Copyright (c) 2026 Auxio Project
 * WrappedTestFixtures.kt is part of Auxio.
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
 
package org.oxycblt.auxio.wrapped

import android.net.Uri
import java.util.UUID
import org.oxycblt.musikr.Album
import org.oxycblt.musikr.Artist
import org.oxycblt.musikr.Genre
import org.oxycblt.musikr.Library
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.covers.Cover
import org.oxycblt.musikr.covers.CoverCollection
import org.oxycblt.musikr.fs.Format
import org.oxycblt.musikr.fs.Path
import org.oxycblt.musikr.tag.Date
import org.oxycblt.musikr.tag.Disc
import org.oxycblt.musikr.tag.Name
import org.oxycblt.musikr.tag.ReleaseType
import org.oxycblt.musikr.tag.ReplayGainAdjustment
import org.oxycblt.musikr.tag.Token

object WrappedTestFixtures {
    fun uid(prefix: Char): Music.UID = Music.UID.fromString("ua$prefix${UUID.randomUUID()}")!!

    fun knownName(raw: String): Name.Known =
        object : Name.Known() {
            override val raw: String = raw
            override val sort: String? = null
            override val tokens: List<Token> = emptyList()

            override fun hashCode(): Int = raw.hashCode()

            override fun equals(other: Any?): Boolean = other is Name.Known && raw == other.raw
        }

    fun fakeArtist(name: String): FakeArtist = FakeArtist(uid('r'), knownName(name))

    fun fakeAlbum(name: String, artists: List<Artist>): FakeAlbum =
        FakeAlbum(uid('a'), knownName(name), artists)

    fun fakeGenre(name: String): FakeGenre = FakeGenre(uid('g'), knownName(name))

    fun fakeSong(
        name: String,
        durationMs: Long = 180_000L,
        album: FakeAlbum = fakeAlbum("Album $name", emptyList()),
        artists: List<FakeArtist> = emptyList(),
        genres: List<FakeGenre> = emptyList(),
    ): FakeSong {
        val song =
            FakeSong(
                uid = uid('s'),
                name = knownName(name),
                durationMs = durationMs,
                album = album,
                artists = artists,
                genres = genres,
            )
        album.mutableSongs += song
        artists.forEach { it.mutableSongs += song }
        genres.forEach { it.mutableSongs += song }
        return song
    }

    fun fakeLibrary(songs: List<Song>): Library =
        object : Library {
            override val songs: Collection<Song> = songs
            override val albums: Collection<Album> = songs.map { it.album }.distinctBy { it.uid }
            override val artists: Collection<Artist> =
                songs.flatMap { it.artists }.distinctBy { it.uid }
            override val genres: Collection<Genre> =
                songs.flatMap { it.genres }.distinctBy { it.uid }
            override val playlists: Collection<Playlist> = emptyList()

            override fun empty(): Boolean = songs.isEmpty()

            override fun findSong(uid: Music.UID): Song? = songs.firstOrNull { it.uid == uid }

            override fun findSongByPath(path: Path): Song? = null

            override fun findAlbum(uid: Music.UID): Album? = albums.firstOrNull { it.uid == uid }

            override fun findArtist(uid: Music.UID): Artist? = artists.firstOrNull { it.uid == uid }

            override fun findGenre(uid: Music.UID): Genre? = genres.firstOrNull { it.uid == uid }

            override fun findPlaylist(uid: Music.UID): Playlist? = null

            override fun findPlaylistByName(name: String): Playlist? = null
        }

    class FakeArtist(override val uid: Music.UID, override val name: Name) : Artist {
        val mutableSongs = mutableListOf<Song>()
        override val songs: Collection<Song>
            get() = mutableSongs

        override val explicitAlbums: Collection<Album> = emptyList()
        override val implicitAlbums: Collection<Album> = emptyList()
        override val durationMs: Long?
            get() = mutableSongs.sumOf { it.durationMs }

        override val covers: CoverCollection = CoverCollection.from(emptyList())
        override val genres: List<Genre> = emptyList()
    }

    class FakeAlbum(
        override val uid: Music.UID,
        override val name: Name,
        override val artists: List<Artist>,
    ) : Album {
        val mutableSongs = mutableListOf<Song>()
        override val songs: Collection<Song>
            get() = mutableSongs

        override val dates: Date.Range? = null
        override val releaseType: ReleaseType = ReleaseType.Album(null)
        override val covers: CoverCollection = CoverCollection.from(emptyList())
        override val durationMs: Long
            get() = mutableSongs.sumOf { it.durationMs }

        override val addedMs: Long = 0L
    }

    class FakeGenre(override val uid: Music.UID, override val name: Name) : Genre {
        val mutableSongs = mutableListOf<Song>()
        override val songs: Collection<Song>
            get() = mutableSongs

        override val artists: Collection<Artist> = emptyList()
        override val durationMs: Long
            get() = mutableSongs.sumOf { it.durationMs }

        override val covers: CoverCollection = CoverCollection.from(emptyList())
    }

    class FakeSong(
        override val uid: Music.UID,
        override val name: Name.Known,
        override val durationMs: Long,
        override val album: Album,
        override val artists: List<Artist>,
        override val genres: List<Genre>,
    ) : Song {
        override val track: Int? = null
        override val disc: Disc? = null
        override val date: Date? = null
        override val uri: Uri
            get() = Uri.EMPTY

        override val path: Path
            get() = throw UnsupportedOperationException()

        override val format: Format
            get() = throw UnsupportedOperationException()

        override val size: Long = 0L
        override val bitrateKbps: Int = 320
        override val sampleRateHz: Int = 44100
        override val replayGainAdjustment: ReplayGainAdjustment = ReplayGainAdjustment(null, null)
        override val modifiedMs: Long = 0L
        override val addedMs: Long = 0L
        override val cover: Cover? = null
    }
}
