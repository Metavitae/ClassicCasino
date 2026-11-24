package com.metavitae.classiccasino

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.metavitae.classiccasino.engine.Holdem
import com.metavitae.classiccasino.engine.Poker
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

/**
 * Hold'em on the shared felt. Seat 0 is the guest at the bottom edge (big cards, face up); the phone players sit
 * left, top and right with their cards face down until a showdown. The five shared cards run across the middle,
 * the pot sits above them. The engine settles a move at once; this view shows the cards one at a time.
 */
class HoldemView(c: Context) : FeltView(c) {
    var game: Holdem? = null
    /** The phone players' names on the felt (seat -> label), set by the screen. */
    var labels: (Int) -> String = { "" }
    var onIdle: (() -> Unit)? = null
    /** this phone's seat (several phones): it sits at the bottom, the others round the table in order */
    var me = 0
    private fun pos(i: Int): Int { val n = (game?.seats?.size ?: 4).coerceAtLeast(1); return (i - me + n) % n }

    private val dealMs = if (motion) 240L else 0L
    private val gapMs = if (motion) 190L else 90L
    private val boardGapMs = if (motion) 300L else 120L
    private val flipMs = if (motion) 240L else 0L

    private val shown = LinkedHashMap<String, Long>()
    private var handSeen = -1
    private var nextAt = 0L
    private var lastShown = 0L
    private var wasBusy = false

    override fun feltWords() = context.say("TEXAS HOLD'EM · BEST FIVE CARDS WIN", "TEXAS HOLD'EM · GANAN LAS MEJORES CINCO CARTAS")
    override fun hasGame() = game?.let { it.hand() > 0 } ?: false

    fun busy(): Boolean { val g = game ?: return false; return steps(g).any { it !in shown } }

    // ------------------------------------------------------------------ where things sit
    private fun seatX(i: Int, g: Geo) = when (i) { 1 -> g.cx - g.fw * 0.375f; 3 -> g.cx + g.fw * 0.375f; else -> g.cx }
    private fun seatY(i: Int, g: Geo) = when (i) { 0 -> g.cy + g.fh * 0.33f; 2 -> g.cy - g.fh * 0.33f; else -> g.cy - g.fh * 0.12f }
    private fun boardY(g: Geo) = g.cy + g.fh * 0.04f
    private fun deckX(g: Geo) = g.cx
    private fun deckY(g: Geo) = g.cy - g.fh * 0.12f

    // ------------------------------------------------------------------ which cards, in what order
    private fun steps(g: Holdem): List<String> {
        val out = ArrayList<String>()
        if (g.hand() == 0) return out
        val h = g.hand()
        val order = ArrayList<Int>()
        for (k in 1..g.seats.size) { val i = (g.button() + k) % g.seats.size; if (g.seats[i].hole.size == 2) order.add(i) }
        for (r in 0..1) for (i in order) out.add("h$h:$i:$r")
        for (k in g.board.indices) out.add("b$h:$k")
        if (g.street() == Holdem.Street.DONE && g.wentToShowdown()) for (i in order) if (i != me && g.seats[i].inHand()) out.add("s$h:$i")
        return out
    }

    // ------------------------------------------------------------------ drawing
    override fun drawGame(cv: Canvas, g: Geo, now: Long) {
        val game = this.game ?: return
        if (game.hand() != handSeen) { shown.clear(); handSeen = game.hand(); nextAt = now + if (motion) 250 else 0 }
        val all = steps(game)
        val pending = all.filter { it !in shown }
        if (pending.isNotEmpty()) wasBusy = true
        if (pending.isNotEmpty() && now >= nextAt) {
            val k = pending[0]
            shown[k] = now; lastShown = now
            nextAt = now + if (k.startsWith("b") || k.startsWith("s")) boardGapMs else gapMs
            if (k.startsWith("s")) Sfx.card(Sfx.FLIP) else Sfx.card(Sfx.DEAL)
            performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        }
        val h = game.hand()

        // the pot, above the shared cards
        val pot = game.pot()
        if (pot > 0) {
            drawChips(cv, g.cx - g.cw * 0.9f, g.cy - g.fh * 0.15f, g.cw * 0.3f, pot)
            pillCentered(cv, g.cx + g.cw * 0.35f, g.cy - g.fh * 0.15f, context.say("Pot $pot", "Bote $pot"), true)
        }

        // the five shared cards
        val bw = g.cw * 0.82f; val bh = g.ch * 0.82f; val step = bw * 1.1f
        val left = g.cx - step * 2f
        for (k in game.board.indices) {
            val at = shown["b$h:$k"] ?: continue
            fly(cv, g, now, at, left + step * k, boardY(g), bw, bh, game.board[k], true)
        }
        // empty places for the cards still to come, so you can see five will come
        p.style = Paint.Style.STROKE; p.strokeWidth = dp(1f); p.color = 0x55D9B46A
        for (k in game.board.size until 5) {
            val x = left + step * k
            cv.drawRoundRect(RectF(x - bw / 2, boardY(g) - bh / 2, x + bw / 2, boardY(g) + bh / 2), bw * 0.1f, bw * 0.1f, p)
        }
        p.style = Paint.Style.FILL

        // the deal button: a small gold disc beside whoever has it
        if (game.button() >= 0) {
            val bi = pos(game.button())
            val bx = seatX(bi, g) + (if (bi == 3) -1 else 1) * g.cw * (if (bi == 0) 1.45f else 0.95f)
            val by = seatY(bi, g) + (if (bi == 0) -g.ch * 0.3f else g.ch * 0.55f)
            p.color = 0xFFF0D394.toInt(); p.setShadowLayer(dp(2f), 0f, dp(1f), 0x99000000.toInt())
            cv.drawCircle(bx, by, g.cw * 0.2f, p); p.clearShadowLayer()
            tp.color = 0xFF1B1408.toInt(); tp.textSize = g.cw * 0.22f; tp.typeface = Typeface.DEFAULT_BOLD; tp.alpha = 255
            cv.drawText("D", bx, by + tp.textSize * 0.36f, tp)
        }

        for (i in game.seats.indices) drawSeat(cv, g, game, i, now)

        val stillPending = all.any { it !in shown }
        val animating = now - lastShown < maxOf(dealMs, flipMs) + 40
        if (stillPending || animating) postInvalidateOnAnimation()
        else if (wasBusy) { wasBusy = false; post { onIdle?.invoke() } }
    }

    private fun drawSeat(cv: Canvas, g: Geo, game: Holdem, i: Int, now: Long) {
        if (i > 3) return
        val pl = game.seats[i]
        val h = game.hand()
        val ps = pos(i)
        val x = seatX(ps, g); val y = seatY(ps, g)
        val guest = ps == 0
        val k = if (guest) 1.0f else 0.62f
        val cw = g.cw * k; val ch = g.ch * k
        val gap = cw * (if (guest) 0.62f else 0.5f)
        val turn = game.toAct() == i && !busy()
        if (pl.hole.size == 2) {
            for (r in 0..1) {
                val at = shown["h$h:$i:$r"] ?: continue
                val tx = x + (r - 0.5f) * gap; val ty = y
                val flipAt = shown["s$h:$i"]
                if (pl.folded) {
                    // folded: the cards stay where they were, darkened (the guest still sees its own)
                    if (guest) drawFace(cv, tx, ty, cw, ch, pl.hole[r], 1f) else drawBack(cv, tx, ty, cw, ch, 1f, 0f)
                    p.style = Paint.Style.FILL; p.color = 0xA6000000.toInt()
                    cv.drawRoundRect(RectF(tx - cw / 2, ty - ch / 2, tx + cw / 2, ty + ch / 2), cw * 0.1f, cw * 0.1f, p)
                    continue
                }
                if (guest) fly(cv, g, now, at, tx, ty, cw, ch, pl.hole[r], true)
                else if (flipAt == null) flyBack(cv, g, now, at, tx, ty, cw, ch, (r - 0.5f) * 8f)
                else {
                    val f = ((now - flipAt).toFloat() / maxOf(1L, flipMs)).coerceIn(0f, 1f)
                    val e = easeInOut.getInterpolation(f)
                    val sx = abs(cos(e * PI)).toFloat().coerceAtLeast(0.02f)
                    if (e < 0.5f) drawBack(cv, tx, ty, cw, ch, sx, 0f) else drawFace(cv, tx, ty, cw * 1.12f, ch * 1.12f, pl.hole[r], sx)
                }
            }
        }
        // name and last move (phone players), or the guest's best hand so far
        if (!guest) {
            val name = labels(i)
            val ny = if (ps == 2) y - ch / 2 - dp(14f) else y + ch / 2 + dp(14f)
            pillCentered(cv, x, ny, name, turn)
            val mv = moveText(pl.last)
            if (mv.isNotEmpty() && pl.hole.size == 2) {
                tp.textSize = dp(11f); tp.typeface = Typeface.DEFAULT_BOLD; tp.alpha = 255
                tp.color = if (pl.folded) Look.MUTED else Look.TEAL
                val my = if (ps == 2) y + ch / 2 + dp(13f) else ny + dp(20f)
                cv.drawText(mv, x, my, tp)
            }
            if (game.street() == Holdem.Street.DONE && pl.won > 0) pillCentered(cv, x, if (ps == 2) y + ch / 2 + dp(30f) else ny + dp(38f), "+${pl.won}", true)
        } else if (pl.hole.size == 2 && !pl.folded && shown["h$h:$me:1"] != null) {
            val seen = game.board.indices.count { shown["b$h:$it"] != null }
            if (seen >= 3) {
                val cards = IntArray(2 + seen); cards[0] = pl.hole[0]; cards[1] = pl.hole[1]
                for (b in 0 until seen) cards[2 + b] = game.board[b]
                val name = Poker.name(Poker.best(cards, cards.size), Prefs.spanish(context))
                pillCentered(cv, x, y - ch / 2 - dp(16f), name, turn)
            } else if (turn) pillCentered(cv, x, y - ch / 2 - dp(16f), context.say("Your turn", "Tu turno"), true)
        }
        // chips put in on this street, in front of the seat
        if (pl.street > 0 && game.street() != Holdem.Street.DONE) {
            val (bx, by) = when (ps) {
                0 -> (x - g.cw * 1.55f) to (y - g.ch * 0.1f)
                1 -> (x + g.cw * 0.95f) to (y + g.ch * 0.15f)
                3 -> (x - g.cw * 0.95f) to (y + g.ch * 0.15f)
                else -> (x + g.cw * 0.95f) to (y + g.ch * 0.05f)
            }
            drawChips(cv, bx, by, g.cw * 0.26f, pl.street)
        }
    }

    private fun moveText(last: String): String {
        if (last.isEmpty()) return ""
        val parts = last.split(" ")
        val n = parts.last().toIntOrNull()
        return when {
            last == "FOLD" -> context.say("Fold", "Se retira")
            last == "CHECK" -> context.say("Check", "Pasa")
            last == "SB" -> context.say("Small blind", "Ciega chica")
            last == "BB" -> context.say("Big blind", "Ciega grande")
            last.startsWith("CALL") -> context.say("Call $n", "Iguala $n")
            last.startsWith("RAISE") -> context.say("Raise to $n", "Sube a $n")
            last.startsWith("ALL IN") -> context.say("All in", "Va con todo")
            else -> ""
        }
    }

    /** A card gliding from the middle of the table to its place. */
    private fun fly(cv: Canvas, g: Geo, now: Long, at: Long, tx: Float, ty: Float, w: Float, h: Float, card: Int, faceUp: Boolean) {
        val f = if (dealMs == 0L) 1f else ((now - at).toFloat() / dealMs).coerceIn(0f, 1f)
        val e = easeOut.getInterpolation(f)
        val x = deckX(g) + (tx - deckX(g)) * e; val y = deckY(g) + (ty - deckY(g)) * e
        val sc = 0.9f + 0.1f * e; val rot = (1f - e) * -16f
        if (faceUp && f > 0.4f) drawFace(cv, x, y, w * sc, h * sc, card, 1f, rot) else drawBack(cv, x, y, w * sc, h * sc, 1f, rot)
    }
    private fun flyBack(cv: Canvas, g: Geo, now: Long, at: Long, tx: Float, ty: Float, w: Float, h: Float, rot: Float) {
        val f = if (dealMs == 0L) 1f else ((now - at).toFloat() / dealMs).coerceIn(0f, 1f)
        val e = easeOut.getInterpolation(f)
        val x = deckX(g) + (tx - deckX(g)) * e; val y = deckY(g) + (ty - deckY(g)) * e
        drawBack(cv, x, y, w * (0.9f + 0.1f * e), h * (0.9f + 0.1f * e), 1f, rot * e)
    }
}
