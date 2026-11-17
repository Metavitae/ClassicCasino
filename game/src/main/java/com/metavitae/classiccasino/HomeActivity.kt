package com.metavitae.classiccasino

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Home, laid out like Marblation's (the founder's UI guide): one glass panel with tap-again buttons, the big main
 * button at the bottom, How it works and Lab under it. Three game tiles because there are three games;
 * Blackjack is playable, Hold'em and Roulette come next.
 */
class HomeActivity : ComponentActivity() {
    private lateinit var root: FrameLayout
    private val askCam = registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        Prefs.set(this, "privacy", true)
        root.findViewWithTag<View>("privacy")?.let { root.removeView(it) }
        if (!Prefs.flag(this, "tut")) Tutorial.show(this, root) { Prefs.set(this, "tut", true) }
    }

    override fun onCreate(b: Bundle?) { super.onCreate(b); build() }

    private fun dp(v: Float) = Look.dpi(this, v)

    private fun build() {
        root = FrameLayout(this).apply { background = Look.ambient() }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16f), dp(18f), dp(16f), dp(20f)) }
        root.addView(col, FrameLayout.LayoutParams(-1, -1))

        // top: name (working name) and help
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(Look.text(this, "Classic Casino", 28f, false, Look.GOLD).apply { typeface = Look.SERIF }, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(Look.button(this, "?", Look.Kind.GLASS, 18f) { Tutorial.show(this, root) {} }.apply { setPadding(0, 0, 0, 0) }, LinearLayout.LayoutParams(dp(48f), dp(48f)))
        col.addView(top)
        col.addView(Look.text(this, say("Kithe · bar games", "Kithe · juegos de bar"), 12f, false, Look.MUTED).apply { letterSpacing = 0.12f })

        col.addView(label(say("GAME", "JUEGO")), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(28f); bottomMargin = dp(8f) })
        col.addView(Look.row(this, 10f,
            tile("♠", "Blackjack", null, true),
            tile("♦", "Hold'em", say("Soon", "Pronto"), false),
            tile("◎", say("Roulette", "Ruleta"), say("Soon", "Pronto"), false)
        ))

        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = Look.glass(this@HomeActivity, 20f); setPadding(dp(10f), dp(10f), dp(10f), dp(10f)) }
        panel.addView(Look.row(this, 10f,
            CycleButton(this, say("Language", "Idioma"), listOf("Es" to "Español", "En" to "English"), if (Prefs.spanish(this)) 0 else 1) { i ->
                getSharedPreferences("casino", MODE_PRIVATE).edit().putBoolean("es", i == 0).apply(); recreate()
            },
            CycleButton(this, say("Look", "Estilo"), listOf("◈" to say("Agent", "Agente")), 0) {
                Toast.makeText(this, say("More looks later: Mexico, Canada, USA", "Más estilos después: México, Canadá, EE. UU."), Toast.LENGTH_SHORT).show()
            }
        ))
        col.addView(panel, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16f) })

        col.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(Look.text(this, say("Fun points only. Never money.", "Solo puntos de diversión. Nunca dinero."), 12f, false, Look.MUTED).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) })
        col.addView(Look.button(this, say("Play", "Jugar"), Look.Kind.GOLD, 19f) { startActivity(Intent(this, TableActivity::class.java)) }.apply { minHeight = dp(60f) })
        val links = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        links.addView(link(say("How it works", "Cómo se juega")) { Tutorial.show(this, root) {} })
        links.addView(link("Lab") { startActivity(Intent(this, LabActivity::class.java)) })
        col.addView(links, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8f) })

        setContentView(root)
        if (!Prefs.flag(this, "privacy")) showPrivacy()
    }

    private fun label(s: String) = Look.text(this, s, 11f, true, Look.MUTED).apply { letterSpacing = 0.16f }

    private fun tile(sym: String, name: String, soon: String?, on: Boolean) = TextView(this).apply {
        val all = if (soon == null) "$sym\n$name" else "$sym\n$name\n$soon"
        text = android.text.SpannableString(all).apply {
            setSpan(android.text.style.RelativeSizeSpan(1.9f), 0, sym.length, 0)
            if (soon != null) { setSpan(android.text.style.RelativeSizeSpan(0.75f), all.length - soon.length, all.length, 0); setSpan(android.text.style.ForegroundColorSpan(Look.MUTED), all.length - soon.length, all.length, 0) }
        }
        textSize = 14f; typeface = android.graphics.Typeface.DEFAULT_BOLD; setTextColor(if (sym == "♦") 0xFFE9A0AD.toInt() else Color.WHITE)
        gravity = Gravity.CENTER; setPadding(dp(4f), dp(14f), dp(4f), dp(14f)); minHeight = dp(108f)
        background = Look.glass(this@HomeActivity, 18f, if (on) 0x40D9B46A else Look.GLASS, if (on) Look.GOLD else Look.EDGE)
        alpha = if (on) 1f else 0.6f
        pressable()
        setOnClickListener {
            if (on) startActivity(Intent(this@HomeActivity, TableActivity::class.java))
            else Toast.makeText(this@HomeActivity, say("Coming next. Blackjack first.", "Viene después. Primero Blackjack."), Toast.LENGTH_SHORT).show()
        }
    }

    private fun link(s: String, onTap: () -> Unit) = Look.text(this, s, 14f, true, Look.MUTED).apply {
        setPadding(dp(14f), dp(12f), dp(14f), dp(12f)); pressable(); setOnClickListener { onTap() }
    }

    /** First run only: the camera, one plain line about pictures, and the 18+ tick. */
    private fun showPrivacy() {
        val dim = FrameLayout(this).apply { setBackgroundColor(0xB3000000.toInt()); isClickable = true; tag = "privacy" }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            background = Look.glass(this@HomeActivity, 24f, Look.PANEL, 0x8CD9B46A.toInt()); setPadding(dp(22f), dp(24f), dp(22f), dp(20f))
        }
        card.addView(Look.text(this, "◐", 34f, false, Look.GOLD))
        card.addView(Look.text(this, say("The game uses your camera", "El juego usa tu cámara"), 19f, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(6f), 0, dp(8f)) })
        card.addView(Look.text(this, say("Your picture never leaves this phone and is never saved.", "Tu imagen nunca sale de este teléfono y nunca se guarda."), 15f, false, Look.MUTED).apply { gravity = Gravity.CENTER })
        var adult = false
        lateinit var allow: TextView
        val tick = Look.text(this, "", 15f, true).apply {
            background = Look.glass(this@HomeActivity, 14f, 0x660B0E17); setPadding(dp(14f), dp(14f), dp(14f), dp(14f)); minHeight = dp(52f)
            fun paint() { text = (if (adult) "☑  " else "☐  ") + say("I'm 18 or older", "Tengo 18 años o más") }
            paint()
            setOnClickListener { adult = !adult; paint(); allow.alpha = if (adult) 1f else 0.4f }
        }
        card.addView(tick, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18f); bottomMargin = dp(14f) })
        allow = Look.button(this, say("Allow camera", "Permitir cámara"), Look.Kind.GOLD) {
            if (adult) askCam.launch(Manifest.permission.CAMERA)
            else Toast.makeText(this, say("Tick the box first", "Primero marca la casilla"), Toast.LENGTH_SHORT).show()
        }.apply { alpha = 0.4f }
        card.addView(allow, LinearLayout.LayoutParams(-1, -2))
        dim.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { setMargins(dp(20f), 0, dp(20f), 0) })
        root.addView(dim, FrameLayout.LayoutParams(-1, -1))
    }
}
