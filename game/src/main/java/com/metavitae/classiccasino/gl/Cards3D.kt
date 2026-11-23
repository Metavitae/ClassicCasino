package com.metavitae.classiccasino.gl

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.opengl.GLES20
import android.opengl.Matrix
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Blackjack's and Hold'em's table in real 3D (founder, Nov 23: "start the 3D cards"), on the Roulette wheel's base.
 * Each game keeps its own layout and timing (TableView, HoldemView): while it draws, FeltView hands over every card
 * and chip stack instead of painting them (see FeltView.rec), and they are drawn here: cards lying on the felt with
 * their shadows, turning over on their long edge, chips as real stacks. The words (totals, names, the pot) stay on
 * the see-through view on top, laid on the table the same way.
 */
class Cards3D : Scene3D {
    /** one card or one stack, in metres on the felt (x across, z toward you); order = which lies on top */
    class Item(val chips: Boolean, val x: Float, val z: Float, val w: Float, val h: Float, val card: Int, val faceUp: Boolean, val sx: Float, val rot: Float, val bet: Int)

    // ---- written by FeltView (UI thread), read here (GL thread)
    @Volatile var felt: Bitmap? = null
    @Volatile var feltAlpha = 1f
    @Volatile var showGame = false
    @Volatile var items: List<Item> = emptyList()
    @Volatile var liteCy = 0.56f
    /** the card sheet: 16 x 5 cells of 128 x 182 (cards 0-51, then the back at 52), painted by FeltView */
    @Volatile var sheet: Bitmap? = null

    companion object {
        const val CELL_W = 128; const val CELL_H = 182; const val COLS = 16
        const val SHEET_W = 2048; const val SHEET_H = 1024
        /** the card inside its cell (the rest is room for nothing) */
        const val CARD_PX_W = 120f; const val CARD_PX_H = 170f
        const val BACK = 52
    }

    private var ready = false
    private lateinit var feltMesh: Mesh; private lateinit var plane: Mesh; private lateinit var chip: Mesh; private lateinit var disc: Mesh
    private val feltTex = Tex(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888))
    private val sheetTex = Tex(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888))
    private val shadowTex = Tex(paintShadow())
    private val chipCols = intArrayOf(0x2D5FB0, 0x8E2A3B, 0x1E1E26, 0x2B2B33)
    private val chipTex = Array(4) { Tex(paintChip(chipCols[it])) }
    private val chipMats = Array(4) { Mat(1f, 1f, 1f, 0f, .38f, .45f, chipTex[it]) }

    private val vp = FloatArray(16); private val table = FloatArray(16); private val eye = FloatArray(3)
    private val mm = FloatArray(16); private val mvp = FloatArray(16); private val tmp = FloatArray(16); private val key = FloatArray(4)

    override fun glInit() {
        Shade.init(); feltTex.lost(); sheetTex.lost(); shadowTex.lost(); chipTex.forEach { it.lost() }
        if (!ready) {
            feltMesh = Geo.ground(Wheel3D.FW * Wheel3D.MARGIN, Wheel3D.FD * Wheel3D.MARGIN)
            plane = Geo.ground(1f, 1f)
            // a chip 1 wide (radius .5) and .11 thick: the top's picture in the middle, the edge's stripes round the side
            chip = Geo.lathe(listOf(floatArrayOf(0f, .11f, 0f), floatArrayOf(.47f, .11f, .78f), floatArrayOf(.5f, .1f, .82f), floatArrayOf(.5f, .01f, .98f), floatArrayOf(.47f, 0f, 1f), floatArrayOf(0f, 0f, 1f)), 40)
            disc = Geo.ground(1f, 1f)
            ready = true
        } else for (m in listOf(feltMesh, plane, chip, disc)) m.lost()
    }

    override fun drawAr(vp: FloatArray, table: FloatArray, eye: FloatArray) {
        System.arraycopy(vp, 0, this.vp, 0, 16); System.arraycopy(table, 0, this.table, 0, 16); System.arraycopy(eye, 0, this.eye, 0, 3)
        draw()
    }
    override fun drawLite(w: Int, h: Int) { LiteCam.make(w, h, liteCy, vp, eye); Matrix.setIdentityM(table, 0); draw() }

    private fun draw() {
        if (!ready) return
        GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_CULL_FACE)
        felt?.let { b ->
            if (feltTex.bmp !== b) feltTex.bmp = b
            blend(true); Matrix.multiplyMM(mvp, 0, vp, 0, table, 0); picture(feltMesh, feltTex, mvp, feltAlpha); blend(false)
        }
        if (!showGame) return
        val list = items
        sheet?.let { if (sheetTex.bmp !== it) sheetTex.bmp = it } ?: return
        // where the light comes from, on the table (for the cards' own shading)
        val kw = FloatArray(4); Matrix.multiplyMV(kw, 0, table, 0, floatArrayOf(.15f, 1f, .45f, 0f), 0)
        val kl = sqrt(kw[0] * kw[0] + kw[1] * kw[1] + kw[2] * kw[2]).coerceAtLeast(1e-5f); key[0] = kw[0] / kl; key[1] = kw[1] / kl; key[2] = kw[2] / kl

        // 1. the shadows, softly on the felt
        blend(true)
        for ((i, it) in list.withIndex()) {
            if (it.chips) { val lay = layers(it.bet); softDisc(it.x + it.w * .06f, .0004f, it.z + it.w * .08f, it.w * (1.25f + lay * .04f), .5f) }
            else { val lift = lift(it); shadowCard(it, .0003f + i * 0.00001f, .42f / (1f + lift * 60f), lift) }
        }
        blend(false)
        // 2. the cards and the chips, each a little above the one drawn before it
        for ((i, it) in list.withIndex()) {
            val y = .0008f + i * .0006f
            if (it.chips) drawStack(it, y) else drawCard(it, y)
        }
    }

    /** how far a card has turned over: 0 face up, 180 face down, the turn in between */
    private fun turn(it: Item): Float { val a = Math.toDegrees(acos(it.sx.coerceIn(0f, 1f).toDouble())).toFloat(); return if (it.faceUp) a else 180f - a }
    private fun lift(it: Item): Float = sin(Math.toRadians(turn(it).toDouble())).toFloat() * it.w / 2f

    private fun drawCard(it: Item, y: Float) {
        val tr = turn(it)
        Matrix.setIdentityM(tmp, 0); Matrix.translateM(tmp, 0, it.x, y + lift(it), it.z); Matrix.rotateM(tmp, 0, -it.rot, 0f, 1f, 0f)
        Matrix.rotateM(tmp, 0, tr, 0f, 0f, 1f)
        val base = FloatArray(16); Matrix.multiplyMM(base, 0, table, 0, tmp, 0)
        // the face, on top; the back, under it (turned over)
        val up = cos(Math.toRadians(tr.toDouble())).toFloat()
        side(base, it, if (it.card < 0) BACK else it.card, .00012f, false, up)
        side(base, it, BACK, -.00012f, true, -up)
    }
    private fun side(base: FloatArray, it: Item, cell: Int, dy: Float, flip: Boolean, facing: Float) {
        Matrix.setIdentityM(mm, 0); Matrix.translateM(mm, 0, 0f, dy, 0f); if (flip) Matrix.rotateM(mm, 0, 180f, 0f, 0f, 1f); Matrix.scaleM(mm, 0, it.w, 1f, it.h)
        val m = FloatArray(16); Matrix.multiplyMM(m, 0, base, 0, mm, 0); Matrix.multiplyMM(mvp, 0, vp, 0, m, 0)
        // paper: lit by the key light, a little dim when it faces away
        val nx = m[4]; val ny = m[5]; val nz = m[6]; val nl = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
        val d = ((nx * key[0] + ny * key[1] + nz * key[2]) / nl).coerceIn(0f, 1f)
        val shade = (.62f + .42f * d) * (if (facing < -.05f) .7f else 1f)
        val p = Shade.card; GLES20.glUseProgram(p)
        sheetTex.bind(0); GLES20.glUniform1i(Shade.u(p, "uTex"), 0); GLES20.glUniform1f(Shade.u(p, "uShade"), shade.coerceAtMost(1.1f))
        val col = cell % COLS; val row = cell / COLS
        val u0 = (col * CELL_W + (CELL_W - CARD_PX_W) / 2f) / SHEET_W; val v0 = (row * CELL_H + (CELL_H - CARD_PX_H) / 2f) / SHEET_H
        GLES20.glUniform4f(Shade.u(p, "uRect"), u0, v0, CARD_PX_W / SHEET_W, CARD_PX_H / SHEET_H)
        GLES20.glUniformMatrix4fv(Shade.u(p, "uMVP"), 1, false, mvp, 0)
        val aP = Shade.a(p, "aP"); val aT = Shade.a(p, "aT"); plane.bind(aP, -1, aT); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, plane.count); off(aP, -1, aT)
    }
    private fun shadowCard(it: Item, y: Float, a: Float, lift: Float) {
        val off = .004f + lift * .25f
        Matrix.setIdentityM(tmp, 0); Matrix.translateM(tmp, 0, it.x + off * .5f, y, it.z + off); Matrix.rotateM(tmp, 0, -it.rot, 0f, 1f, 0f)
        val sx = (it.sx.coerceIn(.05f, 1f)); Matrix.scaleM(tmp, 0, it.w * 1.22f * sx + it.w * .2f, 1f, it.h * 1.16f)
        Matrix.multiplyMM(mm, 0, table, 0, tmp, 0); Matrix.multiplyMM(mvp, 0, vp, 0, mm, 0)
        picture(plane, shadowTex, mvp, a)
    }

    private fun layers(bet: Int) = (bet / 50).coerceIn(1, 5)
    private fun drawStack(it: Item, y: Float) {
        val n = layers(it.bet); val c = when { it.bet >= 500 -> 3; it.bet >= 100 -> 2; it.bet >= 50 -> 1; else -> 0 }
        val d = it.w; val t = d * .11f
        GLES20.glUseProgram(Shade.lit); lights()
        for (k in 0 until n) {
            Matrix.setIdentityM(tmp, 0)
            // a real stack is never quite straight
            val wob = ((k * 7 + it.bet) % 5 - 2) * d * .012f
            Matrix.translateM(tmp, 0, it.x + wob, y + k * t, it.z - wob * .6f); Matrix.rotateM(tmp, 0, (k * 47 + it.bet % 90).toFloat(), 0f, 1f, 0f); Matrix.scaleM(tmp, 0, d, d, d)
            Matrix.multiplyMM(mm, 0, table, 0, tmp, 0); litMesh(chip, chipMats[c], mm)
        }
    }

    private fun lights() {
        val p = Shade.lit
        GLES20.glUniform3f(Shade.u(p, "uEye"), eye[0], eye[1], eye[2]); GLES20.glUniform3f(Shade.u(p, "uKey"), key[0], key[1], key[2])
        GLES20.glUniform3f(Shade.u(p, "uKeyCol"), 1.5f, 1.4f, 1.25f); GLES20.glUniform1f(Shade.u(p, "uExp"), 1.05f)
    }
    private fun litMesh(mesh: Mesh, m: Mat, model: FloatArray) {
        val p = Shade.lit
        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0)
        GLES20.glUniformMatrix4fv(Shade.u(p, "uMVP"), 1, false, mvp, 0); GLES20.glUniformMatrix4fv(Shade.u(p, "uM"), 1, false, model, 0)
        GLES20.glUniform3f(Shade.u(p, "uCol"), m.r, m.g, m.b); GLES20.glUniform1f(Shade.u(p, "uMetal"), m.metal)
        GLES20.glUniform1f(Shade.u(p, "uRough"), m.rough); GLES20.glUniform1f(Shade.u(p, "uCoat"), m.coat)
        val tx = m.tex
        if (tx != null) { tx.bind(0); GLES20.glUniform1i(Shade.u(p, "uTex"), 0); GLES20.glUniform1f(Shade.u(p, "uUseTex"), 1f) } else GLES20.glUniform1f(Shade.u(p, "uUseTex"), 0f)
        val aP = Shade.a(p, "aP"); val aN = Shade.a(p, "aN"); val aT = Shade.a(p, "aT")
        mesh.bind(aP, aN, aT); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.count); off(aP, aN, aT)
    }
    private fun picture(mesh: Mesh, t: Tex, mvp: FloatArray, alpha: Float) {
        val p = Shade.tex; GLES20.glUseProgram(p)
        t.bind(0); GLES20.glUniform1i(Shade.u(p, "uTex"), 0); GLES20.glUniform1f(Shade.u(p, "uA"), alpha)
        GLES20.glUniformMatrix4fv(Shade.u(p, "uMVP"), 1, false, mvp, 0)
        val aP = Shade.a(p, "aP"); val aT = Shade.a(p, "aT"); mesh.bind(aP, -1, aT); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.count); off(aP, -1, aT)
    }
    private fun softDisc(x: Float, y: Float, z: Float, d: Float, a: Float) {
        val p = Shade.flat; GLES20.glUseProgram(p)
        Matrix.setIdentityM(tmp, 0); Matrix.translateM(tmp, 0, x, y, z); Matrix.scaleM(tmp, 0, d, 1f, d)
        Matrix.multiplyMM(mm, 0, table, 0, tmp, 0); Matrix.multiplyMM(mvp, 0, vp, 0, mm, 0)
        GLES20.glUniformMatrix4fv(Shade.u(p, "uMVP"), 1, false, mvp, 0); GLES20.glUniform4f(Shade.u(p, "uC"), 0f, 0f, 0f, a)
        val aP = Shade.a(p, "aP"); val aT = Shade.a(p, "aT"); disc.bind(aP, -1, aT); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, disc.count); off(aP, -1, aT)
    }
    private fun blend(on: Boolean) {
        if (on) { GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glDepthMask(false) }
        else { GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND) }
    }
    private fun off(a: Int, b: Int, c: Int) { if (a >= 0) GLES20.glDisableVertexAttribArray(a); if (b >= 0) GLES20.glDisableVertexAttribArray(b); if (c >= 0) GLES20.glDisableVertexAttribArray(c); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0) }

    // ------------------------------------------------------------------ pictures, painted once
    /** a card's soft shadow: a blurred round-cornered card shape */
    private fun paintShadow(): Bitmap {
        val b = Bitmap.createBitmap(128, 256, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt(); maskFilter = BlurMaskFilter(14f, BlurMaskFilter.Blur.NORMAL) }
        c.drawRoundRect(RectF(18f, 24f, 110f, 232f), 12f, 12f, p); return b
    }
    /**
     * A chip's picture all the way round (u = angle, v = from the middle of the top out and down the edge):
     * the colour, a dashed gold ring near the rim and white stripes on the edge, like a real casino chip.
     */
    private fun paintChip(col: Int): Bitmap {
        val w = 256; val h = 64; val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG); p.color = 0xFF000000.toInt() or col; c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        // a lighter inlay in the middle
        p.color = 0x22FFFFFF; c.drawRect(0f, 0f, w.toFloat(), h * .45f, p)
        // the dashed gold ring (v .58 - .68)
        p.color = 0xFFD9B46A.toInt(); for (k in 0 until 16) { val x0 = k * w / 16f; c.drawRect(x0, h * .58f, x0 + w / 16f * .62f, h * .68f, p) }
        // white stripes on the edge (v .82 - .98)
        p.color = 0xFFF2EEE6.toInt(); for (k in 0 until 8) { val x0 = k * w / 8f; c.drawRect(x0, h * .80f, x0 + w / 8f * .32f, h * .99f, p) }
        return b
    }
}
