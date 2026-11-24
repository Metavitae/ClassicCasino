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
    /** this phone's seat (0 alone or as the host; a friend's phone has its own) */
    var seat = 0
    /** names of the seats, for the other players' labels (several phones) */
    var names: (Int) -> String = { "" }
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
        if (t.round() == 0 || t.phase() == Table.Phase.BETTING || seat >= t.seats.size) return out
        val hc = t.house.cards
        val added = HashSet<String>()
        fun add(k: String) { if (added.add(k)) out.add(Step(k)) }
        // the deal, as at a real table: every seat in turn, then the house; twice (the house's second face down)
        for (pass in 0..1) {
            t.seats.forEachIndexed { si, s -> if (s.hands.isNotEmpty() && s.hands[0].cards.size > pass) add(pk(si, 0, pass, s.hands[0].cards[pass])) }
            if (hc.size > pass) add(hk(pass, hc[pass]))
        }
        // then every card each seat takes, seat by seat, hand by hand (the order they are played in)
        t.seats.forEachIndexed { si, s -> s.hands.forEachIndexed { i, h -> h.cards.forEachIndexed { j, card -> add(pk(si, i, j, card)) } } }
        // then the house turns over its hidden card and draws
        if (t.phase() == Table.Phase.DONE) {
            add("flip")
            for (j in 2 until hc.size) add(hk(j, hc[j]))
        }
        return out
    }
    private fun pk(seat: Int, hand: Int, i: Int, card: Int) = "p$seat:$hand:$i:$card"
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
        if (seat >= t.seats.size) return
        val s = t.seats[seat]
        if (t.phase() == Table.Phase.BETTING) {
            if (s.bet > 0) drawChips(cv, g.cx, playerY(g) + g.ch * 0.15f, g.cw * 0.42f, s.bet)
        } else {
            drawHouse(cv, g, t, now)
            drawOthers(cv, g, t, now)
            drawPlayer(cv, g, t, now)
        }
        if (t.phase() == Table.Phase.BETTING) drawOtherBets(cv, g, t)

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
            val n = h.cards.indices.count { shown[pk(seat, hi, it, h.cards[it])] != null }
            val left = hcx - (step * (n - 1)) / 2f
            val visible = Hand()
            var drawn = 0
            h.cards.forEachIndexed { i, card ->
                val at = shown[pk(seat, hi, i, card)] ?: return@forEachIndexed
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

    // ------------------------------------------------------------------ the other players (several phones)
    private fun others(t: Table) = t.seats.indices.filter { it != seat }
    private fun otherY(g: Geo) = g.cy - g.fh * 0.005f
    private fun otherX(g: Geo, k: Int, n: Int) = g.cx + (k - (n - 1) / 2f) * (g.fw * 0.88f / n.coerceAtLeast(1))

    /** each friend's cards, smaller, in a row between the house and you, with their name and total */
    private fun drawOthers(cv: Canvas, g: Geo, t: Table, now: Long) {
        val os = others(t); if (os.isEmpty()) return
        val k = if (os.size > 2) 0.5f else 0.62f
        val cw = g.cw * k; val ch = g.ch * k; val step = cw * 0.5f
        os.forEachIndexed { slot, si ->
            val s = t.seats[si]; val cx = otherX(g, slot, os.size)
            val cards = ArrayList<Pair<Int, Long>>()
            s.hands.forEachIndexed { hi, h -> h.cards.forEachIndexed { i, card -> shown[pk(si, hi, i, card)]?.let { cards.add(card to it) } } }
            val left = cx - step * (cards.size - 1) / 2f
            cards.forEachIndexed { i, (card, at) -> flyCard(cv, g, now, at, left + step * i, otherY(g), cw, ch, card, true) }
            val playing = t.phase() == Table.Phase.PLAYING && t.currentSeatIndex() == si
            val first = s.hands.firstOrNull()
            val shownFirst = first?.let { h -> Hand().also { v -> h.cards.forEachIndexed { i, c -> if (shown[pk(si, 0, i, c)] != null) v.add(c) } } }
            val tot = if (shownFirst != null && shownFirst.cards.isNotEmpty()) " " + totalText(shownFirst) + (if (s.hands.size > 1) " +${s.hands.size - 1}" else "") else ""
            if (s.hands.isNotEmpty()) pillCentered(cv, cx, otherY(g) - ch / 2 - dp(13f), names(si) + tot, playing)
        }
    }

    /** while betting: each friend's chips and name */
    private fun drawOtherBets(cv: Canvas, g: Geo, t: Table) {
        val os = others(t); if (os.isEmpty()) return
        os.forEachIndexed { slot, si ->
            val s = t.seats[si]; val cx = otherX(g, slot, os.size)
            if (s.bet > 0) drawChips(cv, cx, otherY(g), g.cw * 0.28f, s.bet)
            pillCentered(cv, cx, otherY(g) - g.cw * 0.5f, names(si) + if (s.bet > 0) " · ${s.bet}" else "", false)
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
        val sc = 0.92f + 0.08f * e
        if (faceUp && f > 0.35f) drawFace(cv, x, y, w * sc, h * sc, card, 1f, rot) else drawBack(cv, x, y, w * sc, h * sc, 1f, rot)
    }
}
