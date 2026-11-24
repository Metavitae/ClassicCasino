package com.metavitae.classiccasino

import android.content.Context
import android.graphics.Canvas
import com.metavitae.classiccasino.engine.Backgammon
import com.metavitae.classiccasino.gl.Backgammon3D
import com.metavitae.classiccasino.gl.Backgammon3D.Companion.BAR
import com.metavitae.classiccasino.gl.Backgammon3D.Companion.CH
import com.metavitae.classiccasino.gl.Backgammon3D.Companion.CT
import com.metavitae.classiccasino.gl.Backgammon3D.Companion.FIELD_D
import com.metavitae.classiccasino.gl.Backgammon3D.Companion.FIELD_Y
import com.metavitae.classiccasino.gl.Backgammon3D.Companion.H
import com.metavitae.classiccasino.gl.Backgammon3D.Companion.PW
import com.metavitae.classiccasino.gl.Backgammon3D.Companion.RAIL
import com.metavitae.classiccasino.gl.Backgammon3D.Companion.W
import kotlin.math.PI
import kotlin.math.sin

/**
 * Where every checker and die is. Each phone sees the board from its own side, its home at the near right as players
 * set it up. Your checker glides point to point with a little hop; a hit one slides onto the bar; dice tumble in.
 * Points are counted the player's own way (1-24 from home, 25 = the bar, 0 = off).
 */
class BackgammonView(c: Context, val board3d: Backgammon3D) : BoardView(c, board3d) {
    var game: Backgammon? = null
    /** which side this phone plays (0 White, 1 Black) */
    var me = 0
    var held = -1
    var targets: List<Int> = emptyList()
    var banner: String? = null
    var nearName = ""; var farName = ""
    var score = ""

    private val glideMs = if (motion) 380L else 0L
    private val rollMs = if (motion) 700L else 0L
    private var gSide = -1; private var gFrom = 0; private var gTo = 0; private var gHit = false; private var gAt = 0L
    private var rolledAt = 0L
    private val rnd = java.util.Random()
    private var spin = FloatArray(12)
    var onIdle: (() -> Unit)? = null
    fun busy() = gSide >= 0 || (rollMs > 0 && android.os.SystemClock.uptimeMillis() - rolledAt < rollMs)

    override fun feltWords() = context.say("BACKGAMMON · KITHE · DICE FROM THE TABLE", "BACKGAMMON · KITHE · DADOS DE LA MESA")

    fun glide(side: Int, from: Int, to: Int, hit: Boolean) { gSide = side; gFrom = from; gTo = to; gHit = hit; gAt = android.os.SystemClock.uptimeMillis(); invalidate() }
    private var rollDone = true
    fun rolled() { rolledAt = android.os.SystemClock.uptimeMillis(); rollDone = false; for (i in spin.indices) spin[i] = rnd.nextFloat(); invalidate() }

    // ------------------------------------------------------------------ places, in metres
    private val xR = W / 2 - RAIL; private val zN = FIELD_D / 2
    /** my-side number of a side's own point */
    private fun mine(side: Int, p: Int) = if (side == me) p else 25 - p
    /** where the k-th checker on my-numbered point m stands (m 1..24) */
    private fun slot(m: Int, k: Int): FloatArray {
        val c = if (m <= 12) m - 1 else m - 13
        val off = (c + .5f) * PW + if (c >= 6) BAR else 0f
        val x = if (m <= 12) xR - off else -xR + off
        val z = if (m <= 12) zN - (k % 5 + .5f) * CH else -zN + (k % 5 + .5f) * CH
        return floatArrayOf(x, FIELD_Y + (k / 5) * CT, z)
    }
    private fun barSlot(mineSide: Boolean, k: Int) = floatArrayOf(0f, H + (k / 4) * CT, (if (mineSide) 1 else -1) * (.03f + (k % 4) * CH * .95f))
    private fun offSlot(mineSide: Boolean, k: Int) = floatArrayOf(W / 2 + .035f, (k % 5) * CT, (if (mineSide) 1 else -1) * (.17f - (k / 5) * .045f))
    private fun place(side: Int, p: Int, k: Int): FloatArray = when (p) {
        25 -> barSlot(side == me, k); 0 -> offSlot(side == me, k); else -> slot(mine(side, p), k)
    }
    /** where my next checker would land on my point p (for the glow) */
    fun landing(p: Int): FloatArray { val g = game!!; return place(me, p, g.at[me][p]) }

    /** what a tap at (x, z) metres touched: my point 1..24, 25 the bar, 0 my off tray, -1 nothing */
    fun pointAt(x: Float, z: Float): Int {
        if (x > W / 2 && x < W / 2 + .07f && z > 0) return 0
        if (kotlin.math.abs(z) > zN + .01f || kotlin.math.abs(x) > xR) return -1
        if (kotlin.math.abs(x) < BAR / 2) return 25
        return if (z > 0) { val dx = xR - x; val c = if (dx < 6 * PW) (dx / PW).toInt() else ((dx - BAR) / PW).toInt(); if (c in 0..11) c + 1 else -1 }
        else { val dx = x + xR; val c = if (dx < 6 * PW) (dx / PW).toInt() else ((dx - BAR) / PW).toInt(); if (c in 0..11) 13 + c else -1 }
    }

    override fun prepare(now: Long): Boolean {
        val g = game ?: return false
        val t = if (gSide < 0 || glideMs == 0L) 1f else ((now - gAt).toFloat() / glideMs).coerceIn(0f, 1f)
        val e = easeInOut.getInterpolation(t)
        val list = ArrayList<Backgammon3D.Checker>(30)
        for (side in 0..1) for (p in 0..25) {
            val n = g.at[side][p]
            for (k in 0 until n) {
                var pos = place(side, p, k)
                var shadow = k % 5 == 0 && p != 25
                if (t < 1f && side == gSide && p == gTo && k == n - 1) {
                    val from = place(side, gFrom, g.at[side][gFrom])
                    pos = floatArrayOf(from[0] + (pos[0] - from[0]) * e, from[1] + (pos[1] - from[1]) * e + .03f * sin(e * PI).toFloat(), from[2] + (pos[2] - from[2]) * e)
                    shadow = false
                } else if (t < 1f && gHit && side == 1 - gSide && p == 25 && k == n - 1) {
                    val from = place(side, 25 - gTo, 0)
                    pos = floatArrayOf(from[0] + (pos[0] - from[0]) * e, from[1] + (pos[1] - from[1]) * e + .02f * sin(e * PI).toFloat(), from[2] + (pos[2] - from[2]) * e)
                    shadow = false
                }
                list.add(Backgammon3D.Checker(side == 0, pos[0], pos[1], pos[2], shadow))
            }
        }
        board3d.checkers = list
        // the dice: on the roller's right, tumbling in
        val dice = ArrayList<Backgammon3D.Die>()
        if (g.phase() == Backgammon.Phase.MOVE || (g.phase() == Backgammon.Phase.ROLL && g.die1() > 0 && rollMs > 0 && now - rolledAt < rollMs + 900)) {
            val values = if (g.die1() == g.die2()) listOf(g.die1(), g.die1(), g.die1(), g.die1()) else listOf(g.die1(), g.die2())
            val left = ArrayList(g.diceLeft())
            val rollerMine = (if (g.phase() == Backgammon.Phase.MOVE) g.turn() else 1 - g.turn()) == me
            val rt = if (rollMs == 0L) 1f else ((now - rolledAt).toFloat() / rollMs).coerceIn(0f, 1f)
            val re = easeOut.getInterpolation(rt)
            values.forEachIndexed { i, v ->
                val used = !left.remove(v)
                val bx = (if (rollerMine) 1 else -1) * (.13f + (i - (values.size - 1) / 2f) * .042f)
                val bz = (if (i % 2 == 0) -.008f else .008f)
                val sx = bx + (if (rollerMine) 1 else -1) * .10f * (1f - re)
                val lift = .035f * kotlin.math.abs(sin(re * PI * 2.5).toFloat()) * (1f - re)
                val tumble = (1f - re) * 720f
                dice.add(Backgammon3D.Die(v, sx, bz + (if (rollerMine) .06f else -.06f) * (1f - re), tumble * spin[i], spin[i + 4] * 40f + tumble * .3f, tumble * spin[i + 8], lift, used && g.phase() == Backgammon.Phase.MOVE))
            }
        }
        board3d.dice = dice
        // glows
        val ms = ArrayList<Backgammon3D.Mark>()
        if (held >= 0) { val s = place(me, held, (g.at[me][held] - 1).coerceAtLeast(0)); ms.add(Backgammon3D.Mark(0, s[0], s[2], CH * 1.5f, CH * 1.5f)) }
        for (to in targets.distinct()) { val s = landing(to); ms.add(Backgammon3D.Mark(1, s[0], s[2], CH * 1.25f, CH * 1.25f)) }
        board3d.marks = ms
        if (t >= 1f && gSide >= 0) { gSide = -1; post { onIdle?.invoke() } }
        val rolling = rollMs > 0 && now - rolledAt < rollMs
        if (!rolling && !rollDone) { rollDone = true; post { onIdle?.invoke() } }
        return t < 1f || rolling
    }

    override fun drawWords(cv: Canvas, g: Geo, now: Long) {
        val gm = game ?: return
        val half = Backgammon3D.D / 2 * ppm(g)
        val my = gm.turn() == me && gm.phase() != Backgammon.Phase.DONE
        if (farName.isNotEmpty()) pillCentered(cv, g.cx, g.cy - half - dp(14f), "$farName · ${gm.pips(1 - me)}", !my)
        if (nearName.isNotEmpty()) pillCentered(cv, g.cx, g.cy + half + dp(14f), "$nearName · ${gm.pips(me)}", my)
        if (score.isNotEmpty()) pillCentered(cv, g.cx - g.fw * .36f, g.cy + half + dp(14f), score, false)
        banner?.let { pillCentered(cv, g.cx, g.cy, it, true) }
    }

    // ------------------------------------------------------------------ the tray: the dice, big, always readable
    override fun drawTray(cv: Canvas, bottom: Float, now: Long) {
        val g = game ?: return
        if (g.phase() != Backgammon.Phase.MOVE || g.die1() <= 0) return
        val values = if (g.die1() == g.die2()) listOf(g.die1(), g.die1(), g.die1(), g.die1()) else listOf(g.die1(), g.die2())
        val left = ArrayList(g.diceLeft())
        val sz = dp(46f); val gap = dp(10f)
        val rowW = values.size * sz + (values.size - 1) * gap
        val whose = if (g.turn() == me) nearName else farName
        tp.textSize = dp(13f); tp.typeface = android.graphics.Typeface.DEFAULT_BOLD
        val label = whose.ifEmpty { context.say("Dice", "Dados") }
        val labelW = tp.measureText(label) + dp(14f)
        val panelW = rowW + labelW + dp(28f); val top = bottom - sz - dp(16f)
        val panel = android.graphics.RectF((width - panelW) / 2, top, (width + panelW) / 2, bottom)
        p.style = android.graphics.Paint.Style.FILL; p.color = 0xB30B0E17.toInt(); cv.drawRoundRect(panel, dp(16f), dp(16f), p)
        p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = dp(1f); p.color = Look.EDGE; cv.drawRoundRect(panel, dp(16f), dp(16f), p)
        tp.color = if (g.turn() == me) Look.GOLD else android.graphics.Color.WHITE; tp.textAlign = android.graphics.Paint.Align.LEFT
        cv.drawText(label, panel.left + dp(14f), panel.centerY() + tp.textSize * .36f, tp); tp.textAlign = android.graphics.Paint.Align.CENTER
        var x = panel.left + dp(14f) + labelW
        for (v in values) {
            val used = !left.remove(v)
            val r = android.graphics.RectF(x, top + dp(8f), x + sz, top + dp(8f) + sz)
            p.style = android.graphics.Paint.Style.FILL; p.color = if (used) 0xFF6E6A62.toInt() else 0xFFF6F0E2.toInt()
            cv.drawRoundRect(r, sz * .18f, sz * .18f, p)
            val o = sz * .26f; val rr = sz * .09f
            val pts = when (v) {
                1 -> listOf(0f to 0f); 2 -> listOf(-o to -o, o to o); 3 -> listOf(-o to -o, 0f to 0f, o to o)
                4 -> listOf(-o to -o, o to -o, -o to o, o to o); 5 -> listOf(-o to -o, o to -o, 0f to 0f, -o to o, o to o)
                else -> listOf(-o to -o, -o to 0f, -o to o, o to -o, o to 0f, o to o)
            }
            p.color = if (used) 0xFF3A3833.toInt() else 0xFF1A1A22.toInt()
            for ((u, w) in pts) cv.drawCircle(r.centerX() + u, r.centerY() + w, rr, p)
            x += sz + gap
        }
    }
}
