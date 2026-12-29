/*
 * Copyright (c) 2026 Auxio Project
 * MediaSplitterEngine.kt is part of Auxio.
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

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.oxycblt.musikr.metadata.TagLibWriter
import timber.log.Timber as L

data class ExportResult(
    val exportedCount: Int,
    val failedCount: Int,
    val usedFallbackM4a: Boolean,
    val outputExtension: String,
)

object MediaSplitterEngine {
    private const val AAC_BITRATE = 256_000
    private const val TIMEOUT_US = 10_000L
    private const val COPY_BUFFER_SIZE = 1024 * 1024
    private const val MAX_COVER_PX = 1000
    private const val MAX_COVER_BYTES = 10 * 1024 * 1024

    fun inspectSource(
        context: Context,
        uri: Uri,
        fallbackName: String? = null,
        defaultArtist: String = "",
        defaultAlbum: String = "",
        defaultCoverBytes: ByteArray? = null,
        defaultCoverMime: String? = null,
    ): SplitSource? {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            var audioMime: String? = null
            var durationMs = 0L
            var hasVideo = false

            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) {
                    hasVideo = true
                } else if (mime.startsWith("audio/") && audioMime == null) {
                    audioMime = mime
                    if (format.containsKey(MediaFormat.KEY_DURATION)) {
                        durationMs = (format.getLong(MediaFormat.KEY_DURATION) / 1000L).coerceAtLeast(0L)
                    }
                }
            }

            if (audioMime == null) return null

            if (durationMs <= 0L) {
                durationMs = readDurationWithRetriever(context, uri)
            }

            val outputFormat =
                when {
                    audioMime == MediaFormat.MIMETYPE_AUDIO_OPUS &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> SplitOutputFormat.OPUS
                    audioMime == MediaFormat.MIMETYPE_AUDIO_AAC -> SplitOutputFormat.M4A_LOSSLESS
                    else -> SplitOutputFormat.M4A_TRANSCODED
                }

            val displayName =
                queryDisplayName(context, uri)
                    ?: fallbackName
                    ?: uri.lastPathSegment
                    ?: "media"

            return SplitSource(
                uri = uri,
                displayName = displayName,
                durationMs = durationMs,
                hasVideo = hasVideo,
                audioMimeType = audioMime,
                outputFormat = outputFormat,
                defaultArtist = defaultArtist,
                defaultAlbum = defaultAlbum,
                defaultCoverBytes = defaultCoverBytes,
                defaultCoverMime = defaultCoverMime,
            )
        } catch (e: Exception) {
            L.w(e, "Failed to inspect source $uri")
            return null
        } finally {
            try {
                extractor.release()
            } catch (_: Exception) {}
        }
    }

    fun extractVideoFrameJpeg(context: Context, uri: Uri, timeMs: Long): ByteArray? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val bitmap =
                retriever.getFrameAtTime(
                    timeMs.coerceAtLeast(0L) * 1000L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                ) ?: return null
            val scaled = scaleBitmapIfNeeded(bitmap, MAX_COVER_PX)
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
            if (scaled !== bitmap) scaled.recycle()
            bitmap.recycle()
            out.toByteArray()
        } catch (e: Exception) {
            L.w(e, "Failed to extract video frame at ${timeMs}ms")
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {}
        }
    }

    fun readImageBytesAndMime(context: Context, uri: Uri): Pair<ByteArray, String>? {
        return try {
            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
            }
            val decoded =
                if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    val sampleOptions =
                        BitmapFactory.Options().apply {
                            inSampleSize =
                                calculateInSampleSize(
                                    bounds.outWidth,
                                    bounds.outHeight,
                                    MAX_COVER_PX,
                                )
                        }
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        BitmapFactory.decodeStream(input, null, sampleOptions)
                    }
                } else {
                    null
                }
            if (decoded != null) {
                val scaled = scaleBitmapIfNeeded(decoded, MAX_COVER_PX)
                val isPng = mime.lowercase(java.util.Locale.ROOT).contains("png")
                val format = if (isPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                val outMime = if (isPng) "image/png" else "image/jpeg"
                val out = ByteArrayOutputStream()
                scaled.compress(format, 88, out)
                if (scaled !== decoded) scaled.recycle()
                decoded.recycle()
                val bytes = out.toByteArray()
                if (bytes.isNotEmpty() && bytes.size <= MAX_COVER_BYTES) {
                    return Pair(bytes, outMime)
                }
            }
            val rawBytes =
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            if (rawBytes.isEmpty() || rawBytes.size > MAX_COVER_BYTES) null else Pair(rawBytes, mime)
        } catch (e: Exception) {
            L.w(e, "Failed to read image bytes from $uri")
            null
        }
    }

    suspend fun exportAll(
        context: Context,
        source: SplitSource,
        drafts: List<SplitTrackDraft>,
        destinationTreeUri: Uri?,
        onProgress: (current: Int, total: Int, title: String) -> Unit,
    ): ExportResult =
        withContext(Dispatchers.IO) {
            var exportedCount = 0
            var failedCount = 0
            var usedFallback = false
            var lastExtension = source.outputFormat.extension

            for ((index, draft) in drafts.withIndex()) {
                coroutineContext.ensureActive()
                onProgress(index + 1, drafts.size, draft.title)

                val safeName =
                    SplitTimeParser.sanitizeFileName(draft.fileName, "track_${index + 1}")
                val tempFormatResult =
                    extractSegmentToTemp(
                        context,
                        source,
                        draft.startMs,
                        draft.endMs,
                        checkCancelled = { coroutineContext.ensureActive() },
                    )
                if (tempFormatResult == null) {
                    failedCount++
                    continue
                }

                val (tempFile, actualFormat) = tempFormatResult
                if (source.outputFormat == SplitOutputFormat.OPUS && actualFormat != SplitOutputFormat.OPUS) {
                    usedFallback = true
                }
                lastExtension = actualFormat.extension

                try {
                    val tagged =
                        TagLibWriter.writeFileMetadataWithCover(
                            file = tempFile,
                            title = draft.title.trim(),
                            artist = draft.artist.trim(),
                            album = draft.album.trim(),
                            genre = "",
                            trackNumber = index + 1,
                            coverBytes = draft.coverBytes,
                            coverMime = draft.coverMime,
                        )
                    if (!tagged) {
                        L.w("TagLib could not tag segment ${draft.title} (${actualFormat.extension})")
                    }

                    val targetName = "$safeName.${actualFormat.extension}"
                    val saved =
                        saveFileToDestination(
                            context = context,
                            tempFile = tempFile,
                            fileNameWithExt = targetName,
                            mimeType = actualFormat.mimeType,
                            destinationTreeUri = destinationTreeUri,
                        )
                    if (saved) {
                        exportedCount++
                    } else {
                        failedCount++
                    }
                } catch (e: Exception) {
                    L.w(e, "Failed exporting segment ${draft.title}")
                    failedCount++
                } finally {
                    tempFile.delete()
                }
            }

            ExportResult(
                exportedCount = exportedCount,
                failedCount = failedCount,
                usedFallbackM4a = usedFallback,
                outputExtension = lastExtension,
            )
        }

    private fun extractSegmentToTemp(
        context: Context,
        source: SplitSource,
        startMs: Long,
        endMs: Long,
        checkCancelled: () -> Unit = {},
    ): Pair<File, SplitOutputFormat>? {
        val preferred = source.outputFormat
        val tempFile = File.createTempFile("auxio_split_", ".${preferred.extension}", context.cacheDir)
        return try {
            val ok =
                when (preferred) {
                    SplitOutputFormat.OPUS ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            remuxLossless(
                                context,
                                source.uri,
                                tempFile,
                                startMs,
                                endMs,
                                MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG,
                                checkCancelled,
                            )
                        } else {
                            false
                        }
                    SplitOutputFormat.M4A_LOSSLESS ->
                        remuxLossless(
                            context,
                            source.uri,
                            tempFile,
                            startMs,
                            endMs,
                            MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4,
                            checkCancelled,
                        )
                    SplitOutputFormat.M4A_TRANSCODED ->
                        transcodeToAacM4a(context, source.uri, tempFile, startMs, endMs, checkCancelled)
                }

            if (ok && tempFile.length() > 0L) {
                Pair(tempFile, preferred)
            } else {
                tempFile.delete()
                if (preferred != SplitOutputFormat.M4A_TRANSCODED) {
                    // Fallback to AAC-LC .m4a if lossless muxing is unsupported on this device.
                    val fallbackTemp =
                        File.createTempFile("auxio_split_fb_", ".m4a", context.cacheDir)
                    val fbOk =
                        transcodeToAacM4a(
                            context,
                            source.uri,
                            fallbackTemp,
                            startMs,
                            endMs,
                            checkCancelled,
                        )
                    if (fbOk && fallbackTemp.length() > 0L) {
                        Pair(fallbackTemp, SplitOutputFormat.M4A_TRANSCODED)
                    } else {
                        fallbackTemp.delete()
                        null
                    }
                } else {
                    null
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            tempFile.delete()
            throw e
        } catch (e: Exception) {
            L.w(e, "Failed extracting segment [$startMs..$endMs] as $preferred")
            tempFile.delete()
            if (preferred != SplitOutputFormat.M4A_TRANSCODED) {
                val fallbackTemp =
                    File.createTempFile("auxio_split_fb_", ".m4a", context.cacheDir)
                return try {
                    val fbOk =
                        transcodeToAacM4a(
                            context,
                            source.uri,
                            fallbackTemp,
                            startMs,
                            endMs,
                            checkCancelled,
                        )
                    if (fbOk && fallbackTemp.length() > 0L) {
                        Pair(fallbackTemp, SplitOutputFormat.M4A_TRANSCODED)
                    } else {
                        fallbackTemp.delete()
                        null
                    }
                } catch (fbCancel: kotlinx.coroutines.CancellationException) {
                    fallbackTemp.delete()
                    throw fbCancel
                } catch (fbErr: Exception) {
                    L.w(fbErr, "Fallback AAC transcode also failed")
                    fallbackTemp.delete()
                    null
                }
            }
            null
        }
    }

    private fun remuxLossless(
        context: Context,
        uri: Uri,
        outputFile: File,
        startMs: Long,
        endMs: Long,
        muxerFormat: Int,
        checkCancelled: () -> Unit = {},
    ): Boolean {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        return try {
            extractor.setDataSource(context, uri, null)
            val audioTrackIndex = findAudioTrack(extractor) ?: return false
            extractor.selectTrack(audioTrackIndex)
            val format = extractor.getTrackFormat(audioTrackIndex)

            val startUs = startMs.coerceAtLeast(0L) * 1000L
            val endUs = endMs * 1000L

            muxer = MediaMuxer(outputFile.absolutePath, muxerFormat)
            val muxTrackIndex = muxer.addTrack(format)
            muxer.start()
            muxerStarted = true

            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val maxInput =
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(COPY_BUFFER_SIZE)
                } else {
                    COPY_BUFFER_SIZE
                }
            val buffer = ByteBuffer.allocate(maxInput)
            val info = MediaCodec.BufferInfo()
            var baseUs = -1L
            var lastPtsUs = -1L
            var wroteAny = false

            while (true) {
                checkCancelled()
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break
                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs < 0L) {
                    extractor.advance()
                    continue
                }
                if (sampleTimeUs > endUs) break

                if (sampleTimeUs >= startUs) {
                    if (baseUs < 0L) baseUs = sampleTimeUs
                    val relativePts = (sampleTimeUs - baseUs).coerceAtLeast(0L)
                    val monotonicPts = if (lastPtsUs >= 0L) max(lastPtsUs + 1L, relativePts) else relativePts
                    lastPtsUs = monotonicPts

                    info.offset = 0
                    info.size = sampleSize
                    info.presentationTimeUs = monotonicPts
                    info.flags = mapExtractorFlags(extractor.sampleFlags)
                    muxer.writeSampleData(muxTrackIndex, buffer, info)
                    wroteAny = true
                }
                extractor.advance()
            }
            wroteAny
        } finally {
            if (muxerStarted) {
                try {
                    muxer?.stop()
                } catch (_: Exception) {}
            }
            try {
                muxer?.release()
            } catch (_: Exception) {}
            try {
                extractor.release()
            } catch (_: Exception) {}
        }
    }

    private fun transcodeToAacM4a(
        context: Context,
        uri: Uri,
        outputFile: File,
        startMs: Long,
        endMs: Long,
        checkCancelled: () -> Unit = {},
    ): Boolean {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        return try {
            extractor.setDataSource(context, uri, null)
            val audioTrackIndex = findAudioTrack(extractor) ?: return false
            extractor.selectTrack(audioTrackIndex)
            val inputFormat = extractor.getTrackFormat(audioTrackIndex)
            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return false
            val sampleRate =
                if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                } else {
                    44_100
                }
            val channelCount =
                if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else {
                    2
                }

            val startUs = startMs.coerceAtLeast(0L) * 1000L
            val endUs = endMs * 1000L

            decoder = MediaCodec.createDecoderByType(inputMime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val outputFormat =
                MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_AAC,
                    sampleRate,
                    channelCount,
                ).apply {
                    setInteger(MediaFormat.KEY_BIT_RATE, AAC_BITRATE)
                    setInteger(
                        MediaFormat.KEY_AAC_PROFILE,
                        MediaCodecInfo.CodecProfileLevel.AACObjectLC,
                    )
                }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(outputFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxTrackIndex = -1

            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var decInputDone = false
            var decOutputDone = false
            var encInputEosQueued = false
            var encOutputDone = false
            var lastEncPtsUs = -1L
            var baseDecPtsUs = -1L
            var wroteAny = false

            fun drainEncoder() {
                val encOutIdx = encoder.dequeueOutputBuffer(encInfo, TIMEOUT_US)
                when {
                    encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            muxTrackIndex = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    encOutIdx >= 0 -> {
                        val encOutBuf = encoder.getOutputBuffer(encOutIdx)
                        val isConfig = (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (encOutBuf != null && encInfo.size > 0 && !isConfig && muxerStarted) {
                            val monotonicPts =
                                if (lastEncPtsUs >= 0L) {
                                    max(lastEncPtsUs + 1L, encInfo.presentationTimeUs.coerceAtLeast(0L))
                                } else {
                                    encInfo.presentationTimeUs.coerceAtLeast(0L)
                                }
                            lastEncPtsUs = monotonicPts
                            encInfo.presentationTimeUs = monotonicPts
                            encOutBuf.position(encInfo.offset)
                            encOutBuf.limit(encInfo.offset + encInfo.size)
                            muxer.writeSampleData(muxTrackIndex, encOutBuf, encInfo)
                            wroteAny = true
                        }
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            encOutputDone = true
                        }
                        encoder.releaseOutputBuffer(encOutIdx, false)
                    }
                }
            }

            while (!encOutputDone) {
                checkCancelled()
                // 1. Feed compressed samples into decoder.
                if (!decInputDone) {
                    val decInIdx = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (decInIdx >= 0) {
                        val decInBuf = decoder.getInputBuffer(decInIdx)
                        if (decInBuf != null) {
                            val size = extractor.readSampleData(decInBuf, 0)
                            val sampleTime = extractor.sampleTime
                            if (size < 0 || sampleTime > endUs) {
                                decoder.queueInputBuffer(
                                    decInIdx,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                                decInputDone = true
                            } else {
                                decoder.queueInputBuffer(
                                    decInIdx,
                                    0,
                                    size,
                                    sampleTime.coerceAtLeast(0L),
                                    0,
                                )
                                extractor.advance()
                            }
                        }
                    }
                }

                // 2. Drain decoded PCM and feed into AAC encoder.
                if (!decOutputDone) {
                    val decOutIdx = decoder.dequeueOutputBuffer(decInfo, TIMEOUT_US)
                    if (decOutIdx >= 0) {
                        val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        val decOutBuf = decoder.getOutputBuffer(decOutIdx)
                        if (decOutBuf != null && decInfo.size > 0 && decInfo.presentationTimeUs >= startUs) {
                            if (baseDecPtsUs < 0L) baseDecPtsUs = decInfo.presentationTimeUs
                            val relPts = (decInfo.presentationTimeUs - baseDecPtsUs).coerceAtLeast(0L)
                            decOutBuf.position(decInfo.offset)
                            decOutBuf.limit(decInfo.offset + decInfo.size)
                            val pcmData = ByteArray(decInfo.size)
                            decOutBuf.get(pcmData)

                            var offset = 0
                            while (offset < pcmData.size && !encOutputDone) {
                                checkCancelled()
                                val encInIdx = encoder.dequeueInputBuffer(TIMEOUT_US)
                                if (encInIdx >= 0) {
                                    val encInBuf = encoder.getInputBuffer(encInIdx)
                                    if (encInBuf != null) {
                                        encInBuf.clear()
                                        val chunk = minOf(encInBuf.remaining(), pcmData.size - offset)
                                        encInBuf.put(pcmData, offset, chunk)
                                        encoder.queueInputBuffer(encInIdx, 0, chunk, relPts, 0)
                                        offset += chunk
                                    }
                                } else {
                                    // Drain encoder output so full buffers cannot deadlock input queueing.
                                    drainEncoder()
                                }
                            }
                        }
                        decoder.releaseOutputBuffer(decOutIdx, false)
                        if (isEos) decOutputDone = true
                    }
                } else if (!encInputEosQueued) {
                    val encInIdx = encoder.dequeueInputBuffer(TIMEOUT_US)
                    if (encInIdx >= 0) {
                        encoder.queueInputBuffer(
                            encInIdx,
                            0,
                            0,
                            0L,
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                        )
                        encInputEosQueued = true
                    }
                }

                // 3. Drain AAC encoder into MediaMuxer.
                drainEncoder()
            }
            wroteAny
        } finally {
            try {
                decoder?.stop()
            } catch (_: Exception) {}
            try {
                decoder?.release()
            } catch (_: Exception) {}
            try {
                encoder?.stop()
            } catch (_: Exception) {}
            try {
                encoder?.release()
            } catch (_: Exception) {}
            if (muxerStarted) {
                try {
                    muxer?.stop()
                } catch (_: Exception) {}
            }
            try {
                muxer?.release()
            } catch (_: Exception) {}
            try {
                extractor.release()
            } catch (_: Exception) {}
        }
    }

    private fun saveFileToDestination(
        context: Context,
        tempFile: File,
        fileNameWithExt: String,
        mimeType: String,
        destinationTreeUri: Uri?,
    ): Boolean {
        val resolver = context.contentResolver
        if (destinationTreeUri != null) {
            return try {
                val treeDocId = DocumentsContract.getTreeDocumentId(destinationTreeUri)
                val parentDocUri =
                    DocumentsContract.buildDocumentUriUsingTree(destinationTreeUri, treeDocId)
                val docUri =
                    DocumentsContract.createDocument(
                        resolver,
                        parentDocUri,
                        mimeType,
                        fileNameWithExt,
                    ) ?: return false
                resolver.openOutputStream(docUri)?.use { out ->
                    tempFile.inputStream().use { input -> input.copyTo(out) }
                } ?: return false
                true
            } catch (e: Exception) {
                L.w(e, "Failed saving to SAF folder $destinationTreeUri")
                false
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values =
                ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, fileNameWithExt)
                    put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                    put(
                        MediaStore.Audio.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_MUSIC}/AuxioSplit",
                    )
                    put(MediaStore.Audio.Media.IS_MUSIC, 1)
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
            val itemUri =
                resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            return try {
                resolver.openOutputStream(itemUri)?.use { out ->
                    tempFile.inputStream().use { input -> input.copyTo(out) }
                } ?: run {
                    resolver.delete(itemUri, null, null)
                    return false
                }
                val doneValues = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
                resolver.update(itemUri, doneValues, null, null)
                true
            } catch (e: Exception) {
                L.w(e, "Failed saving to MediaStore")
                resolver.delete(itemUri, null, null)
                false
            }
        }

        return try {
            @Suppress("DEPRECATION")
            val dir =
                File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                    "AuxioSplit",
                )
            if (!dir.exists() && !dir.mkdirs()) return false
            val targetFile = File(dir, fileNameWithExt)
            tempFile.copyTo(targetFile, overwrite = true)
            MediaScannerConnection.scanFile(
                context,
                arrayOf(targetFile.absolutePath),
                arrayOf(mimeType),
                null,
            )
            true
        } catch (e: Exception) {
            L.w(e, "Failed saving to legacy Music directory")
            false
        }
    }

    private fun mapExtractorFlags(extractorFlags: Int): Int {
        var flags = 0
        if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
            flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
        }
        return flags
    }

    private fun findAudioTrack(extractor: MediaExtractor): Int? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) return i
        }
        return null
    }

    private fun readDurationWithRetriever(context: Context, uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {}
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var inSampleSize = 1
        val maxSide = max(width, height)
        if (maxSide > maxDim) {
            val halfSide = maxSide / 2
            while (halfSide / inSampleSize >= maxDim) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    private fun scaleBitmapIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val maxSide = max(bitmap.width, bitmap.height)
        if (maxSide <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxSide.toFloat()
        val newW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val newH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }
}
