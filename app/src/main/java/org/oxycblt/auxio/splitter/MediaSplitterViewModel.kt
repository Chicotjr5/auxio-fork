/*
 * Copyright (c) 2026 Auxio Project
 * MediaSplitterViewModel.kt is part of Auxio.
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
 
package org.oxycblt.auxio.splitter

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.music.MusicSettings
import org.oxycblt.auxio.music.locations.LocationMode
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.covers.CoverResult
import org.oxycblt.musikr.tag.Name

sealed interface DetectionState {
    data object Idle : DetectionState

    data class Running(val progress: Int) : DetectionState

    data class Done(val foundCount: Int, val usedChapters: Boolean) : DetectionState

    data object NoSplitsFound : DetectionState
}

sealed interface ExportState {
    data object Idle : ExportState

    data class Running(val current: Int, val total: Int, val title: String) : ExportState

    data class Done(val result: ExportResult) : ExportState
}

@HiltViewModel
class MediaSplitterViewModel
@Inject
constructor(
    private val musicRepository: MusicRepository,
    private val musicSettings: MusicSettings,
) : ViewModel() {
    private var nextDraftId = 1L
    private var detectionJob: Job? = null

    private val _source = MutableStateFlow<SplitSource?>(null)
    val source: StateFlow<SplitSource?> = _source

    private val _drafts = MutableStateFlow<List<SplitTrackDraft>>(emptyList())
    val drafts: StateFlow<List<SplitTrackDraft>> = _drafts

    private val _selectedIndex = MutableStateFlow(0)
    val selectedIndex: StateFlow<Int> = _selectedIndex

    private val _destinationTreeUri = MutableStateFlow<Uri?>(
        if (musicSettings.locationMode == LocationMode.SAF) {
            musicSettings.safQuery.source.firstOrNull()?.uri
        } else {
            null
        },
    )
    val destinationTreeUri: StateFlow<Uri?> = _destinationTreeUri

    private val _detectionState = MutableStateFlow<DetectionState>(DetectionState.Idle)
    val detectionState: StateFlow<DetectionState> = _detectionState

    private val _exportState = MutableStateFlow<ExportState>(ExportState.Idle)
    val exportState: StateFlow<ExportState> = _exportState

    private val _isLoadingSource = MutableStateFlow(false)
    val isLoadingSource: StateFlow<Boolean> = _isLoadingSource

    private val _sourceLoadFailed = MutableStateFlow(false)
    val sourceLoadFailed: StateFlow<Boolean> = _sourceLoadFailed

    fun loadFromSongUid(context: Context, rawUid: String) {
        if (_source.value != null) return
        val uid = Music.UID.fromString(rawUid) ?: return
        val song = musicRepository.library?.findSong(uid) ?: return
        val defaultArtist =
            song.artists.mapNotNull { (it.name as? Name.Known)?.raw }.joinToString(", ")
        val defaultAlbum = (song.album.name as? Name.Known)?.raw ?: ""
        val appCtx = context.applicationContext

        _isLoadingSource.value = true
        _sourceLoadFailed.value = false
        viewModelScope.launch {
            val loaded =
                withContext(Dispatchers.IO) {
                    val coverBytes =
                        try {
                            song.cover?.open()?.use { it.readBytes() }
                        } catch (_: Exception) {
                            null
                        }
                    MediaSplitterEngine.inspectSource(
                        context = appCtx,
                        uri = song.uri,
                        fallbackName = song.path.name,
                        defaultArtist = defaultArtist,
                        defaultAlbum = defaultAlbum,
                        defaultCoverBytes = coverBytes,
                        defaultCoverMime = coverBytes?.let { detectImageMime(it) },
                    )
                }
            _isLoadingSource.value = false
            if (loaded != null) {
                applySource(loaded)
            } else {
                _sourceLoadFailed.value = true
            }
        }
    }

    fun loadFromUri(context: Context, uri: Uri) {
        val appCtx = context.applicationContext
        _isLoadingSource.value = true
        _sourceLoadFailed.value = false
        cancelDetection()
        viewModelScope.launch {
            val loaded =
                withContext(Dispatchers.IO) {
                    MediaSplitterEngine.inspectSource(context = appCtx, uri = uri)
                }
            _isLoadingSource.value = false
            if (loaded != null) {
                applySource(loaded)
            } else {
                _sourceLoadFailed.value = true
            }
        }
    }

    private fun applySource(loaded: SplitSource) {
        _source.value = loaded
        _detectionState.value = DetectionState.Idle
        nextDraftId = 1L
        val baseTitle = "Canción 1"
        val initial =
            SplitTrackDraft(
                id = nextDraftId++,
                startMs = 0L,
                endMs = loaded.durationMs.coerceAtLeast(1000L),
                title = baseTitle,
                fileName = SplitTimeParser.sanitizeFileName(baseTitle, "track_1"),
                artist = loaded.defaultArtist,
                album = loaded.defaultAlbum,
                coverBytes = loaded.defaultCoverBytes,
                coverMime = loaded.defaultCoverMime,
            )
        _drafts.value = listOf(initial)
        _selectedIndex.value = 0
    }

    fun selectTab(index: Int) {
        val list = _drafts.value
        if (list.isEmpty()) return
        _selectedIndex.value = index.coerceIn(0, list.lastIndex)
    }

    fun addTrack(defaultLabelPrefix: String = "Canción") {
        val src = _source.value ?: return
        val current = _drafts.value.toMutableList()
        val num = current.size + 1
        val prevEnd = current.lastOrNull()?.endMs ?: 0L
        val startMs =
            if (prevEnd < src.durationMs) {
                prevEnd
            } else {
                (src.durationMs - 10_000L).coerceAtLeast(0L)
            }
        val endMs = src.durationMs.coerceAtLeast(startMs + 1000L)
        val title = "$defaultLabelPrefix $num"
        current.add(
            SplitTrackDraft(
                id = nextDraftId++,
                startMs = startMs,
                endMs = endMs,
                title = title,
                fileName = SplitTimeParser.sanitizeFileName(title, "track_$num"),
                artist = current.lastOrNull()?.artist ?: src.defaultArtist,
                album = current.lastOrNull()?.album ?: src.defaultAlbum,
                coverBytes = src.defaultCoverBytes,
                coverMime = src.defaultCoverMime,
            ),
        )
        _drafts.value = current
        _selectedIndex.value = current.lastIndex
    }

    fun removeCurrentTrack() {
        val current = _drafts.value.toMutableList()
        if (current.size <= 1) return
        val idx = _selectedIndex.value.coerceIn(0, current.lastIndex)
        current.removeAt(idx)
        _drafts.value = current
        _selectedIndex.value = idx.coerceAtMost(current.lastIndex)
    }

    fun updateCurrentTitle(title: String) {
        updateCurrent { draft ->
            if (draft.isFileNameCustom) {
                draft.copy(title = title)
            } else {
                draft.copy(
                    title = title,
                    fileName = SplitTimeParser.sanitizeFileName(title, "track_${draft.id}"),
                )
            }
        }
    }

    fun updateCurrentFileName(fileName: String) {
        updateCurrent { draft ->
            draft.copy(fileName = fileName, isFileNameCustom = true)
        }
    }

    fun updateCurrentStart(rawTime: String) {
        val ms = SplitTimeParser.parseTimeMs(rawTime) ?: return
        updateCurrent { it.copy(startMs = ms) }
    }

    fun updateCurrentEnd(rawTime: String) {
        val ms = SplitTimeParser.parseTimeMs(rawTime) ?: return
        updateCurrent { it.copy(endMs = ms) }
    }

    fun updateCurrentArtist(artist: String) {
        updateCurrent { it.copy(artist = artist) }
    }

    fun updateCurrentAlbum(album: String) {
        updateCurrent { it.copy(album = album) }
    }

    fun setCoverFromUri(context: Context, uri: Uri) {
        val appCtx = context.applicationContext
        viewModelScope.launch {
            val pair =
                withContext(Dispatchers.IO) {
                    MediaSplitterEngine.readImageBytesAndMime(appCtx, uri)
                } ?: return@launch
            updateCurrent { it.copy(coverBytes = pair.first, coverMime = pair.second) }
        }
    }

    fun captureFrameForCurrent(context: Context, onResult: (Boolean) -> Unit = {}) {
        val src = _source.value
        val current = currentDraft()
        if (src == null || current == null) {
            onResult(false)
            return
        }
        val appCtx = context.applicationContext
        viewModelScope.launch {
            val bytes =
                withContext(Dispatchers.IO) {
                    MediaSplitterEngine.extractVideoFrameJpeg(appCtx, src.uri, current.startMs)
                }
            if (bytes != null) {
                updateCurrent { it.copy(coverBytes = bytes, coverMime = "image/jpeg") }
                onResult(true)
            } else {
                onResult(false)
            }
        }
    }

    fun applyCurrentCoverToAll() {
        val current = currentDraft() ?: return
        _drafts.value =
            _drafts.value.map { draft ->
                draft.copy(coverBytes = current.coverBytes, coverMime = current.coverMime)
            }
    }

    fun applyCurrentTagsToAll() {
        val current = currentDraft() ?: return
        _drafts.value =
            _drafts.value.map { draft ->
                draft.copy(artist = current.artist, album = current.album)
            }
    }

    fun setDestinationTreeUri(uri: Uri?) {
        _destinationTreeUri.value = uri
    }

    fun formatDestinationLabel(): String {
        val uri = _destinationTreeUri.value ?: return "Música/AuxioSplit"
        return try {
            val docId = DocumentsContract.getTreeDocumentId(uri)
            docId.substringAfter(':', docId).ifBlank { uri.lastPathSegment ?: "SAF" }
        } catch (_: Exception) {
            uri.lastPathSegment ?: "SAF"
        }
    }

    fun detectSegments(context: Context, defaultLabelPrefix: String = "Canción") {
        val src = _source.value ?: return
        if (detectionJob?.isActive == true) return
        val appCtx = context.applicationContext

        _detectionState.value = DetectionState.Running(0)
        detectionJob =
            viewModelScope.launch {
                try {
                    val opusChapters =
                        withContext(Dispatchers.IO) {
                            OggOpusChapterParser.parseFromUri(appCtx, src.uri, src.durationMs)
                        }
                    if (opusChapters.size >= 2) {
                        applyDetectedSegments(opusChapters, src, defaultLabelPrefix)
                        _detectionState.value =
                            DetectionState.Done(opusChapters.size, usedChapters = true)
                        return@launch
                    }

                    val chapters =
                        withContext(Dispatchers.IO) {
                            Mp4ChapterParser.parseChaptersFromUri(appCtx, src.uri, src.durationMs)
                        }
                    if (chapters.size >= 2) {
                        applyDetectedSegments(chapters, src, defaultLabelPrefix)
                        _detectionState.value = DetectionState.Done(chapters.size, usedChapters = true)
                        return@launch
                    }

                    val silenceSegments =
                        SilenceDetector.detect(
                            context = appCtx,
                            uri = src.uri,
                            totalDurationMs = src.durationMs,
                            onProgress = { pct ->
                                _detectionState.value = DetectionState.Running(pct)
                            },
                        )
                    if (silenceSegments.size >= 2) {
                        applyDetectedSegments(silenceSegments, src, defaultLabelPrefix)
                        _detectionState.value =
                            DetectionState.Done(silenceSegments.size, usedChapters = false)
                    } else {
                        _detectionState.value = DetectionState.NoSplitsFound
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    _detectionState.value = DetectionState.Idle
                    throw e
                } catch (_: Exception) {
                    _detectionState.value = DetectionState.NoSplitsFound
                }
            }
    }

    fun cancelDetection() {
        detectionJob?.cancel()
        detectionJob = null
        _detectionState.value = DetectionState.Idle
    }

    fun consumeDetectionState() {
        if (_detectionState.value !is DetectionState.Running) {
            _detectionState.value = DetectionState.Idle
        }
    }

    fun validate(): Map<Long, ValidationError> {
        val src = _source.value ?: return emptyMap()
        return SplitTimeParser.validateSegments(_drafts.value, src.durationMs)
    }

    fun startExport(context: Context) {
        val src = _source.value ?: return
        val list = _drafts.value
        if (list.isEmpty()) return
        val appCtx = context.applicationContext
        val destUri = _destinationTreeUri.value

        _exportState.value = ExportState.Running(0, list.size, list.first().title)
        viewModelScope.launch {
            val result =
                MediaSplitterEngine.exportAll(
                    context = appCtx,
                    source = src,
                    drafts = list,
                    destinationTreeUri = destUri,
                    onProgress = { current, total, title ->
                        _exportState.value = ExportState.Running(current, total, title)
                    },
                )
            _exportState.value = ExportState.Done(result)
        }
    }

    fun consumeExportState() {
        if (_exportState.value is ExportState.Done) {
            _exportState.value = ExportState.Idle
        }
    }

    fun clearSourceLoadFailed() {
        _sourceLoadFailed.value = false
    }

    private fun applyDetectedSegments(
        segments: List<DetectedSegment>,
        src: SplitSource,
        defaultLabelPrefix: String,
    ) {
        nextDraftId = 1L
        val existingCover = currentDraft()?.coverBytes ?: src.defaultCoverBytes
        val existingCoverMime = currentDraft()?.coverMime ?: src.defaultCoverMime
        val existingArtist = currentDraft()?.artist ?: src.defaultArtist
        val existingAlbum = currentDraft()?.album ?: src.defaultAlbum

        val newDrafts =
            segments.mapIndexed { index, seg ->
                val num = index + 1
                val title = seg.title?.takeIf { it.isNotBlank() } ?: "$defaultLabelPrefix $num"
                SplitTrackDraft(
                    id = nextDraftId++,
                    startMs = seg.startMs,
                    endMs = seg.endMs,
                    title = title,
                    fileName = SplitTimeParser.sanitizeFileName(title, "track_$num"),
                    artist = existingArtist,
                    album = existingAlbum,
                    coverBytes = existingCover,
                    coverMime = existingCoverMime,
                )
            }
        _drafts.value = newDrafts
        _selectedIndex.value = 0
    }

    private fun currentDraft(): SplitTrackDraft? {
        val list = _drafts.value
        val idx = _selectedIndex.value
        return list.getOrNull(idx)
    }

    private fun updateCurrent(transform: (SplitTrackDraft) -> SplitTrackDraft) {
        val list = _drafts.value.toMutableList()
        val idx = _selectedIndex.value
        if (idx !in list.indices) return
        list[idx] = transform(list[idx])
        _drafts.value = list
    }

    private fun detectImageMime(bytes: ByteArray): String {
        if (
            bytes.size >= 8 &&
                bytes[0] == 0x89.toByte() &&
                bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() &&
                bytes[3] == 0x47.toByte()
        ) {
            return "image/png"
        }
        return "image/jpeg"
    }
}
