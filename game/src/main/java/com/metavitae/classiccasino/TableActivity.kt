package com.metavitae.classiccasino

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import com.metavitae.classiccasino.engine.Rules
import com.metavitae.classiccasino.engine.Strategy
import com.metavitae.classiccasino.engine.Table

/**
 * Blackjack, solo against the house. Place the table, bet, play, see the result.
 * Points show only at the end of each hand (founder, Nov 16); while betting you see what you have, so you can bet.
 * Test door for CC: am start -n com.metavitae.classiccasino/.TableActivity --ei auto 5   (plays 5 hands by the book)
 */
class TableActivity : FeltActivity() {
    companion object { const val QUIET_MS = 20_000L }
    private enum class Stage { WAIT, PLACE, BET, PLAY, RESULT }
    private var stage = Stage.PLACE

    private val rules = Rules()
    private lateinit var table: Table
    /** several phones at this table (founder, Nov 23): null = solo */
    private var link: TableLink? = null
    private val bj = com.metavitae.classiccasino.engine.BlackjackSync(rules)
    private var friends: Friends? = null
    /** this phone's seat */
    private val me get() = link?.sync?.seat()?.coerceAtLeast(0) ?: 0
    private lateinit var tv: TableView
    private lateinit var placePanel: LinearLayout
    private lateinit var betPanel: LinearLayout
    private lateinit var playPanel: LinearLayout
    private lateinit var betLine: TextView
    private lateinit var haveLine: TextView
    private lateinit var refill: TextView
    private lateinit var dealBtn: TextView
    private lateinit var hitBtn: TextView
    private lateinit var standBtn: TextView
    private lateinit var doubleBtn: TextView
    private lateinit var splitBtn: TextView
    private var resultCard: View? = null
    private var recordAt = 0

    override val felt: FeltView get() = tv
    /** The cards and chips in real 3D (founder, Nov 23). `--ez flat true` shows the old flat table, to compare. */
    private val cards3d by lazy { if (intent.getBooleanExtra("flat", false)) null else com.metavitae.classiccasino.gl.Cards3D() }
    override val scene: com.metavitae.classiccasino.gl.Scene3D? get() = cards3d
    override val diaryName = "blackjack.txt"
    override fun placingNow() = stage == Stage.PLACE
    override fun help() = Tutorial.show(this, root) {}

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val join = intent.getStringExtra("join")
        val hosting = intent.getBooleanExtra("host", false)
        tv = TableView(this).apply { cards3d = this@TableActivity.cards3d }
        if (join == null && !hosting) {
            table = Table(rules, System.nanoTime(), "guest")
            table.seats[0].points = Prefs.points(this)
            table.bet(0, minOf(Prefs.lastBet(this), table.seats[0].points).let { (it / rules.betStep) * rules.betStep }.coerceAtLeast(0))
            recordAt = table.record().size
            tv.table = table
        }
        buildFelt()
        if (hosting || join != null) startLink(join)
        tv.onPlaced = { refresh() }
        tv.onIdle = { onCardsShown() }

        buildPanels()
        setContentView(root)

        decideAr(0, intent.getBooleanExtra("lite", false))
        go(if (::table.isInitialized) Stage.PLACE else Stage.WAIT)
        intent.getIntExtra("auto", 0).let { if (it > 0) { autoLeft = it; ui.postDelayed(autoTick, 1500) } }
    }

    // ------------------------------------------------------------------ screen parts
    private fun buildPanels() {
        val bottom = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14f), 0, dp(14f), dp(18f)) }
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        // place
        placePanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        placePanel.addView(Look.row(this, 10f,
            Look.button(this, say("Move", "Mover"), Look.Kind.TEAL) { moveTable() },
            Look.button(this, say("Place table", "Poner la mesa"), Look.Kind.GOLD) { placed() }
        ).apply { (getChildAt(1).layoutParams as LinearLayout.LayoutParams).weight = 2f })
        bottom.addView(placePanel)

        // bet
        betPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = Look.glass(this@TableActivity, 20f, 0xC0141824.toInt())
            setPadding(dp(12f), dp(10f), dp(12f), dp(12f))
        }
        val lines = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        betLine = Look.text(this, "", 17f, true, Look.GOLD)
        haveLine = Look.text(this, "", 13f, false, Look.MUTED).apply { gravity = Gravity.END }
        lines.addView(betLine, LinearLayout.LayoutParams(0, -2, 1f)); lines.addView(haveLine, LinearLayout.LayoutParams(-2, -2))
        betPanel.addView(lines)
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        for ((amt, col) in listOf(10 to 0xFF2D5FB0.toInt(), 50 to 0xFF8E2A3B.toInt(), 100 to 0xFF1E1E26.toInt(), 500 to 0xFF3A3A44.toInt())) {
            chips.addView(chipButton(amt, col), LinearLayout.LayoutParams(dp(60f), dp(60f)).apply { setMargins(dp(5f), dp(8f), dp(5f), dp(8f)) })
        }
        betPanel.addView(chips)
        refill = Look.button(this, say("Fresh 1,000 points", "1,000 puntos nuevos"), Look.Kind.TEAL) {
            val l = link
            if (l != null) { l.sync.doMine("refill|$me", "refill"); Prefs.setPoints(this, rules.startPoints); synced() }
            else { table.seats[0].points = rules.startPoints; Prefs.setPoints(this, rules.startPoints); table.bet(0, 50); refresh() }
        }
        betPanel.addView(refill, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8f) })
        dealBtn = Look.button(this, say("Deal", "Repartir"), Look.Kind.GOLD) { deal() }
        betPanel.addView(Look.row(this, 10f,
            Look.button(this, say("Clear", "Borrar"), Look.Kind.GLASS) { bet(0); refresh(); tv.invalidate() },
            dealBtn
        ).apply { (getChildAt(1).layoutParams as LinearLayout.LayoutParams).weight = 2f })
        bottom.addView(betPanel)

        // play: the two main moves in thumb reach, the rare ones smaller above them
        playPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        doubleBtn = Look.button(this, Look.twoLine(say("Double", "Doblar"), say("Doblar", "Double")), Look.Kind.GLASS, 14f) { act(Table.Action.DOUBLE) }
        splitBtn = Look.button(this, Look.twoLine(say("Split", "Separar"), say("Separar", "Split")), Look.Kind.GLASS, 14f) { act(Table.Action.SPLIT) }
        playPanel.addView(Look.row(this, 10f, doubleBtn, splitBtn), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) })
        standBtn = Look.button(this, Look.twoLine(say("Stand", "Me planto"), say("Me planto", "Stand")), Look.Kind.TEAL, 17f) { act(Table.Action.STAND) }
        hitBtn = Look.button(this, Look.twoLine(say("Hit", "Carta"), say("Carta", "Hit")), Look.Kind.GOLD, 17f) { act(Table.Action.HIT) }
        playPanel.addView(Look.row(this, 10f, standBtn, hitBtn).apply { listOf(standBtn, hitBtn).forEach { it.minHeight = dp(64f) } })
        bottom.addView(playPanel)
    }

    private fun chipButton(amount: Int, col: Int) = TextView(this).apply {
        text = "+$amount"; textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD
        background = android.graphics.drawable.LayerDrawable(arrayOf(
            android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(col) },
            android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(0); setStroke(dp(3f), Look.GOLD, dp(6f).toFloat(), dp(4f).toFloat()) }
        ))
        pressable()
        setOnClickListener {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); Sfx.card(Sfx.CHIP)
            val s = table.seats[me]
            val want = minOf(s.bet + amount, rules.maxBet, (s.points / rules.betStep) * rules.betStep)
            if (want < rules.minBet || !bet(want)) Toast.makeText(this@TableActivity, say("That bet is too big", "Esa apuesta es muy alta"), Toast.LENGTH_SHORT).show()
            refresh(); tv.invalidate()
        }
    }

    // ------------------------------------------------------------------ flow
    private fun go(s: Stage) { stage = s; refresh() }

    private fun placed() {
        if (!placeOk()) return
        go(if (link == null || table.phase() == Table.Phase.BETTING) Stage.BET else Stage.PLAY)
    }

    /** my bet: straight into the table alone, through the host with friends */
    private fun bet(amount: Int): Boolean {
        val l = link ?: return table.bet(0, amount)
        if (amount != 0 && (amount < rules.minBet || amount > table.seats[me].points)) return false
        l.sync.doMine("bet|$me|$amount", "bet|$amount"); synced(); return true
    }

    private fun deal() {
        if (table.seats[me].bet == 0) { Toast.makeText(this, say("Pick a bet first", "Primero elige tu apuesta"), Toast.LENGTH_SHORT).show(); return }
        Prefs.setLastBet(this, table.seats[me].bet)
        val l = link
        if (l != null) { l.sync.doMine("deal", "deal"); synced(); return }
        if (!table.deal()) return
        go(Stage.PLAY); tv.invalidate()
    }

    private fun act(a: Table.Action) {
        if (tv.busy()) return
        val l = link
        if (l != null) { if (table.currentSeatIndex() == me && a in table.allowed()) { l.sync.doMine("act|$me|$a", "act|$a"); synced() }; return }
        if (!table.act(a)) return
        refresh(); tv.invalidate()
    }

    // ------------------------------------------------------------------ several phones
    private fun startLink(join: String?) {
        val name = Prefs.name(this)
        val l = if (join == null) TableLink.host(this, "blackjack", name) { out ->
                com.metavitae.classiccasino.engine.Sync.host(bj, out, "blackjack",
                    com.metavitae.classiccasino.engine.BlackjackSync.tableEvent(System.nanoTime()), "sit|${com.metavitae.classiccasino.engine.Sync.clean(name, 14).ifEmpty { "Host" }}|${Prefs.points(this)}|0")
            }
            else TableLink.guest(this, join, name) { out -> com.metavitae.classiccasino.engine.Sync.guest(bj, out, name, Prefs.points(this).toString()) }
        if (l == null) { Toast.makeText(this, say("That code is not a table", "Ese código no es una mesa"), Toast.LENGTH_LONG).show(); finish(); return }
        link = l
        l.onChange = { synced() }
        l.onNote = { n -> linkNotes.add(n); if (linkNotes.size > 40) diaryLink() }
        tv.names = { i -> table.seats.getOrNull(i)?.name ?: "" }
        if (l.host) { table = bj.table!!; tv.table = table; recordAt = table.record().size }
        friends = Friends(this, root, l, "Blackjack")
        // (Home asked for "Nearby devices" before opening the table, so two Android questions never meet here)
        l.start(); diary(listOf("table link: ${if (l.host) "hosting" else "joining"} · ${l.linkWarnings().joinToString(" · ").ifEmpty { "ok" }}"))
        if (l.host) { friends?.show(); if (intent.getIntExtra("auto", 0) > 0) diary(listOf("TEST table code: ${l.qrText()}")) }
        ui.postDelayed(watch, 1000)
    }
    private val linkNotes = ArrayList<String>()
    private fun diaryLink() { if (linkNotes.isNotEmpty()) { diary(linkNotes.map { "link · $it" }); linkNotes.clear() } }

    /** something came over the link (or I did something through it): bring the screen up to the table */
    private fun synced() {
        val l = link ?: return
        if (l.sync.refused()) {
            diary(listOf("table link: refused (${l.sync.refusedWhy()})"))
            Toast.makeText(this, if (l.sync.refusedWhy() == "full") say("That table is full", "Esa mesa está llena") else say("Lost step with the table", "Se perdió el paso con la mesa"), Toast.LENGTH_LONG).show()
            finish(); return
        }
        if (!::table.isInitialized) {
            val t = bj.table ?: return
            if (!l.sync.joined()) return
            table = t; tv.table = t; tv.seat = me; recordAt = 0
            diary(listOf("table link: sat at seat $me"))
            go(Stage.PLACE); return
        }
        tv.seat = me
        when {
            stage == Stage.RESULT && table.phase() != Table.Phase.DONE -> { resultCard?.let { root.removeView(it) }; resultCard = null; go(if (table.phase() == Table.Phase.PLAYING) Stage.PLAY else Stage.BET) }
            stage == Stage.BET && table.phase() != Table.Phase.BETTING -> go(Stage.PLAY)
            stage == Stage.PLAY && table.phase() == Table.Phase.BETTING -> go(Stage.BET)
        }
        friends?.refresh()
        refresh(); tv.invalidate()
    }

    /** the host stands for a friend whose phone went quiet, and takes their bet off, so the table never waits forever */
    private val watch = object : Runnable { override fun run() {
        val l = link ?: return
        if (isFinishing) return
        if (l.host && ::table.isInitialized) {
            val now = SystemClock.elapsedRealtime()
            for (seat in l.sync.guestSeats().keys) {
                if (l.sync.seatSilentMs(seat, now) < QUIET_MS) continue
                if (table.phase() == Table.Phase.PLAYING && table.currentSeatIndex() == seat && !tv.busy()) { l.sync.hostDo("act|$seat|STAND"); diary(listOf("table link: seat $seat quiet, stood for them")); synced() }
                else if (table.phase() == Table.Phase.BETTING && table.seats[seat].bet > 0) { l.sync.hostDo("bet|$seat|0"); synced() }
            }
        } else if (!l.host && l.sync.joined() && l.sync.hostSilentMs(SystemClock.elapsedRealtime()) > QUIET_MS) {
            hint.text = say("Can't hear the host's phone…", "No se oye el teléfono del anfitrión…"); hint.visibility = View.VISIBLE
        }
        ui.postDelayed(this, 1000)
    } }

    /** All the cards of the last move are on the table now. */
    private fun onCardsShown() {
        if (stage == Stage.PLAY && table.phase() == Table.Phase.DONE) ui.postDelayed({ showResult() }, 350) else refresh()
    }

    override fun refresh() {
        placePanel.visibility = if (stage == Stage.PLACE) View.VISIBLE else View.GONE
        betPanel.visibility = if (stage == Stage.BET) View.VISIBLE else View.GONE
        playPanel.visibility = when (stage) { Stage.PLAY -> View.VISIBLE; Stage.RESULT -> View.INVISIBLE; else -> View.GONE }
        if (stage == Stage.WAIT || !::table.isInitialized) {
            hint.text = if (link?.host == false) say("Joining the table…", "Entrando a la mesa…") else ""
            hint.visibility = if (hint.text.isNullOrEmpty()) View.GONE else View.VISIBLE
            return
        }
        val s = table.seats[me]
        when (stage) {
            Stage.WAIT -> {}
            Stage.PLACE -> hint.text = placeHint()
            Stage.BET -> {
                hint.text = say("Pick your bet", "Elige tu apuesta")
                betLine.text = say("Your bet: ${s.bet}", "Tu apuesta: ${s.bet}")
                haveLine.text = say("You have ${fmt(s.points)}", "Tienes ${fmt(s.points)}")
                val broke = s.points < rules.minBet
                refill.visibility = if (broke) View.VISIBLE else View.GONE
                dealBtn.alpha = if (s.bet > 0) 1f else 0.45f
                if (link != null && table.phase() != Table.Phase.BETTING) hint.text = say("A hand is being played…", "Se está jugando una mano…")
            }
            Stage.PLAY -> {
                val busy = tv.busy()
                val mine = table.currentSeatIndex() == me
                val ok = if (busy || !mine || link?.sync?.waiting() == true) emptyList() else table.allowed()
                hint.text = if (s.hands.size > 1 && table.currentHand() != null) say("Hand ${s.hands.indexOf(table.currentHand()) + 1} of ${s.hands.size}", "Mano ${s.hands.indexOf(table.currentHand()) + 1} de ${s.hands.size}")
                            else if (!mine && table.currentSeatIndex() >= 0) say("${table.seats[table.currentSeatIndex()].name} is playing", "Juega ${table.seats[table.currentSeatIndex()].name}")
                            else say("Get close to 21", "Acércate a 21")
                fun set(v: TextView, a: Table.Action, keepRoom: Boolean) {
                    val on = a in ok
                    v.isEnabled = on; v.alpha = if (on) 1f else 0.35f
                    if (!keepRoom) v.visibility = if (a in ok || busy) View.VISIBLE else View.INVISIBLE
                }
                set(hitBtn, Table.Action.HIT, true); set(standBtn, Table.Action.STAND, true)
                set(doubleBtn, Table.Action.DOUBLE, false); set(splitBtn, Table.Action.SPLIT, false)
            }
            Stage.RESULT -> hint.text = ""
        }
        hint.visibility = if (hint.text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun showResult() {
        if (stage != Stage.PLAY) return
        stage = Stage.RESULT; refresh()
        val s = table.seats[me]
        val bet = s.hands.sumOf { it.bet }
        val back = s.hands.sumOf { maxOf(0, it.returned) }
        val net = back - bet
        val anyBj = s.hands.any { it.result == "BLACKJACK" }
        val allBust = s.hands.all { it.bust() }
        val title = when {
            anyBj && net > 0 -> "Blackjack!"
            net > 0 -> say("You win", "Ganaste")
            net == 0 -> say("Push", "Empate")
            s.hands.isEmpty() -> say("Round over", "Fin de la mano")
            allBust -> say("Over 21", "Te pasaste")
            else -> say("The house wins", "Gana la casa")
        }
        val house = table.house
        val detail = when {
            s.hands.isEmpty() -> say("You sat this one out", "No jugaste esta")
            s.hands.size > 1 -> say("${s.hands.size} hands", "${s.hands.size} manos")
            house.blackjack() && !anyBj -> say("The house had blackjack", "La casa tenía blackjack")
            allBust -> say("You had ${s.hands[0].total()}", "Tenías ${s.hands[0].total()}")
            house.bust() -> say("The house went over 21", "La casa se pasó de 21")
            else -> say("${s.hands[0].total()} against ${house.total()}", "${s.hands[0].total()} contra ${house.total()}")
        }
        Prefs.setPoints(this, s.points)
        diary(table.record().subList(recordAt, table.record().size)); recordAt = table.record().size

        val dim = FrameLayout(this).apply { setBackgroundColor(0x66000000); isClickable = true }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            background = Look.glass(this@TableActivity, 24f, Look.PANEL, 0x8CD9B46A.toInt())
            setPadding(dp(22f), dp(22f), dp(22f), dp(18f))
        }
        card.addView(Look.text(this, "BLACKJACK", 11f, true, Look.MUTED).apply { letterSpacing = 0.18f })
        card.addView(Look.text(this, title, 34f, false, if (net >= 0) Look.GOLD else Color.WHITE).apply { typeface = Look.SERIF; setPadding(0, dp(4f), 0, dp(2f)) })
        card.addView(Look.text(this, detail, 15f, false, Look.MUTED))
        val sign = if (net > 0) "+" else if (net < 0) "−" else "±"
        card.addView(Look.text(this, "$sign${kotlin.math.abs(net)} ★   ·   ${fmt(s.points)}", 17f, true, Look.GOLD).apply {
            background = Look.glass(this@TableActivity, 16f, 0x660B0E17); setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(14f); bottomMargin = dp(18f) })
        val next = Look.button(this, say("Next hand", "Otra mano"), Look.Kind.GOLD) { nextHand() }
        card.addView(Look.row(this, 10f, Look.button(this, say("Leave", "Salir"), Look.Kind.TEAL) { finish() }, next)
            .apply { (getChildAt(1).layoutParams as LinearLayout.LayoutParams).weight = 2f }, LinearLayout.LayoutParams(-1, -2))
        dim.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { setMargins(dp(22f), 0, dp(22f), 0) })
        root.addView(dim, FrameLayout.LayoutParams(-1, -1))
        resultCard = dim
        // entrance: from 95% and transparent, strong ease-out, 220 ms (no scale-from-zero)
        card.alpha = 0f; card.scaleX = 0.95f; card.scaleY = 0.95f
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(if (android.animation.ValueAnimator.areAnimatorsEnabled()) 220 else 0)
            .setInterpolator(PathInterpolator(0.23f, 1f, 0.32f, 1f)).start()
        if (net > 0) Sfx.win(anyBj)
        if (net > 0) root.performHapticFeedback(if (android.os.Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS)
        resultAt = SystemClock.uptimeMillis()
    }

    private fun nextHand() {
        resultCard?.let { root.removeView(it) }; resultCard = null
        val l = link
        if (l != null) { l.sync.doMine("next", "next"); go(Stage.BET); synced(); return }
        table.nextRound()
        go(Stage.BET); tv.invalidate()
    }

    private fun fmt(n: Int) = String.format(java.util.Locale.US, "%,d", n)

    override fun onPause() {
        super.onPause()
        if (!::table.isInitialized) return
        diaryLink()
        // leaving in the middle of a hand gives the bet back (fun points, nobody should lose them to a closed app)
        val s = table.seats[me]
        val held = if (table.phase() == Table.Phase.PLAYING) s.hands.sumOf { it.bet } else 0
        Prefs.setPoints(this, s.points + held)
        diary(table.record().subList(recordAt, table.record().size)); recordAt = table.record().size
    }

    override fun onDestroy() { link?.close(); link = null; super.onDestroy() }

    // ------------------------------------------------------------------ test door: plays by the book
    private var autoLeft = 0
    private var resultAt = 0L
    private val autoTick = object : Runnable {
        override fun run() {
            if (autoLeft <= 0 || isFinishing) return
            when (stage) {
                Stage.PLACE -> if (tv.arMode && !tv.arPinned) { tapAsked = false; ar?.tapAt(tv.width / 2f, tv.height * 0.62f) } else placed()
                Stage.WAIT -> {}
                Stage.BET -> if (table.phase() == Table.Phase.BETTING) {
                    if (table.seats[me].points < rules.minBet) refill.performClick()
                    else if (table.seats[me].bet == 0) bet(50)
                    else if (link == null || link?.host == true && table.seats.all { it.bet > 0 || link!!.sync.seatSilentMs(table.seats.indexOf(it), SystemClock.elapsedRealtime()) > QUIET_MS }) deal()
                }
                Stage.PLAY -> if (!tv.busy() && table.phase() == Table.Phase.PLAYING && table.currentSeatIndex() == me && link?.sync?.waiting() != true) act(Strategy.pick(table))
                // a friend's phone plays on until the test ends; the host (or solo) counts the hands
                Stage.RESULT -> if (link?.host != false && SystemClock.uptimeMillis() - resultAt > 1800) { autoLeft--; if (autoLeft > 0) nextHand() }
            }
            ui.postDelayed(this, 700)
        }
    }
}
