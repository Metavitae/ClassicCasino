package com.metavitae.classiccasino

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.metavitae.classiccasino.engine.Domino
import com.metavitae.classiccasino.engine.DominoBot
import com.metavitae.classiccasino.engine.DominoSync
import com.metavitae.classiccasino.engine.Sync

/**
 * Domino in real 3D on the table (founder, Nov 23). Alone: you and 1-3 of the house's players (Vera, Rafa, Nico).
 * With friends: 2-4 phones, the host starts the match once everyone sits. Touch a tile of your hand; if it fits both
 * ends, touch the end. Draw from the boneyard or pass when you must. First to 100.
 * Test door: am start -n com.metavitae.classiccasino/.DominoActivity --ei auto 1   (the house plays your seat too)
 */
class DominoActivity : FeltActivity() {
    private enum class Stage { WAIT, PLACE, PLAY }
    private var stage = Stage.PLACE

    private val board3d = com.metavitae.classiccasino.gl.Domino3D()
    private lateinit var dv: DominoView
    override val felt: FeltView get() = dv
    override val scene: com.metavitae.classiccasino.gl.Scene3D get() = board3d
    override val diaryName = "domino.txt"
    override fun placingNow() = stage == Stage.PLACE
    override fun help() = Tutorial.show(this, root) {}

    private var game: Domino? = null
    private var link: TableLink? = null
    private val ds = DominoSync()
    private var friends: Friends? = null
    private var opponents = 3
    private val rnd = java.util.Random()
    private var recordAt = 0
    private var auto = 0
    private var botQueued = false

    private lateinit var placePanel: LinearLayout
    private lateinit var playPanel: LinearLayout
    private lateinit var mainBtn: TextView
    private lateinit var playersBtn: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        dv = DominoView(this, board3d)
        opponents = getSharedPreferences("casino", MODE_PRIVATE).getInt("dominoOpp", 3)
        buildFelt()
        dv.onPlaced = { refresh() }
        dv.onTableTap = { x, z -> tapped(x, z) }
        dv.onTrayTile = { t -> pickTile(t) }
        dv.onTrayEnd = { left -> if (stage == Stage.PLAY && myTurn() && dv.picked >= 0 && left in dv.endChoices) play(dv.picked, left) }
        dv.onIdle = { ui.post { refresh(); houseTurn() } }
        buildPanels()
        setContentView(root)
        val join = intent.getStringExtra("join"); val hosting = intent.getBooleanExtra("host", false)
        if (join != null || hosting) startLink(join) else newMatch()
        decideAr(0, intent.getBooleanExtra("lite", false))
        stage = if (link != null && !link!!.host) Stage.WAIT else Stage.PLACE
        refresh()
        auto = intent.getIntExtra("auto", 0)
        if (auto > 0) ui.postDelayed(autoTick, 1500)
    }

    private fun newMatch() {
        val names = mutableListOf(Prefs.name(this)); names.addAll(listOf("Vera", "Rafa", "Nico").take(opponents))
        game = Domino(System.nanoTime(), DominoSync.TARGET, *names.toTypedArray()); dv.game = game; dv.me = 0; recordAt = 0
    }

    private fun buildPanels() {
        val bottom = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14f), 0, dp(14f), dp(18f)) }
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        bottom.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> trayAbove(v) }
        placePanel = Look.row(this, 10f,
            Look.button(this, say("Move", "Mover"), Look.Kind.TEAL) { moveTable() },
            Look.button(this, say("Place table", "Poner la mesa"), Look.Kind.GOLD) { if (placeOk()) { stage = Stage.PLAY; refresh(); houseTurn() } }
        ).apply { (getChildAt(1).layoutParams as LinearLayout.LayoutParams).weight = 2f }
        bottom.addView(placePanel)
        playPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        playersBtn = Look.button(this, "", Look.Kind.GLASS, 14f) {
            if (link != null) return@button
            opponents = opponents % 3 + 1
            getSharedPreferences("casino", MODE_PRIVATE).edit().putInt("dominoOpp", opponents).apply()
            Toast.makeText(this, say("From the next match", "Desde la próxima partida"), Toast.LENGTH_SHORT).show(); refresh()
        }
        mainBtn = Look.button(this, "", Look.Kind.GOLD, 17f) { main() }.apply { minHeight = dp(60f) }
        playPanel.addView(playersBtn, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) })
        playPanel.addView(mainBtn)
        bottom.addView(playPanel)
    }

    private fun me() = link?.sync?.seat()?.coerceAtLeast(0) ?: 0
    private fun myTurn(): Boolean { val g = game ?: return false; return g.phase() == Domino.Phase.PLAYING && g.turn() == me() && !dv.busy() && link?.sync?.waiting() != true }

    // ------------------------------------------------------------------ playing
    private fun tapped(x: Float, z: Float) {
        if (game == null) return
        if (stage != Stage.PLAY || !myTurn()) return
        val end = dv.endAt(x, z)
        if (dv.picked >= 0 && end != null) { play(dv.picked, end); return }
        val t = dv.handTileAt(x, z)
        if (t < 0) { dv.picked = -1; dv.endChoices = emptyList(); refresh(); return }
        pickTile(t)
    }

    /** a tile of yours was tapped (on the table or in the tray) */
    private fun pickTile(t: Int) {
        val g = game ?: return
        if (stage != Stage.PLAY || !myTurn()) return
        if (dv.picked == t && dv.endChoices.size == 2) return
        if (t !in g.playable()) { Toast.makeText(this, say("That one doesn't fit", "Esa no entra"), Toast.LENGTH_SHORT).show(); return }
        val choices = listOf(true, false).filter { g.fits(t, it) }
        val sameEnds = g.line.isEmpty() || g.leftEnd() == g.rightEnd()
        if (choices.size == 1 || sameEnds) { play(t, if (g.line.isEmpty()) false else choices.first()); return }
        dv.picked = t; dv.endChoices = choices
        window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        refresh()
    }

    private fun play(t: Int, left: Boolean) {
        dv.picked = -1; dv.endChoices = emptyList()
        val l = link
        if (l != null) { val e = if (left) "L" else "R"; l.sync.doMine("play|${l.sync.seat()}|$t|$e", "play|$t|$e"); synced(); return }
        if (game?.play(t, left) == true) after()
    }

    /** the big button: Draw / Pass / Next hand / New match / Start (host) */
    private fun main() {
        val g = game; val l = link
        if (l != null && g == null) { if (l.host && ds.seated.size >= 2) { l.sync.hostDo("start|${System.nanoTime()}"); synced() }; return }
        g ?: return
        when {
            g.phase() == Domino.Phase.MATCH_OVER -> { if (l != null) { if (l.host) { l.sync.hostDo("again|${System.nanoTime()}"); synced() } } else { newMatch(); dv.banner = null; refresh(); houseTurn() } }
            g.phase() == Domino.Phase.HAND_OVER -> { if (l != null) { l.sync.doMine("next", "next"); synced() } else { g.nextHand(); dv.banner = null; after() } }
            myTurn() && g.mustDraw() -> { if (l != null) { l.sync.doMine("draw|${l.sync.seat()}", "draw"); synced() } else { g.draw(); Sfx.card(Sfx.DEAL); after() } }
            myTurn() && g.mustPass() -> { if (l != null) { l.sync.doMine("pass|${l.sync.seat()}", "pass"); synced() } else { g.pass(); after() } }
        }
    }

    private fun after() {
        val g = game ?: return
        if (g.record().size > recordAt) {
            val last = g.record().last()
            if (last.contains(" plays ")) Sfx.card(Sfx.CHIP)
        }
        if (g.phase() != Domino.Phase.PLAYING) {
            diaryHand()
            val w = g.handWinner()
            dv.banner = when {
                g.phase() == Domino.Phase.MATCH_OVER -> g.names[g.matchWinner()] + say(" wins the match", " gana la partida")
                w < 0 -> say("Blocked · a tie, nobody scores", "Cerrado · empate, nadie anota")
                else -> g.names[w] + " · +" + g.handPoints()
            }
            if (w == me()) Sfx.win(g.phase() == Domino.Phase.MATCH_OVER)
        } else dv.banner = null
        refresh(); houseTurn()
    }

    /** alone: the house's players take their turns, one move at a time so you can follow them */
    private fun houseTurn() {
        val g = game ?: return
        if (link != null || stage != Stage.PLAY || botQueued) return
        if (g.phase() != Domino.Phase.PLAYING || dv.busy()) return
        if (g.turn() == me() && auto == 0) return
        botQueued = true
        ui.postDelayed({
            botQueued = false
            if (isFinishing || dv.busy() || g !== game || g.phase() != Domino.Phase.PLAYING || (g.turn() == me() && auto == 0)) return@postDelayed
            val did = DominoBot.act(g, DominoBot.Level.SHARP, rnd)
            if (did == "draw") Sfx.card(Sfx.DEAL)
            after()
        }, 650)
    }

    private fun diaryHand() { val g = game ?: return; diary(g.record().subList(recordAt.coerceAtMost(g.record().size), g.record().size)); recordAt = g.record().size }

    override fun refresh() {
        placePanel.visibility = if (stage == Stage.PLACE) View.VISIBLE else View.GONE
        playPanel.visibility = if (stage == Stage.PLAY) View.VISIBLE else View.GONE
        val g = game; val l = link
        playersBtn.text = if (l != null) say("Friends at the table: ", "Amigos en la mesa: ") + (ds.seated.size)
                          else Look.twoLine(say("Players", "Jugadores"), say("you + ${opponents} of the house", "tú + ${opponents} de la casa"))
        val label: String? = when {
            l != null && g == null -> if (l.host) (if (ds.seated.size >= 2) say("Start the match", "Empezar la partida") else say("Waiting for friends…", "Esperando amigos…")) else null
            g == null -> null
            g.phase() == Domino.Phase.MATCH_OVER -> if (l == null || l.host) say("New match", "Otra partida") else null
            g.phase() == Domino.Phase.HAND_OVER -> say("Next hand", "Otra mano")
            myTurn() && g.mustDraw() -> say("Draw from the boneyard", "Robar del pozo")
            myTurn() && g.mustPass() -> say("Pass", "Paso")
            else -> null
        }
        dv.playable = if (g != null && myTurn()) g.playable().toSet() else emptySet()
        dv.invalidate()
        mainBtn.visibility = if (label != null) View.VISIBLE else View.INVISIBLE
        if (label != null) mainBtn.text = label
        hint.text = when (stage) {
            Stage.WAIT -> say("Joining the table…", "Entrando a la mesa…")
            Stage.PLACE -> placeHint()
            Stage.PLAY -> when {
                g == null -> if (l?.host == true) say("Show your friends the code (👥)", "Muestra el código a tus amigos (👥)") else say("Waiting for the host to start", "Esperando a que el anfitrión empiece")
                g.phase() != Domino.Phase.PLAYING -> ""
                myTurn() && dv.picked >= 0 -> say("Touch the end where it goes, or pick below", "Toca el extremo donde va, o elige abajo")
                myTurn() && g.playable().isNotEmpty() -> say("Your turn: touch a tile (here below too)", "Tu turno: toca una ficha (también aquí abajo)")
                myTurn() -> ""
                else -> g.names[g.turn()] + say(" is playing", " está jugando")
            }
        }
        hint.visibility = if (hint.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        dv.invalidate()
    }

    // ------------------------------------------------------------------ with friends
    private fun startLink(join: String?) {
        val name = Prefs.name(this)
        val l = if (join == null) TableLink.host(this, "domino", name) { out -> Sync.host(ds, out, "domino", "domino", "sit|${Sync.clean(name, 14).ifEmpty { "Host" }}|0|0") }
                else TableLink.guest(this, join, name) { out -> Sync.guest(ds, out, name, "0") }
        if (l == null) { Toast.makeText(this, say("That code is not a table", "Ese código no es una mesa"), Toast.LENGTH_LONG).show(); finish(); return }
        link = l
        l.onChange = { synced() }
        friends = Friends(this, root, l, say("Domino", "Dominó"))
        l.start()
        diary(listOf("table link: ${if (l.host) "hosting" else "joining"} domino"))
        if (l.host) { friends?.show(); if (auto > 0) diary(listOf("TEST table code: ${l.qrText()}")) }
    }
    private fun synced() {
        val l = link ?: return
        if (l.sync.refused()) { Toast.makeText(this, say("That table is full or already playing", "Esa mesa está llena o ya empezó"), Toast.LENGTH_LONG).show(); finish(); return }
        if (stage == Stage.WAIT && l.sync.joined()) stage = Stage.PLACE
        val g = ds.game
        if (g !== game) { game?.let { diaryHand() }; game = g; dv.game = g; recordAt = 0; dv.banner = null }
        dv.me = me()
        after()
        friends?.refresh()
    }

    override fun onPause() { super.onPause(); diaryHand() }
    override fun onDestroy() { link?.close(); link = null; super.onDestroy() }

    private val autoTick = object : Runnable { override fun run() {
        if (isFinishing) return
        val g = game
        when (stage) {
            Stage.PLACE -> if (dv.arMode && !dv.arPinned) { tapAsked = false; ar?.tapAt(dv.width / 2f, dv.height * 0.62f) } else if (placeOk()) { stage = Stage.PLAY; refresh(); houseTurn() }
            Stage.PLAY -> if (g != null) {
                if (g.phase() == Domino.Phase.MATCH_OVER) { diary(listOf("TEST match over: ${g.scoreLine()}")); auto = 0; return }
                if (g.phase() == Domino.Phase.HAND_OVER) main() else houseTurn()
            }
            else -> {}
        }
        ui.postDelayed(this, 800)
    } }
}
