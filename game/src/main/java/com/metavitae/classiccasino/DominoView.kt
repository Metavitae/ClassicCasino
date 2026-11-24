package com.metavitae.classiccasino

import android.content.Context
import android.graphics.Canvas
import com.metavitae.classiccasino.engine.Domino
import com.metavitae.classiccasino.gl.Domino3D
import com.metavitae.classiccasino.gl.Domino3D.Companion.TD
import com.metavitae.classiccasino.gl.Domino3D.Companion.TW
import kotlin.math.abs

/**
 * Where every domino is: the line snakes out both ways from the first tile and turns at the table's edge; your hand
 * stands in front of you; the others sit round the table (far, then left and right) with their tiles' backs to you;
 * the boneyard lies face down at the side. A tile played glides from its player to its place.
 */
class DominoView(c: Context, val board3d: Domino3D) : BoardView(c, board3d) {
    var game: Domino? = null
    /** this phone's seat */
    var me = 0
    var picked = -1
    /** ends the picked tile may go on: true = left */
    var endChoices: List<Boolean> = emptyList()
    var banner: String? = null
    var onIdle: (() -> Unit)? = null

    private val glideMs = if (motion) 420L else 0L
    private var seenPlayed = 0; private var seenHand = 0
    private var gAt = 0L; private var gFrom = floatArrayOf(0f, 0f)

    override fun feltWords() = context.say("DOMINÓ · KITHE · FIRST TO 100", "DOMINÓ · KITHE · A 100 PUNTOS")
    fun busy() = gAt > 0

    // ------------------------------------------------------------------ seats round the table, seen from this phone
    /** where seat s sits, relative to me: 0 near, then going round: far for 2 players; left, far, right for 4 */
    private fun spot(s: Int): Int {
        val g = game ?: return 0
        val n = g.players(); val rel = (s - me + n) % n
        return when (n) { 2 -> if (rel == 0) 0 else 2; 3 -> if (rel == 0) 0 else if (rel == 1) 1 else 3; else -> rel }   // 0 near, 1 left, 2 far, 3 right
    }
    private fun handCentre(spot: Int) = when (spot) { 0 -> floatArrayOf(0f, .19f); 1 -> floatArrayOf(-.315f, 0f); 2 -> floatArrayOf(0f, -.19f); else -> floatArrayOf(.315f, 0f) }

    /** my tiles standing in a row near me: x of the i-th of n */
    private fun myX(i: Int, n: Int): Float { val gap = (TW + .006f).coerceAtMost(.5f / n.coerceAtLeast(1)); return (i - (n - 1) / 2f) * gap }
    /** the tile of my hand a tap at (x, z) touched, or -1 */
    fun handTileAt(x: Float, z: Float): Int {
        val g = game ?: return -1
        if (z < .155f || z > .23f) return -1
        val h = g.hands[me]; var best = -1; var bd = 1f
        for (i in h.indices) { val d = abs(myX(i, h.size) - x); if (d < bd && d < (TW + .006f) / 2 + .004f) { bd = d; best = h[i] } }
        return best
    }

    // ------------------------------------------------------------------ the line
    private class Spot(val x: Float, val z: Float, val ry: Float)
    private var lineSpots: List<Spot> = emptyList()
    /** where a next tile would go on each end (left, right), as an end glow */
    private var leftNext: Spot? = null; private var rightNext: Spot? = null

    private fun layout(g: Domino) {
        val line = g.line
        if (line.isEmpty()) { lineSpots = emptyList(); leftNext = Spot(0f, -.02f, 0f); rightNext = leftNext; return }
        val first = g.playedOrder.firstOrNull() ?: line[0]
        val i0 = line.indexOfFirst { it.tile == first.tile }.coerceAtLeast(0)
        val spots = arrayOfNulls<Spot>(line.size)
        val c = line[i0]
        val cDbl = Domino.dbl(c.tile)
        spots[i0] = Spot(0f, -.02f, (if (cDbl) 90f else 0f) + flip(c, 1))
        val half0 = if (cDbl) TD / 2 else TW / 2
        rightNext = branch(line, i0 + 1, line.size, 1, half0, spots, 1f)
        leftNext = branch(line, i0 - 1, -1, -1, half0, spots, -1f)
        lineSpots = spots.map { it!! }
    }
    /** a face shows its low number on its local left: turn it round when the number toward the centre is the high one */
    private fun flip(p: Domino.Placed, dirSign: Int): Float {
        val towardCentre = if (dirSign > 0) p.left else p.right
        return if (Domino.lo(p.tile) == towardCentre) 0f else 180f
    }
    /** lay one branch out from the middle; returns where its next tile would go */
    private fun branch(line: List<Domino.Placed>, from: Int, until: Int, step: Int, half0: Float, spots: Array<Spot?>, sx: Float): Spot {
        val limit = .25f
        var x = sx * half0; var z = -.02f; var dx = sx; var dz = 0f
        var turned = 0
        var i = from
        fun next(len: Float, dbl: Boolean): Spot {
            // at the edge: one tile turns the corner (down toward you on the right, away on the left), then the row
            // comes back the other way, one row further over
            if (abs(x + dx * len) > limit && turned < 3) {
                val sz = if (sx > 0) 1f else -1f
                val gap = TW + .006f
                val corner = Spot(x + dx * TD / 2, z + sz * gap / 2, if (sz > 0) -90f else 90f)
                z += sz * gap; dx = -dx; turned++
                return corner
            }
            val cx = x + dx * len / 2; val cz = z + dz * len / 2
            x += dx * len; z += dz * len
            val base = if (dx > 0) 0f else 180f
            return Spot(cx, cz, base + if (dbl) 90f else 0f)
        }
        while (i != until) {
            val p = line[i]; val dbl = Domino.dbl(p.tile)
            val s = next(if (dbl) TD else TW, dbl)
            // the face's low number must sit toward the centre: undo the turn if not
            val towardCentre = if (step > 0) p.left else p.right
            val extra = if (dbl) 0f else if (Domino.lo(p.tile) == towardCentre) 0f else 180f
            spots[i] = Spot(s.x, s.z, s.ry + extra)
            i += step
        }
        val n = next(TW, false)
        return Spot(n.x, n.z, n.ry)
    }

    fun endAt(x: Float, z: Float): Boolean? {
        val l = leftNext; val r = rightNext
        val dl = l?.let { abs(it.x - x) + abs(it.z - z) } ?: 9f; val dr = r?.let { abs(it.x - x) + abs(it.z - z) } ?: 9f
        if (true in endChoices && dl < .05f && (dl <= dr || false !in endChoices)) return true
        if (false in endChoices && dr < .05f) return false
        return null
    }

    // ------------------------------------------------------------------ each frame
    override fun prepare(now: Long): Boolean {
        val g = game ?: return false
        if (g.handNo() != seenHand) { seenHand = g.handNo(); seenPlayed = 0; gAt = 0 }
        if (g.playedOrder.size > seenPlayed) {
            // the newest tile glides from the hand of whoever played it
            val who = (g.turn() - 1 + g.players()) % g.players()
            val owner = if (g.phase() != Domino.Phase.PLAYING) g.handWinner().coerceAtLeast(0) else who
            gFrom = handCentre(spot(owner)); gAt = now; seenPlayed = g.playedOrder.size
        }
        layout(g)
        val t = if (gAt == 0L || glideMs == 0L) 1f else ((now - gAt).toFloat() / glideMs).coerceIn(0f, 1f)
        val e = easeOut.getInterpolation(t)
        val newest = g.playedOrder.lastOrNull()?.tile ?: -1
        val list = ArrayList<Domino3D.Tile>(40)
        g.line.forEachIndexed { i, p ->
            val s = lineSpots[i]
            if (p.tile == newest && t < 1f) list.add(Domino3D.Tile(p.tile, gFrom[0] + (s.x - gFrom[0]) * e, gFrom[1] + (s.z - gFrom[1]) * e, s.ry, lift = .03f * kotlin.math.sin(e * Math.PI).toFloat()))
            else list.add(Domino3D.Tile(p.tile, s.x, s.z, s.ry))
        }
        // my hand, standing, faces to me
        val mine = g.hands[me]
        mine.forEachIndexed { i, tile ->
            val sel = tile == picked
            list.add(Domino3D.Tile(tile, myX(i, mine.size), .19f, 0f, standing = true, facing = true, lift = if (sel) .012f else 0f, glow = if (sel) 1 else 0))
        }
        // the others: backs to me
        for (s in 0 until g.players()) {
            if (s == me) continue
            val sp = spot(s); val c = handCentre(sp); val h = g.hands[s]
            h.forEachIndexed { i, tile ->
                val off = (i - (h.size - 1) / 2f) * (TW * .62f)
                when (sp) {
                    2 -> list.add(Domino3D.Tile(tile, c[0] + off, c[1], 0f, standing = true, facing = false))
                    1 -> list.add(Domino3D.Tile(tile, c[0], c[1] + off, -90f, standing = true, facing = false))
                    else -> list.add(Domino3D.Tile(tile, c[0], c[1] - off, 90f, standing = true, facing = false))
                }
            }
        }
        // the boneyard, face down, in two neat rows at the near left
        g.boneyard.forEachIndexed { i, tile -> list.add(Domino3D.Tile(tile, -.27f + (i % 7) * (TD + .003f), .105f + (i / 7) * (TW + .004f), 90f, faceUp = false)) }
        board3d.tiles = list
        board3d.ends = endChoices.mapNotNull { if (it) leftNext else rightNext }.map { Domino3D.End(it.x, it.z, it.ry) }
        if (t >= 1f && gAt > 0) { gAt = 0; post { onIdle?.invoke() } }
        return t < 1f
    }

    override fun drawWords(cv: Canvas, g: Geo, now: Long) {
        val gm = game ?: return
        for (s in 0 until gm.players()) {
            val sp = spot(s); val c = handCentre(sp)
            val label = gm.names[s] + " · " + gm.score[s]
            val x = fx(g, c[0]); val z = fz(g, c[1])
            val dz = when (sp) { 0 -> dp(30f); 2 -> -dp(30f); else -> -dp(70f) }
            pillCentered(cv, x, z + dz, label, gm.turn() == s && gm.phase() == Domino.Phase.PLAYING)
        }
        banner?.let { pillCentered(cv, g.cx, g.cy - dp(40f), it, true) }
    }
}
