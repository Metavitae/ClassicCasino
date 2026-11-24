package com.metavitae.classiccasino

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import com.metavitae.classiccasino.engine.Cards
import com.metavitae.classiccasino.engine.Hand
import com.metavitae.classiccasino.engine.Table
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

/**
 * The felt drawn over the camera picture, shared by every game: you tap where the table is and it sits there
 * (tap-to-place, POCO), or Google AR pins it to the real table top (8T) and it is drawn in true perspective.
 * The felt stays in the lower half, so the upper middle (where faces are) stays clear. Each game draws its own cards
 * and chips on top (drawGame), with the card, chip and pill pictures here.
 */
abstract class FeltView(c: Context) : View(c) {
    var placing = true; set(v) { field = v; invalidate() }
    var anchorY = -1f
    var onPlaced: (() -> Unit)? = null

    /** Google AR (8T): the felt is pinned to the real table; these are its four corners on screen, or null when lost. */
    var arMode = false
    @Volatile var arQuad: FloatArray? = null
    var arPinned = false
    /** Google AR has lost the table a while: a tap on the screen puts it back. */
    @Volatile var arLostLong = false
    var onArTap: ((Float, Float) -> Unit)? = null
    /** The table is drawn in real 3D by GL (under this view): this view then draws only words on top (draw3d). */
    var gl3d = false
    private val warp = android.graphics.Matrix()

    protected val motion = ValueAnimator.areAnimatorsEnabled()
    protected val easeOut = PathInterpolator(0.23f, 1f, 0.32f, 1f)
    protected val easeInOut = PathInterpolator(0.77f, 0f, 0.175f, 1f)

    protected val p = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    protected fun dp(v: Float) = Look.dp(context, v)

    /** The words printed round the felt. */
    abstract fun feltWords(): String
    /** False while there is nothing of the game to draw yet. */
    abstract fun hasGame(): Boolean
    abstract fun drawGame(cv: Canvas, g: Geo, now: Long)
    /**
     * With gl3d (the card games): the felt, cards and chips are drawn in 3D by Cards3D; the game still runs its own
     * drawGame (layout and timing), but every card and chip stack it draws is handed over instead of painted, and the
     * words it paints are laid onto the table the same way the 3D is seen (Google AR's corners, or the fixed tilt).
     */
    var cards3d: com.metavitae.classiccasino.gl.Cards3D? = null
    private var rec: ArrayList<com.metavitae.classiccasino.gl.Cards3D.Item>? = null
    private var recScale = 1f; private var recX = 0f; private var recY = 0f
    private var feltKey3d = ""

    protected open fun draw3d(cv: Canvas, g: Geo, now: Long) {
        val sc = cards3d ?: return
        val has = hasGame()
        if (sc.sheet == null) sc.sheet = paintSheet()
        val key = "$placing|${feltWords()}"
        if (key != feltKey3d || sc.felt == null) { feltKey3d = key; sc.felt = paintFelt3d() }
        sc.feltAlpha = if (placing) (if (arMode) 0.75f else 0.55f) else 1f
        sc.liteCy = if (height > 0) g.cy / height else 0.56f
        sc.showGame = !placing && has
        if (placing || !has) { sc.items = emptyList(); if (placing && !arMode) postInvalidateOnAnimation(); return }
        val lostAr = arMode && (arQuad == null || !arPinned)
        val q = if (!lostAr && arMode) arQuad!! else com.metavitae.classiccasino.gl.LiteCam.quad(width, height, g.cy / height.coerceAtLeast(1))
        val src = floatArrayOf(g.cx - g.fw / 2, g.cy - g.fh / 2, g.cx + g.fw / 2, g.cy - g.fh / 2, g.cx + g.fw / 2, g.cy + g.fh / 2, g.cx - g.fw / 2, g.cy + g.fh / 2)
        warp.setPolyToPoly(src, 0, q, 0, 4)
        val list = ArrayList<com.metavitae.classiccasino.gl.Cards3D.Item>()
        rec = list; recScale = com.metavitae.classiccasino.gl.Wheel3D.FW / g.fw; recX = g.cx; recY = g.cy
        cv.save(); cv.concat(warp)
        try { drawGame(cv, g, now) } finally { cv.restore(); rec = null }
        sc.items = list
        if (lostAr) {
            pillCentered(cv, width / 2f, g.cy - g.fh / 2 - dp(26f),
                if (arLostLong) context.say("Lost the table. Aim at it and tap it", "Perdí la mesa. Apunta a ella y tócala")
                else context.say("Point back at the table", "Apunta otra vez a la mesa"), true)
            postInvalidateDelayed(250)
        }
    }
    /** felt layout -> screen, the way the 3D is seen right now (Google AR's corners, or the fixed tilt), for the board games */
    protected fun warpFor(g: Geo): android.graphics.Matrix {
        val lostAr = arMode && (arQuad == null || !arPinned)
        val q = if (!lostAr && arMode) arQuad!! else com.metavitae.classiccasino.gl.LiteCam.quad(width, height, g.cy / height.coerceAtLeast(1))
        val src = floatArrayOf(g.cx - g.fw / 2, g.cy - g.fh / 2, g.cx + g.fw / 2, g.cy - g.fh / 2, g.cx + g.fw / 2, g.cy + g.fh / 2, g.cx - g.fw / 2, g.cy + g.fh / 2)
        return android.graphics.Matrix().apply { setPolyToPoly(src, 0, q, 0, 4) }
    }
    protected fun tableLost() = arMode && (arQuad == null || !arPinned)

    private fun recCard(x: Float, y: Float, w: Float, h: Float, card: Int, faceUp: Boolean, sx: Float, rot: Float) {
        rec?.add(com.metavitae.classiccasino.gl.Cards3D.Item(false, (x - recX) * recScale, (y - recY) * recScale, w * recScale, h * recScale, card, faceUp, sx, rot, 0))
    }

    /** The felt (rim, cloth, gold line, the words) as a 1024 x 1024 picture for GL, squeezed in depth. */
    protected fun paintFelt3d(): android.graphics.Bitmap {
        val n = 1024
        val bmp = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); val lw = n.toFloat(); val lh = lw * 0.66f
        c.scale(1f, n / lh)
        val fw = lw / com.metavitae.classiccasino.gl.Wheel3D.MARGIN; val fh = fw * 0.66f; val cw = fw * 0.125f
        drawFelt(c, Geo(lw / 2f, lh / 2f, fw, fh, cw, cw * 1.42f), 1f)
        return bmp
    }
    /** Every card face (0-51) and the back (52) in one picture for GL: 16 x 5 cells of 128 x 182. */
    private fun paintSheet(): android.graphics.Bitmap {
        val C = com.metavitae.classiccasino.gl.Cards3D
        val bmp = android.graphics.Bitmap.createBitmap(C.SHEET_W, C.SHEET_H, android.graphics.Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        for (i in 0..C.BACK) {
            val x = (i % C.COLS) * C.CELL_W + C.CELL_W / 2f; val y = (i / C.COLS) * C.CELL_H + C.CELL_H / 2f
            if (i == C.BACK) drawBack(c, x, y, C.CARD_PX_W, C.CARD_PX_H, 1f, 0f, paintOnly = true)
            else drawFace(c, x, y, C.CARD_PX_W, C.CARD_PX_H, i, 1f, paintOnly = true)
        }
        return bmp
    }

    class Geo(val cx: Float, val cy: Float, val fw: Float, val fh: Float, val cw: Float, val ch: Float)
    protected fun geo(): Geo {
        val w = width.toFloat(); val h = height.toFloat()
        val fw = w * 0.94f; val fh = fw * 0.66f
        val cy = (if (anchorY < 0) h * 0.56f else anchorY).coerceIn(h * 0.47f, h * 0.62f)
        val cw = fw * 0.125f
        return Geo(w / 2f, cy, fw, fh, cw, cw * 1.42f)
    }

    // ------------------------------------------------------------------ touch: place the table
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!placing) {
            // mid-game with the table lost: a tap puts it back where you tap
            if (!(arMode && arLostLong && arQuad == null)) return false
            if (e.action == MotionEvent.ACTION_UP) { performClick(); onArTap?.invoke(e.x, e.y) }
            return true
        }
        if (arMode) { if (e.action == MotionEvent.ACTION_UP) { performClick(); onArTap?.invoke(e.x, e.y) }; return true }
        if (e.action == MotionEvent.ACTION_DOWN || e.action == MotionEvent.ACTION_MOVE || e.action == MotionEvent.ACTION_UP) {
            anchorY = e.y; invalidate()
            if (e.action == MotionEvent.ACTION_UP) { performClick(); onPlaced?.invoke() }
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }

    // ------------------------------------------------------------------ drawing
    override fun onDraw(cv: Canvas) {
        val g = geo()
        val now = SystemClock.uptimeMillis()
        val has = hasGame()
        if (gl3d) { draw3d(cv, g, now); return }
        if (arMode) {
            // the same table, warped onto the real table top in true perspective
            val q = arQuad
            if (q == null || !arPinned) {
                if (placing || !has) return
                // lost the table: the game goes on, drawn flat, with a word on top of it
                drawFelt(cv, g, 1f)
                drawGame(cv, g, now)
                pillCentered(cv, width / 2f, g.cy - g.fh / 2 - dp(26f),
                    if (arLostLong) context.say("Lost the table. Aim at it and tap it", "Perdí la mesa. Apunta a ella y tócala")
                    else context.say("Point back at the table", "Apunta otra vez a la mesa"), true)
                postInvalidateDelayed(250)
                return
            } else {
            val src = floatArrayOf(g.cx - g.fw / 2, g.cy - g.fh / 2, g.cx + g.fw / 2, g.cy - g.fh / 2, g.cx + g.fw / 2, g.cy + g.fh / 2, g.cx - g.fw / 2, g.cy + g.fh / 2)
            warp.setPolyToPoly(src, 0, q, 0, 4)
            cv.save(); cv.concat(warp)
            drawFelt(cv, g, if (placing) 0.75f else 1f)
            if (!placing && has) drawGame(cv, g, now)
            cv.restore()
            return
            }
        }
        drawFelt(cv, g, if (placing) 0.55f else 1f)
        if (placing || !has) { if (placing) postInvalidateOnAnimation(); return }
        drawGame(cv, g, now)
    }

    protected fun drawFelt(cv: Canvas, g: Geo, alpha: Float) {
        val r = RectF(g.cx - g.fw / 2, g.cy - g.fh / 2, g.cx + g.fw / 2, g.cy + g.fh / 2)
        val a = (alpha * 255).toInt()
        // leather rim
        p.style = Paint.Style.FILL; p.shader = null; p.color = 0xFF2A1A10.toInt(); p.alpha = a
        p.setShadowLayer(dp(14f), 0f, dp(6f), 0xAA000000.toInt())
        cv.drawOval(r, p); p.clearShadowLayer()
        val inner = RectF(r).apply { inset(dp(9f), dp(7f)) }
        p.shader = RadialGradient(g.cx, g.cy - g.fh * 0.1f, g.fw * 0.6f, intArrayOf(0xFF2E9277.toInt(), Look.FELT, 0xFF0F3A2F.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        p.alpha = a; cv.drawOval(inner, p); p.shader = null
        // gold line on the rim (dashed while you are still placing it)
        p.style = Paint.Style.STROKE; p.strokeWidth = dp(2f); p.color = Look.GOLD; p.alpha = (a * 0.85f).toInt()
        if (placing) p.pathEffect = DashPathEffect(floatArrayOf(dp(10f), dp(7f)), 0f)
        cv.drawOval(inner, p); p.pathEffect = null; p.style = Paint.Style.FILL
        // the words printed on a real table, in an arc
        val arcR = RectF(g.cx - g.fw * 0.36f, g.cy - g.fh * 0.30f, g.cx + g.fw * 0.36f, g.cy + g.fh * 0.045f)
        val arc = Path().apply { addArc(arcR, 160f, -140f) }
        val words = feltWords()
        val len = android.graphics.PathMeasure(arc, false).length
        tp.textAlign = Paint.Align.LEFT; tp.typeface = Typeface.DEFAULT_BOLD; tp.letterSpacing = 0.12f
        tp.textSize = dp(10.5f)
        val fit = tp.measureText(words)
        if (fit > len * 0.92f) tp.textSize = tp.textSize * len * 0.92f / fit
        tp.color = Look.GOLD; tp.alpha = (a * 0.75f).toInt()
        cv.drawTextOnPath(words, arc, (len - tp.measureText(words)) / 2f, 0f, tp)
        tp.letterSpacing = 0f; tp.textAlign = Paint.Align.CENTER
    }

    protected fun drawFace(cv: Canvas, x: Float, y: Float, w: Float, h: Float, card: Int, sx: Float, rot: Float = 0f, paintOnly: Boolean = false) {
        if (!paintOnly && rec != null) { recCard(x, y, w, h, card, true, sx, rot); return }
        cv.save(); cv.translate(x, y); cv.rotate(rot); cv.scale(sx, 1f)
        val r = RectF(-w / 2, -h / 2, w / 2, h / 2)
        p.style = Paint.Style.FILL; p.color = 0xFFF8F4EA.toInt(); p.alpha = 255
        p.setShadowLayer(dp(4f), 0f, dp(2f), 0x99000000.toInt())
        cv.drawRoundRect(r, w * 0.1f, w * 0.1f, p); p.clearShadowLayer()
        val red = Cards.suit(card) == 1 || Cards.suit(card) == 2
        val ink = if (red) 0xFFB3263A.toInt() else 0xFF1A1A22.toInt()
        val name = Cards.name(card)
        val rank = name.dropLast(1); val suit = name.takeLast(1)
        tp.color = ink; tp.alpha = 255; tp.typeface = Typeface.DEFAULT_BOLD
        tp.textAlign = Paint.Align.LEFT
        tp.textSize = w * 0.30f; cv.drawText(rank, -w / 2 + w * 0.09f, -h / 2 + w * 0.34f, tp)
        tp.textSize = w * 0.24f; cv.drawText(suit, -w / 2 + w * 0.09f, -h / 2 + w * 0.60f, tp)
        tp.textAlign = Paint.Align.CENTER
        if (Cards.rank(card) >= 10) {
            // J, Q, K: a gold frame with the letter, no drawn people (no CGI people anywhere)
            p.style = Paint.Style.STROKE; p.strokeWidth = w * 0.03f; p.color = Look.GOLD
            cv.drawRoundRect(RectF(-w * 0.26f, -h * 0.22f, w * 0.34f, h * 0.36f), w * 0.05f, w * 0.05f, p); p.style = Paint.Style.FILL
            tp.typeface = Look.SERIF; tp.textSize = w * 0.46f; cv.drawText(rank, w * 0.04f, h * 0.12f, tp)
            tp.typeface = Typeface.DEFAULT_BOLD; tp.textSize = w * 0.22f; cv.drawText(suit, w * 0.04f, h * 0.30f, tp)
        } else {
            tp.textSize = w * 0.56f; cv.drawText(suit, w * 0.06f, h * 0.20f, tp)
        }
        cv.restore()
    }

    protected fun drawBack(cv: Canvas, x: Float, y: Float, w: Float, h: Float, sx: Float, rot: Float, paintOnly: Boolean = false) {
        if (!paintOnly && rec != null) { recCard(x, y, w, h, -1, false, sx, rot); return }
        cv.save(); cv.translate(x, y); cv.rotate(rot); cv.scale(sx, 1f)
        val r = RectF(-w / 2, -h / 2, w / 2, h / 2)
        p.style = Paint.Style.FILL; p.color = 0xFF1B2A4A.toInt(); p.alpha = 255
        p.setShadowLayer(dp(4f), 0f, dp(2f), 0x99000000.toInt())
        cv.drawRoundRect(r, w * 0.1f, w * 0.1f, p); p.clearShadowLayer()
        cv.save(); cv.clipRect(RectF(r).apply { inset(w * 0.09f, w * 0.09f) })
        p.color = 0xFF2C4170.toInt(); p.strokeWidth = w * 0.035f
        var k = -h; while (k < h + w) { cv.drawLine(-w / 2 + k, -h / 2, -w / 2 + k - h, h / 2, p); cv.drawLine(-w / 2 + k - h, -h / 2, -w / 2 + k, h / 2, p); k += w * 0.16f }
        cv.restore()
        p.style = Paint.Style.STROKE; p.strokeWidth = w * 0.03f; p.color = Look.GOLD
        cv.drawRoundRect(RectF(r).apply { inset(w * 0.09f, w * 0.09f) }, w * 0.06f, w * 0.06f, p)
        p.style = Paint.Style.FILL
        cv.restore()
    }

    /** The bet on the felt as a stack of chips with the number on top. */
    protected fun drawChips(cv: Canvas, x: Float, y: Float, r: Float, bet: Int) {
        if (bet <= 0) return
        if (rec != null) {
            // the stack is 3D; only its number is painted, on top of it
            rec?.add(com.metavitae.classiccasino.gl.Cards3D.Item(true, (x - recX) * recScale, (y - recY) * recScale, r * 2f * recScale, r * 2f * recScale, 0, true, 1f, 0f, bet))
            val n = (bet / 50).coerceIn(1, 5)
            tp.color = Color.WHITE; tp.textSize = r * 0.62f; tp.typeface = Typeface.DEFAULT_BOLD; tp.alpha = 255
            p.style = Paint.Style.FILL; p.color = 0x99000000.toInt()
            val ty = y - n * r * 0.30f
            val tw = tp.measureText("$bet") / 2 + r * 0.18f
            cv.drawRoundRect(RectF(x - tw, ty - r * 0.36f, x + tw, ty + r * 0.30f), r * 0.3f, r * 0.3f, p)
            cv.drawText("$bet", x, ty + tp.textSize * 0.3f, tp)
            return
        }
        val col = when { bet >= 500 -> 0xFF2B2B33.toInt(); bet >= 100 -> 0xFF1E1E26.toInt(); bet >= 50 -> 0xFF8E2A3B.toInt(); else -> 0xFF2D5FB0.toInt() }
        val layers = (bet / 50).coerceIn(1, 5)
        for (k in 0 until layers) {
            val yy = y - k * r * 0.22f
            p.style = Paint.Style.FILL; p.color = col
            if (k == 0) p.setShadowLayer(dp(3f), 0f, dp(2f), 0x99000000.toInt())
            cv.drawOval(RectF(x - r, yy - r * 0.42f, x + r, yy + r * 0.42f), p); p.clearShadowLayer()
            p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.12f; p.color = Look.GOLD
            p.pathEffect = DashPathEffect(floatArrayOf(r * 0.35f, r * 0.25f), 0f)
            cv.drawOval(RectF(x - r * 0.86f, yy - r * 0.34f, x + r * 0.86f, yy + r * 0.34f), p); p.pathEffect = null; p.style = Paint.Style.FILL
        }
        tp.color = Color.WHITE; tp.textSize = r * 0.62f; tp.typeface = Typeface.DEFAULT_BOLD; tp.alpha = 255
        cv.drawText("$bet", x, y - (layers - 1) * r * 0.22f + r * 0.22f, tp)
    }

    protected fun pill(cv: Canvas, leftX: Float, cy: Float, s: String, gold: Boolean) {
        tp.textSize = dp(15f); tp.typeface = Typeface.DEFAULT_BOLD
        val w = tp.measureText(s) + dp(18f); val h = dp(28f)
        drawPill(cv, RectF(leftX, cy - h / 2, leftX + w, cy + h / 2), s, gold)
    }
    protected fun pillCentered(cv: Canvas, cx: Float, cy: Float, s: String, gold: Boolean) {
        tp.textSize = dp(13f); tp.typeface = Typeface.DEFAULT_BOLD
        val w = tp.measureText(s) + dp(16f); val h = dp(24f)
        drawPill(cv, RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2), s, gold)
    }
    protected fun drawPill(cv: Canvas, r: RectF, s: String, gold: Boolean) {
        p.style = Paint.Style.FILL; p.color = 0xCC0B0E17.toInt(); p.alpha = 0xCC
        cv.drawRoundRect(r, r.height() / 2, r.height() / 2, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = dp(1f); p.color = if (gold) Look.GOLD else 0x6BFFFFFF
        cv.drawRoundRect(r, r.height() / 2, r.height() / 2, p); p.style = Paint.Style.FILL
        tp.color = if (gold) Look.GOLD else Color.WHITE; tp.alpha = 255; tp.textAlign = Paint.Align.CENTER
        cv.drawText(s, r.centerX(), r.centerY() + tp.textSize * 0.36f, tp)
    }
}
