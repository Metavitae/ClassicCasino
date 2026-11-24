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
    /** this phone's seat (several phones) */
    var seat = 0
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
        ballRel = pocketDeg(result); spinAt = -1; ballU = 1f; ballLift = 0f
        wheelDeg = w0 + 600f
    }

    // ------------------------------------------------------------------ timing (shared by the flat and the 3D wheel)
    /** The ball: 0 on the track .. 1 in its pocket, and a hop (in wheel radii) while it bounces. */
    private var ballU = 1f
    private var ballLift = 0f

    private fun step(now: Long) {
        if (spinAt < 0) return
        val f = ((now - spinAt).toFloat() / spinMs).coerceIn(0f, 1f)
        wheelDeg = w0 + 600f * (1f - (1f - f).pow(2))
        val land = 0.8f
        val fb = (f / land).coerceIn(0f, 1f)
        ballRel = r0 + (rTarget - r0) * (1f - (1f - fb).pow(3))
        // on the track, then it drops and bounces over a few pockets
        when {
            f < 0.5f -> { ballU = 0f; ballLift = 0f }
            f < land -> {
                val uu = (f - 0.5f) / (land - 0.5f)
                ballU = uu.pow(0.6f)
                ballLift = 0.07f * abs(sin(3f * PI.toFloat() * uu)) * (1f - uu)
                val k = (uu * 3f).toInt()
                if (k > ticks && k <= 3) { ticks = k; Sfx.ball(if (k == 3) Sfx.LAND else Sfx.BOUNCE) }
            }
            else -> { ballU = 1f; ballLift = 0f }
        }
        if (f >= 1f) { finish(); wasBusy = true } else postInvalidateOnAnimation()
    }
    private fun idleCheck() { if (wasBusy && spinAt < 0) { wasBusy = false; post { onIdle?.invoke() } } }

    // ------------------------------------------------------------------ the flat wheel (when 3D is off)
    override fun drawGame(cv: Canvas, g: Geo, now: Long) {
        val game = this.game ?: return
        step(now)
        val R = g.fh * 0.42f
        val wx = g.cx; val wy = g.cy - g.fh * 0.02f
        val rim = R * 0.905f; val pocketR = R * 0.70f
        val radius = rim + (pocketR - rim) * ballU + R * ballLift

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
        drawSides(cv, g, game)
        idleCheck()
    }

    /** The last numbers (newest on top, right of the wheel) and your chips (left of it). */
    private fun drawSides(cv: Canvas, g: Geo, game: Roulette) {
        val wy = g.cy - g.fh * 0.02f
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
        val on = if (betShown >= 0) betShown else game.seats[seat.coerceIn(0, game.seats.size - 1)].onTable()
        if (on > 0) drawChips(cv, g.cx - g.fw * 0.375f, wy + g.fh * 0.04f, g.cw * 0.32f, on)
    }

    // ------------------------------------------------------------------ the 3D wheel (founder, Nov 23: route 3)
    /** Set by RouletteActivity: the wheel drawn in real 3D by GL; this view then keeps the timing and the words. */
    var wheel3d: com.metavitae.classiccasino.gl.Wheel3D? = null
    private var feltKey = ""

    override fun draw3d(cv: Canvas, g: Geo, now: Long) {
        val w3 = wheel3d ?: return
        val game = this.game
        step(now)
        // the felt picture (felt, last numbers, chips) is painted again only when something on it changes
        val res = game?.results()
        val key = "$placing|${game != null}|${res?.size}|${res?.lastOrNull()}|${spinAt >= 0}|${if (betShown >= 0) betShown else game?.seats?.get(0)?.onTable()}"
        if (key != feltKey || w3.felt == null) { feltKey = key; w3.felt = paintFelt(game) }
        w3.feltAlpha = if (placing) (if (arMode) 0.75f else 0.55f) else 1f
        w3.liteCy = if (height > 0) g.cy / height else 0.56f
        w3.showGame = !placing && game != null
        w3.wheelDeg = wheelDeg
        w3.ballOn = !ballRel.isNaN(); w3.ballDeg = wheelDeg + (if (ballRel.isNaN()) 0f else ballRel)
        w3.ballU = ballU; w3.ballLift = ballLift / 0.07f * 0.10f
        w3.number = if (spinAt < 0 && result >= 0) result else -1
        // Google AR lost the table mid-game: the wheel goes on at a fixed tilt, with a word on top
        if (arMode && (arQuad == null || !arPinned) && !placing && game != null) {
            pillCentered(cv, width / 2f, g.cy - g.fh / 2 - dp(26f),
                if (arLostLong) context.say("Lost the table. Aim at it and tap it", "Perdí la mesa. Apunta a ella y tócala")
                else context.say("Point back at the table", "Apunta otra vez a la mesa"), true)
            postInvalidateDelayed(250)
        }
        if (placing && !arMode) postInvalidateOnAnimation()
        idleCheck()
    }

    /** The felt as a 1024 x 1024 picture for GL (squeezed in depth; GL lays it back out at the felt's real shape). */
    private fun paintFelt(game: Roulette?): Bitmap {
        val n = 1024
        val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val lw = n.toFloat(); val lh = lw * 0.66f
        c.scale(1f, n / lh)
        val fw = lw / com.metavitae.classiccasino.gl.Wheel3D.MARGIN; val fh = fw * 0.66f; val cw = fw * 0.125f
        val g = Geo(lw / 2f, lh / 2f, fw, fh, cw, cw * 1.42f)
        drawFelt(c, g, 1f)
        if (!placing && game != null) drawSides(c, g, game)
        return bmp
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
