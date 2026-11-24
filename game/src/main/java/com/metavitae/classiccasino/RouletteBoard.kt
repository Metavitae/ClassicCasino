package com.metavitae.classiccasino

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.metavitae.classiccasino.engine.Roulette

/**
 * The betting layout, flat and big enough for a thumb: the zero on the left, 1 to 36 in three rows, "2 to 1" for the
 * columns on the right, the dozens and the six even-money bets under it. Tap a number to bet on it; tap right on a
 * line between two numbers for a split, on a corner for four, on the bottom edge for a row of three or six.
 */
class RouletteBoard(c: Context) : View(c) {
    /** this phone's seat (several phones) */
    var seat = 0
    var game: Roulette? = null
    /** The last number the ball landed on, ringed in gold. */
    var lastNumber = -1
    var onTap: ((Roulette.Spot) -> Unit)? = null

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private fun dp(v: Float) = Look.dp(context, v)
    private val rh get() = dp(40f)
    private val dh get() = dp(34f)
    private val u get() = width / 14f
    private var flashId = ""; private var flashAt = 0L

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), (3 * dp(40f) + 2 * dp(34f) + dp(2f)).toInt())
    }

    // ------------------------------------------------------------------ where things are
    private fun col(n: Int) = (n - 1) / 3          // 0..11, left to right
    private fun row(n: Int) = 2 - (n - 1) % 3      // 0 = top row (3, 6 ... 36)
    private fun cx(n: Int) = (1.5f + col(n)) * u
    private fun cy(n: Int) = (row(n) + 0.5f) * rh

    /** Where the chips of a spot sit on the layout. */
    private fun pos(s: Roulette.Spot): Pair<Float, Float> {
        val n = s.numbers
        return when (s.kind) {
            Roulette.Kind.STRAIGHT -> if (n[0] == 0) (u / 2) to (1.5f * rh) else cx(n[0]) to cy(n[0])
            Roulette.Kind.SPLIT -> {
                val a = n[0]; val b = n[1]
                when {
                    a == 0 -> u to cy(b)
                    b == a + 3 -> ((1 + col(b)) * u) to cy(a)
                    else -> cx(a) to (row(a) * rh)
                }
            }
            Roulette.Kind.STREET -> cx(n[0]) to (3 * rh)
            Roulette.Kind.TRIO -> u to (if (n.contains(1)) 2 * rh else rh)
            Roulette.Kind.CORNER -> ((2 + col(n[0])) * u) to (row(n[0]) * rh)
            Roulette.Kind.FIRST_FOUR -> u to (3 * rh)
            Roulette.Kind.LINE -> ((2 + col(n[0])) * u) to (3 * rh)
            Roulette.Kind.COLUMN -> (13.5f * u) to ((2 - (n[0] - 1) + 0.5f) * rh)
            Roulette.Kind.DOZEN -> ((3 + 4 * (n[0] - 1) / 12) * u) to (3 * rh + dh / 2)
            else -> {
                val k = outside.indexOf(s.kind)
                ((2 + 2 * k) * u) to (3 * rh + dh * 1.5f)
            }
        }
    }
    private val outside = listOf(Roulette.Kind.LOW, Roulette.Kind.EVEN, Roulette.Kind.RED, Roulette.Kind.BLACK, Roulette.Kind.ODD, Roulette.Kind.HIGH)
    private fun outsideSpot(k: Int) = when (k) { 0 -> Roulette.low(); 1 -> Roulette.even(); 2 -> Roulette.red(); 3 -> Roulette.black(); 4 -> Roulette.odd(); else -> Roulette.high() }

    /** Which spot a tap at (x, y) means. Near a line = the numbers on both sides of it. */
    fun hit(x: Float, y: Float): Roulette.Spot? {
        val e = 0.24f
        if (y < 3 * rh + dp(6f) && y >= 0) {
            val yy = y.coerceAtMost(3 * rh - 0.5f)
            if (x >= 13 * u) return Roulette.column(3 - (yy / rh).toInt().coerceIn(0, 2))
            if (x < u) return if (y < 3 * rh) Roulette.straight(0) else Roulette.firstFour()
            val j = ((x - u) / u).toInt().coerceIn(0, 11)
            val r = (yy / rh).toInt().coerceIn(0, 2)
            val fx = (x - u) / u - j; val fy = if (y >= 3 * rh) 1f else yy / rh - r
            val n = 3 * (j + 1) - r
            val left = fx < e; val right = fx > 1 - e; val top = fy < e; val bottom = fy > 1 - e
            val h = left || right; val v = top || bottom
            if (h && v) {
                val nh = if (left) n - 3 else n + 3
                when {
                    bottom && r == 2 -> return when {
                        left && j == 0 -> Roulette.firstFour()
                        left -> Roulette.line(n - 3)
                        j < 11 -> Roulette.line(n)
                        else -> Roulette.street(n)
                    }
                    left && j == 0 -> return when {
                        top && n == 1 -> Roulette.trio(1); top && n == 2 -> Roulette.trio(3)
                        bottom && n == 2 -> Roulette.trio(1); bottom && n == 3 -> Roulette.trio(3)
                        else -> Roulette.split(0, n)
                    }
                    right && j == 11 -> {}
                    top && r == 0 -> {}
                    else -> {
                        val nv = if (top) n + 1 else n - 1
                        return Roulette.corner(minOf(n, nh, nv, if (left) nv - 3 else nv + 3))
                    }
                }
            }
            if (h) {
                if (left) return if (j == 0) Roulette.split(0, n) else Roulette.split(n - 3, n)
                if (j < 11) return Roulette.split(n, n + 3)
            }
            if (v) {
                if (top && r > 0) return Roulette.split(n, n + 1)
                if (bottom && r < 2) return Roulette.split(n - 1, n)
                if (bottom && r == 2) return Roulette.street(n)
            }
            return Roulette.straight(n)
        }
        if (x < u || x >= 13 * u) return null
        if (y < 3 * rh + dh) return Roulette.dozen(((x - u) / (4 * u)).toInt().coerceIn(0, 2) + 1)
        if (y < 3 * rh + 2 * dh) return outsideSpot(((x - u) / (2 * u)).toInt().coerceIn(0, 5))
        return null
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled) return false
        if (e.action == MotionEvent.ACTION_UP) {
            val s = hit(e.x, e.y)
            if (s != null) {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                flashId = s.id; flashAt = SystemClock.uptimeMillis()
                onTap?.invoke(s); invalidate()
            }
            performClick()
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }

    // ------------------------------------------------------------------ drawing
    override fun onDraw(cv: Canvas) {
        val u = this.u; val rh = this.rh; val dh = this.dh
        val line = dp(1f)
        fun cell(r: RectF, fill: Int) {
            p.style = Paint.Style.FILL; p.color = fill; cv.drawRect(r, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = line; p.color = 0xCCD9B46A.toInt(); cv.drawRect(r, p); p.style = Paint.Style.FILL
        }
        fun label(s: String, x: Float, y: Float, size: Float, col: Int = Color.WHITE) {
            tp.textSize = size; tp.color = col; cv.drawText(s, x, y + size * 0.36f, tp)
        }
        // felt
        p.style = Paint.Style.FILL; p.color = Look.FELT
        cv.drawRoundRect(RectF(0f, 0f, width.toFloat(), 3 * rh + 2 * dh), dp(6f), dp(6f), p)
        // the zero
        cell(RectF(0f, 0f, u, 3 * rh), 0xFF1F8A5B.toInt())
        label("0", u / 2, 1.5f * rh, dp(15f))
        // 1 to 36
        for (n in 1..36) {
            val x = (1 + col(n)) * u; val y = row(n) * rh
            cell(RectF(x, y, x + u, y + rh), if (Roulette.red(n)) 0xFFB3263A.toInt() else 0xFF1A1A22.toInt())
            label("$n", x + u / 2, y + rh / 2, if (n >= 10) dp(11.5f) else dp(13f))
        }
        // 2 to 1
        for (r in 0..2) { cell(RectF(13 * u, r * rh, 14 * u, (r + 1) * rh), 0x00000000); label("2:1", 13.5f * u, (r + 0.5f) * rh, dp(10f), Look.GOLD) }
        // dozens
        val dz = listOf(context.say("1st 12", "1.ª 12"), context.say("2nd 12", "2.ª 12"), context.say("3rd 12", "3.ª 12"))
        for (d in 0..2) { cell(RectF((1 + 4 * d) * u, 3 * rh, (5 + 4 * d) * u, 3 * rh + dh), 0x00000000); label(dz[d], (3 + 4 * d) * u, 3 * rh + dh / 2, dp(12f)) }
        // even money
        val words = listOf("1-18", context.say("EVEN", "PAR"), "", "", context.say("ODD", "IMPAR"), "19-36")
        for (k in 0..5) {
            val r = RectF((1 + 2 * k) * u, 3 * rh + dh, (3 + 2 * k) * u, 3 * rh + 2 * dh)
            cell(r, 0x00000000)
            if (k == 2 || k == 3) {
                // red and black as diamonds, like a real layout
                val mx = r.centerX(); val my = r.centerY(); val w = u * 0.7f; val hh = dh * 0.32f
                val path = android.graphics.Path().apply { moveTo(mx - w, my); lineTo(mx, my - hh); lineTo(mx + w, my); lineTo(mx, my + hh); close() }
                p.color = if (k == 2) 0xFFB3263A.toInt() else 0xFF1A1A22.toInt(); cv.drawPath(path, p)
                p.style = Paint.Style.STROKE; p.color = 0xCCD9B46A.toInt(); cv.drawPath(path, p); p.style = Paint.Style.FILL
            } else label(words[k], r.centerX(), r.centerY(), dp(12f))
        }
        // the last number, ringed in gold
        if (lastNumber >= 0) {
            val r = if (lastNumber == 0) RectF(0f, 0f, u, 3 * rh) else RectF((1 + col(lastNumber)) * u, row(lastNumber) * rh, (2 + col(lastNumber)) * u, (row(lastNumber) + 1) * rh)
            r.inset(dp(1.5f), dp(1.5f))
            p.style = Paint.Style.STROKE; p.strokeWidth = dp(2.5f); p.color = Look.GOLD; cv.drawRect(r, p); p.style = Paint.Style.FILL
        }
        // the chips
        val g = game ?: return
        val now = SystemClock.uptimeMillis()
        val sums = LinkedHashMap<String, Pair<Roulette.Spot, Int>>()
        for (b in g.seats[seat.coerceIn(0, g.seats.size - 1)].bets) { val o = sums[b.spot.id]; sums[b.spot.id] = b.spot to ((o?.second ?: 0) + b.amount) }
        val cr = minOf(u, rh) * 0.40f
        for ((id, sp) in sums) {
            val (x, y) = pos(sp.first)
            val flash = if (id == flashId) (1f - (now - flashAt) / 300f).coerceIn(0f, 1f) else 0f
            chip(cv, x, y, cr * (1f + 0.18f * flash), sp.second)
            if (flash > 0f) postInvalidateOnAnimation()
        }
    }

    private fun chip(cv: Canvas, x: Float, y: Float, r: Float, amount: Int) {
        p.style = Paint.Style.FILL
        p.color = when { amount >= 500 -> 0xFF3A3A44.toInt(); amount >= 100 -> 0xFF1E1E26.toInt(); amount >= 50 -> 0xFF8E2A3B.toInt(); else -> 0xFF2D5FB0.toInt() }
        p.setShadowLayer(dp(2f), 0f, dp(1f), 0xAA000000.toInt()); cv.drawCircle(x, y, r, p); p.clearShadowLayer()
        p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.16f; p.color = Color.WHITE
        p.pathEffect = DashPathEffect(floatArrayOf(r * 0.5f, r * 0.4f), 0f); cv.drawCircle(x, y, r * 0.86f, p); p.pathEffect = null
        p.style = Paint.Style.FILL
        tp.color = Color.WHITE; tp.textSize = if (amount >= 1000) r * 0.62f else r * 0.78f
        cv.drawText(if (amount >= 1000) "${amount / 1000}k" else "$amount", x, y + tp.textSize * 0.36f, tp)
    }
}
