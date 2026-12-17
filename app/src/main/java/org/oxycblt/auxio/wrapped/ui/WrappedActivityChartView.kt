/*
 * Copyright (c) 2026 Auxio Project
 * WrappedActivityChartView.kt is part of Auxio.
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
 
package org.oxycblt.auxio.wrapped.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import androidx.appcompat.R as AR
import com.google.android.material.R as MR
import org.oxycblt.auxio.util.getAttrColorCompat
import org.oxycblt.auxio.wrapped.domain.ActivityBucket

/** Lightweight Material 3 bar chart displaying listening activity across days, weeks, or months. */
class WrappedActivityChartView
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0) :
    View(context, attrs, defStyleAttr) {
    private var buckets: List<ActivityBucket> = emptyList()

    private val peakPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = context.getAttrColorCompat(AR.attr.colorPrimary).defaultColor
        }
    private val barPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = context.getAttrColorCompat(MR.attr.colorSecondaryContainer).defaultColor
        }
    private val emptyBarPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = context.getAttrColorCompat(MR.attr.colorSurfaceContainerHighest).defaultColor
        }
    private val labelPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = context.getAttrColorCompat(MR.attr.colorOnSurfaceVariant).defaultColor
            textAlign = Paint.Align.CENTER
            textSize =
                TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_SP,
                    11f,
                    resources.displayMetrics,
                )
        }

    private val barRect = RectF()
    private val cornerRadius = 6f * resources.displayMetrics.density
    private val minBarHeight = 4f * resources.displayMetrics.density
    private val labelAreaHeight = 20f * resources.displayMetrics.density
    private val topPaddingPx = 4f * resources.displayMetrics.density

    fun setBuckets(newBuckets: List<ActivityBucket>) {
        if (buckets == newBuckets) return
        buckets = newBuckets
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (buckets.isEmpty()) return

        val availWidth = (width - paddingStart - paddingEnd).toFloat()
        val availHeight = (height - paddingTop - paddingBottom - labelAreaHeight - topPaddingPx)
        if (availWidth <= 0f || availHeight <= 0f) return

        val count = buckets.size
        val maxMs = buckets.maxOfOrNull { it.listenedMs }?.coerceAtLeast(1L) ?: 1L
        val slotWidth = availWidth / count
        val barWidth =
            (slotWidth * 0.62f).coerceIn(
                4f * resources.displayMetrics.density,
                28f * resources.displayMetrics.density,
            )
        val bottomY = paddingTop + topPaddingPx + availHeight
        val labelY = height - paddingBottom - 4f * resources.displayMetrics.density
        val labelStride =
            when {
                count <= 12 -> 1
                count <= 20 -> 2
                else -> 5
            }

        for (i in 0 until count) {
            val bucket = buckets[i]
            val centerX = paddingStart + slotWidth * (i + 0.5f)
            val ratio = (bucket.listenedMs.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)
            val barH =
                if (bucket.listenedMs > 0L) {
                    (availHeight * ratio).coerceAtLeast(minBarHeight * 2f)
                } else {
                    minBarHeight
                }

            barRect.set(
                centerX - barWidth / 2f,
                bottomY - barH,
                centerX + barWidth / 2f,
                bottomY,
            )

            val paint =
                when {
                    bucket.listenedMs <= 0L -> emptyBarPaint
                    bucket.isPeak -> peakPaint
                    else -> barPaint
                }
            canvas.drawRoundRect(barRect, cornerRadius, cornerRadius, paint)

            if (i % labelStride == 0 || i == count - 1) {
                canvas.drawText(bucket.label, centerX, labelY, labelPaint)
            }
        }
    }
}
