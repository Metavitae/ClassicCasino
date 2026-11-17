package com.metavitae.classiccasino

import android.app.Activity
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout

/** How it works: opens once after the first install, and any time from "How it works" or "?". */
object Tutorial {
    fun show(a: Activity, root: FrameLayout, onDone: () -> Unit) {
        val cards = listOf(
            Triple("◎", a.say("Place the table", "Pon la mesa"), a.say("Aim at a real table top and tap it. The felt appears there.", "Apunta a una mesa de verdad y tócala. Ahí aparece el paño.")),
            Triple("●", a.say("Bet", "Apuesta"), a.say("Tap the chips to build your bet, then Deal.", "Toca las fichas para armar tu apuesta y luego Repartir.")),
            Triple("♠", a.say("Get close to 21", "Acércate a 21"), a.say("Carta takes a card, Me planto keeps your hand. Over 21 loses. The house stands on 17.", "Carta te da otra carta, Me planto se queda así. Más de 21 pierde. La casa se planta en 17.")),
            Triple("★", a.say("Fun points", "Puntos de diversión"), a.say("Points are just for fun: never money, never traded. You see them at the end of each hand.", "Los puntos son solo para divertirse: nunca dinero, nunca se cambian. Los ves al final de cada mano."))
        )
        fun dp(v: Float) = Look.dpi(a, v)
        val dim = FrameLayout(a).apply { setBackgroundColor(0xB3000000.toInt()); isClickable = true }
        val card = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            background = Look.glass(a, 24f, Look.PANEL, 0x8CD9B46A.toInt()); setPadding(dp(22f), dp(24f), dp(22f), dp(20f))
        }
        val sym = Look.text(a, "", 36f, false, Look.GOLD)
        val title = Look.text(a, "", 22f, false, Look.GOLD).apply { typeface = Look.SERIF; setPadding(0, dp(6f), 0, dp(8f)) }
        val body = Look.text(a, "", 16f).apply { gravity = Gravity.CENTER; minLines = 3 }
        val dots = Look.text(a, "", 13f, false, Look.GOLD).apply { setPadding(0, dp(12f), 0, dp(14f)) }
        var i = 0
        lateinit var next: android.widget.TextView
        fun paint() {
            val (s, t, b) = cards[i]; sym.text = s; title.text = t; body.text = b
            dots.text = cards.indices.joinToString("  ") { if (it == i) "●" else "○" }
            next.text = if (i == cards.size - 1) a.say("Got it", "Listo") else a.say("Next", "Siguiente")
        }
        val close = Look.button(a, a.say("Close", "Cerrar"), Look.Kind.GLASS) { root.removeView(dim); onDone() }
        next = Look.button(a, "", Look.Kind.GOLD) { if (i < cards.size - 1) { i++; paint() } else { root.removeView(dim); onDone() } }
        card.addView(sym); card.addView(title); card.addView(body); card.addView(dots)
        card.addView(Look.row(a, 10f, close, next).apply { (getChildAt(1).layoutParams as LinearLayout.LayoutParams).weight = 2f }, LinearLayout.LayoutParams(-1, -2))
        paint()
        dim.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { setMargins(dp(20f), 0, dp(20f), 0) })
        root.addView(dim, FrameLayout.LayoutParams(-1, -1))
    }
}
