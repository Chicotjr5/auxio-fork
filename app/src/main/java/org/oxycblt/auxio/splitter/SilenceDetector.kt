/*
 * Copyright (c) 2026 Auxio Project
 * SilenceDetector.kt is part of Auxio.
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
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.log10
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Pure RMS-valley splitting algorithm, separated from Android MediaCodec for unit testing. */
object SilenceSegmentAlgorithm {
    fun detectSegments(
        rmsWindowDb: FloatArray,
        windowMs: Long,
        totalDurationMs: Long,
        silenceThresholdDb: Float = -35f,
        minSilenceMs: Long = 1500L,
        minTrackMs: Long = 25_000L,
    ): List<DetectedSegment> {
        if (rmsWindowDb.isEmpty() || windowMs <= 0L || totalDurationMs <= 0L) {
            return emptyList()
        }

        val minSilenceWindows = (minSilenceMs / windowMs).coerceAtLeast(1L).toInt()
        val splitPoints = mutableListOf<Long>()

        var inSilence = false
        var silenceStartIdx = 0
        for (i in rmsWindowDb.indices) {
            val isSilent = rmsWindowDb[i] <= silenceThresholdDb
            if (isSilent && !inSilence) {
                inSilence = true
                silenceStartIdx = i
            } else if (!isSilent && inSilence) {
                val silenceLen = i - silenceStartIdx
                val isLeading = silenceStartIdx == 0
                if (!isLeading && silenceLen >= minSilenceWindows) {
                    val midpointMs = ((silenceStartIdx + i) / 2.0 * windowMs).toLong()
                    if (midpointMs in 1 until totalDurationMs) {
                        splitPoints.add(midpointMs)
                    }
                }
                inSilence = false
            }
        }
        // Ignore trailing silence run at the end of the file.

        if (splitPoints.isEmpty()) {
            return listOf(DetectedSegment(0L, totalDurationMs, null))
        }

        // Build raw segments from split points.
        val raw = mutableListOf<DetectedSegment>()
        var cursor = 0L
        for (point in splitPoints) {
            if (point > cursor) {
                raw.add(DetectedSegment(cursor, point, null))
                cursor = point
            }
        }
        if (totalDurationMs > cursor) {
            raw.add(DetectedSegment(cursor, totalDurationMs, null))
        }

        // Merge any segment shorter than minTrackMs into its neighbor.
        if (raw.size <= 1) return raw
        val merged = mutableListOf<DetectedSegment>()
        for (seg in raw) {
            if (merged.isEmpty()) {
                merged.add(seg)
                continue
            }
            val last = merged.last()
            val segDuration = seg.endMs - seg.startMs
            val lastDuration = last.endMs - last.startMs
            if (lastDuration < minTrackMs || segDuration < minTrackMs) {
                merged[merged.lastIndex] = DetectedSegment(last.startMs, seg.endMs, null)
            } else {
                merged.add(seg)
            }
        }
        return merged
    }
}

/**
 * Decodes an audio stream with MediaExtractor + MediaCodec in small chunks, computing RMS dBFS
 * per 200ms window to find quiet gaps between songs without loading raw PCM into memory.
 */
object SilenceDetector {
    private const val WINDOW_MS = 200L
    private const val TIMEOUT_US = 10_000L

    suspend fun detect(
        context: Context,
        uri: Uri,
        totalDurationMs: Long,
        onProgress: (Int) -> Unit,
    ): List<DetectedSegment> =
        withContext(Dispatchers.Default) {
            val extractor = MediaExtractor()
            var decoder: MediaCodec? = null
            try {
                extractor.setDataSource(context, uri, null)
                val audioTrackIndex = findAudioTrack(extractor) ?: return@withContext emptyList()
                extractor.selectTrack(audioTrackIndex)
                val format = extractor.getTrackFormat(audioTrackIndex)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: return@withContext emptyList()

                val sampleRate =
                    if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    } else {
                        48_000
                    }
                val channels =
                    if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    } else {
                        2
                    }
                val samplesPerWindow =
                    ((sampleRate.toLong() * channels.toLong() * WINDOW_MS) / 1000L)
                        .coerceAtLeast(1L)

                val codec = MediaCodec.createDecoderByType(mime)
                decoder = codec
                codec.configure(format, null, null, 0)
                codec.start()

                val bufferInfo = MediaCodec.BufferInfo()
                val rmsValues = ArrayList<Float>((totalDurationMs / WINDOW_MS).toInt().coerceAtLeast(16))

                var windowSumSquares = 0.0
                var windowSampleCount = 0L
                var sawInputEos = false
                var sawOutputEos = false
                var lastProgress = -1

                while (!sawOutputEos) {
                    coroutineContext.ensureActive()

                    if (!sawInputEos) {
                        val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                        if (inputIndex >= 0) {
                            val inputBuffer = codec.getInputBuffer(inputIndex)
                            if (inputBuffer != null) {
                                val sampleSize = extractor.readSampleData(inputBuffer, 0)
                                if (sampleSize < 0) {
                                    codec.queueInputBuffer(
                                        inputIndex,
                                        0,
                                        0,
                                        0L,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                    )
                                    sawInputEos = true
                                } else {
                                    val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                                    codec.queueInputBuffer(inputIndex, 0, sampleSize, ptsUs, 0)
                                    extractor.advance()
                                    if (totalDurationMs > 0L) {
                                        val pct =
                                            ((ptsUs / 1000L) * 100L / totalDurationMs)
                                                .toInt()
                                                .coerceIn(0, 99)
                                        if (pct != lastProgress) {
                                            lastProgress = pct
                                            onProgress(pct)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val outputIndex = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                    if (outputIndex >= 0) {
                        val outputBuffer = codec.getOutputBuffer(outputIndex)
                        if (outputBuffer != null && bufferInfo.size > 0) {
                            outputBuffer.position(bufferInfo.offset)
                            outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            val shortBuf = outputBuffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            while (shortBuf.hasRemaining()) {
                                val sample = shortBuf.get().toDouble() / 32768.0
                                windowSumSquares += sample * sample
                                windowSampleCount++
                                if (windowSampleCount >= samplesPerWindow) {
                                    val rms = sqrt(windowSumSquares / windowSampleCount)
                                    val db =
                                        if (rms > 1e-6) {
                                            (20.0 * log10(rms)).toFloat()
                                        } else {
                                            -120f
                                        }
                                    rmsValues.add(db)
                                    windowSumSquares = 0.0
                                    windowSampleCount = 0L
                                }
                            }
                        }
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            sawOutputEos = true
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                    }
                }

                if (windowSampleCount > 0L) {
                    val rms = sqrt(windowSumSquares / windowSampleCount)
                    val db = if (rms > 1e-6) (20.0 * log10(rms)).toFloat() else -120f
                    rmsValues.add(db)
                }

                onProgress(100)
                SilenceSegmentAlgorithm.detectSegments(
                    rmsWindowDb = rmsValues.toFloatArray(),
                    windowMs = WINDOW_MS,
                    totalDurationMs = totalDurationMs,
                )
            } finally {
                try {
                    decoder?.stop()
                } catch (_: Exception) {}
                try {
                    decoder?.release()
                } catch (_: Exception) {}
                try {
                    extractor.release()
                } catch (_: Exception) {}
            }
        }

    private fun findAudioTrack(extractor: MediaExtractor): Int? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) return i
        }
        return null
    }
}
