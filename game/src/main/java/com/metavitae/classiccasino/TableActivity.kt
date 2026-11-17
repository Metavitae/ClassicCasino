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
class TableActivity : ComponentActivity() {
    private enum class Stage { PLACE, BET, PLAY, RESULT }
    private var stage = Stage.PLACE

    private val rules = Rules()
    private lateinit var table: Table
    private lateinit var root: FrameLayout
    private lateinit var preview: PreviewView
    private lateinit var tv: TableView
    private lateinit var hint: TextView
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
    private val ui = Handler(Looper.getMainLooper())

    private var ar: ArTable? = null
    private var tapAsked = false
    private val askCam = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) noCamera() else if (ar == null) startCamera() // with Google AR, onResume starts it
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        table = Table(rules, System.nanoTime(), "guest")
        table.seats[0].points = Prefs.points(this)
        table.bet(0, minOf(Prefs.lastBet(this), table.seats[0].points).let { (it / rules.betStep) * rules.betStep }.coerceAtLeast(0))
        recordAt = table.record().size

        root = FrameLayout(this).apply { setBackgroundColor(Look.NIGHT) }
        preview = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; implementationMode = PreviewView.ImplementationMode.PERFORMANCE }
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))
        tv = TableView(this).apply { table = this@TableActivity.table }
        root.addView(tv, FrameLayout.LayoutParams(-1, -1))
        tv.onPlaced = { refresh() }
        tv.onIdle = { onCardsShown() }

        buildTop(); buildPanels()
        setContentView(root)

        decideAr(0, intent.getBooleanExtra("lite", false))
        go(Stage.PLACE)
        intent.getIntExtra("auto", 0).let { if (it > 0) { autoLeft = it; ui.postDelayed(autoTick, 1500) } }
    }

    private fun dp(v: Float) = Look.dpi(this, v)

    // ------------------------------------------------------------------ screen parts
    private fun buildTop() {
        val m = dp(14f)
        val back = Look.button(this, "←", Look.Kind.GLASS, 18f) { finish() }.apply { minHeight = dp(48f); minWidth = dp(48f); setPadding(0, 0, 0, 0) }
        root.addView(back, FrameLayout.LayoutParams(dp(48f), dp(48f), Gravity.TOP or Gravity.START).apply { setMargins(m, m, m, m) })
        val help = Look.button(this, "?", Look.Kind.GLASS, 18f) { Tutorial.show(this, root) {} }.apply { minHeight = dp(48f); minWidth = dp(48f); setPadding(0, 0, 0, 0) }
        root.addView(help, FrameLayout.LayoutParams(dp(48f), dp(48f), Gravity.TOP or Gravity.END).apply { setMargins(m, m, m, m) })
        hint = Look.text(this, "", 14f, true).apply {
            background = Look.glass(this@TableActivity, 20f, 0xB30B0E17.toInt()); gravity = Gravity.CENTER
            setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
        }
        root.addView(hint, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(76f) })
    }

    private fun buildPanels() {
        val bottom = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14f), 0, dp(14f), dp(18f)) }
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        // place
        placePanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        placePanel.addView(Look.row(this, 10f,
            Look.button(this, say("Move", "Mover"), Look.Kind.TEAL) { val a = ar; if (a != null) a.clear() else { tv.anchorY = -1f; tv.invalidate() } },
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
            table.seats[0].points = rules.startPoints; Prefs.setPoints(this, rules.startPoints); table.bet(0, 50); refresh()
        }
        betPanel.addView(refill, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8f) })
        dealBtn = Look.button(this, say("Deal", "Repartir"), Look.Kind.GOLD) { deal() }
        betPanel.addView(Look.row(this, 10f,
            Look.button(this, say("Clear", "Borrar"), Look.Kind.GLASS) { table.bet(0, 0); refresh(); tv.invalidate() },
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
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            val s = table.seats[0]
            val want = minOf(s.bet + amount, rules.maxBet, (s.points / rules.betStep) * rules.betStep)
            if (want < rules.minBet || !table.bet(0, want)) Toast.makeText(this@TableActivity, say("That bet is too big", "Esa apuesta es muy alta"), Toast.LENGTH_SHORT).show()
            refresh(); tv.invalidate()
        }
    }

    // ------------------------------------------------------------------ flow
    private fun go(s: Stage) { stage = s; refresh() }

    private fun placed() {
        if (tv.arMode && !tv.arPinned) { Toast.makeText(this, say("Tap the table top first", "Primero toca la mesa"), Toast.LENGTH_SHORT).show(); return }
        tv.placing = false; go(Stage.BET)
    }

    private fun deal() {
        if (table.seats[0].bet == 0) { Toast.makeText(this, say("Pick a bet first", "Primero elige tu apuesta"), Toast.LENGTH_SHORT).show(); return }
        if (!table.deal()) return
        Prefs.setLastBet(this, table.seats[0].bet)
        go(Stage.PLAY); tv.invalidate()
    }

    private fun act(a: Table.Action) {
        if (tv.busy() || !table.act(a)) return
        refresh(); tv.invalidate()
    }

    /** All the cards of the last move are on the table now. */
    private fun onCardsShown() {
        if (stage == Stage.PLAY && table.phase() == Table.Phase.DONE) ui.postDelayed({ showResult() }, 350) else refresh()
    }

    private fun refresh() {
        placePanel.visibility = if (stage == Stage.PLACE) View.VISIBLE else View.GONE
        betPanel.visibility = if (stage == Stage.BET) View.VISIBLE else View.GONE
        playPanel.visibility = when (stage) { Stage.PLAY -> View.VISIBLE; Stage.RESULT -> View.INVISIBLE; else -> View.GONE }
        val s = table.seats[0]
        when (stage) {
            Stage.PLACE -> hint.text = when {
                !tv.arMode -> say("Aim at a table top, then tap it", "Apunta a una mesa y tócala")
                tv.arPinned -> say("There it is. Tap again to move it", "Ahí está. Toca otra vez para moverla")
                else -> say("Move the phone slowly over the table, then tap it", "Mueve el teléfono despacio sobre la mesa y tócala")
            }
            Stage.BET -> {
                hint.text = say("Pick your bet", "Elige tu apuesta")
                betLine.text = say("Your bet: ${s.bet}", "Tu apuesta: ${s.bet}")
                haveLine.text = say("You have ${fmt(s.points)}", "Tienes ${fmt(s.points)}")
                val broke = s.points < rules.minBet
                refill.visibility = if (broke) View.VISIBLE else View.GONE
                dealBtn.alpha = if (s.bet > 0) 1f else 0.45f
            }
            Stage.PLAY -> {
                val busy = tv.busy()
                val ok = if (busy) emptyList() else table.allowed()
                hint.text = if (s.hands.size > 1 && table.currentHand() != null) say("Hand ${s.hands.indexOf(table.currentHand()) + 1} of ${s.hands.size}", "Mano ${s.hands.indexOf(table.currentHand()) + 1} de ${s.hands.size}")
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
        val s = table.seats[0]
        val bet = s.hands.sumOf { it.bet }
        val back = s.hands.sumOf { maxOf(0, it.returned) }
        val net = back - bet
        val anyBj = s.hands.any { it.result == "BLACKJACK" }
        val allBust = s.hands.all { it.bust() }
        val title = when {
            anyBj && net > 0 -> "Blackjack!"
            net > 0 -> say("You win", "Ganaste")
            net == 0 -> say("Push", "Empate")
            allBust -> say("Over 21", "Te pasaste")
            else -> say("The house wins", "Gana la casa")
        }
        val house = table.house
        val detail = when {
            s.hands.size > 1 -> say("${s.hands.size} hands", "${s.hands.size} manos")
            house.blackjack() && !anyBj -> say("The house had blackjack", "La casa tenía blackjack")
            allBust -> say("You had ${s.hands[0].total()}", "Tenías ${s.hands[0].total()}")
            house.bust() -> say("The house went over 21", "La casa se pasó de 21")
            else -> say("${s.hands[0].total()} against ${house.total()}", "${s.hands[0].total()} contra ${house.total()}")
        }
        Prefs.setPoints(this, s.points)
        Diary.write(this, table.record().subList(recordAt, table.record().size)); recordAt = table.record().size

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
        if (net > 0) root.performHapticFeedback(if (android.os.Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS)
        resultAt = SystemClock.uptimeMillis()
    }

    private fun nextHand() {
        resultCard?.let { root.removeView(it) }; resultCard = null
        table.nextRound()
        go(Stage.BET); tv.invalidate()
    }

    private fun fmt(n: Int) = String.format(java.util.Locale.US, "%,d", n)

    override fun onPause() {
        super.onPause()
        ar?.pause()
        // leaving in the middle of a hand gives the bet back (fun points, nobody should lose them to a closed app)
        val s = table.seats[0]
        val held = if (table.phase() == Table.Phase.PLAYING) s.hands.sumOf { it.bet } else 0
        Prefs.setPoints(this, s.points + held)
        Diary.write(this, table.record().subList(recordAt, table.record().size)); recordAt = table.record().size
    }

    // ------------------------------------------------------------------ Google AR (8T) or tap-to-place (POCO)
    private fun hasCam() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun decideAr(tries: Int, forceLite: Boolean) {
        val st = ArTable.status(this)
        if (st.isTransient && tries < 15) { ui.postDelayed({ decideAr(tries + 1, forceLite) }, 200); return }
        if (!forceLite && st == com.google.ar.core.ArCoreApk.Availability.SUPPORTED_INSTALLED) startAr()
        else { Diary.write(this, listOf("camera: tap-to-place (Google AR: $st)")); if (hasCam()) startCamera() else askCam.launch(Manifest.permission.CAMERA) }
    }

    private fun startAr() {
        val a = ArTable(this,
            onCorners = { q -> tv.arQuad = q; tv.postInvalidate() },
            onPinned = { ok -> runOnUiThread {
                tv.arPinned = ok
                if (!ok && tapAsked && stage == Stage.PLACE) Toast.makeText(this, say("Can't see the table yet. Move the phone slowly over it, then tap.", "Aún no veo la mesa. Mueve el teléfono despacio sobre ella y toca."), Toast.LENGTH_SHORT).show()
                tapAsked = false
                refresh()
            } })
        ar = a
        preview.visibility = View.GONE
        root.addView(a.view, 0, FrameLayout.LayoutParams(-1, -1))
        tv.arMode = true
        tv.onArTap = { x, y -> tapAsked = true; a.tapAt(x, y) }
        Diary.write(this, listOf("camera: Google AR"))
        // onResume starts it; only start here if the screen is already showing (the AR check took a moment)
        if (!hasCam()) askCam.launch(Manifest.permission.CAMERA)
        else if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) && !a.resume()) arFailed()
    }

    private fun arFailed() {
        val a = ar ?: return
        Diary.write(this, listOf("Google AR could not start: ${a.failed} · tap-to-place instead"))
        root.removeView(a.view); a.close(); ar = null
        tv.arMode = false; tv.arQuad = null; preview.visibility = View.VISIBLE
        if (hasCam()) startCamera()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        ar?.let { if (hasCam() && !it.resume()) arFailed() }
    }

    override fun onDestroy() { super.onDestroy(); ar?.close() }

    // ------------------------------------------------------------------ camera (picture only, nothing is saved)
    private fun startCamera() {
        val f = ProcessCameraProvider.getInstance(this)
        f.addListener({
            runCatching {
                val pro = f.get()
                val pre = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                pro.unbindAll(); pro.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, pre)
            }.onFailure { noCamera() }
        }, mainExecutor)
    }
    private fun noCamera() {
        root.background = Look.ambient(); preview.visibility = View.GONE
        Toast.makeText(this, say("No camera: the table shows on its own", "Sin cámara: la mesa se muestra sola"), Toast.LENGTH_LONG).show()
    }

    // ------------------------------------------------------------------ test door: plays by the book
    private var autoLeft = 0
    private var resultAt = 0L
    private val autoTick = object : Runnable {
        override fun run() {
            if (autoLeft <= 0 || isFinishing) return
            when (stage) {
                Stage.PLACE -> if (tv.arMode && !tv.arPinned) { tapAsked = false; ar?.tapAt(tv.width / 2f, tv.height * 0.62f) } else placed()
                Stage.BET -> { if (table.seats[0].points < rules.minBet) refill.performClick(); if (table.seats[0].bet == 0) table.bet(0, 50); deal() }
                Stage.PLAY -> if (!tv.busy() && table.phase() == Table.Phase.PLAYING) act(Strategy.pick(table))
                Stage.RESULT -> if (SystemClock.uptimeMillis() - resultAt > 1800) { autoLeft--; if (autoLeft > 0) nextHand() }
            }
            ui.postDelayed(this, 700)
        }
    }
}
