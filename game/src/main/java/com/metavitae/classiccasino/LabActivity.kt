package com.metavitae.classiccasino

import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.metavitae.classiccasino.engine.Rules
import com.metavitae.classiccasino.engine.Strategy
import com.metavitae.classiccasino.engine.Table
import com.metavitae.classiccasino.engine.Tests

/** The Lab, in Classic Casino's own look: the Blackjack rule checks run on this phone, and a long run by the book. */
class LabActivity : ComponentActivity() {
    private lateinit var out: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        fun dp(v: Float) = Look.dpi(this, v)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16f), dp(18f), dp(16f), dp(24f)) }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(Look.button(this, "←", Look.Kind.GLASS, 18f) { finish() }.apply { setPadding(0, 0, 0, 0) }, LinearLayout.LayoutParams(dp(48f), dp(48f)))
        top.addView(Look.text(this, "Lab", 26f, false, Look.GOLD).apply { typeface = Look.SERIF; setPadding(dp(14f), 0, 0, 0) })
        col.addView(top)
        col.addView(Look.row(this, 10f,
            Look.button(this, say("Rule checks", "Revisar reglas"), Look.Kind.GOLD) { checks() },
            Look.button(this, say("20,000 hands", "20,000 manos"), Look.Kind.TEAL) { longRun() }
        ), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16f); bottomMargin = dp(12f) })
        col.addView(Look.row(this, 10f,
            Look.button(this, say("Hold'em checks", "Reglas de Hold'em"), Look.Kind.GOLD) { holdemChecks() },
            Look.button(this, say("Roulette checks", "Reglas de ruleta"), Look.Kind.GOLD) { rouletteChecks() }
        ), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12f) })
        col.addView(Look.row(this, 10f,
            Look.button(this, say("Chess", "Ajedrez"), Look.Kind.GOLD) { run(say("Chess", "Ajedrez"), say("about two minutes", "como dos minutos"), "chess.txt") { com.metavitae.classiccasino.engine.ChessTests().run() } },
            Look.button(this, "Backgammon", Look.Kind.GOLD) { run("Backgammon", say("a few seconds", "unos segundos"), "backgammon.txt") { com.metavitae.classiccasino.engine.BackgammonTests().run() } }
        ), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12f) })
        col.addView(Look.row(this, 10f,
            Look.button(this, say("Domino", "Dominó"), Look.Kind.GOLD) { run(say("Domino", "Dominó"), say("a few seconds", "unos segundos"), "domino.txt") { com.metavitae.classiccasino.engine.DominoTests().run() } },
            Look.button(this, say("Friends' link", "Enlace de amigos"), Look.Kind.TEAL) { run(say("Friends' link", "Enlace de amigos"), say("a few seconds", "unos segundos"), "app.txt") { com.metavitae.classiccasino.engine.SyncTests().run() } }
        ), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12f) })
        out = Look.text(this, "Google AR: " + ArTable.status(this) + "\n" + say("Diary: ", "Diario: ") + Diary.file(this).absolutePath, 13f, false, Look.MUTED).apply {
            background = Look.glass(this@LabActivity, 16f); setPadding(dp(14f), dp(14f), dp(14f), dp(14f)); setTextIsSelectable(true)
        }
        col.addView(out)
        setContentView(ScrollView(this).apply { background = Look.ambient(); addView(col) })
    }

    private fun checks() {
        out.text = say("Running…", "Revisando…")
        Thread {
            val res = Tests().run()
            val ok = res.count { it.ok }
            val text = say("$ok of ${res.size} checks pass", "Pasan $ok de ${res.size} revisiones") + "\n\n" +
                res.joinToString("\n") { (if (it.ok) "✓ " else "✗ ") + it.name + if (it.ok) "" else " — " + it.detail }
            runOnUiThread { out.text = text }
        }.start()
    }

    private fun holdemChecks() {
        out.text = say("Running… (about half a minute)", "Revisando… (como medio minuto)")
        Thread {
            val res = com.metavitae.classiccasino.engine.HoldemTests().run()
            val ok = res.count { it.ok }
            val text = say("Hold'em: $ok of ${res.size} checks pass", "Hold'em: pasan $ok de ${res.size} revisiones") + "\n\n" +
                res.joinToString("\n") { (if (it.ok) "✓ " else "✗ ") + it.name + if (it.detail.isEmpty()) "" else " — " + it.detail }
            Diary.write(this, listOf("LAB holdem checks: $ok/${res.size}"), "holdem.txt")
            runOnUiThread { out.text = text }
        }.start()
    }

    private fun rouletteChecks() {
        out.text = say("Running… (a few seconds)", "Revisando… (unos segundos)")
        Thread {
            val res = com.metavitae.classiccasino.engine.RouletteTests().run()
            val ok = res.count { it.ok }
            val text = say("Roulette: $ok of ${res.size} checks pass", "Ruleta: pasan $ok de ${res.size} revisiones") + "\n\n" +
                res.joinToString("\n") { (if (it.ok) "✓ " else "✗ ") + it.name + if (it.detail.isEmpty()) "" else " — " + it.detail }
            Diary.write(this, listOf("LAB roulette checks: $ok/${res.size}"), "roulette.txt")
            runOnUiThread { out.text = text }
        }.start()
    }

    /** any game's rule checks, on this phone, written to that game's diary */
    private fun run(name: String, howLong: String, diaryFile: String, checks: () -> List<com.metavitae.classiccasino.engine.Tests.Result>) {
        out.text = say("Running… ($howLong)", "Revisando… ($howLong)")
        Thread {
            val t0 = android.os.SystemClock.uptimeMillis()
            val res = checks()
            val ok = res.count { it.ok }
            val secs = (android.os.SystemClock.uptimeMillis() - t0) / 1000
            val text = say("$name: $ok of ${res.size} checks pass", "$name: pasan $ok de ${res.size} revisiones") + " · ${secs}s\n\n" +
                res.joinToString("\n") { (if (it.ok) "✓ " else "✗ ") + it.name + if (it.detail.isEmpty()) "" else " — " + it.detail }
            Diary.write(this, listOf("LAB $name checks: $ok/${res.size} in ${secs}s"), diaryFile)
            runOnUiThread { out.text = text }
        }.start()
    }

    private fun longRun() {
        out.text = say("Playing…", "Jugando…")
        Thread {
            val r = Rules()
            val t = Table(r, 7L, "lab")
            var staked = 0L; var net = 0L
            repeat(20_000) {
                if (t.seats[0].points < 100) t.seats[0].points += 10_000
                val before = t.seats[0].points
                t.bet(0, 10); t.deal()
                while (t.phase() == Table.Phase.PLAYING) t.act(Strategy.pick(t))
                staked += t.seats[0].hands.sumOf { it.bet }
                net += t.seats[0].points - before
                t.nextRound()
            }
            val edge = -100.0 * net / staked
            val text = say("20,000 hands by the book\nHouse edge: %.2f%%  (expected about 0.4%%; a short run swings)", "20,000 manos según el libro\nVentaja de la casa: %.2f%%  (se espera cerca de 0.4%%; una tanda corta varía)").format(edge)
            runOnUiThread { out.text = text }
        }.start()
    }
}
