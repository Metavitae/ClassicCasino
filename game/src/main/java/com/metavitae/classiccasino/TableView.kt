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
 * The Blackjack table drawn over the camera picture. Camera-lite on both phones: you tap where the table is and the
 * felt sits there (the same on the 8T and the POCO, no Google AR needed). The felt always stays in the lower half,
 * so the upper middle (where faces are) stays clear.
 *
 * The engine settles a move at once; this view shows it one card at a time, so you can follow it.
 */
class TableView(c: Context) : View(c) {
    var table: Table? = null
    val seat = 0
    var placing = true; set(v) { field = v; invalidate() }
    var anchorY = -1f
    /** Called once each time the cards have all been shown (the buttons wait for it). */
    var onIdle: (() -> Unit)? = null
    var onPlaced: (() -> Unit)? = null

    /** Google AR (8T): the felt is pinned to the real table; these are its four corners on screen, or null when lost. */
    var arMode = false
    @Volatile var arQuad: FloatArray? = null
    var arPinned = false
    var onArTap: ((Float, Float) -> Unit)? = null
    private val warp = android.graphics.Matrix()

    // Motion (animate skill): the card glides from the shoe on a strong ease-out; cards come one by one so each is seen.
    private val motion = ValueAnimator.areAnimatorsEnabled()
    private val dealMs = if (motion) 260L else 0L
    private val gapMs = if (motion) 330L else 140L
    private val flipMs = if (motion) 220L else 0L
    private val easeOut = PathInterpolator(0.23f, 1f, 0.32f, 1f)
    private val easeInOut = PathInterpolator(0.77f, 0f, 0.175f, 1f)

    private class Step(val key: String)
    private val shown = LinkedHashMap<String, Long>()
    private var roundSeen = -1
    private var nextAt = 0L
    private var lastShown = 0L
    private var wasBusy = false

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private fun dp(v: Float) = Look.dp(context, v)

    fun busy(): Boolean { val t = table ?: return false; return steps(t).any { it.key !in shown } }

    // ------------------------------------------------------------------ layout
    private class Geo(val cx: Float, val cy: Float, val fw: Float, val fh: Float, val cw: Float, val ch: Float)
    private fun geo(): Geo {
        val w = width.toFloat(); val h = height.toFloat()
        val fw = w * 0.94f; val fh = fw * 0.66f
        val cy = (if (anchorY < 0) h * 0.56f else anchorY).coerceIn(h * 0.47f, h * 0.62f)
        val cw = fw * 0.125f
        return Geo(w / 2f, cy, fw, fh, cw, cw * 1.42f)
    }
    private fun shoeX(g: Geo) = g.cx + g.fw * 0.36f
    private fun shoeY(g: Geo) = g.cy - g.fh * 0.30f
    private fun houseY(g: Geo) = g.cy - g.fh * 0.235f
    private fun playerY(g: Geo) = g.cy + g.fh * 0.20f

    // ------------------------------------------------------------------ which cards, in what order
    private fun steps(t: Table): List<Step> {
        val out = ArrayList<Step>()
        if (t.round() == 0 || t.phase() == Table.Phase.BETTING) return out
        val s = t.seats[seat]
        val hc = t.house.cards
        val added = HashSet<String>()
        fun add(k: String) { if (added.add(k)) out.add(Step(k)) }
        // the deal: guest, house, guest, house (face down)
        if (s.hands.isNotEmpty() && s.hands[0].cards.isNotEmpty()) add(pk(0, 0, s.hands[0].cards[0]))
        if (hc.isNotEmpty()) add(hk(0, hc[0]))
        if (s.hands.isNotEmpty() && s.hands[0].cards.size > 1) add(pk(0, 1, s.hands[0].cards[1]))
        if (hc.size > 1) add(hk(1, hc[1]))
        // then every card the guest takes, hand by hand
        s.hands.forEachIndexed { i, h -> h.cards.forEachIndexed { j, card -> add(pk(i, j, card)) } }
        // then the house turns over its hidden card and draws
        if (t.phase() == Table.Phase.DONE) {
            add("flip")
            for (j in 2 until hc.size) add(hk(j, hc[j]))
        }
        return out
    }
    private fun pk(hand: Int, i: Int, card: Int) = "p$hand:$i:$card"
    private fun hk(i: Int, card: Int) = "h$i:$card"

    // ------------------------------------------------------------------ touch: place the table
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!placing) return false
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
        val t = table
        val g = geo()
        val now = SystemClock.uptimeMillis()
        if (arMode) {
            // the same table, warped onto the real table top in true perspective
            val q = arQuad
            if (q == null || !arPinned) {
                tp.textSize = dp(16f); tp.typeface = Typeface.DEFAULT_BOLD; tp.color = Color.WHITE; tp.alpha = 230; tp.textAlign = Paint.Align.CENTER
                if (arPinned && !placing) cv.drawText(context.say("Point back at the table", "Apunta otra vez a la mesa"), width / 2f, height * 0.5f, tp)
                if (placing || t == null) return
            } else {
                val src = floatArrayOf(g.cx - g.fw / 2, g.cy - g.fh / 2, g.cx + g.fw / 2, g.cy - g.fh / 2, g.cx + g.fw / 2, g.cy + g.fh / 2, g.cx - g.fw / 2, g.cy + g.fh / 2)
                warp.setPolyToPoly(src, 0, q, 0, 4)
                cv.save(); cv.concat(warp)
                drawFelt(cv, g, if (placing) 0.75f else 1f)
                if (placing || t == null) { cv.restore(); return }
                drawTable(cv, g, t, now)
                cv.restore()
                return
            }
        }
        drawFelt(cv, g, if (placing) 0.55f else 1f)
        if (placing || t == null) { if (placing) postInvalidateOnAnimation(); return }
        drawTable(cv, g, t, now)
    }

    private fun drawTable(cv: Canvas, g: Geo, t: Table, now: Long) {

        if (t.round() != roundSeen) { shown.clear(); roundSeen = t.round(); nextAt = now }
        val all = steps(t)
        val pending = all.filter { it.key !in shown }
        if (pending.isNotEmpty()) wasBusy = true
        if (pending.isNotEmpty() && now >= nextAt) {
            shown[pending[0].key] = now; lastShown = now; nextAt = now + gapMs
            performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        }
        val stillPending = all.any { it.key !in shown }

        drawShoe(cv, g)
        val s = t.seats[seat]
        if (t.phase() == Table.Phase.BETTING) {
            if (s.bet > 0) drawChips(cv, g.cx, playerY(g) + g.ch * 0.15f, g.cw * 0.42f, s.bet)
        } else {
            drawHouse(cv, g, t, now)
            drawPlayer(cv, g, t, now)
        }

        val animating = now - lastShown < maxOf(dealMs, flipMs) + 40
        if (stillPending || animating) postInvalidateOnAnimation()
        else if (wasBusy) { wasBusy = false; post { onIdle?.invoke() } }
    }

    private fun drawFelt(cv: Canvas, g: Geo, alpha: Float) {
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
        val words = context.say("BLACKJACK PAYS 3 TO 2 · HOUSE STANDS ON 17", "BLACKJACK PAGA 3 A 2 · LA CASA SE PLANTA EN 17")
        val len = android.graphics.PathMeasure(arc, false).length
        tp.textAlign = Paint.Align.LEFT; tp.typeface = Typeface.DEFAULT_BOLD; tp.letterSpacing = 0.12f
        tp.textSize = dp(10.5f)
        val fit = tp.measureText(words)
        if (fit > len * 0.92f) tp.textSize = tp.textSize * len * 0.92f / fit
        tp.color = Look.GOLD; tp.alpha = (a * 0.75f).toInt()
        cv.drawTextOnPath(words, arc, (len - tp.measureText(words)) / 2f, 0f, tp)
        tp.letterSpacing = 0f; tp.textAlign = Paint.Align.CENTER
    }

    private fun drawShoe(cv: Canvas, g: Geo) {
        val x = shoeX(g); val y = shoeY(g)
        for (k in 0..2) drawBack(cv, x + k * dp(1.5f), y - k * dp(1.5f), g.cw * 0.8f, g.ch * 0.8f, 1f, -18f)
    }

    private fun drawHouse(cv: Canvas, g: Geo, t: Table, now: Long) {
        val hc = t.house.cards
        val flipAt = shown["flip"]
        val n = hc.indices.count { shown[hk(it, hc[it])] != null }
        if (n == 0) return
        val cw = g.cw * 0.92f; val ch = g.ch * 0.92f
        val step = cw * 0.58f
        val left = g.cx - (step * (n - 1)) / 2f
        var drawn = 0
        val visible = Hand()
        for (i in hc.indices) {
            val at = shown[hk(i, hc[i])] ?: continue
            val tx = left + step * drawn; val ty = houseY(g)
            if (i == 1) {
                // the hidden card: face down until the house turns it over
                if (flipAt == null) { flyCard(cv, g, now, at, tx, ty, cw, ch, hc[i], false) }
                else {
                    val f = ((now - flipAt).toFloat() / maxOf(1L, flipMs)).coerceIn(0f, 1f)
                    val e = easeInOut.getInterpolation(f)
                    val sx = abs(cos(e * PI)).toFloat().coerceAtLeast(0.02f)
                    if (e < 0.5f) drawBack(cv, tx, ty, cw, ch, sx, 0f) else drawFace(cv, tx, ty, cw, ch, hc[i], sx)
                    if (e >= 0.5f) visible.add(hc[i])
                }
            } else { flyCard(cv, g, now, at, tx, ty, cw, ch, hc[i], true); visible.add(hc[i]) }
            drawn++
        }
        if (visible.cards.isNotEmpty()) pill(cv, left + step * (n - 1) + cw / 2 + dp(8f), houseY(g), totalText(visible), false)
    }

    private fun drawPlayer(cv: Canvas, g: Geo, t: Table, now: Long) {
        val s = t.seats[seat]
        val hands = s.hands.size
        if (hands == 0) return
        val k = if (hands > 2) 0.72f else if (hands == 2) 0.86f else 1f
        val cw = g.cw * k; val ch = g.ch * k
        val step = cw * 0.55f
        val slot = g.fw * 0.84f / hands
        val current = if (t.phase() == Table.Phase.PLAYING && t.currentSeatIndex() == seat) s.hands.indexOf(t.currentHand()) else -1
        s.hands.forEachIndexed { hi, h ->
            val hcx = g.cx + (hi - (hands - 1) / 2f) * slot
            val n = h.cards.indices.count { shown[pk(hi, it, h.cards[it])] != null }
            val left = hcx - (step * (n - 1)) / 2f
            val visible = Hand()
            var drawn = 0
            h.cards.forEachIndexed { i, card ->
                val at = shown[pk(hi, i, card)] ?: return@forEachIndexed
                flyCard(cv, g, now, at, left + step * drawn, playerY(g), cw, ch, card, true)
                visible.add(card); drawn++
            }
            if (hi == current && !busy()) {
                p.color = Look.GOLD; p.alpha = 255
                val y = playerY(g) + ch / 2 + dp(7f)
                cv.drawRoundRect(RectF(left - cw / 2, y, left + step * (n - 1) + cw / 2, y + dp(4f)), dp(2f), dp(2f), p)
            }
            if (visible.cards.isNotEmpty()) {
                if (hands == 1) pill(cv, left + step * (n - 1) + cw / 2 + dp(8f), playerY(g), totalText(visible), true)
                else pillCentered(cv, hcx, playerY(g) - ch / 2 - dp(14f), totalText(visible), hi == current)
            }
            val chipR = g.cw * 0.34f * k.coerceAtLeast(0.85f)
            if (hands == 1) drawChips(cv, left - cw / 2 - chipR * 1.5f, playerY(g) + ch * 0.22f, chipR, h.bet)
            else drawChips(cv, hcx, playerY(g) + ch / 2 + chipR * 0.7f, chipR * 0.8f, h.bet)
        }
    }

    private fun totalText(h: Hand): String = if (h.soft() && h.total() < 21) "${h.total() - 10}/${h.total()}" else "${h.total()}"

    /** A card gliding from the shoe to its place: strong ease-out, a slight turn that settles, a quick fade in. */
    private fun flyCard(cv: Canvas, g: Geo, now: Long, at: Long, tx: Float, ty: Float, w: Float, h: Float, card: Int, faceUp: Boolean) {
        val f = if (dealMs == 0L) 1f else ((now - at).toFloat() / dealMs).coerceIn(0f, 1f)
        val e = easeOut.getInterpolation(f)
        val x = shoeX(g) + (tx - shoeX(g)) * e
        val y = shoeY(g) + (ty - shoeY(g)) * e
        val rot = (1f - e) * -18f
        cv.save(); cv.rotate(rot, x, y)
        val sc = 0.92f + 0.08f * e
        if (faceUp && f > 0.35f) drawFace(cv, x, y, w * sc, h * sc, card, 1f) else drawBack(cv, x, y, w * sc, h * sc, 1f, 0f)
        cv.restore()
    }

    private fun drawFace(cv: Canvas, x: Float, y: Float, w: Float, h: Float, card: Int, sx: Float) {
        cv.save(); cv.translate(x, y); cv.scale(sx, 1f)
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

    private fun drawBack(cv: Canvas, x: Float, y: Float, w: Float, h: Float, sx: Float, rot: Float) {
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
    private fun drawChips(cv: Canvas, x: Float, y: Float, r: Float, bet: Int) {
        if (bet <= 0) return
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

    private fun pill(cv: Canvas, leftX: Float, cy: Float, s: String, gold: Boolean) {
        tp.textSize = dp(15f); tp.typeface = Typeface.DEFAULT_BOLD
        val w = tp.measureText(s) + dp(18f); val h = dp(28f)
        drawPill(cv, RectF(leftX, cy - h / 2, leftX + w, cy + h / 2), s, gold)
    }
    private fun pillCentered(cv: Canvas, cx: Float, cy: Float, s: String, gold: Boolean) {
        tp.textSize = dp(13f); tp.typeface = Typeface.DEFAULT_BOLD
        val w = tp.measureText(s) + dp(16f); val h = dp(24f)
        drawPill(cv, RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2), s, gold)
    }
    private fun drawPill(cv: Canvas, r: RectF, s: String, gold: Boolean) {
        p.style = Paint.Style.FILL; p.color = 0xCC0B0E17.toInt(); p.alpha = 0xCC
        cv.drawRoundRect(r, r.height() / 2, r.height() / 2, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = dp(1f); p.color = if (gold) Look.GOLD else 0x6BFFFFFF
        cv.drawRoundRect(r, r.height() / 2, r.height() / 2, p); p.style = Paint.Style.FILL
        tp.color = if (gold) Look.GOLD else Color.WHITE; tp.alpha = 255; tp.textAlign = Paint.Align.CENTER
        cv.drawText(s, r.centerX(), r.centerY() + tp.textSize * 0.36f, tp)
    }
}
