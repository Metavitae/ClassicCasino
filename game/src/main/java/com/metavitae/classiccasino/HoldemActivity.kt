package com.metavitae.classiccasino

import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.metavitae.classiccasino.engine.Holdem
import com.metavitae.classiccasino.engine.HoldemBot
import com.metavitae.classiccasino.engine.Poker

/**
 * Texas Hold'em: you and three phone players (careful, bold, bluffer), no dealer. Later, friends' phones take the
 * phone players' seats. Fun points only; your points show only on the card at the end of each hand (founder, Nov 16).
 * Test door for CC: am start -n com.metavitae.classiccasino/.HoldemActivity --ei auto 5   (plays 5 hands for you)
 */
class HoldemActivity : FeltActivity() {
    private enum class Stage { WAIT, PLACE, PLAY, RESULT }
    private var stage = Stage.PLACE

    private lateinit var game: Holdem
    private lateinit var hv: HoldemView
    private lateinit var placePanel: LinearLayout
    private lateinit var playPanel: LinearLayout
    private lateinit var raiseRow: LinearLayout
    private lateinit var minBtn: TextView
    private lateinit var potBtn: TextView
    private lateinit var allBtn: TextView
    private lateinit var foldBtn: TextView
    private lateinit var callBtn: TextView
    private var resultCard: View? = null
    private var recordAt = 0
    private var startPoints = 0
    private var botPending = false
    /** several phones (founder, Nov 23): null = alone with the house's three players */
    private var link: TableLink? = null
    private val hs = com.metavitae.classiccasino.engine.HoldemSync()
    private var friends: Friends? = null
    /** the house's players think with their own dice when friends play, so every phone keeps the same deck */
    private val botRng = java.util.Random()
    private val me get() = link?.sync?.seat()?.coerceAtLeast(0) ?: 0
    private fun hasGame() = ::game.isInitialized
    private val names = listOf("Vera", "Rafa", "Nico", "Lola", "Teo", "Iris", "Bruno", "Sofía", "Max", "Inés")
    private var nextName = 3

    override val felt: FeltView get() = hv
    /** The cards and chips in real 3D (founder, Nov 23). `--ez flat true` shows the old flat table, to compare. */
    private val cards3d by lazy { if (intent.getBooleanExtra("flat", false)) null else com.metavitae.classiccasino.gl.Cards3D() }
    override val scene: com.metavitae.classiccasino.gl.Scene3D? get() = cards3d
    override val diaryName = "holdem.txt"
    override fun placingNow() = stage == Stage.PLACE
    override fun help() = Tutorial.show(this, root, Tutorial.HOLDEM) {}

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val join = intent.getStringExtra("join"); val hosting = intent.getBooleanExtra("host", false)
        hv = HoldemView(this).apply { cards3d = this@HoldemActivity.cards3d; labels = { i -> label(i) } }
        if (join == null && !hosting) {
            game = Holdem(System.nanoTime())
            game.sit(say("You", "Tú"), true, HoldemBot.CAREFUL, Prefs.points(this))
            game.sit(names[0], false, HoldemBot.CAREFUL, Holdem.START)
            game.sit(names[1], false, HoldemBot.BOLD, Holdem.START)
            game.sit(names[2], false, HoldemBot.BLUFFER, Holdem.START)
            hv.game = game
        }
        buildFelt()
        if (join != null || hosting) startLink(join)
        hv.onPlaced = { refresh() }
        hv.onIdle = { onCardsShown() }
        buildPanels()
        setContentView(root)

        decideAr(0, intent.getBooleanExtra("lite", false))
        go(if (hasGame()) Stage.PLACE else Stage.WAIT)
        if (!Prefs.flag(this, "tut_holdem")) { Prefs.set(this, "tut_holdem", true); Tutorial.show(this, root, Tutorial.HOLDEM) {} }
        intent.getIntExtra("auto", 0).let { if (it > 0) { autoLeft = it; ui.postDelayed(autoTick, 1500) } }
    }

    private fun style(s: Int) = when (s) { HoldemBot.CAREFUL -> say("careful", "cuidadosa"); HoldemBot.BOLD -> say("bold", "atrevido"); else -> say("bluffer", "farolero") }
    private fun label(i: Int): String { val p = game.seats[i]; return if (p.guest) p.name else p.name + " · " + style(p.style) }

    // ------------------------------------------------------------------ screen parts
    private fun buildPanels() {
        val bottom = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14f), 0, dp(14f), dp(18f)) }
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        placePanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        placePanel.addView(Look.row(this, 10f,
            Look.button(this, say("Move", "Mover"), Look.Kind.TEAL) { moveTable() },
            Look.button(this, say("Place table", "Poner la mesa"), Look.Kind.GOLD) { placed() }
        ).apply { (getChildAt(1).layoutParams as LinearLayout.LayoutParams).weight = 2f })
        bottom.addView(placePanel)

        // play: raises (rarer) smaller on top, the two everyday moves in thumb reach
        playPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        minBtn = Look.button(this, "", Look.Kind.GLASS, 13f) { raise(game.minRaiseTo()) }
        potBtn = Look.button(this, "", Look.Kind.GLASS, 13f) { raise(potRaise()) }
        allBtn = Look.button(this, Look.twoLine(say("All in", "Todo"), say("Todo", "All in")), Look.Kind.GLASS, 13f) { move(Holdem.Move.ALLIN, 0) }
        raiseRow = Look.row(this, 8f, minBtn, potBtn, allBtn)
        playPanel.addView(raiseRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) })
        foldBtn = Look.button(this, Look.twoLine(say("Fold", "Me retiro"), say("Me retiro", "Fold")), Look.Kind.TEAL, 17f) { move(Holdem.Move.FOLD, 0) }
        callBtn = Look.button(this, "", Look.Kind.GOLD, 17f) { if (link?.host == true && !hs.dealt()) { dealFirst(); return@button }; move(if (game.allowed().contains(Holdem.Move.CHECK)) Holdem.Move.CHECK else if (game.allowed().contains(Holdem.Move.CALL)) Holdem.Move.CALL else Holdem.Move.ALLIN, 0) }
        playPanel.addView(Look.row(this, 10f, foldBtn, callBtn).apply {
            listOf(foldBtn, callBtn).forEach { it.minHeight = dp(64f) }
            (getChildAt(1).layoutParams as LinearLayout.LayoutParams).weight = 1.6f
        })
        bottom.addView(playPanel)
    }

    /** A pot-sized raise: call, then raise by the whole pot. */
    private fun potRaise(): Int {
        val call = game.toCall(me)
        val to = game.currentBet() + ((game.pot() + call) / Holdem.STEP) * Holdem.STEP
        return maxOf(to, game.minRaiseTo())
    }

    // ------------------------------------------------------------------ flow
    private fun go(s: Stage) { stage = s; refresh() }

    private fun placed() {
        if (!placeOk()) return
        startPoints = game.seats[me].stack
        if (link != null) { go(Stage.PLAY); hv.invalidate(); return }
        newHand()
    }

    private fun newHand() {
        resultCard?.let { root.removeView(it) }; resultCard = null
        val l = link
        if (l != null) {
            if (game.seats[me].stack < Holdem.BIG) { l.sync.doMine("refill|$me", "refill"); Prefs.setPoints(this, Holdem.START) }
            startPoints = maxOf(game.seats[me].stack, if (game.seats[me].stack < Holdem.BIG) Holdem.START else 0)
            l.sync.doMine("hand", "hand"); go(Stage.PLAY); synced(); return
        }
        // a phone player out of points leaves; someone new sits down with 1,000
        for (i in 1 until game.seats.size) {
            val p = game.seats[i]
            if (p.stack < Holdem.BIG) {
                val nn = names[nextName++ % names.size]
                diary(listOf("${p.name} is out of points and leaves; $nn sits down"))
                swapIn(i, nn)
            }
        }
        if (game.seats[0].stack < Holdem.BIG) {
            game.seats[0].stack = 1000; Prefs.setPoints(this, 1000)
            android.widget.Toast.makeText(this, say("Fresh 1,000 points", "1,000 puntos nuevos"), android.widget.Toast.LENGTH_SHORT).show()
        }
        startPoints = game.seats[0].stack
        if (!game.startHand()) return
        Sfx.card(Sfx.SHUFFLE)
        go(Stage.PLAY); hv.invalidate()
    }

    /** Puts a new phone player in seat i, same style, 1,000 points. */
    private fun swapIn(i: Int, name: String) {
        val old = game.seats[i]
        val p = game.sit(name, false, old.style, Holdem.START)
        game.seats.removeAt(game.seats.size - 1)
        game.seats[i] = p
    }

    private fun move(m: Holdem.Move, raiseTo: Int) {
        if (stage != Stage.PLAY || hv.busy() || game.toAct() != me) return
        val l = link
        if (l != null) { if (m in game.allowed() && l.sync.doMine("act|$me|$m|$raiseTo", "act|$m|$raiseTo")) { played(m); synced() }; return }
        if (!game.act(m, raiseTo)) return
        played(m)
        refresh(); hv.invalidate()
        afterMove()
    }
    private fun raise(to: Int) { if (to >= game.maxRaiseTo(me)) move(Holdem.Move.ALLIN, 0) else move(Holdem.Move.RAISE, to) }

    private fun played(m: Holdem.Move) = when (m) {
        Holdem.Move.FOLD -> Sfx.card(Sfx.FOLD)
        Holdem.Move.CHECK -> Sfx.card(Sfx.CHECK)
        else -> Sfx.card(Sfx.CHIP)
    }

    /** After any move: the hand ended, or a phone player thinks and plays, or it is the guest's turn. */
    private fun afterMove() {
        if (game.street() == Holdem.Street.DONE) { if (!hv.busy()) ui.postDelayed({ showResult() }, 500); return }
        val houseToAct = if (link == null) game.toAct() != 0 else link!!.host && hs.isHouse(game.toAct())
        if (houseToAct && !botPending && !hv.busy()) {
            botPending = true
            ui.postDelayed({ botMove() }, 650L + (game.rng().nextInt(450)).toLong())
        }
    }

    private fun botMove() {
        botPending = false
        if (stage != Stage.PLAY || isFinishing || game.street() == Holdem.Street.DONE || game.toAct() == me) { refresh(); return }
        if (hv.busy()) { afterMove(); return }
        val l = link
        if (l != null) {
            val t = game.toAct(); if (!l.host || !hs.isHouse(t)) return
            val c = HoldemBot.pick(game, 220, botRng)
            if (!l.sync.hostDo("act|$t|${c.move}|${c.raiseTo}")) l.sync.hostDo("act|$t|${if (game.allowed().contains(Holdem.Move.CHECK)) "CHECK" else "FOLD"}|0")
            played(c.move); synced(); return
        }
        val ch = HoldemBot.pick(game)
        if (!game.act(ch.move, ch.raiseTo)) game.act(if (game.allowed().contains(Holdem.Move.CHECK)) Holdem.Move.CHECK else Holdem.Move.FOLD, 0)
        played(ch.move)
        refresh(); hv.invalidate()
        afterMove()
    }

    /** All the cards of the last move are on the table now. */
    private fun onCardsShown() {
        if (stage != Stage.PLAY) return
        refresh()
        afterMove()
    }

    override fun refresh() {
        placePanel.visibility = if (stage == Stage.PLACE) View.VISIBLE else View.GONE
        playPanel.visibility = when (stage) { Stage.PLAY -> View.VISIBLE; Stage.RESULT -> View.INVISIBLE; else -> View.GONE }
        if (stage == Stage.WAIT || !hasGame()) { hint.text = say("Joining the table…", "Entrando a la mesa…"); hint.visibility = View.VISIBLE; return }
        if (stage == Stage.PLAY && link != null && game.hand() == 0) {
            playPanel.visibility = View.VISIBLE; raiseRow.visibility = View.INVISIBLE; foldBtn.visibility = View.INVISIBLE
            val l = link!!
            callBtn.text = if (l.host) Look.twoLine(say("Deal", "Repartir"), say("${l.sync.guestSeats().size} friend(s) · the house fills the rest", "${l.sync.guestSeats().size} amigo(s) · la casa llena el resto")) else say("Waiting for the host to deal", "Esperando a que reparta el anfitrión")
            callBtn.isEnabled = l.host; callBtn.alpha = if (l.host) 1f else .5f
            hint.text = if (l.host) say("Friends scan your code (👥), then deal", "Tus amigos escanean tu código (👥) y luego repartes") else say("You're at the table", "Estás en la mesa")
            hint.visibility = View.VISIBLE; return
        }
        raiseRow.visibility = View.VISIBLE; foldBtn.visibility = View.VISIBLE
        when (stage) {
            Stage.WAIT -> {}
            Stage.PLACE -> hint.text = placeHint()
            Stage.PLAY -> {
                val mine = game.toAct() == me && !hv.busy() && link?.sync?.waiting() != true
                val ok = if (mine) game.allowed() else emptyList()
                hint.text = when {
                    game.street() == Holdem.Street.DONE -> ""
                    mine -> streetName()
                    game.toAct() >= 0 && game.toAct() != me -> say("${game.seats[game.toAct()].name} is thinking…", "${game.seats[game.toAct()].name} está pensando…")
                    else -> streetName()
                }
                val call = game.toCall(me)
                callBtn.text = when {
                    Holdem.Move.CHECK in ok || (!mine && call <= 0) -> Look.twoLine(say("Check", "Paso"), say("Paso", "Check"))
                    Holdem.Move.CALL in ok || !mine -> Look.twoLine(say("Call $call", "Igualo $call"), say("Igualo", "Call"))
                    else -> Look.twoLine(say("All in", "Todo"), say("Call · all in", "Igualo con todo"))
                }
                val canRaise = Holdem.Move.RAISE in ok
                minBtn.text = Look.twoLine(say("Raise to ${game.minRaiseTo()}", "Subo a ${game.minRaiseTo()}"), say("smallest", "lo mínimo"))
                val pr = potRaise()
                potBtn.text = Look.twoLine(say("Raise to $pr", "Subo a $pr"), say("the pot", "el bote"))
                fun set(v: TextView, on: Boolean) { v.isEnabled = on; v.alpha = if (on) 1f else 0.35f }
                set(minBtn, canRaise); set(potBtn, canRaise && pr < game.maxRaiseTo(me)); set(allBtn, Holdem.Move.ALLIN in ok)
                set(foldBtn, Holdem.Move.FOLD in ok); set(callBtn, mine && (Holdem.Move.CHECK in ok || Holdem.Move.CALL in ok || Holdem.Move.ALLIN in ok))
            }
            Stage.RESULT -> hint.text = ""
        }
        hint.visibility = if (hint.text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    // ------------------------------------------------------------------ several phones
    private fun startLink(join: String?) {
        val name = Prefs.name(this)
        val l = if (join == null) TableLink.host(this, "holdem", name) { out -> com.metavitae.classiccasino.engine.Sync.host(hs, out, "holdem", "holdem|${System.nanoTime()}", "sit|${com.metavitae.classiccasino.engine.Sync.clean(name, 14).ifEmpty { "Host" }}|${Prefs.points(this).coerceAtLeast(Holdem.BIG)}|0") }
                else TableLink.guest(this, join, name) { out -> com.metavitae.classiccasino.engine.Sync.guest(hs, out, name, Prefs.points(this).toString()) }
        if (l == null) { android.widget.Toast.makeText(this, say("That code is not a table", "Ese código no es una mesa"), android.widget.Toast.LENGTH_LONG).show(); finish(); return }
        link = l
        l.onChange = { synced() }
        if (l.host) { game = hs.game!!; hv.game = game }
        friends = Friends(this, root, l, "Hold'em")
        l.start()
        diary(listOf("table link: ${if (l.host) "hosting" else "joining"} hold'em"))
        if (l.host) { friends?.show(); if (intent.getIntExtra("auto", 0) > 0) diary(listOf("TEST table code: ${l.qrText()}")) }
        ui.postDelayed(watch, 1000)
    }
    /** host: the first deal fills the empty seats with the house's players */
    private fun dealFirst() {
        val l = link ?: return
        if (!l.host || hs.dealt()) return
        l.sync.hostDo("bots"); startPoints = game.seats[me].stack
        if (l.sync.hostDo("hand")) Sfx.card(Sfx.SHUFFLE)
        synced()
    }
    private var handSeen = 0
    private fun synced() {
        val l = link ?: return
        if (l.sync.refused()) { android.widget.Toast.makeText(this, say("That table is full or already dealing", "Esa mesa está llena o ya reparte"), android.widget.Toast.LENGTH_LONG).show(); finish(); return }
        if (!hasGame()) {
            val g = hs.game ?: return
            if (!l.sync.joined()) return
            game = g; hv.game = g; hv.me = me; recordAt = 0
            go(Stage.PLACE); return
        }
        hv.me = me
        if (game.hand() != handSeen) {
            handSeen = game.hand()
            if (stage == Stage.RESULT) { resultCard?.let { root.removeView(it) }; resultCard = null; go(Stage.PLAY) }
            startPoints = game.seats[me].stack + game.seats[me].total
        }
        friends?.refresh(); refresh(); hv.invalidate()
        afterMove()
    }
    /** the host folds (or checks) for a friend whose phone went quiet, so the table never waits forever */
    private val watch = object : Runnable { override fun run() {
        val l = link ?: return
        if (isFinishing) return
        if (l.host && hasGame() && game.street() != Holdem.Street.DONE && game.hand() > 0) {
            val t = game.toAct()
            if (t >= 0 && t != me && !hs.isHouse(t) && l.sync.seatSilentMs(t, SystemClock.elapsedRealtime()) > 20_000 && !hv.busy()) {
                l.sync.hostDo("act|$t|${if (game.allowed().contains(Holdem.Move.CHECK)) "CHECK" else "FOLD"}|0"); diary(listOf("table link: seat $t quiet, the host moved for them")); synced()
            }
        }
        ui.postDelayed(this, 1000)
    } }
    override fun onDestroy() { link?.close(); link = null; super.onDestroy() }

    private fun streetName() = when (game.street()) {
        Holdem.Street.PREFLOP -> say("Your two cards", "Tus dos cartas")
        Holdem.Street.FLOP -> say("The flop: three shared cards", "El flop: tres cartas para todos")
        Holdem.Street.TURN -> say("The turn: a fourth card", "El turn: una cuarta carta")
        Holdem.Street.RIVER -> say("The river: the last card", "El river: la última carta")
        else -> ""
    }

    private fun showResult() {
        if (stage != Stage.PLAY) return
        if (hv.busy()) { ui.postDelayed({ showResult() }, 300); return }
        stage = Stage.RESULT; refresh()
        val me = game.seats[this.me]
        val net = me.stack - startPoints
        Prefs.setPoints(this, me.stack)
        diary(game.record().subList(recordAt, game.record().size)); recordAt = game.record().size
        val es = Prefs.spanish(this)
        val winners = game.seats.filter { it.won > 0 }
        val title = when {
            winners.size > 1 && me.won > 0 -> say("Split pot", "Bote dividido")
            me.won > 0 -> say("You win", "Ganaste")
            me.folded -> say("You folded", "Te retiraste")
            winners.isNotEmpty() -> say("${winners[0].name} wins", "Gana ${winners[0].name}")
            else -> ""
        }
        val detail = when {
            !game.wentToShowdown() -> if (me.won > 0) say("Everyone else folded", "Todos los demás se retiraron") else say("Nobody had to show", "Nadie tuvo que enseñar")
            winners.isNotEmpty() -> Poker.name(winners.maxOf { it.score }, es)
            else -> ""
        }
        val dim = FrameLayout(this).apply { setBackgroundColor(0x40000000); isClickable = true }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            background = Look.glass(this@HoldemActivity, 24f, Look.PANEL, 0x8CD9B46A.toInt())
            setPadding(dp(22f), dp(18f), dp(22f), dp(16f))
        }
        card.addView(Look.text(this, "HOLD'EM", 11f, true, Look.MUTED).apply { letterSpacing = 0.18f })
        card.addView(Look.text(this, title, 30f, false, if (me.won > 0) Look.GOLD else Color.WHITE).apply { typeface = Look.SERIF; setPadding(0, dp(4f), 0, dp(2f)); gravity = Gravity.CENTER })
        if (detail.isNotEmpty()) card.addView(Look.text(this, detail, 15f, false, Look.MUTED).apply { gravity = Gravity.CENTER })
        val sign = if (net > 0) "+" else if (net < 0) "−" else "±"
        card.addView(Look.text(this, "$sign${kotlin.math.abs(net)} ★   ·   ${fmt(me.stack)}", 17f, true, Look.GOLD).apply {
            background = Look.glass(this@HoldemActivity, 16f, 0x660B0E17); setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12f); bottomMargin = dp(16f) })
        val broke = me.stack < Holdem.BIG
        val next = if (broke) Look.button(this, say("Fresh 1,000 points", "1,000 puntos nuevos"), Look.Kind.GOLD) {
            if (link == null) { me.stack = 1000; Prefs.setPoints(this, 1000) }; newHand()
        } else Look.button(this, say("Next hand", "Otra mano"), Look.Kind.GOLD) { newHand() }
        card.addView(Look.row(this, 10f, Look.button(this, say("Leave", "Salir"), Look.Kind.TEAL) { finish() }, next)
            .apply { (getChildAt(1).layoutParams as LinearLayout.LayoutParams).weight = 2f }, LinearLayout.LayoutParams(-1, -2))
        // the card sits low, under the felt's middle, so the shown cards stay visible above it
        dim.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dp(16f), 0, dp(16f), dp(18f)) })
        root.addView(dim, FrameLayout.LayoutParams(-1, -1))
        resultCard = dim
        card.alpha = 0f; card.translationY = dp(16f).toFloat()
        card.animate().alpha(1f).translationY(0f).setDuration(if (android.animation.ValueAnimator.areAnimatorsEnabled()) 220 else 0)
            .setInterpolator(PathInterpolator(0.23f, 1f, 0.32f, 1f)).start()
        if (me.won > 0) { Sfx.win(net > 200); root.performHapticFeedback(if (android.os.Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS) }
        resultAt = SystemClock.uptimeMillis()
    }

    private fun fmt(n: Int) = String.format(java.util.Locale.US, "%,d", n)

    override fun onPause() {
        super.onPause()
        if (!hasGame()) return
        // leaving in the middle of a hand gives back what you put in (fun points, nobody should lose them to a closed app)
        val me = game.seats[this.me]
        val held = if (game.street() != Holdem.Street.DONE && me.inHand()) me.total else 0
        Prefs.setPoints(this, me.stack + held)
        diary(game.record().subList(recordAt, game.record().size)); recordAt = game.record().size
    }

    // ------------------------------------------------------------------ test door: plays for you (careful style)
    private var autoLeft = 0
    private var resultAt = 0L
    private val autoTick = object : Runnable {
        override fun run() {
            if (autoLeft <= 0 || isFinishing) return
            when (stage) {
                Stage.PLACE -> if (hv.arMode && !hv.arPinned) { tapAsked = false; ar?.tapAt(hv.width / 2f, hv.height * 0.62f) } else placed()
                Stage.WAIT -> {}
                Stage.PLAY -> if (link?.host == true && game.hand() == 0) dealFirst()
                else if (!hv.busy() && game.toAct() == me && game.street() != Holdem.Street.DONE) {
                    val ch = if (link != null) HoldemBot.pick(game, 120, botRng) else HoldemBot.pick(game)
                    if (ch.move == Holdem.Move.RAISE) raise(ch.raiseTo) else move(ch.move, 0)
                }
                Stage.RESULT -> if (SystemClock.uptimeMillis() - resultAt > 1800) {
                    autoLeft--
                    if (autoLeft > 0 && link?.host != false) { if (link == null && game.seats[0].stack < Holdem.BIG) { game.seats[0].stack = 1000 }; newHand() }
                }
            }
            ui.postDelayed(this, 700)
        }
    }
}
