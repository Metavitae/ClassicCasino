package com.metavitae.classiccasino.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.opengl.Matrix

/**
 * Backgammon in real 3D on the felt: an open walnut case with a cream leather field, burgundy and black points edged
 * in gold, ivory and deep red checkers (dark edges) with a turned bevel, and two ivory dice with real pips that tumble when rolled.
 * BackgammonView decides where every checker and die is (and the glides); this only draws.
 */
class Backgammon3D : Board3D() {
    /** a checker: y = the height of its underside (on the field FIELD_Y + layers, on the felt from 0), shadow = it lies on something */
    class Checker(val white: Boolean, val x: Float, val y: Float, val z: Float, val shadow: Boolean = true)
    /** a die: its number on top, where, turned (degrees, for the tumble), and whether it is used up */
    class Die(val value: Int, val x: Float, val z: Float, val rx: Float, val ry: Float, val rz: Float, val lift: Float, val used: Boolean)
    /** a glow: kind 0 = picked up (gold), 1 = can go here (teal), at x, z, size w x d */
    class Mark(val kind: Int, val x: Float, val z: Float, val w: Float, val d: Float)

    @Volatile var checkers: List<Checker> = emptyList()
    @Volatile var dice: List<Die> = emptyList()
    @Volatile var marks: List<Mark> = emptyList()

    /** taps: every checker, so touching a stack from any angle picks its point */
    override fun picks(): List<Pick> = checkers.map { Pick(it.x, it.z, it.y, it.y + CT, CH / 2) }
    override fun topY() = FIELD_Y

    companion object {
        const val W = 0.56f; const val D = 0.40f; const val H = 0.02f
        const val RAIL = 0.016f; const val BAR = 0.036f
        val PW = (W - 2 * RAIL - BAR) / 12f
        const val CH = 0.037f          // a checker's width
        const val CT = 0.0075f         // and thickness
        const val DIE = 0.03f
        val FIELD_D = D - 2 * RAIL
        /** where the field's top is */
        const val FIELD_Y = H * 0.55f
    }

    private lateinit var case: Mesh; private lateinit var barMesh: Mesh; private lateinit var checker: Mesh
    private lateinit var dieBody: Mesh; private lateinit var pips: Mesh; private lateinit var cap: Mesh
    private val fieldTex = Tex(paintField())
    private val walnut = Mat.rgb(0x4E3020, 0f, .33f, .75f)
    private val ivory = Mat.rgb(0xF6F0E2, 0f, .3f, .7f)
    private val ivoryEdge = Mat.rgb(0x3A2416, 0f, .32f, .7f)
    private val red = Mat.rgb(0xA61E2C, 0f, .28f, .85f)
    private val redEdge = Mat.rgb(0x2A0B10, 0f, .3f, .8f)
    private val dieMat = Mat.rgb(0xF4EEE2, 0f, .22f, .9f)
    private val pipMat = Mat.rgb(0x1A1A22, 0f, .4f, .3f)
    private val brass = Mat.rgb(0xD9B46A, 1f, .3f)

    override fun glReady(first: Boolean) {
        fieldTex.lost()
        if (first) {
            // the case: four rails round a lower field, and the bar down the middle
            val b = Geo.B()
            fun boxAt(w: Float, h: Float, d: Float, x: Float, y: Float, z: Float) { val m = FloatArray(16); Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); b.add(Geo.box(w, h, d), m) }
            boxAt(W, H * .5f, D, 0f, H * .25f, 0f)                                  // the floor
            boxAt(W, H, RAIL, 0f, H / 2, -D / 2 + RAIL / 2); boxAt(W, H, RAIL, 0f, H / 2, D / 2 - RAIL / 2)
            boxAt(RAIL, H, D, -W / 2 + RAIL / 2, H / 2, 0f); boxAt(RAIL, H, D, W / 2 - RAIL / 2, H / 2, 0f)
            case = b.mesh()
            val bb = Geo.B(); val m = FloatArray(16); Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, 0f, H / 2, 0f); bb.add(Geo.box(BAR, H, D), m); barMesh = bb.mesh()
            checker = Geo.lathe(Board3D.outline(1f, 0f, 0f, .47f, 0f, .5f, .12f, .5f, .78f, .46f, 1f, .38f, 1f, .36f, .9f, 0f, .9f), 36)
            // the face on top, inside a dark edge ring, so each colour reads from any angle
            cap = Geo.lathe(Board3D.outline(1f, 0f, .9f, .41f, .9f, .41f, 1.02f, .37f, 1.04f, 0f, 1.04f), 36)
            dieBody = Geo.box(DIE, DIE, DIE)
            pips = pipMesh()
            hinge = Geo.box(.012f, .003f, .03f)
        } else { cap.lost(); case.lost(); barMesh.lost(); checker.lost(); dieBody.lost(); pips.lost(); hinge.lost() }
    }

    override fun drawGame() {
        // shadow under the case, the case, the field picture, the bar
        blend(true); softDisc(.008f, .0004f, .014f, W * 1.16f, D * 1.25f, 0f, 0f, 0f, .5f); blend(false)
        beginLit()
        lit(case, walnut, place(0f, 0f, 0f))
        flatPicture(fieldTex, 0f, FIELD_Y - H * .5f + H * .5f + .0003f, 0f, W - 2 * RAIL, FIELD_D, 0f, 1f)
        beginLit()
        lit(barMesh, walnut, place(0f, 0f, 0f))
        // brass hinges on the bar
        for (z in floatArrayOf(-D * .3f, D * .3f)) lit(hinge, brass, place(0f, H + .0015f, z))
        // glows and shadows
        blend(true)
        for (m in marks) {
            if (m.kind == 0) softDisc(m.x, FIELD_Y + .0006f, m.z, m.w, m.d, .85f, .7f, .35f, .7f)
            else softDisc(m.x, FIELD_Y + .0006f, m.z, m.w, m.d, .37f, .82f, .77f, .75f)
        }
        for (c in checkers) if (c.shadow) softDisc(c.x + .002f, (if (c.y >= FIELD_Y - .001f) FIELD_Y else 0f) + .0008f, c.z + .003f, CH * 1.25f, CH * 1.25f, 0f, 0f, 0f, .45f)
        for (d in dice) softDisc(d.x + .002f, FIELD_Y + .0009f, d.z + .004f, DIE * 1.6f / (1f + d.lift * 30f), DIE * 1.6f / (1f + d.lift * 30f), 0f, 0f, 0f, .5f)
        blend(false)
        beginLit()
        for (c in checkers) {
            val m = place(c.x, c.y, c.z, 0f, CH, CT, CH)
            lit(checker, if (c.white) ivoryEdge else redEdge, m); lit(cap, if (c.white) ivory else red, m)
        }
        for (d in dice) {
            val y = FIELD_Y + DIE / 2 + d.lift
            val m = dieModel(d, y)
            lit(dieBody, if (d.used) Mat.rgb(0xB9B2A4, 0f, .3f, .5f) else dieMat, m)
            lit(pips, pipMat, m)
        }
    }

    private lateinit var hinge: Mesh

    /** a die turned so `value` is on top, plus its tumble */
    private fun dieModel(d: Die, y: Float): FloatArray {
        Matrix.setIdentityM(tmp, 0); Matrix.translateM(tmp, 0, d.x, y, d.z)
        Matrix.rotateM(tmp, 0, d.ry, 0f, 1f, 0f); Matrix.rotateM(tmp, 0, d.rx, 1f, 0f, 0f); Matrix.rotateM(tmp, 0, d.rz, 0f, 0f, 1f)
        when (d.value) { 6 -> Matrix.rotateM(tmp, 0, 180f, 1f, 0f, 0f); 2 -> Matrix.rotateM(tmp, 0, -90f, 1f, 0f, 0f); 5 -> Matrix.rotateM(tmp, 0, 90f, 1f, 0f, 0f)
            3 -> Matrix.rotateM(tmp, 0, 90f, 0f, 0f, 1f); 4 -> Matrix.rotateM(tmp, 0, -90f, 0f, 0f, 1f) }
        val out = FloatArray(16); Matrix.multiplyMM(out, 0, table, 0, tmp, 0); return out
    }

    /** the pips of a real die: 1 on top, 6 under, 2 at the front, 5 at the back, 3 right, 4 left */
    private fun pipMesh(): Mesh {
        val b = Geo.B(); val s = DIE / 2; val o = DIE * .27f
        val dot = Geo.sphere(DIE * .085f, 8, 6)
        fun put(face: Int, u: Float, v: Float) {
            val m = FloatArray(16); Matrix.setIdentityM(m, 0)
            when (face) {
                0 -> Matrix.translateM(m, 0, u, s, v); 1 -> Matrix.translateM(m, 0, u, -s, v)
                2 -> Matrix.translateM(m, 0, u, v, s); 3 -> Matrix.translateM(m, 0, u, v, -s)
                4 -> Matrix.translateM(m, 0, s, u, v); 5 -> Matrix.translateM(m, 0, -s, u, v)
            }
            Matrix.scaleM(m, 0, if (face >= 4) .45f else 1f, if (face <= 1) .45f else 1f, if (face == 2 || face == 3) .45f else 1f)
            b.add(dot, m)
        }
        fun layout(face: Int, n: Int) {
            val pts = when (n) {
                1 -> listOf(0f to 0f); 2 -> listOf(-o to -o, o to o); 3 -> listOf(-o to -o, 0f to 0f, o to o)
                4 -> listOf(-o to -o, o to -o, -o to o, o to o); 5 -> listOf(-o to -o, o to -o, 0f to 0f, -o to o, o to o)
                else -> listOf(-o to -o, -o to 0f, -o to o, o to -o, o to 0f, o to o)
            }
            for ((u, v) in pts) put(face, u, v)
        }
        layout(0, 1); layout(1, 6); layout(2, 2); layout(3, 5); layout(4, 3); layout(5, 4)
        return b.mesh()
    }

    // ------------------------------------------------------------------ the field: cream leather, 24 points edged in gold
    private fun paintField(): Bitmap {
        val n = 1024; val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val c = Canvas(bmp)
        val fw = W - 2 * RAIL; val sx = n / fw; val sz = n / FIELD_D
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, n.toFloat(), intArrayOf(0xFF1F4D3C.toInt(), 0xFF183F31.toInt(), 0xFF1F4D3C.toInt()), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, n.toFloat(), n.toFloat(), p); p.shader = null
        val len = FIELD_D * .42f
        for (i in 0 until 12) {
            val half = if (i < 6) 0 else 1
            val x0 = (i * PW + half * BAR) * sx; val x1 = x0 + PW * sx
            for (row in 0..1) {
                val dark = (i + row) % 2 == 0
                val path = Path()
                if (row == 0) { path.moveTo(x0, 0f); path.lineTo(x1, 0f); path.lineTo((x0 + x1) / 2, len * sz) }
                else { path.moveTo(x0, n.toFloat()); path.lineTo(x1, n.toFloat()); path.lineTo((x0 + x1) / 2, n - len * sz) }
                path.close()
                p.style = Paint.Style.FILL; p.color = if (dark) 0xFF17130F.toInt() else 0xFFC9A66B.toInt(); c.drawPath(path, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f; p.color = 0xFFD9B46A.toInt(); c.drawPath(path, p); p.style = Paint.Style.FILL
            }
        }
        // the bar's gap in the middle of the picture is under the bar itself
        p.color = 0xFF3B2618.toInt(); c.drawRect(6 * PW * sx, 0f, (6 * PW + BAR) * sx, n.toFloat(), p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = 0xFFD9B46A.toInt(); c.drawRect(RectF(2f, 2f, n - 2f, n - 2f), p)
        return bmp
    }
}
