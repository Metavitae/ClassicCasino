package com.metavitae.classiccasino

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Settings kept on the phone. Points are fun points only: never money, never exchangeable (founder, Nov 16). */
object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("casino", Context.MODE_PRIVATE)
    fun spanish(c: Context) = p(c).getBoolean("es", Locale.getDefault().language == "es")
    fun flag(c: Context, key: String) = p(c).getBoolean(key, false)
    fun set(c: Context, key: String, v: Boolean) = p(c).edit().putBoolean(key, v).apply()
    fun points(c: Context) = p(c).getInt("points", 1000)
    fun setPoints(c: Context, v: Int) = p(c).edit().putInt("points", v).apply()
    fun lastBet(c: Context) = p(c).getInt("bet", 50)
    fun setLastBet(c: Context, v: Int) = p(c).edit().putInt("bet", v).apply()
    /** the name friends see at the table */
    fun name(c: Context) = p(c).getString("name", null) ?: c.say("Player", "Jugador")
    fun setName(c: Context, v: String) = p(c).edit().putString("name", v).apply()
    fun sound(c: Context) = p(c).getBoolean("sound", true)
    fun setSound(c: Context, v: Boolean) = p(c).edit().putBoolean("sound", v).apply()
}

/** English or Spanish. The Spanish is written as Spanish, not translated word for word. */
fun Context.say(en: String, es: String) = if (Prefs.spanish(this)) es else en

/**
 * The diaries: plain lines in Android/data/com.metavitae.classiccasino/files/ (only game steps, never pictures):
 * blackjack.txt, holdem.txt, roulette.txt, and app.txt for the opening and the rest.
 */
object Diary {
    fun file(c: Context, name: String = "blackjack.txt") = File(c.getExternalFilesDir(null), name)
    fun write(c: Context, lines: List<String>, name: String = "blackjack.txt") {
        if (lines.isEmpty()) return
        runCatching {
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            file(c, name).appendText(lines.joinToString("") { "$stamp  $it\n" })
        }
    }
}

/**
 * The look: Marblation's spatial glass (founder's photo, Nov 16), in Classic Casino's own night-casino colours.
 * Frosted glass is faked without blur (blur slowed the POCO before): a soft diagonal gradient, a bright top band,
 * a thin bright edge. The camera picture is the star; everything sits at the screen edges.
 */
object Look {
    const val NIGHT = 0xFF0B0E17.toInt()
    const val GOLD = 0xFFD9B46A.toInt()
    const val TEAL = 0xFF5FD0C4.toInt()
    const val FELT = 0xFF1F6B57.toInt()
    const val ROSE = 0xFFE07A8A.toInt()
    const val MUTED = 0xFFB4BCCC.toInt()
    const val GLASS = 0x2EFFFFFF
    const val EDGE = 0x6BFFFFFF
    /** Big cards over the camera need a thicker, darker glass to stay readable in a dim bar. */
    const val PANEL = 0xD9141824.toInt()

    val SERIF: Typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)

    fun dp(c: Context, v: Float) = v * c.resources.displayMetrics.density
    fun dpi(c: Context, v: Float) = dp(c, v).toInt()

    fun glass(c: Context, radius: Float = 16f, fill: Int = GLASS, edge: Int = EDGE): Drawable {
        val r = dp(c, radius)
        val body = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(lift(fill), fill, shade(fill))).apply { cornerRadius = r }
        val shine = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x33FFFFFF, 0x00FFFFFF, 0x00FFFFFF)).apply { cornerRadius = r }
        val rim = GradientDrawable().apply { cornerRadius = r; setColor(0); setStroke(dpi(c, 1f), edge) }
        return LayerDrawable(arrayOf(body, shine, rim))
    }

    /** Solid jewel buttons: champagne gold for the main move, teal for the second. They never look alike. */
    fun jewel(c: Context, light: Int, mid: Int, dark: Int, radius: Float = 16f): Drawable {
        val r = dp(c, radius)
        val body = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(light, mid, dark)).apply { cornerRadius = r }
        val shine = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x66FFFFFF, 0x00FFFFFF, 0x00FFFFFF)).apply { cornerRadius = r }
        return LayerDrawable(arrayOf(body, shine))
    }
    fun goldFill(c: Context, radius: Float = 16f) = jewel(c, 0xFFF0D394.toInt(), GOLD, 0xFFB48F45.toInt(), radius)
    fun tealFill(c: Context, radius: Float = 16f) = jewel(c, 0xFF9CEFE6.toInt(), TEAL, 0xFF3AA89C.toInt(), radius)

    private fun lift(col: Int): Int {
        val k = 0.22f; fun m(v: Int) = (v + (255 - v) * k).toInt()
        return Color.argb(minOf(255, Color.alpha(col) + 0x14), m(Color.red(col)), m(Color.green(col)), m(Color.blue(col)))
    }
    private fun shade(col: Int) = Color.argb(Color.alpha(col), (Color.red(col) * 0.8f).toInt(), (Color.green(col) * 0.8f).toInt(), (Color.blue(col) * 0.85f).toInt())

    /** Behind Home (and the table if there is no camera): night blue with two soft light pools, painted, never blurred. */
    fun ambient(): Drawable = object : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(cv: Canvas) {
            val b = bounds; val w = b.width().toFloat(); val h = b.height().toFloat()
            p.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0xFF161C2E.toInt(), NIGHT, 0xFF06070B.toInt()), null, Shader.TileMode.CLAMP); cv.drawRect(b, p)
            p.shader = RadialGradient(w * 0.12f, h * 0.14f, w * 0.7f, intArrayOf(0x52D9B46A, 0), null, Shader.TileMode.CLAMP); cv.drawRect(b, p)
            p.shader = RadialGradient(w * 0.95f, h * 0.68f, w * 0.8f, intArrayOf(0x3A5FD0C4, 0), null, Shader.TileMode.CLAMP); cv.drawRect(b, p)
            p.shader = null
        }
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.OPAQUE
    }

    fun text(c: Context, s: CharSequence, size: Float = 15f, bold: Boolean = false, color: Int = Color.WHITE) = TextView(c).apply {
        text = s; textSize = size; setTextColor(color); typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        setShadowLayer(4f, 0f, 1f, 0x99000000.toInt())
    }

    enum class Kind { GOLD, TEAL, GLASS }

    /** A real button, 52 dp or taller, with a short press (scale 0.96, 90 ms down / 140 ms up) and a tick you can feel. */
    fun button(c: Context, s: CharSequence, kind: Kind = Kind.GLASS, size: Float = 16f, onTap: () -> Unit) = TextView(c).apply {
        text = s; textSize = size; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        when (kind) {
            Kind.GOLD -> { background = goldFill(c); setTextColor(0xFF1B1408.toInt()) }
            Kind.TEAL -> { background = tealFill(c); setTextColor(0xFF06211E.toInt()) }
            Kind.GLASS -> { background = glass(c, 16f); setTextColor(Color.WHITE); setShadowLayer(4f, 0f, 1f, 0x99000000.toInt()) }
        }
        val ph = dpi(c, 12f); setPadding(dpi(c, 14f), ph, dpi(c, 14f), ph)
        minHeight = dpi(c, 52f)
        pressable()
        setOnClickListener { performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); onTap() }
    }

    /** Two lines on one button: the move, and the other language smaller under it. */
    fun twoLine(main: String, sub: String): CharSequence {
        val all = "$main\n$sub"
        return android.text.SpannableString(all).apply {
            setSpan(android.text.style.RelativeSizeSpan(0.68f), main.length + 1, all.length, 0)
            setSpan(android.text.style.StyleSpan(Typeface.NORMAL), main.length + 1, all.length, 0)
        }
    }

    fun row(c: Context, gap: Float = 10f, vararg views: View) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        views.forEachIndexed { i, v -> addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = dpi(c, gap) }) }
    }
}

fun View.pressable() {
    setOnTouchListener { v, e ->
        when (e.action) {
            MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
        }
        false
    }
}

/**
 * Marblation's one-button-per-group (founder, Nov 16): each tap steps to the next choice. Shows the group, the choice
 * (one symbol, one word) and dots for how many choices there are. A calm hint the first time.
 */
class CycleButton(c: Context, private val group: String, private val choices: List<Pair<String, String>>, start: Int,
                  private val onPick: (Int) -> Unit) : TextView(c) {
    var index = start.coerceIn(0, choices.size - 1); private set
    init {
        textSize = 15f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        setShadowLayer(4f, 0f, 1f, 0x99000000.toInt())
        val ph = Look.dpi(c, 8f); setPadding(Look.dpi(c, 10f), ph, Look.dpi(c, 10f), ph)
        minHeight = Look.dpi(c, 56f)
        background = Look.glass(c, 16f, Look.GLASS, 0x8CD9B46A.toInt())
        pressable()
        setOnClickListener {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            index = (index + 1) % choices.size; paint(); hintOnce(); onPick(index)
        }
        paint()
    }
    private fun paint() {
        val (sym, word) = choices[index]
        val dots = choices.indices.joinToString(" ") { if (it == index) "●" else "○" }
        val head = "$group\n"
        val all = "$head$sym $word\n$dots"
        val sp = android.text.SpannableString(all)
        sp.setSpan(android.text.style.RelativeSizeSpan(0.72f), 0, head.length, 0)
        sp.setSpan(android.text.style.ForegroundColorSpan(0xB3FFFFFF.toInt()), 0, head.length, 0)
        sp.setSpan(android.text.style.StyleSpan(Typeface.NORMAL), 0, head.length, 0)
        val d0 = all.length - dots.length
        sp.setSpan(android.text.style.RelativeSizeSpan(0.6f), d0, all.length, 0)
        sp.setSpan(android.text.style.ForegroundColorSpan(Look.GOLD), d0, all.length, 0)
        text = sp
        contentDescription = "$group: $word"
    }
    private fun hintOnce() {
        if (Prefs.flag(context, "cyclehint")) return
        Prefs.set(context, "cyclehint", true)
        android.widget.Toast.makeText(context, context.say("Tap again for the next choice", "Toca otra vez para la siguiente opción"), android.widget.Toast.LENGTH_SHORT).show()
    }
}
