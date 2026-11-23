package com.metavitae.classiccasino

import android.app.Activity
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout

/** How it works: opens once after the first install, and any time from "How it works" or "?". */
object Tutorial {
    const val BLACKJACK = 0; const val HOLDEM = 1; const val ROULETTE = 2
    fun show(a: Activity, root: FrameLayout, onDone: () -> Unit) = show(a, root, BLACKJACK, onDone)
    fun show(a: Activity, root: FrameLayout, game: Int, onDone: () -> Unit) {
        val cards = if (game == ROULETTE) listOf(
            Triple("◎", a.say("Place the table", "Pon la mesa"), a.say("Aim at a real table top and tap it. The wheel sits there.", "Apunta a una mesa de verdad y tócala. Ahí aparece la ruleta.")),
            Triple("●", a.say("Put chips on the board", "Pon fichas en el tablero"), a.say("Pick a chip, then tap a number, a colour, odd or even, a dozen. Tap right on a line between numbers to cover both.", "Elige una ficha y toca un número, un color, par o impar, una docena. Toca justo en la línea entre números para cubrir los dos.")),
            Triple("◉", a.say("One zero, 37 pockets", "Un cero, 37 casillas"), a.say("One number pays 35 to 1, two pay 17, a dozen or column 2, red or black 1. On 0, red, black, odd and even lose.", "Un número paga 35 a 1, dos pagan 17, docena o columna 2, rojo o negro 1. Si sale 0, pierden rojo, negro, par e impar.")),
            Triple("★", a.say("Fun points", "Puntos de diversión"), a.say("Points are just for fun: never money, never traded. You see them at the end of each spin.", "Los puntos son solo para divertirse: nunca dinero, nunca se cambian. Los ves al final de cada tirada."))
        ) else if (game == HOLDEM) listOf(
            Triple("◎", a.say("Place the table", "Pon la mesa"), a.say("Aim at a real table top and tap it. Three phone players sit down with you.", "Apunta a una mesa de verdad y tócala. Tres jugadores del teléfono se sientan contigo.")),
            Triple("♦", a.say("Two cards, five shared", "Dos cartas, cinco para todos"), a.say("Your two cards are only yours. Five cards come face up in the middle, for everyone.", "Tus dos cartas son solo tuyas. En medio salen cinco cartas boca arriba, para todos.")),
            Triple("●", a.say("Your move", "Tu jugada"), a.say("Check: bet nothing. Call: match the bet. Raise: bet more. Fold: drop out of the hand.", "Paso: no apuestas. Igualo: pones lo mismo. Subo: apuestas más. Me retiro: dejas la mano.")),
            Triple("♠", a.say("Best five cards win", "Ganan las mejores cinco"), a.say("Use any five of your two and the five shared. The pill over your cards tells you what you have.", "Usa cinco cualesquiera entre tus dos y las cinco de en medio. La etiqueta sobre tus cartas te dice qué tienes.")),
            Triple("★", a.say("Fun points", "Puntos de diversión"), a.say("Points are just for fun: never money, never traded. You see them at the end of each hand.", "Los puntos son solo para divertirse: nunca dinero, nunca se cambian. Los ves al final de cada mano."))
        ) else listOf(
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
