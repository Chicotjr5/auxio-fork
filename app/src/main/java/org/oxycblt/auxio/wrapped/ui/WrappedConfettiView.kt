/*
 * Copyright (c) 2026 Auxio Project
 * WrappedConfettiView.kt is part of Auxio.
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

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import androidx.appcompat.R as AR
import com.google.android.material.R as MR
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import org.oxycblt.auxio.util.getAttrColorCompat

/**
 * Lightweight confetti overlay that emits themed lines and cubes from both lateral edges of a story
 * card without blocking touch input.
 */
class WrappedConfettiView
@JvmOverloads
constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {
    private enum class Shape {
        LINE,
        CUBE,
    }

    private class Particle(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var angleDeg: Float,
        val angularVelDegPerSec: Float,
        val widthPx: Float,
        val heightPx: Float,
        val shape: Shape,
        val color: Int,
        var ageSec: Float = 0f,
        val lifetimeSec: Float,
    )

    private val particles = ArrayList<Particle>(PARTICLE_COUNT)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var lastFrameUptimeMs = 0L
    private var isAnimating = false

    private val density = resources.displayMetrics.density
    private val gravityPx = 560f * density
    private val palette: IntArray by lazy {
        intArrayOf(
            context.getAttrColorCompat(AR.attr.colorPrimary).defaultColor,
            context.getAttrColorCompat(MR.attr.colorSecondary).defaultColor,
            context.getAttrColorCompat(MR.attr.colorTertiary).defaultColor,
            context.getAttrColorCompat(MR.attr.colorPrimaryContainer).defaultColor,
            context.getAttrColorCompat(MR.attr.colorSecondaryContainer).defaultColor,
        )
    }

    private val frameRunnable =
        object : Runnable {
            override fun run() {
                if (!isAnimating) return
                val now = SystemClock.uptimeMillis()
                val dt =
                    if (lastFrameUptimeMs == 0L) {
                        1f / 60f
                    } else {
                        ((now - lastFrameUptimeMs) / 1000f).coerceIn(0f, 0.05f)
                    }
                lastFrameUptimeMs = now

                stepParticles(dt)
                invalidate()

                if (particles.isNotEmpty()) {
                    postOnAnimation(this)
                } else {
                    isAnimating = false
                    lastFrameUptimeMs = 0L
                }
            }
        }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun burstFromCardSides(cardBounds: RectF) {
        if (!ValueAnimator.areAnimatorsEnabled() || width <= 0 || height <= 0) return

        particles.clear()
        val perSide = PARTICLE_COUNT / 2
        val spanY = cardBounds.height().coerceAtLeast(48f * density)

        for (side in 0..1) {
            val isLeft = side == 0
            val originX = if (isLeft) cardBounds.left else cardBounds.right

            for (i in 0 until perSide) {
                val fraction = (i + 0.5f) / perSide.toFloat()
                val jitterY = (Random.nextFloat() - 0.5f) * (spanY / perSide)
                val originY =
                    (cardBounds.top + fraction * spanY + jitterY).coerceIn(
                        cardBounds.top,
                        cardBounds.bottom,
                    )

                // Emit outward from the card sides with a gentle upward arc.
                val spreadRad = ((Random.nextFloat() - 0.65f) * 1.15f).toDouble()
                val speed = (220f + Random.nextFloat() * 240f) * density
                val baseAngle = if (isLeft) PI else 0.0
                val angle = baseAngle + if (isLeft) -spreadRad else spreadRad
                val vx = (cos(angle) * speed).toFloat()
                val vy = (sin(angle) * speed - 90f * density).toFloat()

                val shape = if (Random.nextBoolean()) Shape.LINE else Shape.CUBE
                val sizeDp =
                    if (shape == Shape.CUBE) {
                        6f + Random.nextFloat() * 4f
                    } else {
                        10f + Random.nextFloat() * 8f
                    }
                val thicknessDp =
                    if (shape == Shape.CUBE) {
                        sizeDp
                    } else {
                        3f + Random.nextFloat() * 1.5f
                    }

                particles +=
                    Particle(
                        x = originX,
                        y = originY,
                        vx = vx,
                        vy = vy,
                        angleDeg = Random.nextFloat() * 360f,
                        angularVelDegPerSec = (Random.nextFloat() - 0.5f) * 420f,
                        widthPx = sizeDp * density,
                        heightPx = thicknessDp * density,
                        shape = shape,
                        color = palette[Random.nextInt(palette.size)],
                        lifetimeSec = 0.95f + Random.nextFloat() * 0.3f,
                    )
            }
        }

        lastFrameUptimeMs = SystemClock.uptimeMillis()
        if (!isAnimating) {
            isAnimating = true
            postOnAnimation(frameRunnable)
        }
    }

    fun clear() {
        isAnimating = false
        removeCallbacks(frameRunnable)
        particles.clear()
        lastFrameUptimeMs = 0L
        invalidate()
    }

    override fun onDetachedFromWindow() {
        clear()
        super.onDetachedFromWindow()
    }

    private fun stepParticles(dt: Float) {
        val drag = 0.96f
        val iter = particles.iterator()
        while (iter.hasNext()) {
            val p = iter.next()
            p.ageSec += dt
            if (p.ageSec >= p.lifetimeSec) {
                iter.remove()
                continue
            }
            p.vx *= drag
            p.vy = p.vy * drag + gravityPx * dt
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.angleDeg = (p.angleDeg + p.angularVelDegPerSec * dt) % 360f
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (particles.isEmpty()) return

        for (p in particles) {
            val progress = (p.ageSec / p.lifetimeSec).coerceIn(0f, 1f)
            val alpha =
                if (progress < 0.65f) {
                    1f
                } else {
                    1f - ((progress - 0.65f) / 0.35f)
                }
            paint.color = p.color
            paint.alpha = (alpha * 235f).toInt().coerceIn(0, 255)

            canvas.save()
            canvas.translate(p.x, p.y)
            canvas.rotate(p.angleDeg)
            val halfW = p.widthPx * 0.5f
            val halfH = p.heightPx * 0.5f
            rect.set(-halfW, -halfH, halfW, halfH)
            val radius = if (p.shape == Shape.LINE) halfH else 2f * density
            canvas.drawRoundRect(rect, radius, radius, paint)
            canvas.restore()
        }
    }

    private companion object {
        const val PARTICLE_COUNT = 40
    }
}
