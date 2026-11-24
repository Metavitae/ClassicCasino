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
import android.widget.Toast
import com.metavitae.classiccasino.engine.Roulette

/**
 * European roulette (one zero), solo against the house first; the engine already seats several players for later.
 * Place the table, put chips on the board, Spin. The wheel turns on the real table; the board steps aside while the
 * ball runs. Fun points only; the points won or lost show only on the card at the end of each spin (founder, Nov 16).
 * Test door for CC: am start -n com.metavitae.classiccasino/.RouletteActivity --ei auto 5   (bets and spins 5 times)
 *   --ez flat true = the old flat wheel; --ez lite true = no Google AR (the 3D wheel at a fixed tilt)
 */
class RouletteActivity : FeltActivity() {
    private enum class Stage { WAIT, PLACE, BET, SPIN, RESULT }
    private var stage = Stage.PLACE

    private lateinit var game: Roulette
    private lateinit var rv: RouletteView
    private lateinit var board: RouletteBoard
    private lateinit var placePanel: LinearLayout
    private lateinit var betPanel: LinearLayout
    private lateinit var betLine: TextView
    private lateinit var haveLine: TextView
    private lateinit var spinBtn: TextView
    private val chipViews = ArrayList<TextView>()
    private var chip = 10
    private var resultCard: View? = null
    private var recordAt = 0
    private var lastBets: List<Pair<Roulette.Spot, Int>> = emptyList()
    private var number = -1

    override val felt: FeltView get() = rv
    /** The wheel in real 3D (founder, Nov 23). `--ez flat true` shows the old flat wheel, to compare. */
    private val wheel3d by lazy { if (intent.getBooleanExtra("flat", false)) null else com.metavitae.classiccasino.gl.Wheel3D() }
    override val scene: com.metavitae.classiccasino.gl.Scene3D? get() = wheel3d
    override val diaryName = "roulette.txt"
    override fun placingNow() = stage == Stage.PLACE
    override fun help() = Tutorial.show(this, root, Tutorial.ROULETTE) {}

    /** several phones (founder, Nov 23): everyone bets on their own phone, the host spins */
    private var link: TableLink? = null
    private val rs = com.metavitae.classiccasino.engine.RouletteSync()
    private var friends: Friends? = null
    private val meSeat get() = link?.sync?.seat()?.coerceAtLeast(0) ?: 0
    private fun hasGame() = ::game.isInitialized
    private var seenSpins = 0

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val join = intent.getStringExtra("join"); val hosting = intent.getBooleanExtra("host", false)
        chip = getSharedPreferences("casino", MODE_PRIVATE).getInt("rchip", 10)
        rv = RouletteView(this).apply { wheel3d = this@RouletteActivity.wheel3d }
        if (join == null && !hosting) {
            game = Roulette(System.nanoTime())
            game.sit(say("You", "Tú"), true, Prefs.points(this))
            rv.game = game
        }
        buildFelt()
        if (join != null || hosting) startLink(join)
        rv.onPlaced = { refresh() }
        rv.onIdle = { landed() }
        buildPanels()
        setContentView(root)

        decideAr(0, intent.getBooleanExtra("lite", false))
        go(if (hasGame()) Stage.PLACE else Stage.WAIT)
        if (!Prefs.flag(this, "tut_roulette")) { Prefs.set(this, "tut_roulette", true); Tutorial.show(this, root, Tutorial.ROULETTE) {} }
        intent.getIntExtra("auto", 0).let { if (it > 0) { autoLeft = it; ui.postDelayed(autoTick, 1500) } }
    }

    // ------------------------------------------------------------------ screen parts
    private fun buildPanels() {
        val bottom = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10f), 0, dp(10f), dp(16f)) }
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        placePanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4f), 0, dp(4f), 0) }
        placePanel.addView(Look.row(this, 10f,
            Look.button(this, say("Move", "Mover"), Look.Kind.TEAL) { moveTable() },
            Look.button(this, say("Place table", "Poner la mesa"), Look.Kind.GOLD) { placed() }
        ).apply { (getChildAt(1).layoutParams as LinearLayout.LayoutParams).weight = 2f })
        bottom.addView(placePanel)

        // the board: what you bet and have, the layout, the chip you put down, then Undo / Clear / Spin
        betPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = Look.glass(this@RouletteActivity, 20f, 0xC0141824.toInt())
            setPadding(dp(8f), dp(8f), dp(8f), dp(10f))
        }
        val lines = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4f), 0, dp(4f), dp(6f)) }
        betLine = Look.text(this, "", 16f, true, Look.GOLD)
        haveLine = Look.text(this, "", 13f, false, Look.MUTED).apply { gravity = Gravity.END }
        lines.addView(betLine, LinearLayout.LayoutParams(0, -2, 1f)); lines.addView(haveLine, LinearLayout.LayoutParams(-2, -2))
        betPanel.addView(lines)
        board = RouletteBoard(this).apply { game = this@RouletteActivity.game; onTap = { s -> bet(s) } }
        betPanel.addView(board, LinearLayout.LayoutParams(-1, -2))

        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        for ((amt, col) in listOf(10 to 0xFF2D5FB0.toInt(), 50 to 0xFF8E2A3B.toInt(), 100 to 0xFF1E1E26.toInt(), 500 to 0xFF3A3A44.toInt())) {
            val v = chipButton(amt, col)
            chipViews.add(v)
            chips.addView(v, LinearLayout.LayoutParams(dp(50f), dp(50f)).apply { marginEnd = dp(8f) })
        }
        chips.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        chips.addView(Look.button(this, say("Undo", "Deshacer"), Look.Kind.GLASS, 14f) { val l = link; if (l != null) { if (game.seats[meSeat].bets.isNotEmpty()) { l.sync.doMine("undo|$meSeat", "undo"); Sfx.card(Sfx.CHIP); synced() } } else if (game.undo(0)) { Sfx.card(Sfx.CHIP); changed() } }, LinearLayout.LayoutParams(-2, -2))
        betPanel.addView(chips, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10f); bottomMargin = dp(10f) })
        paintChips()

        spinBtn = Look.button(this, Look.twoLine(say("Spin", "Girar"), say("Girar", "Spin")), Look.Kind.GOLD, 17f) { spin() }
        betPanel.addView(Look.row(this, 10f,
            Look.button(this, say("Clear", "Borrar"), Look.Kind.TEAL) { val l = link; if (l != null) { if (game.seats[meSeat].bets.isNotEmpty()) { l.sync.doMine("clear|$meSeat", "clear"); Sfx.card(Sfx.COLLECT); synced() } } else if (game.clear(0) > 0) { Sfx.card(Sfx.COLLECT); changed() } },
            spinBtn
        ).apply { (getChildAt(1).layoutParams as LinearLayout.LayoutParams).weight = 2f })
        bottom.addView(betPanel)
    }

    /** The chip you put down with each tap on the board: tap one to pick it (gold ring). */
    private fun chipButton(amount: Int, col: Int) = TextView(this).apply {
        text = "$amount"; textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD
        tag = amount
        contentDescription = say("Chip $amount", "Ficha de $amount")
        background = chipFace(col, false)
        pressable()
        setOnClickListener {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            chip = amount; getSharedPreferences("casino", MODE_PRIVATE).edit().putInt("rchip", amount).apply()
            paintChips()
        }
    }
    private val chipCols = mapOf(10 to 0xFF2D5FB0.toInt(), 50 to 0xFF8E2A3B.toInt(), 100 to 0xFF1E1E26.toInt(), 500 to 0xFF3A3A44.toInt())
    private fun chipFace(col: Int, on: Boolean) = android.graphics.drawable.LayerDrawable(arrayOf(
        android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(col) },
        android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(0)
            if (on) setStroke(dp(4f), Look.GOLD) else setStroke(dp(2f), 0x99FFFFFF.toInt(), dp(5f).toFloat(), dp(4f).toFloat())
        }
    ))
    private fun paintChips() = chipViews.forEach { v ->
        val a = v.tag as Int
        v.background = chipFace(chipCols[a] ?: Color.DKGRAY, a == chip)
        v.scaleX = if (a == chip) 1.08f else 1f; v.scaleY = v.scaleX
        v.alpha = if (a == chip) 1f else 0.75f
    }

    // ------------------------------------------------------------------ flow
    private fun go(s: Stage) { stage = s; refresh() }

    private fun placed() {
        if (!placeOk()) return
        newSpin()
    }

    private fun newSpin() {
        resultCard?.let { root.removeView(it) }; resultCard = null
        val me = game.seats[meSeat]
        val l = link
        if (l != null) {
            if (me.points < Roulette.STEP && me.bets.isEmpty()) { l.sync.doMine("refill|$meSeat", "refill"); Prefs.setPoints(this, 1000) }
            board.lastNumber = number; rv.betShown = -1
            go(Stage.BET); showBoard(true); synced(); return
        }
        if (me.points < Roulette.STEP && me.bets.isEmpty()) {
            me.points = 1000; Prefs.setPoints(this, 1000)
            Toast.makeText(this, say("Fresh 1,000 points", "1,000 puntos nuevos"), Toast.LENGTH_SHORT).show()
        }
        // the same bets as last time go back on the board, if you still have the points for them
        if (me.bets.isEmpty() && lastBets.isNotEmpty() && lastBets.sumOf { it.second } <= me.points) {
            for ((s, a) in lastBets) game.place(0, s, a)
        }
        board.lastNumber = number
        rv.betShown = -1
        go(Stage.BET); showBoard(true)
    }

    private fun bet(s: Roulette.Spot) {
        if (stage != Stage.BET) return
        val me = game.seats[meSeat]
        val a = minOf(chip, (me.points / Roulette.STEP) * Roulette.STEP)
        val l = link
        if (l != null && a > 0) { l.sync.doMine("bet|$meSeat|${s.id}|$a", "bet|${s.id}|$a"); Sfx.card(Sfx.CHIP); hint.text = "${spotName(s)} · +$a"; hint.visibility = View.VISIBLE; synced(); return }
        if (a <= 0 || !game.place(0, s, a)) {
            Toast.makeText(this, say("No points left for that chip", "No te quedan puntos para esa ficha"), Toast.LENGTH_SHORT).show(); return
        }
        Sfx.card(Sfx.CHIP)
        hint.text = "${spotName(s)} · +$a"; hint.visibility = View.VISIBLE
        changed(false)
    }

    private fun changed(rehint: Boolean = true) { if (rehint) refresh() else refreshLines(); board.invalidate(); rv.invalidate() }

    private fun spin() {
        if (stage != Stage.BET) return
        val l = link
        if (l != null) {
            if (!l.host) { Toast.makeText(this, say("The host spins the wheel", "El anfitrión gira la ruleta"), Toast.LENGTH_SHORT).show(); return }
            if (game.seats.all { it.bets.isEmpty() }) { Toast.makeText(this, say("Nobody has a chip on the board yet", "Nadie tiene fichas en el tablero aún"), Toast.LENGTH_SHORT).show(); return }
            l.sync.hostDo("spin"); synced(); return
        }
        val me = game.seats[0]
        if (me.bets.isEmpty()) { Toast.makeText(this, say("Put a chip on the board first", "Primero pon una ficha en el tablero"), Toast.LENGTH_SHORT).show(); return }
        lastBets = me.bets.map { it.spot to it.amount }
        go(Stage.SPIN); showBoard(false)
        // the chips stay drawn on the felt while the ball runs, then the engine pays
        ui.postDelayed({
            if (isFinishing) return@postDelayed
            rv.betShown = me.onTable()
            number = game.spin()
            Prefs.setPoints(this, me.points)
            rv.spin(number, SystemClock.uptimeMillis())
            // if the screen stops drawing (phone off), the ball still settles
            ui.postDelayed({ if (stage == Stage.SPIN) rv.settle() }, 9000)
        }, if (android.animation.ValueAnimator.areAnimatorsEnabled()) 280 else 0)
    }

    /** The ball has settled. */
    private fun landed() {
        if (stage != Stage.SPIN) return
        ui.postDelayed({ showResult() }, 700)
    }

    private fun showBoard(on: Boolean) {
        val anim = android.animation.ValueAnimator.areAnimatorsEnabled()
        if (on) {
            betPanel.visibility = View.VISIBLE
            betPanel.translationY = if (anim) dp(40f).toFloat() else 0f; betPanel.alpha = if (anim) 0f else 1f
            betPanel.animate().translationY(0f).alpha(1f).setDuration(if (anim) 240 else 0).setInterpolator(PathInterpolator(0.23f, 1f, 0.32f, 1f)).withEndAction(null).start()
        } else {
            betPanel.animate().translationY(betPanel.height.toFloat()).alpha(0f).setDuration(if (anim) 220 else 0)
                .setInterpolator(PathInterpolator(0.77f, 0f, 0.175f, 1f)).withEndAction { betPanel.visibility = View.GONE }.start()
        }
    }

    override fun refresh() {
        if (!hasGame()) { hint.text = say("Joining the table…", "Entrando a la mesa…"); hint.visibility = View.VISIBLE; placePanel.visibility = View.GONE; return }
        placePanel.visibility = if (stage == Stage.PLACE) View.VISIBLE else View.GONE
        if (stage == Stage.PLACE) betPanel.visibility = View.GONE
        hint.text = when (stage) {
            Stage.WAIT -> say("Joining the table…", "Entrando a la mesa…")
            Stage.PLACE -> placeHint()
            Stage.BET -> if (link?.host == false) say("Bet on the board · the host spins", "Apuesta en el tablero · el anfitrión gira") else say("Tap the board to bet", "Toca el tablero para apostar")
            Stage.SPIN -> say("No more bets", "No va más")
            Stage.RESULT -> ""
        }
        hint.visibility = if (hint.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        refreshLines()
    }
    private fun refreshLines() {
        if (!hasGame()) return
        val me = game.seats[meSeat]
        betLine.text = say("Your bet: ${fmt(me.onTable())}", "Tu apuesta: ${fmt(me.onTable())}")
        haveLine.text = say("You have ${fmt(me.points)}", "Tienes ${fmt(me.points)}")
        spinBtn.alpha = if (link != null) (if (link!!.host && game.seats.any { it.bets.isNotEmpty() }) 1f else 0.45f) else if (me.bets.isEmpty()) 0.45f else 1f
    }

    // ------------------------------------------------------------------ names, as a player says them
    private fun colour(n: Int) = when { n == 0 -> say("green", "verde"); Roulette.red(n) -> say("red", "rojo"); else -> say("black", "negro") }
    private fun spotName(s: Roulette.Spot): String {
        val n = s.numbers
        return when (s.kind) {
            Roulette.Kind.STRAIGHT -> "${n[0]}"
            Roulette.Kind.SPLIT -> "${n[0]}-${n[1]}"
            Roulette.Kind.STREET -> say("Row ${n[0]}-${n[2]}", "Calle ${n[0]}-${n[2]}")
            Roulette.Kind.TRIO -> n.joinToString("-")
            Roulette.Kind.CORNER -> say("Corner ${n[0]}-${n[3]}", "Cuadro ${n[0]}-${n[3]}")
            Roulette.Kind.FIRST_FOUR -> "0-1-2-3"
            Roulette.Kind.LINE -> say("Line ${n[0]}-${n[5]}", "Línea ${n[0]}-${n[5]}")
            Roulette.Kind.COLUMN -> say("Column ${n[0]}", "Columna ${n[0]}")
            Roulette.Kind.DOZEN -> say(listOf("1st", "2nd", "3rd")[n[0] / 12] + " dozen", listOf("1.ª", "2.ª", "3.ª")[n[0] / 12] + " docena")
            Roulette.Kind.RED -> say("Red", "Rojo")
            Roulette.Kind.BLACK -> say("Black", "Negro")
            Roulette.Kind.ODD -> say("Odd", "Impar")
            Roulette.Kind.EVEN -> say("Even", "Par")
            Roulette.Kind.LOW -> "1-18"
            Roulette.Kind.HIGH -> "19-36"
        }
    }

    // ------------------------------------------------------------------ several phones
    private fun startLink(join: String?) {
        val name = Prefs.name(this)
        val l = if (join == null) TableLink.host(this, "roulette", name) { out -> com.metavitae.classiccasino.engine.Sync.host(rs, out, "roulette", "roulette|${System.nanoTime()}", "sit|${com.metavitae.classiccasino.engine.Sync.clean(name, 14).ifEmpty { "Host" }}|${Prefs.points(this)}|0") }
                else TableLink.guest(this, join, name) { out -> com.metavitae.classiccasino.engine.Sync.guest(rs, out, name, Prefs.points(this).toString()) }
        if (l == null) { Toast.makeText(this, say("That code is not a table", "Ese código no es una mesa"), Toast.LENGTH_LONG).show(); finish(); return }
        link = l
        l.onChange = { synced() }
        if (l.host) { game = rs.game!!; rv.game = game }
        friends = Friends(this, root, l, say("Roulette", "Ruleta"))
        l.start()
        diary(listOf("table link: ${if (l.host) "hosting" else "joining"} roulette"))
        if (l.host) { friends?.show(); if (intent.getIntExtra("auto", 0) > 0) diary(listOf("TEST table code: ${l.qrText()}")) }
    }
    /** something came over the link: a new spin starts the wheel on every phone */
    private fun synced() {
        val l = link ?: return
        if (l.sync.refused()) { Toast.makeText(this, say("That table is full", "Esa mesa está llena"), Toast.LENGTH_LONG).show(); finish(); return }
        if (!hasGame()) {
            val g = rs.game ?: return
            if (!l.sync.joined()) return
            game = g; rv.game = g; rv.seat = meSeat; board.seat = meSeat; seenSpins = g.spins(); recordAt = 0
            go(Stage.PLACE); return
        }
        rv.seat = meSeat; board.seat = meSeat
        val me = game.seats[meSeat]
        if (game.spins() > seenSpins) {
            seenSpins = game.spins()
            number = game.results().last()
            if (stage == Stage.PLACE) { refresh(); return }
            resultCard?.let { root.removeView(it) }; resultCard = null
            go(Stage.SPIN); showBoard(false)
            rv.betShown = me.lastStaked
            Prefs.setPoints(this, me.points)
            rv.spin(number, SystemClock.uptimeMillis())
            ui.postDelayed({ if (stage == Stage.SPIN) rv.settle() }, 9000)
            return
        }
        if (me.bets.isNotEmpty()) lastBets = me.bets.map { it.spot to it.amount }
        friends?.refresh(); changed()
    }
    override fun onDestroy() { link?.close(); link = null; super.onDestroy() }

    private fun showResult() {
        if (stage != Stage.SPIN) return
        stage = Stage.RESULT; refresh()
        val me = game.seats[meSeat]
        val net = me.lastBack - me.lastStaked
        Prefs.setPoints(this, me.points)
        diary(game.record().subList(recordAt, game.record().size)); recordAt = game.record().size
        val won = lastBets.filter { it.first.covers(number) }.map { spotName(it.first) }.distinct()

        val dim = FrameLayout(this).apply { setBackgroundColor(0x40000000); isClickable = true }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            background = Look.glass(this@RouletteActivity, 24f, Look.PANEL, 0x8CD9B46A.toInt())
            setPadding(dp(22f), dp(18f), dp(22f), dp(16f))
        }
        card.addView(Look.text(this, say("ROULETTE", "RULETA"), 11f, true, Look.MUTED).apply { letterSpacing = 0.18f })
        val numCol = if (number == 0) 0xFF5FD08A.toInt() else if (Roulette.red(number)) 0xFFE9707F.toInt() else Color.WHITE
        card.addView(Look.text(this, "$number  ${colour(number)}", 30f, false, numCol).apply { typeface = Look.SERIF; setPadding(0, dp(4f), 0, dp(2f)); gravity = Gravity.CENTER })
        val detail = when {
            won.isEmpty() -> say("No luck this spin", "Esta vez no hubo suerte")
            else -> say("Won: ", "Ganó: ") + won.take(3).joinToString(", ") + if (won.size > 3) "…" else ""
        }
        card.addView(Look.text(this, detail, 15f, false, if (won.isEmpty()) Look.MUTED else Look.GOLD).apply { gravity = Gravity.CENTER })
        val sign = if (net > 0) "+" else if (net < 0) "−" else "±"
        card.addView(Look.text(this, "$sign${kotlin.math.abs(net)} ★   ·   ${fmt(me.points)}", 17f, true, Look.GOLD).apply {
            background = Look.glass(this@RouletteActivity, 16f, 0x660B0E17); setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12f); bottomMargin = dp(16f) })
        val broke = me.points < Roulette.STEP
        val next = if (broke) Look.button(this, say("Fresh 1,000 points", "1,000 puntos nuevos"), Look.Kind.GOLD) {
            if (link == null) { me.points = 1000; Prefs.setPoints(this, 1000) }; newSpin()
        } else Look.button(this, say("Next spin", "Otra tirada"), Look.Kind.GOLD) { newSpin() }
        card.addView(Look.row(this, 10f, Look.button(this, say("Leave", "Salir"), Look.Kind.TEAL) { finish() }, next)
            .apply { (getChildAt(1).layoutParams as LinearLayout.LayoutParams).weight = 2f }, LinearLayout.LayoutParams(-1, -2))
        // low on the screen, so the wheel and its number stay in sight above it
        dim.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dp(16f), 0, dp(16f), dp(18f)) })
        root.addView(dim, FrameLayout.LayoutParams(-1, -1))
        resultCard = dim
        card.alpha = 0f; card.translationY = dp(16f).toFloat()
        card.animate().alpha(1f).translationY(0f).setDuration(if (android.animation.ValueAnimator.areAnimatorsEnabled()) 220 else 0)
            .setInterpolator(PathInterpolator(0.23f, 1f, 0.32f, 1f)).start()
        if (net > 0) { Sfx.win(net >= 500); root.performHapticFeedback(if (android.os.Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS) }
        resultAt = SystemClock.uptimeMillis()
    }

    private fun fmt(n: Int) = String.format(java.util.Locale.US, "%,d", n)

    override fun onPause() {
        super.onPause()
        // chips on the board that were never spun go back to you; a spin already thrown is already paid
        if (!hasGame()) return
        val me = game.seats[meSeat]
        Prefs.setPoints(this, me.points + me.onTable())
        diary(game.record().subList(recordAt, game.record().size)); recordAt = game.record().size
    }

    // ------------------------------------------------------------------ test door: bets for you and spins
    private var autoLeft = 0
    private var resultAt = 0L
    private val autoTick = object : Runnable {
        override fun run() {
            if (autoLeft <= 0 || isFinishing) return
            when (stage) {
                Stage.WAIT -> {}
                Stage.PLACE -> if (rv.arMode && !rv.arPinned) { tapAsked = false; ar?.tapAt(rv.width / 2f, rv.height * 0.62f) } else placed()
                Stage.BET -> if (link != null) {
                    val r = java.util.Random()
                    if (game.seats[meSeat].bets.isEmpty()) bet(if (r.nextBoolean()) Roulette.red() else Roulette.black())
                    else if (link!!.host && game.seats.drop(1).all { it.bets.isNotEmpty() || link!!.sync.seatSilentMs(game.seats.indexOf(it), SystemClock.elapsedRealtime()) > 20_000 }) spin()
                } else {
                    val r = game.rng()
                    if (game.seats[0].bets.isEmpty()) {
                        game.place(0, if (r.nextBoolean()) Roulette.red() else Roulette.black(), 50)
                        game.place(0, Roulette.straight(r.nextInt(37)), 10)
                        val a = 1 + 3 * r.nextInt(11)
                        game.place(0, Roulette.split(a, a + 3), 10)
                        changed()
                    }
                    spin()
                }
                Stage.SPIN -> {}
                Stage.RESULT -> if (SystemClock.uptimeMillis() - resultAt > 1800) {
                    autoLeft--
                    if (autoLeft > 0) newSpin()
                    if (link?.host == false) autoLeft++
                }
            }
            ui.postDelayed(this, 900)
        }
    }
}
