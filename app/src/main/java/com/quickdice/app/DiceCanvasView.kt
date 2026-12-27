package com.quickdice.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat

class DiceCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var mode: DecisionMode = DecisionMode.DICE
        set(value) {
            field = value
            invalidate()
        }

    var diceValue: Int = 6
        set(value) {
            field = value.coerceIn(1, 6)
            invalidate()
        }

    var coinYes: Boolean = true
        set(value) {
            field = value
            invalidate()
        }

    var poolLabel: String = "抽签"
        set(value) {
            field = value
            invalidate()
        }

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    private val pipDarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val pipRedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val bodyRect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val w = width.toFloat()
        val h = height.toFloat()
        val size = minOf(w, h)
        val inset = size * 0.08f
        val left = (w - size) / 2f + inset
        val top = (h - size) / 2f + inset
        val right = left + size - inset * 2f
        val bottom = top + size - inset * 2f
        bodyRect.set(left, top, right, bottom)

        bodyPaint.color = ContextCompat.getColor(context, R.color.die_surface)
        borderPaint.color = ContextCompat.getColor(context, R.color.die_border)
        borderPaint.strokeWidth = size * 0.022f
        pipDarkPaint.color = ContextCompat.getColor(context, R.color.die_pip_dark)
        pipRedPaint.color = ContextCompat.getColor(context, R.color.die_pip_red)

        when (mode) {
            DecisionMode.DICE -> drawDice(canvas, size)
            DecisionMode.COIN -> drawCoin(canvas, size)
            DecisionMode.POOL -> drawPoolBadge(canvas, size)
        }
    }

    private fun drawDice(canvas: Canvas, size: Float) {
        val radius = size * 0.20f
        canvas.drawRoundRect(bodyRect, radius, radius, bodyPaint)
        canvas.drawRoundRect(bodyRect, radius, radius, borderPaint)

        val bw = bodyRect.width()
        val cx = bodyRect.centerX()
        val cy = bodyRect.centerY()
        val offset = bw * 0.25f
        val pipR = if (diceValue == 1) bw * 0.135f else bw * 0.085f

        // Classic East Asian die aesthetic: 1 and 4 are vermilion red
        val paint = if (diceValue == 1 || diceValue == 4) pipRedPaint else pipDarkPaint

        val points: List<Pair<Float, Float>> = when (diceValue) {
            1 -> listOf(cx to cy)
            2 -> listOf((cx - offset) to (cy - offset), (cx + offset) to (cy + offset))
            3 -> listOf((cx - offset) to (cy - offset), cx to cy, (cx + offset) to (cy + offset))
            4 -> listOf(
                (cx - offset) to (cy - offset), (cx + offset) to (cy - offset),
                (cx - offset) to (cy + offset), (cx + offset) to (cy + offset)
            )
            5 -> listOf(
                (cx - offset) to (cy - offset), (cx + offset) to (cy - offset),
                cx to cy,
                (cx - offset) to (cy + offset), (cx + offset) to (cy + offset)
            )
            else -> listOf(
                (cx - offset) to (cy - offset), (cx + offset) to (cy - offset),
                (cx - offset) to cy, (cx + offset) to cy,
                (cx - offset) to (cy + offset), (cx + offset) to (cy + offset)
            )
        }

        for ((px, py) in points) {
            canvas.drawCircle(px, py, pipR, paint)
        }
    }

    private fun drawCoin(canvas: Canvas, size: Float) {
        val cx = bodyRect.centerX()
        val cy = bodyRect.centerY()
        val r = bodyRect.width() / 2f

        canvas.drawCircle(cx, cy, r, bodyPaint)
        borderPaint.color = if (coinYes) pipRedPaint.color else ContextCompat.getColor(context, R.color.die_border)
        borderPaint.strokeWidth = size * 0.032f
        canvas.drawCircle(cx, cy, r, borderPaint)

        textPaint.color = if (coinYes) pipRedPaint.color else pipDarkPaint.color
        textPaint.textSize = size * 0.22f
        val text = if (coinYes) "去！" else "算了"
        val baseline = cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(text, cx, baseline, textPaint)
    }

    private fun drawPoolBadge(canvas: Canvas, size: Float) {
        val radius = size * 0.22f
        canvas.drawRoundRect(bodyRect, radius, radius, bodyPaint)
        borderPaint.color = pipRedPaint.color
        borderPaint.strokeWidth = size * 0.025f
        canvas.drawRoundRect(bodyRect, radius, radius, borderPaint)

        val display = if (poolLabel.length > 4) poolLabel.take(4) + "…" else poolLabel.ifEmpty { "抽签" }
        textPaint.color = pipDarkPaint.color
        textPaint.textSize = when {
            display.length <= 2 -> size * 0.23f
            display.length == 3 -> size * 0.19f
            else -> size * 0.15f
        }
        val baseline = bodyRect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(display, bodyRect.centerX(), baseline, textPaint)
    }
}
