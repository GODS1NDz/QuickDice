package com.quickdice.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.OvershootInterpolator
import kotlin.math.roundToInt

/**
 * Bespoke dark-luxury skeuomorphic hardware toggle switch:
 * - Carved obsidian recessed channel with soft inner shadow & subtle bottom catch-light
 * - Warm restrained amber-yellow backlit channel glow when ON (ZERO Material purple tint!)
 * - Sculpted 3D brushed titanium-metal sliding knob with recessed center dimple & amber micro-jewel
 */
class SkeuomorphicToggleView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var checked: Boolean = false
    private var progress: Float = 0f
    private var animator: ValueAnimator? = null
    private var onCheckedChanged: ((Boolean) -> Unit)? = null

    private val trackRect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    init {
        isClickable = true
        isFocusable = true
        setOnClickListener {
            val next = !checked
            setChecked(next, animate = true)
            onCheckedChanged?.invoke(next)
        }
    }

    fun isChecked(): Boolean = checked

    fun setOnCheckedChangeListener(listener: ((Boolean) -> Unit)?) {
        onCheckedChanged = listener
    }

    fun setChecked(isChecked: Boolean, animate: Boolean = false) {
        if (checked == isChecked && !animate) {
            progress = if (isChecked) 1f else 0f
            invalidate()
            return
        }
        checked = isChecked
        animator?.cancel()
        val target = if (isChecked) 1f else 0f
        if (!animate || width == 0) {
            progress = target
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = 280L
            interpolator = OvershootInterpolator(1.25f)
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val density = resources.displayMetrics.density
        val defaultW = (58f * density).roundToInt()
        val defaultH = (32f * density).roundToInt()
        val w = resolveSize(defaultW, widthMeasureSpec)
        val h = resolveSize(defaultH, heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val p = progress.coerceIn(0f, 1f)
        val padY = h * 0.06f
        val r = (h - padY * 2f) / 2f

        // 1. Subtle lower outer highlight rim (makes channel look carved into the dark pill)
        trackRect.set(0f, padY + 1.5f, w, h - padY + 1.5f)
        paint.shader = null
        paint.color = Color.argb(20, 255, 255, 255)
        canvas.drawRoundRect(trackRect, r, r, paint)

        // 2. Deep carved matte obsidian slot
        trackRect.set(0f, padY, w, h - padY)
        paint.alpha = 255
        paint.shader = LinearGradient(
            0f, trackRect.top, 0f, trackRect.bottom,
            Color.rgb(11, 11, 14),
            Color.rgb(24, 24, 29),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(trackRect, r, r, paint)

        // 3. Restrained warm amber-yellow backlit channel glow when ON (interpolates smoothly)
        if (p > 0.01f) {
            paint.shader = LinearGradient(
                0f, trackRect.top, w, trackRect.bottom,
                Color.rgb(168, 126, 26),
                Color.rgb(232, 193, 72),
                Shader.TileMode.CLAMP
            )
            paint.alpha = (225f * p).roundToInt()
            canvas.drawRoundRect(trackRect, r, r, paint)

            // Recessed top shadow over the amber glow so it still feels physically sunken!
            paint.shader = LinearGradient(
                0f, trackRect.top, 0f, trackRect.top + r * 0.85f,
                Color.argb((125f * p).roundToInt(), 20, 14, 4),
                Color.argb(0, 20, 14, 4),
                Shader.TileMode.CLAMP
            )
            paint.alpha = 255
            canvas.drawRoundRect(trackRect, r, r, paint)
        } else {
            // Subtle top inner recess shadow in OFF state
            paint.shader = LinearGradient(
                0f, trackRect.top, 0f, trackRect.top + r * 0.9f,
                Color.argb(140, 0, 0, 0),
                Color.argb(0, 0, 0, 0),
                Shader.TileMode.CLAMP
            )
            paint.alpha = 255
            canvas.drawRoundRect(trackRect, r, r, paint)
        }

        // 4. Sculpted 3D brushed titanium metallic sliding knob thumb
        val thumbInset = h * 0.13f
        val thumbR = (h - thumbInset * 2f) / 2f
        val minCx = thumbInset + thumbR
        val maxCx = w - thumbInset - thumbR
        val cx = minCx + (maxCx - minCx) * progress.coerceIn(-0.08f, 1.08f)
        val cy = h * 0.5f

        // Knob soft cast shadow inside recessed channel
        paint.shader = null
        paint.color = Color.argb(120, 0, 0, 0)
        canvas.drawCircle(cx + h * 0.03f, cy + h * 0.07f, thumbR * 1.04f, paint)
        paint.color = Color.argb(65, 0, 0, 0)
        canvas.drawCircle(cx + h * 0.02f, cy + h * 0.11f, thumbR * 1.12f, paint)

        // Knob convex 3D satin-metal body
        paint.alpha = 255
        paint.shader = LinearGradient(
            cx - thumbR * 0.5f, cy - thumbR,
            cx + thumbR * 0.5f, cy + thumbR,
            Color.rgb(76, 77, 86),
            Color.rgb(34, 35, 41),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, thumbR, paint)

        // Subtle top-left metallic highlight crescent
        paint.shader = RadialGradient(
            cx - thumbR * 0.25f, cy - thumbR * 0.35f, thumbR * 0.95f,
            Color.argb(68, 255, 255, 255),
            Color.argb(0, 255, 255, 255),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, thumbR * 0.94f, paint)

        // Machined concave center dimple (inverted gradient for true tactile thumb scoop!)
        val dimpleR = thumbR * 0.56f
        paint.shader = LinearGradient(
            cx, cy - dimpleR, cx, cy + dimpleR,
            Color.rgb(28, 29, 34),
            Color.rgb(60, 61, 69),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, dimpleR, paint)

        // Tiny jewel LED center dot: warm glowing amber-yellow when ON, brushed dark steel when OFF
        val dotR = thumbR * 0.20f
        if (p > 0.02f) {
            // Soft amber micro-halo
            paint.shader = RadialGradient(
                cx, cy, dotR * 2.4f,
                Color.argb((120f * p).roundToInt(), 245, 212, 96),
                Color.argb(0, 245, 212, 96),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, dotR * 2.4f, paint)
        }
        val rCol = (68 + (244 - 68) * p).roundToInt()
        val gCol = (69 + (210 - 69) * p).roundToInt()
        val bCol = (78 + (92 - 78) * p).roundToInt()
        paint.shader = null
        paint.color = Color.rgb(rCol, gCol, bCol)
        canvas.drawCircle(cx, cy, dotR, paint)
    }
}
