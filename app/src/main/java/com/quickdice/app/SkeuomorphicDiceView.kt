package com.quickdice.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 100% opaque real-time 60/120 FPS 3D satin-pearl skeuomorphic die.
 * Uses strictly separate opaqueFillPaint (alpha always 255) and overlayPaint to prevent alpha bleed.
 * Zero hard outlines; pure 3D directional lighting, concave machined pips (classic vermilion red 1-pip),
 * and damped multi-bounce gravity physics.
 */
class SkeuomorphicDiceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private data class Vec3(val x: Float, val y: Float, val z: Float)
    private data class Pt2(val x: Float, val y: Float)
    private data class FaceDef(val value: Int, val n: Vec3, val u: Vec3, val v: Vec3)

    private var currentMat: FloatArray = restingMatrixFor(6)
    private var liftNorm: Float = 0f
    private var scaleMult: Float = 1f
    private var motionAlpha: Float = 0f
    private var motionPhase: Float = 0f
    private var animator: ValueAnimator? = null

    var isRolling: Boolean = false
        private set

    var diceValue: Int = 6
        set(value) {
            field = value.coerceIn(1, 6)
            if (!isRolling) {
                currentMat = restingMatrixFor(field)
                liftNorm = 0f
                scaleMult = 1f
                motionAlpha = 0f
                invalidate()
            }
        }

    // Dedicated 100% opaque gradient paint (alpha ALWAYS stays 255!)
    private val opaqueFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        alpha = 255
    }

    // Separate paint ONLY for translucent highlights/reflections so opaqueFillPaint is never dimmed
    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val workPath = Path()
    private val ovalRect = RectF()
    private val projectedHull = ArrayList<Pt2>(HULL_3D_PTS.size)

    fun rollTo(
        targetValue: Int,
        onBounce: (Float) -> Unit = {},
        onLand: () -> Unit = {}
    ) {
        animator?.cancel()
        isRolling = true
        val target = targetValue.coerceIn(1, 6)
        diceValue = target

        val finalMat = restingMatrixFor(target)
        val signX = if (Random.nextBoolean()) 1f else -1f
        val signY = if (Random.nextBoolean()) 1f else -1f
        val signZ = if (Random.nextBoolean()) 1f else -1f

        val spinX = signX * (2.6f + Random.nextFloat() * 0.9f) * (2f * PI.toFloat())
        val spinY = signY * (2.1f + Random.nextFloat() * 0.9f) * (2f * PI.toFloat())
        val spinZ = signZ * (0.9f + Random.nextFloat() * 0.6f) * (2f * PI.toFloat())

        var bounce1Fired = false
        var bounce2Fired = false
        var bounce3Fired = false

        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1040L
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float

                val h = when {
                    t < 0.50f -> {
                        val u = t / 0.50f
                        4f * u * (1f - u)
                    }
                    t < 0.78f -> {
                        if (!bounce1Fired) {
                            bounce1Fired = true
                            onBounce(0.75f)
                        }
                        val u = (t - 0.50f) / 0.28f
                        0.40f * 4f * u * (1f - u)
                    }
                    t < 0.93f -> {
                        if (!bounce2Fired) {
                            bounce2Fired = true
                            onBounce(0.42f)
                        }
                        val u = (t - 0.78f) / 0.15f
                        0.12f * 4f * u * (1f - u)
                    }
                    else -> {
                        if (!bounce3Fired) {
                            bounce3Fired = true
                            onBounce(0.25f)
                        }
                        0f
                    }
                }

                liftNorm = h
                scaleMult = 1.0f - 0.13f * h

                val rem = (1f - t).toDouble().pow(2.15).toFloat()
                val extra = eulerMat(spinX * rem, spinY * rem, spinZ * rem)
                currentMat = matMul(extra, finalMat)

                motionAlpha = if (t in 0.06f..0.72f) {
                    val peak = sin(((t - 0.06f) / 0.66f) * PI).toFloat()
                    (0.50f * peak).coerceIn(0f, 0.50f)
                } else {
                    0f
                }
                motionPhase = t * 520f * signZ

                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    isRolling = false
                    currentMat = finalMat
                    liftNorm = 0f
                    scaleMult = 1f
                    motionAlpha = 0f
                    invalidate()
                    onLand()
                }
            })
            start()
        }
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

        val size = min(w, h)
        val cx = w * 0.5f
        val liftPx = liftNorm * size * 0.21f
        val cy = h * 0.54f - liftPx
        val baseScale = size * 0.27f * scaleMult
        val shadowY = h * 0.81f

        // 1. Soft dark contact shadow on matte obsidian stage
        val shRx = size * (0.28f - 0.085f * liftNorm) * scaleMult
        val shRy = size * (0.09f - 0.028f * liftNorm) * scaleMult
        val shCy = shadowY + size * 0.015f * liftNorm
        drawShadowLayer(canvas, cx + size * 0.012f, shCy, shRx * 1.28f, shRy * 1.28f, 0.20f * (1f - 0.45f * liftNorm))
        drawShadowLayer(canvas, cx + size * 0.010f, shCy, shRx * 0.94f, shRy * 0.94f, 0.34f * (1f - 0.40f * liftNorm))
        drawShadowLayer(canvas, cx + size * 0.006f, shCy, shRx * 0.64f, shRy * 0.64f, 0.44f * (1f - 0.35f * liftNorm))

        // 2. Subtle motion-blur swish arcs during fast spin (silver + whisper of theme yellow)
        if (motionAlpha > 0.02f) {
            val arcR = baseScale * 1.48f
            ovalRect.set(cx - arcR, cy - arcR, cx + arcR, cy + arcR)
            arcPaint.color = Color.argb((motionAlpha * 230).roundToInt(), 236, 236, 242)
            arcPaint.strokeWidth = size * 0.020f
            canvas.drawArc(ovalRect, motionPhase, 60f, false, arcPaint)

            arcPaint.color = Color.argb((motionAlpha * 145).roundToInt(), 232, 193, 72)
            arcPaint.strokeWidth = size * 0.014f
            canvas.drawArc(ovalRect, motionPhase + 175f, 48f, false, arcPaint)
        }

        // 3. 100% opaque Minkowski rounded-cube satin pearl-silver outer body (ZERO stroke)
        opaqueFillPaint.alpha = 255
        projectedHull.clear()
        for (p in HULL_3D_PTS) {
            val r = applyMat(currentMat, p)
            projectedHull.add(project(r, cx, cy, baseScale))
        }
        val hull = convexHull(projectedHull)
        if (hull.size >= 3) {
            var minX = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            var sumX = 0f
            var sumY = 0f
            for (pt in hull) {
                if (pt.x < minX) minX = pt.x
                if (pt.x > maxX) maxX = pt.x
                if (pt.y < minY) minY = pt.y
                if (pt.y > maxY) maxY = pt.y
                sumX += pt.x
                sumY += pt.y
            }
            val hcx = sumX / hull.size
            val hcy = sumY / hull.size

            buildPath(hull)
            opaqueFillPaint.shader = LinearGradient(
                minX, minY, maxX, maxY,
                Color.rgb(236, 237, 241),
                Color.rgb(152, 155, 164),
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(workPath, opaqueFillPaint)

            val innerHull = hull.map { Pt2(hcx + (it.x - hcx) * 0.94f, hcy + (it.y - hcy) * 0.94f) }
            buildPath(innerHull)
            opaqueFillPaint.shader = LinearGradient(
                minX, minY, maxX, maxY,
                Color.rgb(250, 250, 252),
                Color.rgb(184, 187, 196),
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(workPath, opaqueFillPaint)
        }

        // 4. Visible planar faces sorted back-to-front
        val visible = ArrayList<Triple<Float, FaceDef, Array<Vec3>>>(3)
        for (face in FACES) {
            val nr = applyMat(currentMat, face.n)
            val ur = applyMat(currentMat, face.u)
            val vr = applyMat(currentMat, face.v)
            val toCam = norm(Vec3(-nr.x, -nr.y, CAM_D - nr.z))
            if (dot(nr, toCam) > 0.04f) {
                visible.add(Triple(nr.z, face, arrayOf(nr, ur, vr)))
            }
        }
        visible.sortBy { it.first }

        for ((_, face, basis) in visible) {
            val nr = basis[0]
            val ur = basis[1]
            val vr = basis[2]

            val facePts = FACE_RING.map { (fu, fv) ->
                val p3 = Vec3(
                    nr.x + ur.x * fu + vr.x * fv,
                    nr.y + ur.y * fu + vr.y * fv,
                    nr.z + ur.z * fu + vr.z * fv
                )
                project(p3, cx, cy, baseScale)
            }

            var fMinX = Float.MAX_VALUE
            var fMaxX = -Float.MAX_VALUE
            var fMinY = Float.MAX_VALUE
            var fMaxY = -Float.MAX_VALUE
            for (pt in facePts) {
                if (pt.x < fMinX) fMinX = pt.x
                if (pt.x > fMaxX) fMaxX = pt.x
                if (pt.y < fMinY) fMinY = pt.y
                if (pt.y > fMaxY) fMaxY = pt.y
            }

            val ndotl = max(0f, dot(nr, LIGHT_DIR))
            val spec = max(0f, dot(nr, HALF_VEC)).toDouble().pow(20.0).toFloat()
            val bright = min(1f, 0.34f + 0.62f * ndotl + 0.18f * spec)
            val cHi = lerpRgb(178, 181, 190, 252, 252, 254, min(1f, bright + 0.15f))
            val cLo = lerpRgb(144, 147, 156, 226, 228, 234, max(0f, bright - 0.14f))

            buildPath(facePts)
            opaqueFillPaint.alpha = 255
            opaqueFillPaint.shader = LinearGradient(fMinX, fMinY, fMaxX, fMaxY, cHi, cLo, Shader.TileMode.CLAMP)
            canvas.drawPath(workPath, opaqueFillPaint)

            // Concave machined pips: Face 1 is classic vermilion red; 2..6 are deep obsidian
            val isRed = (face.value == 1)
            val pipR = if (face.value == 1) 0.240f else 0.140f
            val toCam = norm(Vec3(-nr.x, -nr.y, CAM_D - nr.z))
            val facing = dot(nr, toCam)
            val pips = PIP_LAYOUTS[face.value] ?: continue

            for ((puRaw, pvRaw) in pips) {
                val pu = puRaw * 0.90f
                val pv = pvRaw * 0.90f

                // Bottom-right concave catch-light lip (uses separate overlayPaint!)
                val hlOff = size * 0.0065f
                val hlPts = CIRCLE_12.map { (cx0, cy0) ->
                    val cu = pu + cx0 * pipR * 1.08f
                    val cv = pv + cy0 * pipR * 1.08f
                    val p3 = Vec3(
                        nr.x + ur.x * cu + vr.x * cv,
                        nr.y + ur.y * cu + vr.y * cv,
                        nr.z + ur.z * cu + vr.z * cv
                    )
                    val s = project(p3, cx, cy, baseScale)
                    Pt2(s.x + hlOff, s.y + hlOff * 1.25f)
                }
                buildPath(hlPts)
                overlayPaint.color = Color.argb((185f * min(1f, 0.4f + ndotl)).roundToInt(), 255, 255, 255)
                canvas.drawPath(workPath, overlayPaint)

                // Recessed concave pip body (100% opaque via opaqueFillPaint!)
                var pMinX = Float.MAX_VALUE
                var pMaxX = -Float.MAX_VALUE
                var pMinY = Float.MAX_VALUE
                var pMaxY = -Float.MAX_VALUE
                val pipPts = CIRCLE_12.map { (cx0, cy0) ->
                    val cu = pu + cx0 * pipR
                    val cv = pv + cy0 * pipR
                    val p3 = Vec3(
                        nr.x + ur.x * cu + vr.x * cv,
                        nr.y + ur.y * cu + vr.y * cv,
                        nr.z + ur.z * cu + vr.z * cv
                    )
                    project(p3, cx, cy, baseScale).also { pt ->
                        if (pt.x < pMinX) pMinX = pt.x
                        if (pt.x > pMaxX) pMaxX = pt.x
                        if (pt.y < pMinY) pMinY = pt.y
                        if (pt.y > pMaxY) pMaxY = pt.y
                    }
                }
                val pc0 = if (isRed) lerpRgb(118, 22, 18, 156, 32, 24, ndotl) else Color.rgb(16, 17, 20)
                val pc1 = if (isRed) lerpRgb(206, 46, 36, 236, 62, 48, ndotl) else lerpRgb(42, 44, 52, 64, 67, 78, ndotl)

                buildPath(pipPts)
                opaqueFillPaint.alpha = 255
                opaqueFillPaint.shader = LinearGradient(pMinX, pMinY, pMaxX, pMaxY, pc0, pc1, Shader.TileMode.CLAMP)
                canvas.drawPath(workPath, opaqueFillPaint)

                // Subtle gloss reflection inside concave dimple (uses separate overlayPaint!)
                if (facing > 0.35f) {
                    val glPts = CIRCLE_8.map { (cx0, cy0) ->
                        val cu = pu + pipR * 0.22f + cx0 * pipR * 0.26f
                        val cv = pv - pipR * 0.22f + cy0 * pipR * 0.26f
                        val p3 = Vec3(
                            nr.x + ur.x * cu + vr.x * cv,
                            nr.y + ur.y * cu + vr.y * cv,
                            nr.z + ur.z * cu + vr.z * cv
                        )
                        project(p3, cx, cy, baseScale)
                    }
                    buildPath(glPts)
                    overlayPaint.color = if (isRed) Color.argb(78, 255, 196, 184) else Color.argb(74, 180, 184, 196)
                    canvas.drawPath(workPath, overlayPaint)
                }
            }
        }
        opaqueFillPaint.shader = null
    }

    private fun drawShadowLayer(canvas: Canvas, cx: Float, cy: Float, rx: Float, ry: Float, alpha: Float) {
        shadowPaint.color = Color.argb((alpha.coerceIn(0f, 1f) * 255f).roundToInt(), 0, 0, 0)
        ovalRect.set(cx - rx, cy - ry, cx + rx, cy + ry)
        canvas.drawOval(ovalRect, shadowPaint)
    }

    private fun buildPath(pts: List<Pt2>) {
        workPath.reset()
        if (pts.isEmpty()) return
        workPath.moveTo(pts[0].x, pts[0].y)
        for (i in 1 until pts.size) {
            workPath.lineTo(pts[i].x, pts[i].y)
        }
        workPath.close()
    }

    companion object {
        private const val CAM_D = 5.6f
        private val LIGHT_DIR = norm(Vec3(-0.44f, 0.64f, 0.63f))
        private val HALF_VEC = norm(Vec3(-0.44f, 0.64f, 1.63f))

        private val FACES = listOf(
            FaceDef(1, Vec3(0f, 0f, 1f), Vec3(1f, 0f, 0f), Vec3(0f, 1f, 0f)),
            FaceDef(6, Vec3(0f, 0f, -1f), Vec3(-1f, 0f, 0f), Vec3(0f, 1f, 0f)),
            FaceDef(2, Vec3(0f, 1f, 0f), Vec3(1f, 0f, 0f), Vec3(0f, 0f, -1f)),
            FaceDef(5, Vec3(0f, -1f, 0f), Vec3(1f, 0f, 0f), Vec3(0f, 0f, 1f)),
            FaceDef(3, Vec3(1f, 0f, 0f), Vec3(0f, 0f, -1f), Vec3(0f, 1f, 0f)),
            FaceDef(4, Vec3(-1f, 0f, 0f), Vec3(0f, 0f, 1f), Vec3(0f, 1f, 0f))
        )

        private val PIP_LAYOUTS = mapOf(
            1 to listOf(0f to 0f),
            2 to listOf(-0.46f to 0.46f, 0.46f to -0.46f),
            3 to listOf(-0.48f to 0.48f, 0f to 0f, 0.48f to -0.48f),
            4 to listOf(-0.45f to 0.45f, 0.45f to 0.45f, -0.45f to -0.45f, 0.45f to -0.45f),
            5 to listOf(-0.46f to 0.46f, 0.46f to 0.46f, 0f to 0f, -0.46f to -0.46f, 0.46f to -0.46f),
            6 to listOf(-0.46f to 0.48f, 0.46f to 0.48f, -0.46f to 0f, 0.46f to 0f, -0.46f to -0.48f, 0.46f to -0.48f)
        )

        private val HULL_3D_PTS: List<Vec3> = buildList {
            val a = 0.77f
            val r = 0.23f
            val latSteps = 10
            val lonSteps = 18
            for (i in 0..latSteps) {
                val lat = (-PI / 2.0 + PI * i / latSteps).toFloat()
                val cl = cos(lat)
                val sl = sin(lat)
                for (j in 0 until lonSteps) {
                    val lon = (2.0 * PI * j / lonSteps).toFloat()
                    val dx = cl * cos(lon)
                    val dy = sl
                    val dz = cl * sin(lon)
                    add(Vec3(
                        (if (dx >= 0f) a else -a) + r * dx,
                        (if (dy >= 0f) a else -a) + r * dy,
                        (if (dz >= 0f) a else -a) + r * dz
                    ))
                }
            }
        }

        private val FACE_RING: List<Pair<Float, Float>> = buildList {
            val half = 0.76f
            val r = 0.14f
            val segs = 3
            val corners = listOf(
                floatArrayOf(half - r, half - r, 0f, (PI / 2).toFloat()),
                floatArrayOf(-half + r, half - r, (PI / 2).toFloat(), PI.toFloat()),
                floatArrayOf(-half + r, -half + r, PI.toFloat(), (3 * PI / 2).toFloat()),
                floatArrayOf(half - r, -half + r, (3 * PI / 2).toFloat(), (2 * PI).toFloat())
            )
            for (c in corners) {
                for (k in 0..segs) {
                    val a = c[2] + (c[3] - c[2]) * k / segs
                    add((c[0] + r * cos(a)) to (c[1] + r * sin(a)))
                }
            }
        }

        private val CIRCLE_12: List<Pair<Float, Float>> = (0 until 12).map { k ->
            val a = (2.0 * PI * k / 12.0).toFloat()
            cos(a) to sin(a)
        }

        private val CIRCLE_8: List<Pair<Float, Float>> = (0 until 8).map { k ->
            val a = (2.0 * PI * k / 8.0).toFloat()
            cos(a) to sin(a)
        }

        private val REST_TILT_MAT = eulerMat(
            Math.toRadians(14.0).toFloat(),
            Math.toRadians(-11.0).toFloat(),
            Math.toRadians(-2.0).toFloat()
        )

        private fun baseRotForFace(face: Int): FloatArray = when (face) {
            1 -> eulerMat(0f, 0f, 0f)
            2 -> eulerMat((PI / 2).toFloat(), 0f, 0f)
            3 -> eulerMat(0f, (-PI / 2).toFloat(), 0f)
            4 -> eulerMat(0f, (PI / 2).toFloat(), 0f)
            5 -> eulerMat((-PI / 2).toFloat(), 0f, 0f)
            else -> eulerMat(0f, PI.toFloat(), 0f)
        }

        private fun restingMatrixFor(face: Int): FloatArray =
            matMul(REST_TILT_MAT, baseRotForFace(face))

        private fun eulerMat(rx: Float, ry: Float, rz: Float): FloatArray {
            val cx = cos(rx); val sx = sin(rx)
            val cy = cos(ry); val sy = sin(ry)
            val cz = cos(rz); val sz = sin(rz)
            val mx = floatArrayOf(1f, 0f, 0f, 0f, cx, -sx, 0f, sx, cx)
            val my = floatArrayOf(cy, 0f, sy, 0f, 1f, 0f, -sy, 0f, cy)
            val mz = floatArrayOf(cz, -sz, 0f, sz, cz, 0f, 0f, 0f, 1f)
            return matMul(mz, matMul(my, mx))
        }

        private fun matMul(a: FloatArray, b: FloatArray): FloatArray {
            val out = FloatArray(9)
            for (r in 0..2) {
                for (c in 0..2) {
                    out[r * 3 + c] =
                        a[r * 3 + 0] * b[0 * 3 + c] +
                        a[r * 3 + 1] * b[1 * 3 + c] +
                        a[r * 3 + 2] * b[2 * 3 + c]
                }
            }
            return out
        }

        private fun applyMat(m: FloatArray, v: Vec3): Vec3 = Vec3(
            m[0] * v.x + m[1] * v.y + m[2] * v.z,
            m[3] * v.x + m[4] * v.y + m[5] * v.z,
            m[6] * v.x + m[7] * v.y + m[8] * v.z
        )

        private fun dot(a: Vec3, b: Vec3): Float = a.x * b.x + a.y * b.y + a.z * b.z

        private fun norm(v: Vec3): Vec3 {
            val l = sqrt(dot(v, v)).let { if (it < 1e-6f) 1f else it }
            return Vec3(v.x / l, v.y / l, v.z / l)
        }

        private fun project(p: Vec3, cx: Float, cy: Float, scale: Float): Pt2 {
            val f = CAM_D / (CAM_D - p.z)
            return Pt2(cx + p.x * scale * f, cy - p.y * scale * f)
        }

        private fun lerpRgb(r0: Int, g0: Int, b0: Int, r1: Int, g1: Int, b1: Int, t: Float): Int {
            val c = t.coerceIn(0f, 1f)
            return Color.rgb(
                (r0 + (r1 - r0) * c).roundToInt(),
                (g0 + (g1 - g0) * c).roundToInt(),
                (b0 + (b1 - b0) * c).roundToInt()
            )
        }

        private fun convexHull(points: List<Pt2>): List<Pt2> {
            if (points.size <= 3) return points
            val sorted = points.sortedWith(compareBy<Pt2> { it.x }.thenBy { it.y })
            fun cross(o: Pt2, a: Pt2, b: Pt2): Float =
                (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)

            val lower = ArrayList<Pt2>(sorted.size)
            for (p in sorted) {
                while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0f) {
                    lower.removeAt(lower.lastIndex)
                }
                lower.add(p)
            }
            val upper = ArrayList<Pt2>(sorted.size)
            for (i in sorted.lastIndex downTo 0) {
                val p = sorted[i]
                while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0f) {
                    upper.removeAt(upper.lastIndex)
                }
                upper.add(p)
            }
            if (lower.isNotEmpty()) lower.removeAt(lower.lastIndex)
            if (upper.isNotEmpty()) upper.removeAt(upper.lastIndex)
            lower.addAll(upper)
            return lower
        }
    }
}
