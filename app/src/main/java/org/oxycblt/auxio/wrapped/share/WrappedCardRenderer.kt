/*
 * Copyright (c) 2026 Auxio Project
 * WrappedCardRenderer.kt is part of Auxio.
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
 
package org.oxycblt.auxio.wrapped.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.FileProvider
import androidx.core.view.isVisible
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.toBitmap
import com.google.android.material.card.MaterialCardView
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.ViewWrappedShareCardBinding
import org.oxycblt.auxio.databinding.ViewWrappedShareTopBinding
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.auxio.util.getAttrColorCompat
import org.oxycblt.auxio.util.getPlural
import org.oxycblt.auxio.wrapped.domain.WrappedSummary
import org.oxycblt.auxio.wrapped.ui.WrappedFormatUtil
import org.oxycblt.musikr.covers.Cover

enum class ShareCardVariant {
    SUMMARY_4_5,
    SUMMARY_9_16,
    TOP_SONGS_9_16,
    TOP_ARTISTS_9_16,
}

/**
 * Renders themed PNG summary & ranking cards (4:5 or 9:16) using the active Auxio theme/accent and
 * shares them via Android's FileProvider without requiring storage permissions.
 */
class WrappedCardRenderer @Inject constructor(private val imageLoader: ImageLoader) {
    private data class TopRowData(
        val rank: Int,
        val title: String,
        val subtitle: String,
        val coverBitmap: Bitmap?,
    )

    suspend fun renderAndGetUri(
        themedContext: Context,
        summary: WrappedSummary,
        variant: ShareCardVariant = ShareCardVariant.SUMMARY_4_5,
    ): Uri? {
        val widthPx = CARD_WIDTH_PX
        val heightPx =
            when (variant) {
                ShareCardVariant.SUMMARY_4_5 -> CARD_HEIGHT_4_5_PX
                ShareCardVariant.SUMMARY_9_16,
                ShareCardVariant.TOP_SONGS_9_16,
                ShareCardVariant.TOP_ARTISTS_9_16 -> CARD_HEIGHT_9_16_PX
            }

        val bitmap =
            when (variant) {
                ShareCardVariant.SUMMARY_4_5,
                ShareCardVariant.SUMMARY_9_16 -> {
                    val songCoverBitmap =
                        loadCoverBitmap(
                            themedContext,
                            summary.topSongs.firstOrNull()?.song?.cover,
                            sizePx = 384,
                        )
                    val albumCoverBitmap =
                        loadCoverBitmap(
                            themedContext,
                            summary.topAlbums.firstOrNull()?.album?.covers?.covers?.firstOrNull(),
                            sizePx = 384,
                        )
                    withContext(Dispatchers.Main) {
                        val binding =
                            ViewWrappedShareCardBinding.inflate(LayoutInflater.from(themedContext))
                        bindCard(
                            context = themedContext,
                            binding = binding,
                            summary = summary,
                            songCoverBitmap = songCoverBitmap,
                            albumCoverBitmap = albumCoverBitmap,
                        )
                        drawToBitmap(binding.root, widthPx, heightPx)
                    }
                }
                ShareCardVariant.TOP_SONGS_9_16 -> {
                    val rows =
                        summary.topSongs.take(5).map { ranked ->
                            TopRowData(
                                rank = ranked.rank,
                                title = ranked.song.name.resolve(themedContext),
                                subtitle =
                                    themedContext.getString(
                                        R.string.fmt_two,
                                        ranked.song.artists.resolveNames(themedContext),
                                        WrappedFormatUtil.formatPlaysAndDuration(
                                            themedContext,
                                            ranked.playCount,
                                            ranked.listenedMs,
                                        ),
                                    ),
                                coverBitmap = loadCoverBitmap(themedContext, ranked.song.cover),
                            )
                        }
                    withContext(Dispatchers.Main) {
                        val binding =
                            ViewWrappedShareTopBinding.inflate(LayoutInflater.from(themedContext))
                        bindTopCard(
                            context = themedContext,
                            binding = binding,
                            summary = summary,
                            title = themedContext.getString(R.string.lbl_wrapped_top_songs),
                            rows = rows,
                        )
                        drawToBitmap(binding.root, widthPx, heightPx)
                    }
                }
                ShareCardVariant.TOP_ARTISTS_9_16 -> {
                    val rows =
                        summary.topArtists.take(5).map { ranked ->
                            TopRowData(
                                rank = ranked.rank,
                                title = ranked.artist.name.resolve(themedContext),
                                subtitle =
                                    WrappedFormatUtil.formatPlaysAndDuration(
                                        themedContext,
                                        ranked.playCount,
                                        ranked.listenedMs,
                                    ),
                                coverBitmap =
                                    loadCoverBitmap(
                                        themedContext,
                                        ranked.artist.covers.covers.firstOrNull(),
                                    ),
                            )
                        }
                    withContext(Dispatchers.Main) {
                        val binding =
                            ViewWrappedShareTopBinding.inflate(LayoutInflater.from(themedContext))
                        bindTopCard(
                            context = themedContext,
                            binding = binding,
                            summary = summary,
                            title = themedContext.getString(R.string.lbl_wrapped_top_artists),
                            rows = rows,
                        )
                        drawToBitmap(binding.root, widthPx, heightPx)
                    }
                }
            }

        return withContext(Dispatchers.IO) {
            try {
                val dir = File(themedContext.cacheDir, SHARE_DIR).apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val file = File(dir, "auxio_wrapped_${System.currentTimeMillis()}.png")
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                FileProvider.getUriForFile(
                    themedContext,
                    "${themedContext.packageName}.fileprovider",
                    file,
                )
            } finally {
                bitmap.recycle()
            }
        }
    }

    fun launchShareIntent(context: Context, uri: Uri) {
        val shareIntent =
            Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        context.startActivity(
            Intent.createChooser(shareIntent, context.getString(R.string.lbl_wrapped_share_card)),
        )
    }

    private fun drawToBitmap(root: View, widthPx: Int, heightPx: Int): Bitmap {
        val widthSpec = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY)
        root.measure(widthSpec, heightSpec)
        root.layout(0, 0, widthPx, heightPx)
        val output = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        root.draw(canvas)
        return output
    }

    private suspend fun loadCoverBitmap(
        context: Context,
        cover: Cover?,
        sizePx: Int = 256,
    ): Bitmap? {
        if (cover == null) return null
        return try {
            val request = ImageRequest.Builder(context).data(cover).size(sizePx).build()
            imageLoader.execute(request).image?.toBitmap()
        } catch (_: Exception) {
            null
        }
    }

    private fun bindCard(
        context: Context,
        binding: ViewWrappedShareCardBinding,
        summary: WrappedSummary,
        songCoverBitmap: Bitmap?,
        albumCoverBitmap: Bitmap?,
    ) {
        binding.shareCardPeriod.text = WrappedFormatUtil.formatPeriodLabel(context, summary)
        binding.shareCardDuration.text =
            WrappedFormatUtil.formatDuration(context, summary.totalListenedMs)
        binding.shareCardSongs.text =
            context.getPlural(R.plurals.fmt_song_count, summary.uniqueSongsCount)
        binding.shareCardPlays.text =
            context.getPlural(R.plurals.fmt_wrapped_plays, summary.totalPlays)

        val topArtist = summary.topArtists.firstOrNull()?.artist?.name?.resolve(context)
        binding.shareCardTopArtist.isVisible = topArtist != null
        if (topArtist != null) {
            binding.shareCardTopArtist.text =
                "${context.getString(R.string.lbl_wrapped_story_top_artist)}: $topArtist"
        }

        val topSong = summary.topSongs.firstOrNull()?.song
        val topAlbum = summary.topAlbums.firstOrNull()?.album
        binding.shareCardCoversRow.isVisible = topSong != null || topAlbum != null

        binding.shareCardSongContainer.isVisible = topSong != null
        if (topSong != null) {
            binding.shareCardSongTitle.text = topSong.name.resolve(context)
            if (songCoverBitmap != null) {
                binding.shareCardSongCover.setImageBitmap(songCoverBitmap)
            } else {
                binding.shareCardSongCover.setImageResource(R.drawable.ic_song_24)
            }
        }

        binding.shareCardAlbumContainer.isVisible = topAlbum != null
        if (topAlbum != null) {
            binding.shareCardAlbumTitle.text = topAlbum.name.resolve(context)
            if (albumCoverBitmap != null) {
                binding.shareCardAlbumCover.setImageBitmap(albumCoverBitmap)
            } else {
                binding.shareCardAlbumCover.setImageResource(R.drawable.ic_album_24)
            }
        }

        val habits = summary.habits
        binding.shareCardHabits.isVisible = habits != null
        if (habits != null) {
            val hour =
                "${context.getString(R.string.lbl_wrapped_favorite_hour)}: ${WrappedFormatUtil.formatHour(context, habits.favoriteHour)}"
            val streak =
                "${context.getString(R.string.lbl_wrapped_longest_streak)}: ${context.getPlural(R.plurals.fmt_wrapped_streak_days, habits.longestStreakDays)}"
            binding.shareCardHabits.text = context.getString(R.string.fmt_two, hour, streak)
        }
    }

    private fun bindTopCard(
        context: Context,
        binding: ViewWrappedShareTopBinding,
        summary: WrappedSummary,
        title: String,
        rows: List<TopRowData>,
    ) {
        binding.shareTopPeriod.text = WrappedFormatUtil.formatPeriodLabel(context, summary)
        binding.shareTopTitle.text = title
        val durationStr = WrappedFormatUtil.formatDuration(context, summary.totalListenedMs)
        val playsStr = context.getPlural(R.plurals.fmt_wrapped_plays, summary.totalPlays)
        binding.shareTopSubtitle.text = context.getString(R.string.fmt_two, durationStr, playsStr)

        binding.shareTopList.removeAllViews()
        val cardBg =
            context
                .getAttrColorCompat(com.google.android.material.R.attr.colorSurfaceContainerHigh)
                .defaultColor
        val primaryColor =
            context.getAttrColorCompat(androidx.appcompat.R.attr.colorPrimary).defaultColor
        val textPrimary = context.getAttrColorCompat(android.R.attr.textColorPrimary).defaultColor
        val textSecondary =
            context.getAttrColorCompat(android.R.attr.textColorSecondary).defaultColor

        for (row in rows) {
            val card =
                MaterialCardView(context).apply {
                    setCardBackgroundColor(cardBg)
                    radius = 28f
                    cardElevation = 0f
                    strokeWidth = 0
                    layoutParams =
                        LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                            )
                            .apply { bottomMargin = 24 }
                }

            val rowLayout =
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(32, 28, 32, 28)
                }

            val rankView =
                TextView(context).apply {
                    text = context.getString(R.string.fmt_wrapped_rank, row.rank)
                    textSize = 26f
                    setTextColor(primaryColor)
                    paint.isFakeBoldText = true
                    layoutParams =
                        LinearLayout.LayoutParams(96, LinearLayout.LayoutParams.WRAP_CONTENT)
                }

            val coverView =
                ShapeableImageView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(128, 128).apply { marginEnd = 28 }
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    shapeAppearanceModel =
                        ShapeAppearanceModel.builder()
                            .setAllCorners(CornerFamily.ROUNDED, 20f)
                            .build()
                    if (row.coverBitmap != null) {
                        setImageBitmap(row.coverBitmap)
                    } else {
                        setImageResource(R.drawable.ic_wrapped_48)
                    }
                }

            val textCol =
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams =
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }

            val titleView =
                TextView(context).apply {
                    text = row.title
                    textSize = 22f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(textPrimary)
                    paint.isFakeBoldText = true
                }

            val subView =
                TextView(context).apply {
                    text = row.subtitle
                    textSize = 16f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(textSecondary)
                }

            textCol.addView(titleView)
            textCol.addView(subView)
            rowLayout.addView(rankView)
            rowLayout.addView(coverView)
            rowLayout.addView(textCol)
            card.addView(rowLayout)
            binding.shareTopList.addView(card)
        }
    }

    private companion object {
        const val CARD_WIDTH_PX = 1080
        const val CARD_HEIGHT_4_5_PX = 1350
        const val CARD_HEIGHT_9_16_PX = 1920
        const val SHARE_DIR = "wrapped_share"
    }
}
