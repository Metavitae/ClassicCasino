package com.metavitae.classiccasino

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.metavitae.classiccasino.engine.Backgammon
import com.metavitae.classiccasino.engine.BackgammonBot
import com.metavitae.classiccasino.engine.BackgammonSync
import com.metavitae.classiccasino.engine.Sync

/**
 * Backgammon in real 3D on the table (founder, Nov 23). Alone: against the house's player (Relaxed or Sharp). With a
 * friend: the host shows a QR code; the dice come from the table's seed, so both phones roll the same numbers.
 * Roll, then touch a checker (or the bar) and touch where it goes. A game won counts 1, a gammon 2, a backgammon 3.
 * Test door: am start -n com.metavitae.classiccasino/.BackgammonActivity --ei auto 1   (the house plays both sides)
 */
class BackgammonActivity : FeltActivity() {
    private enum class Stage { WAIT, PLACE, PLAY }
    private var stage = Stage.PLACE

    private val board3d = com.metavitae.classiccasino.gl.Backgammon3D()
    private lateinit var bv: BackgammonView
    override val felt: FeltView get() = bv
    override val scene: com.metavitae.classiccasino.gl.Scene3D get() = board3d
    override val diaryName = "backgammon.txt"
    override fun placingNow() = stage == Stage.PLACE
    override fun help() = Tutorial.show(this, root) {}

    private var game = Backgammon(System.nanoTime())
    private var link: TableLink? = null
    private val bs = BackgammonSync()
    private var friends: Friends? = null
    private var level = BackgammonBot.Level.RELAXED
    private val score = IntArray(2)        // alone: you, the house
    private var recordAt = 0
    private val rnd = java.util.Random()
    private var auto = 0
    private var botBusy = false

    private lateinit var placePanel: LinearLayout
    private lateinit var playPanel: LinearLayout
    private lateinit var rollBtn: TextView
    private lateinit var levelBtn: TextView
    private lateinit var endBtn: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        bv = BackgammonView(this, board3d)
        level = if (getSharedPreferences("casino", MODE_PRIVATE).getBoolean("bgSharp", false)) BackgammonBot.Level.SHARP else BackgammonBot.Level.RELAXED
        buildFelt()
        bv.onPlaced = { refresh() }
        bv.onTableTap = { x, z -> tapped(x, z) }
        bv.onIdle = { ui.post { refresh(); botStep() } }
        buildPanels()
        setContentView(root)
        val join = intent.getStringExtra("join"); val hosting = intent.getBooleanExtra("host", false)
        if (join != null || hosting) startLink(join) else bv.game = game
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
            Look.button(this, say("Place table", "Poner la mesa"), Look.Kind.GOLD) { if (placeOk()) { stage = Stage.PLAY; refresh(); botStep() } }
        ).apply { (getChildAt(1).layoutParams as LinearLayout.LayoutParams).weight = 2f }
        bottom.addView(placePanel)

        playPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        levelBtn = Look.button(this, "", Look.Kind.GLASS, 14f) {
            level = if (level == BackgammonBot.Level.RELAXED) BackgammonBot.Level.SHARP else BackgammonBot.Level.RELAXED
            getSharedPreferences("casino", MODE_PRIVATE).edit().putBoolean("bgSharp", level == BackgammonBot.Level.SHARP).apply(); refresh()
        }
        endBtn = Look.button(this, "", Look.Kind.GLASS, 14f) { endOrNew() }
        playPanel.addView(Look.row(this, 10f, levelBtn, endBtn), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) })
        rollBtn = Look.button(this, Look.twoLine(say("Roll", "Tirar"), say("Tirar", "Roll")), Look.Kind.GOLD, 18f) { roll() }.apply { minHeight = dp(62f) }
        playPanel.addView(rollBtn)
        bottom.addView(playPanel)
    }

    private fun me() = link?.let { bs.sideOf(it.sync.seat().coerceAtLeast(0)) } ?: 0
    private fun myTurn() = game.turn() == me() && game.phase() != Backgammon.Phase.DONE && !bv.busy() && link?.sync?.waiting() != true
    /** the very first throw: either player may make it */
    private fun canRoll() = game.phase() == Backgammon.Phase.ROLL && !bv.busy() && link?.sync?.waiting() != true &&
        (game.opening() || game.turn() == me()) && (link == null || link!!.sync.guestSeats().isNotEmpty() || !link!!.host)

    // ------------------------------------------------------------------ playing
    private fun roll() {
        if (!canRoll()) return
        val l = link
        val before = game.record().size
        if (l != null) { l.sync.doMine("roll|${l.sync.seat()}", "roll"); synced(); return }
        game.roll(); afterChange(before)
    }

    private fun tapped(x: Float, z: Float) {
        if (stage != Stage.PLAY || game.phase() != Backgammon.Phase.MOVE || !myTurn()) return
        val p = bv.pointAt(x, z)
        if (bv.held >= 0 && p in bv.targets) {
            step(Backgammon.step(bv.held, p)); return
        }
        val from = game.stepsFrom(p)
        if (p > 0 && from.isNotEmpty()) {
            bv.held = p; bv.targets = from.map { Backgammon.to(it) }
            window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        } else {
            if (p > 0 && game.at[me()][p] > 0 && game.at[me()][25] > 0) Toast.makeText(this, say("Bring the one on the bar in first", "Primero entra la del centro"), Toast.LENGTH_SHORT).show()
            bv.held = -1; bv.targets = emptyList()
        }
        refresh()
    }

    private fun step(st: Int) {
        bv.held = -1; bv.targets = emptyList()
        val l = link
        val before = game.record().size
        if (l != null) { l.sync.doMine("step|${l.sync.seat()}|${Backgammon.from(st)}|${Backgammon.to(st)}", "step|${Backgammon.from(st)}|${Backgammon.to(st)}"); synced(); return }
        if (game.move(st)) afterChange(before)
    }

    /** read the new diary lines: a roll tumbles the dice, a step glides its checker */
    private fun afterChange(before: Int) {
        val rec = game.record()
        for (i in before until rec.size) {
            val line = rec[i]
            if (line.contains(" rolls ") || line.contains(" starts with ")) { bv.rolled(); botPlan = null; Sfx.card(Sfx.DEAL) }
            val m = Regex("^(White|Black) (bar|\\d+)/(off|\\d+)(\\*?)$").find(line)
            if (m != null) {
                val side = if (m.groupValues[1] == "White") 0 else 1
                val from = m.groupValues[2].let { if (it == "bar") 25 else it.toInt() }; val to = m.groupValues[3].let { if (it == "off") 0 else it.toInt() }
                bv.glide(side, from, to, m.groupValues[4] == "*"); Sfx.card(Sfx.CHIP)
            }
            if (line.endsWith("cannot move")) Toast.makeText(this, if (line.startsWith(Backgammon.NAMES[me()])) say("No move with that roll", "Sin jugada con esa tirada") else say("They can't move", "No puede mover"), Toast.LENGTH_SHORT).show()
        }
        if (game.phase() == Backgammon.Phase.DONE) ended()
        refresh()
    }

    /** alone: the house rolls, then plays its checkers one by one so you can follow them */
    private var botPlan: MutableList<Int>? = null
    private fun botStep() {
        if (link != null || stage != Stage.PLAY || game.phase() == Backgammon.Phase.DONE || bv.busy() || botBusy) return
        val houseTurn = game.turn() != me() || auto > 0
        if (game.phase() == Backgammon.Phase.ROLL && game.opening() && auto == 0) return     // you throw first
        if (!houseTurn && !game.opening()) return
        botBusy = true
        ui.postDelayed({
            botBusy = false
            if (isFinishing || bv.busy()) return@postDelayed
            val before = game.record().size
            if (game.phase() == Backgammon.Phase.ROLL) { if (game.turn() != me() || auto > 0) { game.roll(); afterChange(before) }; return@postDelayed }
            if (game.phase() != Backgammon.Phase.MOVE || (game.turn() == me() && auto == 0)) return@postDelayed
            val plan = botPlan?.takeIf { it.isNotEmpty() && game.steps().contains(it[0]) } ?: BackgammonBot.pick(game, level, rnd)?.toMutableList()
            if (plan.isNullOrEmpty()) return@postDelayed
            val st = plan.removeAt(0); botPlan = plan
            if (game.move(st)) afterChange(before)
        }, 520)
    }

    private fun ended() {
        diaryGame()
        val w = game.winner()
        val pts = game.worth()
        val kind = when (pts) { 3 -> say("backgammon", "backgammon"); 2 -> say("gammon", "gammon"); else -> "" }
        if (link == null) score[if (w == me()) 0 else 1] += pts
        bv.banner = if (w == me()) say("You win", "Ganas") + (if (kind.isNotEmpty()) " · $kind" else "") + " · +$pts" else say("They win", "Gana") + (if (kind.isNotEmpty()) " · $kind" else "")
        if (w == me()) Sfx.win(pts > 1)
        refresh()
    }

    private fun endOrNew() {
        val l = link
        if (game.phase() != Backgammon.Phase.DONE) {
            android.app.AlertDialog.Builder(this).setTitle(say("Give up this game?", "¿Abandonar esta partida?"))
                .setPositiveButton(say("Give up", "Abandonar")) { _, _ ->
                    val before = game.record().size
                    if (l != null) { l.sync.doMine("resign|${l.sync.seat()}", "resign"); synced() } else { game.resign(me()); afterChange(before) }
                }.setNegativeButton(say("Keep playing", "Seguir"), null).show()
            return
        }
        bv.banner = null
        val seed = System.nanoTime()
        if (l != null) { l.sync.doMine("new|$seed", "new|$seed"); synced(); return }
        game = Backgammon(seed); bv.game = game; recordAt = 0; botPlan = null; refresh()
    }

    private fun diaryGame() { diary(game.record().subList(recordAt.coerceAtMost(game.record().size), game.record().size)); recordAt = game.record().size }

    override fun refresh() {
        placePanel.visibility = if (stage == Stage.PLACE) View.VISIBLE else View.GONE
        playPanel.visibility = if (stage == Stage.PLAY) View.VISIBLE else View.GONE
        levelBtn.text = if (link != null) say("Friends", "Amigos") else Look.twoLine(say("The house", "La casa"), if (level == BackgammonBot.Level.SHARP) say("sharp", "fino") else say("relaxed", "tranquilo"))
        levelBtn.isEnabled = link == null
        endBtn.text = if (game.phase() == Backgammon.Phase.DONE) say("New game", "Otra partida") else say("Give up", "Abandonar")
        val ok = canRoll()
        rollBtn.isEnabled = ok; rollBtn.alpha = if (ok) 1f else .35f
        val l = link
        bv.me = me()
        bv.nearName = (if (me() == 0) "○ " else "● ") + Prefs.name(this)
        bv.farName = (if (me() == 0) "● " else "○ ") + when { l == null -> say("The house", "La casa"); l.host -> l.sync.guestSeats()[1] ?: say("Waiting…", "Esperando…"); else -> say("Host", "Anfitrión") }
        bv.score = if (l == null) "${score[0]} – ${score[1]}" else { val mySeat = l.sync.seat().coerceAtLeast(0); "${bs.score[mySeat]} – ${bs.score[1 - mySeat]}" }
        hint.text = when (stage) {
            Stage.WAIT -> say("Joining the table…", "Entrando a la mesa…")
            Stage.PLACE -> placeHint()
            Stage.PLAY -> when {
                game.phase() == Backgammon.Phase.DONE -> ""
                l != null && l.host && l.sync.guestSeats().isEmpty() -> say("Show your friend the code (👥)", "Muestra el código a tu amigo (👥)")
                game.opening() -> say("Roll to see who starts", "Tira para ver quién empieza")
                game.turn() != me() -> say("Their turn", "Su turno")
                game.phase() == Backgammon.Phase.ROLL -> say("Your turn: roll", "Tu turno: tira")
                bv.held >= 0 -> say("Touch where it goes", "Toca a dónde va")
                game.at[me()][25] > 0 -> say("Touch the bar to bring yours in", "Toca el centro para entrar")
                else -> say("Dice: ", "Dados: ") + game.diceLeft().joinToString(" · ") + say(" · touch a checker", " · toca una ficha")
            }
        }
        hint.visibility = if (hint.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        bv.invalidate()
    }

    // ------------------------------------------------------------------ with a friend
    private fun startLink(join: String?) {
        val name = Prefs.name(this)
        val l = if (join == null) TableLink.host(this, "backgammon", name) { out -> Sync.host(bs, out, "backgammon", "bg|${System.nanoTime()}") }
                else TableLink.guest(this, join, name) { out -> Sync.guest(bs, out, name, "0") }
        if (l == null) { Toast.makeText(this, say("That code is not a table", "Ese código no es una mesa"), Toast.LENGTH_LONG).show(); finish(); return }
        link = l
        l.onChange = { synced() }
        if (l.host) { game = bs.game!!; bv.game = game }
        friends = Friends(this, root, l, "Backgammon")
        l.start()
        diary(listOf("table link: ${if (l.host) "hosting" else "joining"} backgammon"))
        if (l.host) { friends?.show(); if (auto > 0) diary(listOf("TEST table code: ${l.qrText()}")) }
    }
    private var seenRecord = 0
    private fun synced() {
        val l = link ?: return
        if (l.sync.refused()) { Toast.makeText(this, say("That table is full", "Esa mesa está llena"), Toast.LENGTH_LONG).show(); finish(); return }
        val g = bs.game ?: return
        if (stage == Stage.WAIT && l.sync.joined()) stage = Stage.PLACE
        if (g !== game) { if (game.phase() == Backgammon.Phase.DONE) diaryGame(); game = g; bv.game = g; bv.banner = null; recordAt = 0; seenRecord = 0 }
        if (game.record().size > seenRecord) { val b = seenRecord; seenRecord = game.record().size; afterChange(b) }
        friends?.refresh(); refresh()
    }

    override fun onPause() { super.onPause(); diaryGame() }
    override fun onDestroy() { link?.close(); link = null; super.onDestroy() }

    private val autoTick = object : Runnable { override fun run() {
        if (isFinishing) return
        when (stage) {
            Stage.PLACE -> if (bv.arMode && !bv.arPinned) { tapAsked = false; ar?.tapAt(bv.width / 2f, bv.height * 0.62f) } else if (placeOk()) { stage = Stage.PLAY; refresh() }
            Stage.PLAY -> if (game.phase() == Backgammon.Phase.DONE) { diary(listOf("TEST game over: ${game.record().last()}")); auto = 0; return } else botStep()
            else -> {}
        }
        ui.postDelayed(this, 700)
    } }
}
