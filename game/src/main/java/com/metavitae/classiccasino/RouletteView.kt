package com.metavitae.classiccasino

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import com.metavitae.classiccasino.engine.Roulette
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * The wheel on the shared felt (European, one zero). It turns one way, the ball runs the other way round the track,
 * drops, bounces over a few pockets and settles. The engine already knows the number; this only shows it.
 * The last numbers stand on the right of the wheel, your bet on the left.
 */
class RouletteView(c: Context) : FeltView(c) {
    var game: Roulette? = null
    var onIdle: (() -> Unit)? = null
    /** While the ball runs (and on the result) the chips that were bet stay on the felt; -1 = what is on the board now. */
    var betShown = -1

    private val spinMs = if (motion) 6200L else 0L
    private var spinAt = -1L
    private var result = -1
    private var w0 = 0f; private var r0 = 0f; private var rTarget = 0f
    private var wheelDeg = 0f
    /** Where the ball is, relative to the wheel (degrees, clockwise from the zero); NaN = no ball yet. */
    private var ballRel = Float.NaN
    private var ticks = 0
    private var wasBusy = false

    private var wheelBmp: Bitmap? = null
    private val bp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    override fun feltWords() = ""
    override fun hasGame() = game != null

    fun busy() = spinAt >= 0

    private val slot = 360f / Roulette.POCKETS
    private fun pocketDeg(n: Int) = Roulette.pocketOf(n) * slot

    /** Starts the ball for the number the engine already drew. */
    fun spin(n: Int, now: Long) {
        result = n
        w0 = wheelDeg % 360f
        r0 = if (ballRel.isNaN()) (Math.random() * 360).toFloat() else ballRel
        // the ball runs back round the wheel 7 to 8 times before it settles in its pocket
        val pa = pocketDeg(n)
        val m = ceil((2520f - (r0 - pa)) / 360f)
        rTarget = pa - 360f * m
        ticks = 0
        spinAt = now
        Sfx.ball(Sfx.LAUNCH)
        if (spinMs == 0L) { finish(); wasBusy = true }
        invalidate()
    }
    /** If the screen was not drawn for a while (phone off mid-spin), settle the ball now. */
    fun settle() { if (spinAt >= 0) { finish(); wasBusy = false; onIdle?.invoke(); invalidate() } }
    private fun finish() {
        ballRel = pocketDeg(result); spinAt = -1
        wheelDeg = w0 + 600f
    }

    // ------------------------------------------------------------------ drawing
    override fun drawGame(cv: Canvas, g: Geo, now: Long) {
        val game = this.game ?: return
        val R = g.fh * 0.42f
        val wx = g.cx; val wy = g.cy - g.fh * 0.02f
        val rim = R * 0.905f; val pocketR = R * 0.70f
        var radius = pocketR

        if (spinAt >= 0) {
            val t = (now - spinAt).toFloat()
            val f = (t / spinMs).coerceIn(0f, 1f)
            wheelDeg = w0 + 600f * (1f - (1f - f).pow(2))
            val land = 0.8f
            val fb = (f / land).coerceIn(0f, 1f)
            ballRel = r0 + (rTarget - r0) * (1f - (1f - fb).pow(3))
            // on the track, then it drops and bounces over a few pockets
            radius = when {
                f < 0.5f -> rim
                f < land -> {
                    val uu = (f - 0.5f) / (land - 0.5f)
                    val base = rim + (pocketR - rim) * uu.pow(0.6f)
                    val hop = R * 0.07f * abs(sin(3f * PI.toFloat() * uu)) * (1f - uu)
                    val k = (uu * 3f).toInt()
                    if (k > ticks && k <= 3) { ticks = k; Sfx.ball(if (k == 3) Sfx.LAND else Sfx.BOUNCE) }
                    base + hop
                }
                else -> pocketR
            }
            if (f >= 1f) { finish(); wasBusy = true }
            else postInvalidateOnAnimation()
        }

        drawWheel(cv, wx, wy, R)
        // the ball
        if (!ballRel.isNaN()) {
            val a = Math.toRadians((wheelDeg + ballRel).toDouble())
            val bx = wx + radius * sin(a).toFloat(); val by = wy - radius * cos(a).toFloat()
            val br = R * 0.042f
            p.style = Paint.Style.FILL; p.setShadowLayer(br * 0.8f, br * 0.2f, br * 0.4f, 0x99000000.toInt())
            p.shader = RadialGradient(bx - br * 0.35f, by - br * 0.35f, br * 1.3f, intArrayOf(Color.WHITE, 0xFFD8D8DC.toInt(), 0xFF8E8E96.toInt()), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
            cv.drawCircle(bx, by, br, p); p.shader = null; p.clearShadowLayer()
        }
        // the number, in the middle, once the ball has settled
        if (spinAt < 0 && result >= 0) {
            val cr = R * 0.2f
            p.style = Paint.Style.FILL
            p.color = if (result == 0) 0xFF1F8A5B.toInt() else if (Roulette.red(result)) 0xFFB3263A.toInt() else 0xFF1A1A22.toInt()
            p.setShadowLayer(dp(4f), 0f, dp(2f), 0xAA000000.toInt()); cv.drawCircle(wx, wy, cr, p); p.clearShadowLayer()
            p.style = Paint.Style.STROKE; p.strokeWidth = dp(2f); p.color = Look.GOLD; cv.drawCircle(wx, wy, cr, p); p.style = Paint.Style.FILL
            tp.color = Color.WHITE; tp.typeface = Typeface.DEFAULT_BOLD; tp.textSize = cr * 1.05f; tp.alpha = 255
            cv.drawText("$result", wx, wy + tp.textSize * 0.36f, tp)
        }

        // the last numbers, newest on top, right of the wheel
        val res = game.results()
        val hx = g.cx + g.fw * 0.375f
        val hr = g.fw * 0.03f
        // while the ball runs, its number is not shown yet
        val shown = (if (spinAt >= 0) res.dropLast(1) else res).takeLast(6).reversed()
        shown.forEachIndexed { i, n ->
            val y = wy - g.fw * 0.17f + i * hr * 2.3f
            p.style = Paint.Style.FILL; p.color = if (n == 0) 0xFF1F8A5B.toInt() else if (Roulette.red(n)) 0xFFB3263A.toInt() else 0xFF1A1A22.toInt()
            p.alpha = if (i == 0) 255 else 200
            cv.drawCircle(hx, y, hr, p); p.alpha = 255
            if (i == 0) { p.style = Paint.Style.STROKE; p.strokeWidth = dp(1.5f); p.color = Look.GOLD; cv.drawCircle(hx, y, hr, p); p.style = Paint.Style.FILL }
            tp.color = Color.WHITE; tp.textSize = hr * 0.95f; tp.typeface = Typeface.DEFAULT_BOLD; tp.alpha = 255
            cv.drawText("$n", hx, y + tp.textSize * 0.36f, tp)
        }
        // your chips on the table, left of the wheel
        val on = if (betShown >= 0) betShown else game.seats[0].onTable()
        if (on > 0) drawChips(cv, g.cx - g.fw * 0.375f, wy + g.fh * 0.04f, g.cw * 0.32f, on)

        if (wasBusy && spinAt < 0) { wasBusy = false; post { onIdle?.invoke() } }
    }

    private fun drawWheel(cv: Canvas, wx: Float, wy: Float, R: Float) {
        val size = (R * 2f + 2f).toInt().coerceAtLeast(8)
        var bmp = wheelBmp
        if (bmp == null || bmp.width != size) { bmp?.recycle(); bmp = paintWheel(size); wheelBmp = bmp }
        // the bowl and the track do not turn; the pockets and the turret do
        p.style = Paint.Style.FILL; p.shader = null
        p.setShadowLayer(dp(10f), 0f, dp(5f), 0xAA000000.toInt())
        p.color = 0xFF3B2414.toInt(); cv.drawCircle(wx, wy, R, p); p.clearShadowLayer()
        p.shader = RadialGradient(wx, wy - R * 0.2f, R, intArrayOf(0xFF8A5A33.toInt(), 0xFF5A3820.toInt(), 0xFF2E1B0E.toInt()), floatArrayOf(0.6f, 0.85f, 1f), Shader.TileMode.CLAMP)
        cv.drawCircle(wx, wy, R * 0.97f, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = dp(1.2f); p.color = Look.GOLD; p.alpha = 200
        cv.drawCircle(wx, wy, R * 0.97f, p); cv.drawCircle(wx, wy, R * 0.845f, p); p.alpha = 255; p.style = Paint.Style.FILL
        cv.save(); cv.rotate(wheelDeg, wx, wy)
        cv.drawBitmap(bmp, wx - bmp.width / 2f, wy - bmp.height / 2f, bp)
        cv.restore()
    }

    /** The turning part, painted once into a picture (cheap on the POCO). */
    private fun paintWheel(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val R = size / 2f; val x = R; val y = R
        val outer = R * 0.84f; val inner = R * 0.60f
        val pp = Paint(Paint.ANTI_ALIAS_FLAG)
        val box = RectF(x - outer, y - outer, x + outer, y + outer)
        for (i in 0 until Roulette.POCKETS) {
            val n = Roulette.WHEEL[i]
            pp.color = if (n == 0) 0xFF1F8A5B.toInt() else if (Roulette.red(n)) 0xFFB3263A.toInt() else 0xFF15151C.toInt()
            c.drawArc(box, -90f + (i - 0.5f) * slot, slot, true, pp)
        }
        // gold frets between the pockets
        pp.color = Look.GOLD; pp.strokeWidth = R * 0.008f; pp.style = Paint.Style.STROKE
        for (i in 0 until Roulette.POCKETS) {
            val a = Math.toRadians((-90f + (i - 0.5f) * slot).toDouble())
            c.drawLine(x + inner * cos(a).toFloat(), y + inner * sin(a).toFloat(), x + outer * cos(a).toFloat(), y + outer * sin(a).toFloat(), pp)
        }
        c.drawCircle(x, y, outer, pp)
        // numbers, upright from the middle
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD; color = Color.WHITE; textSize = R * 0.085f }
        for (i in 0 until Roulette.POCKETS) {
            c.save(); c.rotate(i * slot, x, y)
            c.drawText("${Roulette.WHEEL[i]}", x, y - R * 0.755f, tp)
            c.restore()
        }
        // the cone and the turret
        pp.style = Paint.Style.FILL
        pp.shader = RadialGradient(x - R * 0.12f, y - R * 0.12f, inner, intArrayOf(0xFFC89A5A.toInt(), 0xFF7A4C26.toInt(), 0xFF4A2C14.toInt()), floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, inner, pp); pp.shader = null
        pp.shader = SweepGradient(x, y, intArrayOf(0xFFF0D394.toInt(), 0xFFB48F45.toInt(), 0xFFF0D394.toInt(), 0xFFB48F45.toInt(), 0xFFF0D394.toInt()), null)
        pp.strokeWidth = R * 0.035f; pp.style = Paint.Style.STROKE
        for (k in 0 until 4) {
            val a = Math.toRadians((k * 90f + 45f).toDouble())
            c.drawLine(x, y, x + R * 0.3f * cos(a).toFloat(), y + R * 0.3f * sin(a).toFloat(), pp)
        }
        pp.style = Paint.Style.FILL; c.drawCircle(x, y, R * 0.09f, pp); pp.shader = null
        pp.style = Paint.Style.STROKE; pp.strokeWidth = R * 0.01f; pp.color = 0xFFF0D394.toInt(); c.drawCircle(x, y, inner, pp)
        return bmp
    }
}
