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
 * The Blackjack cards and chips on the shared felt (FeltView: tap-to-place or Google AR).
 *
 * The engine settles a move at once; this view shows it one card at a time, so you can follow it.
 */
class TableView(c: Context) : FeltView(c) {
    var table: Table? = null
    val seat = 0
    /** Called once each time the cards have all been shown (the buttons wait for it). */
    var onIdle: (() -> Unit)? = null

    // Motion (animate skill): the card glides from the shoe on a strong ease-out; cards come one by one so each is seen.
    private val dealMs = if (motion) 260L else 0L
    private val gapMs = if (motion) 330L else 140L
    private val flipMs = if (motion) 220L else 0L

    private class Step(val key: String)
    private val shown = LinkedHashMap<String, Long>()
    private var roundSeen = -1
    private var nextAt = 0L
    private var lastShown = 0L
    private var wasBusy = false


    fun busy(): Boolean { val t = table ?: return false; return steps(t).any { it.key !in shown } }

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

    override fun feltWords() = context.say("BLACKJACK PAYS 3 TO 2 · HOUSE STANDS ON 17", "BLACKJACK PAGA 3 A 2 · LA CASA SE PLANTA EN 17")
    override fun hasGame() = table != null
    override fun drawGame(cv: Canvas, g: Geo, now: Long) { drawTable(cv, g, table!!, now) }

    private fun drawTable(cv: Canvas, g: Geo, t: Table, now: Long) {

        if (t.round() != roundSeen) { shown.clear(); roundSeen = t.round(); nextAt = now }
        val all = steps(t)
        val pending = all.filter { it.key !in shown }
        if (pending.isNotEmpty()) wasBusy = true
        if (pending.isNotEmpty() && now >= nextAt) {
            shown[pending[0].key] = now; lastShown = now; nextAt = now + gapMs
            performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            Sfx.card(if (pending[0].key == "flip") Sfx.FLIP else Sfx.DEAL)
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
}
