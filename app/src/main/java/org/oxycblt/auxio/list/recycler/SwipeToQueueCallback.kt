/*
 * Copyright (c) 2026 Auxio Project
 * SwipeToQueueCallback.kt is part of Auxio.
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
 
package org.oxycblt.auxio.list.recycler

import android.graphics.Canvas
import android.graphics.Paint
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.R as MR
import java.lang.ref.WeakReference
import org.oxycblt.auxio.R
import org.oxycblt.auxio.util.getAttrColorCompat
import org.oxycblt.musikr.Song

/**
 * [ItemTouchHelper.SimpleCallback] that enables swipe-to-queue on song rows:
 * - Swipe RIGHT -> Play next
 * - Swipe LEFT -> Add to queue
 */
class SwipeToQueueCallback(
    private val songForPosition: (Int) -> Song?,
    private val canSwipe: () -> Boolean,
    private val onPlayNext: (Song) -> Unit,
    private val onAddToQueue: (Song) -> Unit,
) : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {

    private var recyclerViewRef: WeakReference<RecyclerView>? = null
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun getSwipeDirs(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
    ): Int {
        recyclerViewRef = WeakReference(recyclerView)
        if (!canSwipe()) return 0
        val pos = viewHolder.bindingAdapterPosition
        if (pos == RecyclerView.NO_POSITION || songForPosition(pos) == null) return 0
        return super.getSwipeDirs(recyclerView, viewHolder)
    }

    override fun onMove(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        target: RecyclerView.ViewHolder,
    ): Boolean = false

    override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
        super.onSelectedChanged(viewHolder, actionState)
        if (actionState == ItemTouchHelper.ACTION_STATE_SWIPE) {
            recyclerViewRef?.get()?.parent?.requestDisallowInterceptTouchEvent(true)
        }
    }

    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
        val pos = viewHolder.bindingAdapterPosition
        if (pos == RecyclerView.NO_POSITION) return
        recyclerViewRef?.get()?.adapter?.notifyItemChanged(pos)
        val song = songForPosition(pos) ?: return
        if (direction == ItemTouchHelper.RIGHT) {
            onPlayNext(song)
        } else if (direction == ItemTouchHelper.LEFT) {
            onAddToQueue(song)
        }
    }

    override fun onChildDraw(
        c: Canvas,
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        dX: Float,
        dY: Float,
        actionState: Int,
        isCurrentlyActive: Boolean,
    ) {
        if (actionState == ItemTouchHelper.ACTION_STATE_SWIPE && dX != 0f) {
            val itemView = viewHolder.itemView
            val ctx = recyclerView.context
            val isRight = dX > 0f
            val bgColor =
                ctx.getAttrColorCompat(
                        if (isRight) MR.attr.colorPrimaryContainer
                        else MR.attr.colorSecondaryContainer,
                    )
                    .defaultColor
            val iconColor =
                ctx.getAttrColorCompat(
                        if (isRight) MR.attr.colorOnPrimaryContainer
                        else MR.attr.colorOnSecondaryContainer,
                    )
                    .defaultColor
            val iconRes = if (isRight) R.drawable.ic_play_next_24 else R.drawable.ic_queue_add_24

            bgPaint.color = bgColor
            if (isRight) {
                c.drawRect(
                    itemView.left.toFloat(),
                    itemView.top.toFloat(),
                    (itemView.left + dX).coerceAtMost(itemView.right.toFloat()),
                    itemView.bottom.toFloat(),
                    bgPaint,
                )
            } else {
                c.drawRect(
                    (itemView.right + dX).coerceAtLeast(itemView.left.toFloat()),
                    itemView.top.toFloat(),
                    itemView.right.toFloat(),
                    itemView.bottom.toFloat(),
                    bgPaint,
                )
            }

            ContextCompat.getDrawable(ctx, iconRes)?.mutate()?.let { icon ->
                icon.setTint(iconColor)
                val size = icon.intrinsicWidth.coerceAtLeast(24)
                val margin = ctx.resources.getDimensionPixelSize(R.dimen.spacing_medium)
                val top = itemView.top + (itemView.height - size) / 2
                val left = if (isRight) itemView.left + margin else itemView.right - margin - size
                icon.setBounds(left, top, left + size, top + size)
                icon.draw(c)
            }
        }
        super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
    }

    companion object {
        fun attach(
            recyclerView: RecyclerView,
            songForPosition: (Int) -> Song?,
            canSwipe: () -> Boolean,
            onPlayNext: (Song) -> Unit,
            onAddToQueue: (Song) -> Unit,
        ): ItemTouchHelper =
            ItemTouchHelper(
                    SwipeToQueueCallback(songForPosition, canSwipe, onPlayNext, onAddToQueue),
                )
                .apply { attachToRecyclerView(recyclerView) }
    }
}
