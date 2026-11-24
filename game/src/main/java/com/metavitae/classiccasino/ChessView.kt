package com.metavitae.classiccasino

import android.content.Context
import android.graphics.Canvas
import com.metavitae.classiccasino.engine.Chess
import com.metavitae.classiccasino.gl.Chess3D
import kotlin.math.PI
import kotlin.math.sin

/**
 * Where every chess piece stands, and how it moves: a piece glides to its square with a little hop (a knight
 * jumps higher), a taken piece is lifted off to its side of the table, the rook follows the king when castling.
 * Tapping a square picks a piece of yours up (gold glow, teal dots where it can go); tapping a dot moves it.
 */
class ChessView(c: Context, val board3d: Chess3D) : BoardView(c, board3d) {
    var game: Chess? = null
    /** this phone plays White (the board is turned round for Black) */
    var white = true
    var held = -1
    var targets: List<Int> = emptyList()
    var banner: String? = null
    /** names to show at each side: near (you) and far */
    var nearName = ""; var farName = ""

    private val moveMs = if (motion) 420L else 0L
    private var animMove = -1; private var animAt = 0L; private var animMover = 0; private var animCaptured = 0; private var animCapSq = -1
    private var seenPlies = 0

    override fun feltWords() = context.say("CHESS · KITHE · THE HOUSE PLAYS FAIR", "AJEDREZ · KITHE · LA CASA JUEGA LIMPIO")

    /** metres on the felt of a square's middle, seen from this phone's side */
    fun sqX(sq: Int): Float { val f = Chess.file(sq); return (if (white) f - 3.5f else 3.5f - f) * Chess3D.S }
    fun sqZ(sq: Int): Float { val r = Chess.rank(sq); return (if (white) 3.5f - r else r - 3.5f) * Chess3D.S }
    /** which square a tap at (x, z) metres hit, or -1 */
    fun squareAt(x: Float, z: Float): Int {
        val fx = x / Chess3D.S + 3.5f; val rz = z / Chess3D.S
        var f = kotlin.math.round(fx).toInt(); var r = kotlin.math.round(3.5f - rz).toInt()
        if (!white) { f = 7 - f; r = 7 - r }
        if (kotlin.math.abs(x) > Chess3D.S * 4 || kotlin.math.abs(z) > Chess3D.S * 4) return -1
        return if (f in 0..7 && r in 0..7) r * 8 + f else -1
    }

    /** the game moved on (a move made here, by the bot or by a friend): glide the last move */
    fun moved(capturedPiece: Int, capturedSq: Int) {
        val g = game ?: return
        if (g.played().size == seenPlies) return
        seenPlies = g.played().size
        animMove = g.lastMove(); animAt = android.os.SystemClock.uptimeMillis(); animCaptured = capturedPiece; animCapSq = capturedSq
        animMover = g.board[Chess.to(animMove)]
        invalidate()
    }
    fun newGame() { seenPlies = game?.played()?.size ?: 0; animMove = -1; held = -1; targets = emptyList(); invalidate() }

    override fun prepare(now: Long): Boolean {
        val g = game ?: return false
        val t = if (animMove < 0 || moveMs == 0L) 1f else ((now - animAt).toFloat() / moveMs).coerceIn(0f, 1f)
        val e = easeInOut.getInterpolation(t)
        val list = ArrayList<Chess3D.Piece>(40)
        val from = if (animMove >= 0) Chess.from(animMove) else -1; val to = if (animMove >= 0) Chess.to(animMove) else -1
        // castling: the rook's own glide
        var rookFrom = -1; var rookTo = -1
        if (animMove >= 0 && kotlin.math.abs(animMover) == Chess.K && kotlin.math.abs(to - from) == 2) { rookFrom = if (to > from) from + 3 else from - 4; rookTo = if (to > from) from + 1 else from - 1 }
        for (sq in 0 until 64) {
            val pc = g.board[sq]; if (pc == 0) continue
            val type = kotlin.math.abs(pc); val w = pc > 0
            if (t < 1f && sq == to) {
                val hop = (if (type == Chess.N) .05f else .018f) * sin(e * PI).toFloat()
                list.add(Chess3D.Piece(if (Chess.promo(animMove) != 0 && t < .6f) Chess.P else type, w, sqX(from) + (sqX(to) - sqX(from)) * e, sqZ(from) + (sqZ(to) - sqZ(from)) * e, hop))
            } else if (t < 1f && sq == rookTo) {
                list.add(Chess3D.Piece(type, w, sqX(rookFrom) + (sqX(rookTo) - sqX(rookFrom)) * e, sqZ(rookFrom) + (sqZ(rookTo) - sqZ(rookFrom)) * e, .03f * sin(e * PI).toFloat()))
            } else {
                val lift = if (sq == held) .012f else 0f
                list.add(Chess3D.Piece(type, w, sqX(sq), sqZ(sq), lift))
            }
        }
        // the piece being taken: stays until the mover is nearly there, then rises off the board
        if (t < 1f && animCaptured != 0 && animCapSq >= 0) {
            val k = ((t - .55f) / .45f).coerceIn(0f, 1f)
            list.add(Chess3D.Piece(kotlin.math.abs(animCaptured), animCaptured > 0, sqX(animCapSq), sqZ(animCapSq), k * .06f, 0f, 1f, 1f - k))
        }
        // pieces already taken stand beside the board, on the side of the player who took them
        val taken = takenPieces(g, if (t < 1f && animCaptured != 0) animCaptured else 0)
        for ((i, pc) in taken.withIndex()) {
            val whitePc = pc > 0
            val nearSide = whitePc != white        // you took it -> it stands on your right, near you
            val k = taken.take(i).count { (it > 0) == whitePc }
            val col = k / 8; val row = k % 8
            val x = (if (nearSide) 1 else -1) * (Chess3D.BOARD / 2 + .03f + col * .034f)
            val z = (if (nearSide) 1 else -1) * (Chess3D.S * 3.5f - row * Chess3D.S * .8f)
            list.add(Chess3D.Piece(kotlin.math.abs(pc), whitePc, x, z, 0f, 0f, .72f))
        }
        board3d.pieces = list
        // glows
        val ms = ArrayList<Chess3D.Mark>()
        if (g.played().isNotEmpty() && t >= 1f) { val lm = g.lastMove(); ms.add(Chess3D.Mark(3, sqX(Chess.from(lm)), sqZ(Chess.from(lm)))); ms.add(Chess3D.Mark(3, sqX(Chess.to(lm)), sqZ(Chess.to(lm)))) }
        if (held >= 0) ms.add(Chess3D.Mark(0, sqX(held), sqZ(held)))
        for (tg in targets.distinct()) ms.add(Chess3D.Mark(if (g.board[tg] != 0) 2 else 1, sqX(tg), sqZ(tg)))
        if (g.inCheck() && t >= 1f) { for (sq in 0 until 64) if (g.board[sq] == Chess.K * g.side()) ms.add(Chess3D.Mark(4, sqX(sq), sqZ(sq))) }
        board3d.marks = ms
        board3d.flipped = !white
        if (t >= 1f && animMove >= 0) { animMove = -1; animCaptured = 0; onIdle?.invoke() }
        return t < 1f
    }
    /** called when a glide has finished */
    var onIdle: (() -> Unit)? = null
    fun busy() = animMove >= 0

    /** what is missing from each side compared with the start, white's first (the piece in the air not yet counted) */
    private fun takenPieces(g: Chess, inAir: Int): List<Int> {
        val start = intArrayOf(0, 8, 2, 2, 2, 1, 1)
        val out = ArrayList<Int>()
        for (colour in intArrayOf(1, -1)) for (t in 1..5) {
            var have = 0; for (v in g.board) if (v == t * colour) have++
            // a promoted pawn counts as the pawn gone, not a piece won
            var missing = start[t] - have
            if (inAir == t * colour) missing--
            repeat(missing.coerceAtLeast(0)) { out.add(t * colour) }
        }
        return out
    }

    override fun drawWords(cv: Canvas, g: Geo, now: Long) {
        val half = Chess3D.BOARD / 2 * ppm(g)
        if (farName.isNotEmpty()) pillCentered(cv, g.cx, g.cy - half - dp(14f), farName, game?.side() == (if (white) -1 else 1))
        if (nearName.isNotEmpty()) pillCentered(cv, g.cx, g.cy + half + dp(14f), nearName, game?.side() == (if (white) 1 else -1))
        banner?.let { pillCentered(cv, g.cx, g.cy, it, true) }
    }
}
