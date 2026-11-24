package com.metavitae.classiccasino

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.metavitae.classiccasino.engine.Chess
import com.metavitae.classiccasino.engine.ChessBot
import com.metavitae.classiccasino.engine.ChessSync
import com.metavitae.classiccasino.engine.Sync
import java.util.concurrent.Executors

/**
 * Chess in real 3D on the table (founder, Nov 23). Alone: against the house's player (Relaxed or Sharp), and each
 * new game you swap colours. With a friend: the host shows a QR code, the friend scans it; the host's phone holds
 * the game, each phone sees the board from its own side. You touch the 3D board itself: a piece, then where it goes.
 * Test door: am start -n com.metavitae.classiccasino/.ChessActivity --ei auto 1   (the house plays both sides)
 */
class ChessActivity : FeltActivity() {
    private enum class Stage { WAIT, PLACE, PLAY }
    private var stage = Stage.PLACE

    private val board3d = com.metavitae.classiccasino.gl.Chess3D()
    private lateinit var cv: ChessView
    override val felt: FeltView get() = cv
    override val scene: com.metavitae.classiccasino.gl.Scene3D get() = board3d
    override val diaryName = "chess.txt"
    override fun placingNow() = stage == Stage.PLACE
    override fun help() = Tutorial.show(this, root) {}

    private var game = Chess()
    private var link: TableLink? = null
    private val cs = ChessSync()
    private var friends: Friends? = null
    private var level = ChessBot.Level.RELAXED
    /** alone: which colour you play this game (swaps each new game) */
    private var youWhite = true
    private val brain = Executors.newSingleThreadExecutor()
    private var thinking = false
    private var recordAt = 0
    private val rnd = java.util.Random()

    private lateinit var placePanel: LinearLayout
    private lateinit var playPanel: LinearLayout
    private lateinit var promoRow: LinearLayout
    private lateinit var levelBtn: TextView
    private lateinit var endBtn: TextView
    private var promoFrom = -1; private var promoTo = -1
    private var auto = 0

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        cv = ChessView(this, board3d)
        level = if (getSharedPreferences("casino", MODE_PRIVATE).getBoolean("chessSharp", false)) ChessBot.Level.SHARP else ChessBot.Level.RELAXED
        buildFelt()
        cv.onPlaced = { refresh() }
        cv.onTableTap = { x, z -> tapped(x, z) }
        cv.onIdle = { ui.post { afterGlide() } }
        buildPanels()
        setContentView(root)
        val join = intent.getStringExtra("join"); val hosting = intent.getBooleanExtra("host", false)
        if (join != null || hosting) startLink(join) else { cv.game = game; names() }
        decideAr(0, intent.getBooleanExtra("lite", false))
        stage = if (link != null && !link!!.host) Stage.WAIT else Stage.PLACE
        refresh()
        auto = intent.getIntExtra("auto", 0)
        if (auto > 0) ui.postDelayed(autoTick, 1500)
    }

    private fun buildPanels() {
        val bottom = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14f), 0, dp(14f), dp(18f)) }
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        bottom.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> trayAbove(v) }
        placePanel = Look.row(this, 10f,
            Look.button(this, say("Move", "Mover"), Look.Kind.TEAL) { moveTable() },
            Look.button(this, say("Place table", "Poner la mesa"), Look.Kind.GOLD) { if (placeOk()) { stage = Stage.PLAY; refresh(); maybeBot() } }
        ).apply { (getChildAt(1).layoutParams as LinearLayout.LayoutParams).weight = 2f }
        bottom.addView(placePanel)

        // choosing what a pawn becomes on the last rank
        promoRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; background = Look.glass(this@ChessActivity, 20f, 0xC0141824.toInt()); setPadding(dp(8f), dp(8f), dp(8f), dp(8f)); visibility = View.GONE }
        for ((t, sym) in listOf(Chess.Q to "♛", Chess.R to "♜", Chess.B to "♝", Chess.N to "♞")) {
            promoRow.addView(Look.button(this, sym, Look.Kind.GLASS, 26f) { promote(t) }, LinearLayout.LayoutParams(0, dp(64f), 1f).apply { setMargins(dp(4f), 0, dp(4f), 0) })
        }
        bottom.addView(promoRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) })

        levelBtn = Look.button(this, "", Look.Kind.GLASS, 14f) {
            level = if (level == ChessBot.Level.RELAXED) ChessBot.Level.SHARP else ChessBot.Level.RELAXED
            getSharedPreferences("casino", MODE_PRIVATE).edit().putBoolean("chessSharp", level == ChessBot.Level.SHARP).apply(); refresh()
        }
        endBtn = Look.button(this, "", Look.Kind.TEAL, 15f) { endOrNew() }
        playPanel = Look.row(this, 10f, levelBtn, endBtn)
        bottom.addView(playPanel)
    }

    private fun myColour() = if (link != null) cs.colourOf(link!!.sync.seat().coerceAtLeast(0)) else if (youWhite) Chess.WHITE else Chess.BLACK
    private fun myTurn() = !game.over() && game.side() == myColour() && !thinking && !cv.busy() && link?.sync?.waiting() != true

    private fun names() {
        val l = link
        val me = Prefs.name(this)
        val other = when {
            l == null -> if (level == ChessBot.Level.SHARP) say("The house · sharp", "La casa · fino") else say("The house · relaxed", "La casa · tranquilo")
            l.host -> l.sync.guestSeats()[1] ?: say("Waiting for a friend…", "Esperando a un amigo…")
            else -> say("Host", "Anfitrión")
        }
        cv.white = myColour() == Chess.WHITE
        cv.nearName = (if (cv.white) "♔ " else "♚ ") + me; cv.farName = (if (cv.white) "♚ " else "♔ ") + other
    }

    // ------------------------------------------------------------------ touching the board
    private fun tapped(x: Float, z: Float) {
        if (stage != Stage.PLAY || promoRow.visibility == View.VISIBLE) return
        if (!myTurn()) { if (!game.over()) Toast.makeText(this, if (thinking) say("The house is thinking…", "La casa está pensando…") else say("Not your move yet", "Aún no es tu turno"), Toast.LENGTH_SHORT).show(); return }
        val sq = cv.squareAt(x, z)
        if (sq < 0) { cv.held = -1; cv.targets = emptyList(); cv.invalidate(); return }
        val pc = game.board[sq]
        if (cv.held >= 0 && sq in cv.targets) {
            val ms = game.legalFrom(cv.held).filter { Chess.to(it) == sq }
            if (ms.size > 1) { promoFrom = cv.held; promoTo = sq; promoRow.visibility = View.VISIBLE; return }
            makeMove(ms[0]); return
        }
        if (pc != 0 && (pc > 0) == (myColour() > 0)) {
            cv.held = sq; cv.targets = game.legalFrom(sq).map { Chess.to(it) }
            window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); Sfx.card(Sfx.CHIP)
        } else { cv.held = -1; cv.targets = emptyList() }
        cv.invalidate()
    }
    private fun promote(t: Int) {
        promoRow.visibility = View.GONE
        if (promoFrom >= 0) makeMove(Chess.move(promoFrom, promoTo, t))
        promoFrom = -1
    }

    private fun makeMove(m: Int) {
        cv.held = -1; cv.targets = emptyList()
        val l = link
        if (l != null) { l.sync.doMine("move|${l.sync.seat()}|${Chess.uci(m)}", "move|${Chess.uci(m)}"); synced(); return }
        applyLocal(m)
    }
    /** a move on this phone's own game (alone): what was taken, then the glide */
    private fun applyLocal(m: Int) {
        val (cap, capSq) = captureOf(game, m)
        if (!game.play(m)) return
        Sfx.card(Sfx.CHIP)
        cv.moved(cap, capSq); refresh()
    }
    private fun captureOf(g: Chess, m: Int): Pair<Int, Int> {
        val to = Chess.to(m); val pc = g.board[Chess.from(m)]
        return if (g.board[to] != 0) g.board[to] to to
        else if (kotlin.math.abs(pc) == Chess.P && to == g.ep()) g.board[to - 8 * g.side()] to (to - 8 * g.side())
        else 0 to -1
    }

    private fun afterGlide() { refresh(); if (game.over()) ended() else maybeBot() }

    /** alone: the house plays its move in the background, so the screen never stalls */
    private fun maybeBot() {
        if (link != null || stage != Stage.PLAY || game.over() || thinking || cv.busy()) return
        if (game.side() == myColour() && auto == 0) return
        thinking = true; refresh()
        val snapshot = Chess(fenLike()) // the bot thinks on its own copy
        val lv = level; val start = android.os.SystemClock.uptimeMillis()
        brain.execute {
            val m = try { ChessBot.pick(snapshot, lv, rnd) } catch (_: Exception) { -1 }
            val wait = (650 - (android.os.SystemClock.uptimeMillis() - start)).coerceAtLeast(0)   // never an instant reply: it feels like a player
            ui.postDelayed({ thinking = false; if (!isFinishing && m >= 0) applyLocal(m) else refresh() }, wait)
        }
    }
    /** the position as FEN, for the bot's own copy (repetition history is not needed for its search) */
    private fun fenLike(): String {
        val sb = StringBuilder()
        for (r in 7 downTo 0) { var empty = 0
            for (f in 0..7) { val v = game.board[r * 8 + f]; if (v == 0) empty++ else { if (empty > 0) { sb.append(empty); empty = 0 }; val ch = " pnbrqk"[kotlin.math.abs(v)]; sb.append(if (v > 0) ch.uppercaseChar() else ch) } }
            if (empty > 0) sb.append(empty); if (r > 0) sb.append('/') }
        val c = game.castling()
        val cs = (if (c and 1 != 0) "K" else "") + (if (c and 2 != 0) "Q" else "") + (if (c and 4 != 0) "k" else "") + (if (c and 8 != 0) "q" else "")
        return "$sb ${if (game.side() == Chess.WHITE) "w" else "b"} ${cs.ifEmpty { "-" }} ${if (game.ep() >= 0) Chess.sq(game.ep()) else "-"} 0 ${game.moveNumber()}"
    }

    private fun ended() {
        diaryGame()
        val w = game.winner()
        cv.banner = when {
            w == 0 -> say("A draw", "Tablas")
            w == myColour() -> if (game.status() == Chess.Status.RESIGNED) say("They resigned · you win", "Se rindió · ganas") else say("Checkmate · you win", "Jaque mate · ganas")
            else -> if (game.status() == Chess.Status.RESIGNED) say("You resigned", "Te rendiste") else say("Checkmate", "Jaque mate")
        }
        if (w == myColour()) Sfx.win(false)
        refresh(); cv.invalidate()
    }

    private fun endOrNew() {
        val l = link
        if (!game.over()) {
            android.app.AlertDialog.Builder(this).setTitle(say("Resign this game?", "¿Rendirte en esta partida?"))
                .setPositiveButton(say("Resign", "Rendirme")) { _, _ ->
                    if (l != null) { l.sync.doMine("resign|${l.sync.seat()}", "resign"); synced() } else { game.resign(myColour()); ended() }
                }.setNegativeButton(say("Keep playing", "Seguir"), null).show()
            return
        }
        cv.banner = null
        if (l != null) { l.sync.doMine("new", "new"); synced(); return }
        youWhite = !youWhite; game = Chess(); cv.game = game; cv.newGame(); recordAt = 0; names(); refresh(); maybeBot()
    }

    private fun diaryGame() { diary(game.record().subList(recordAt.coerceAtMost(game.record().size), game.record().size)); recordAt = game.record().size }

    override fun refresh() {
        placePanel.visibility = if (stage == Stage.PLACE) View.VISIBLE else View.GONE
        playPanel.visibility = if (stage == Stage.PLAY) View.VISIBLE else View.GONE
        if (stage != Stage.PLAY) promoRow.visibility = View.GONE
        levelBtn.text = if (link != null) say("Friends", "Amigos") else Look.twoLine(say("The house", "La casa"), if (level == ChessBot.Level.SHARP) say("sharp", "fino") else say("relaxed", "tranquilo"))
        levelBtn.isEnabled = link == null
        endBtn.text = if (game.over()) say("New game", "Otra partida") else say("Resign", "Rendirse")
        names()
        hint.text = when (stage) {
            Stage.WAIT -> say("Joining the table…", "Entrando a la mesa…")
            Stage.PLACE -> placeHint()
            Stage.PLAY -> when {
                game.over() -> ""
                link != null && link!!.host && link!!.sync.guestSeats().isEmpty() -> say("Show your friend the code (👥)", "Muestra el código a tu amigo (👥)")
                thinking -> say("The house is thinking…", "La casa está pensando…")
                myTurn() && game.inCheck() -> say("Check! Your move", "¡Jaque! Te toca")
                myTurn() -> if (cv.held >= 0) say("Now touch where it goes", "Ahora toca a dónde va") else say("Your move: touch a piece", "Te toca: toca una pieza")
                else -> say("Their move", "Le toca")
            }
        }
        hint.visibility = if (hint.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        cv.invalidate()
    }

    // ------------------------------------------------------------------ with a friend
    private fun startLink(join: String?) {
        val name = Prefs.name(this)
        val l = if (join == null) TableLink.host(this, "chess", name) { out -> Sync.host(cs, out, "chess", "chess") }
                else TableLink.guest(this, join, name) { out -> Sync.guest(cs, out, name, "0") }
        if (l == null) { Toast.makeText(this, say("That code is not a table", "Ese código no es una mesa"), Toast.LENGTH_LONG).show(); finish(); return }
        link = l
        l.onChange = { synced() }
        if (l.host) { game = cs.game!!; cv.game = game }
        friends = Friends(this, root, l, say("Chess", "Ajedrez"))
        l.start()
        diary(listOf("table link: ${if (l.host) "hosting" else "joining"} chess"))
        if (l.host) { friends?.show(); if (auto > 0) diary(listOf("TEST table code: ${l.qrText()}")) }
    }

    private fun synced() {
        val l = link ?: return
        if (l.sync.refused()) { Toast.makeText(this, say("That table is full", "Esa mesa está llena"), Toast.LENGTH_LONG).show(); finish(); return }
        val g = cs.game ?: return
        if (stage == Stage.WAIT && l.sync.joined()) { stage = Stage.PLACE; diary(listOf("table link: sat as ${if (cs.colourOf(l.sync.seat()) == Chess.WHITE) "White" else "Black"}")) }
        if (g !== game) { if (game.over()) diaryGame(); game = g; cv.game = g; cv.banner = null; cv.newGame(); recordAt = 0 }
        else if (g.played().size > 0) {
            // which piece did the last move take? (read from the record line: "x" means a capture)
            val m = g.lastMove(); val before = Chess(); for (k in 0 until g.played().size - 1) before.play(g.played()[k])
            val (cap, capSq) = captureOf(before, m)
            cv.moved(cap, capSq)
        }
        if (game.over() && cv.banner == null) ended()
        friends?.refresh(); refresh()
    }

    override fun onPause() { super.onPause(); diaryGame() }
    override fun onDestroy() { link?.close(); link = null; brain.shutdownNow(); super.onDestroy() }

    // ------------------------------------------------------------------ test door: the house plays both sides
    private val autoTick = object : Runnable { override fun run() {
        if (isFinishing) return
        when (stage) {
            Stage.PLACE -> if (cv.arMode && !cv.arPinned) { tapAsked = false; ar?.tapAt(cv.width / 2f, cv.height * 0.62f) } else if (placeOk()) { stage = Stage.PLAY; refresh(); maybeBot() }
            Stage.PLAY -> if (game.over()) { diary(listOf("TEST game over: ${game.status()} after ${game.played().size} moves")); auto = 0; return } else maybeBot()
            else -> {}
        }
        ui.postDelayed(this, 900)
    } }
}
