package com.metavitae.classiccasino.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.GLES20
import android.opengl.Matrix
import com.metavitae.classiccasino.ArTable
import com.metavitae.classiccasino.engine.Roulette
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * The roulette wheel in real 3D on the table (founder, Nov 23: "Could the roulette be 3D?" -> route 3, native 3D).
 * A wooden bowl with a raised rim, the ball track, eight brass diamonds, the turning head with its numbered band,
 * 37 pockets with brass frets, the cone and the brass turret; a white ball that runs the track, drops, hops and rests,
 * with its own shadow. The felt under it is the same picture as before, laid flat on the table.
 * RouletteView keeps the timing (and the sounds); it writes where things are into the fields below every frame.
 * Units inside the wheel: R = the wheel's radius (0.194 m on the 70 cm felt).
 */
class Wheel3D : Scene3D {
    // ---- written by RouletteView (UI thread), read here (GL thread)
    @Volatile var felt: Bitmap? = null
    @Volatile var feltAlpha = 1f
    @Volatile var showGame = false
    @Volatile var wheelDeg = 0f
    /** the ball: on = shown, deg = where round the wheel (clockwise from the far side), u = 0 on the track .. 1 in the pocket, lift = a hop (R) */
    @Volatile var ballOn = false
    @Volatile var ballDeg = 0f
    @Volatile var ballU = 0f
    @Volatile var ballLift = 0f
    /** the number to show above the wheel once the ball rests, or -1 */
    @Volatile var number = -1
    /** where the felt's middle sits on screen with no Google AR (0 = top, 1 = bottom) */
    @Volatile var liteCy = 0.56f

    companion object {
        const val FW = ArTable.FELT_W; const val FD = ArTable.FELT_D
        /** the felt picture is drawn 8% bigger than the felt, so its shadow has room */
        const val MARGIN = 1.08f
        val RM = 0.42f * FD                    // the wheel's radius in metres (as on the flat felt: 0.42 of its depth)
        val ZC = -0.02f * FD                   // its middle, a little to the far side
        const val BALL = 0.034f
        const val TRACK_R = 0.93f - BALL - 0.004f
        const val POCKET_R = 0.675f
    }

    // ---- what is drawn
    private var ready = false
    private lateinit var feltMesh: Mesh; private lateinit var bowl: Mesh; private lateinit var track: Mesh; private lateinit var diamonds: Mesh
    private lateinit var head: Mesh; private lateinit var cone: Mesh; private lateinit var brass: Mesh; private lateinit var ball: Mesh
    private lateinit var disc: Mesh; private lateinit var label: Mesh
    private val feltTex = Tex(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888))
    private val headTex = Tex(paintHead())
    private val numTex = Tex(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)); private var numShown = -2
    private val wood = Mat.rgb(0x5A2E14, 0f, .30f, .85f)
    private val maple = Mat.rgb(0xB98A55, 0f, .22f, .9f)
    private val coneMat = Mat.rgb(0x8A5428, 0f, .28f, .8f)
    private val brassMat = Mat.rgb(0xE3BC6A, 1f, .22f)
    private val chrome = Mat.rgb(0xDCE0E6, 1f, .12f)
    private val headMat = Mat(1f, 1f, 1f, 0f, .35f, .55f, headTex)
    private val ivory = Mat.rgb(0xF6F3EC, 0f, .12f, 1f)

    private val vp = FloatArray(16); private val table = FloatArray(16); private val eye = FloatArray(3)
    private val base = FloatArray(16); private val mm = FloatArray(16); private val mvp = FloatArray(16); private val tmp = FloatArray(16)
    private val liteV = FloatArray(16); private val liteP = FloatArray(16); private val shift = FloatArray(16); private val pv = FloatArray(16)

    override fun glInit() {
        Shade.init(); feltTex.lost(); headTex.lost(); numTex.lost(); numShown = -2
        if (!ready) { build(); ready = true } else for (m in listOf(feltMesh, bowl, track, diamonds, head, cone, brass, ball, disc, label)) m.lost()
    }

    private fun build() {
        feltMesh = Geo.ground(FW * MARGIN, FD * MARGIN)
        // the bowl: outside, up over the rim, down the inside wall the ball runs against
        bowl = Geo.lathe(listOf(p(1.00f, 0f), p(1.00f, .16f), p(.995f, .195f), p(.98f, .215f), p(.96f, .222f), p(.945f, .216f), p(.935f, .20f), p(.93f, .175f)), 72)
        // the ball track, sloping in and down to the turning head
        track = Geo.lathe(listOf(p(.93f, .175f), p(.92f, .158f), p(.86f, .132f), p(.82f, .116f), p(.805f, .104f)), 72)
        // eight brass diamonds on the slope, standing and lying in turn
        val db = Geo.B(); val box = Geo.box(.055f, .022f, .026f)
        for (k in 0 until 8) { val a = k * 45f + 22.5f; val m = FloatArray(16); Matrix.setIdentityM(m, 0)
            Matrix.rotateM(m, 0, -a, 0f, 1f, 0f); Matrix.translateM(m, 0, 0f, .143f, -.87f); Matrix.rotateM(m, 0, -22f, 1f, 0f, 0f)
            if (k % 2 == 1) Matrix.rotateM(m, 0, 90f, 0f, 1f, 0f); Matrix.rotateM(m, 0, 45f, 0f, 0f, 1f); db.add(box, m) }
        diamonds = db.mesh()
        // the turning head: the numbered band (picture v 0..0.38), a step down, the pockets (v 0.38..1)
        head = Geo.lathe(listOf(p(.805f, .104f, 0f), p(.745f, .092f, .38f), p(.745f, .06f, .38f), p(.60f, .06f, 1f), p(.597f, .085f, 1f)), 74)
        cone = Geo.lathe(listOf(p(.597f, .085f), p(.42f, .118f), p(.22f, .148f), p(.10f, .158f), p(0f, .16f)), 64)
        // brass: the frets between the pockets and the turret with its four arms, all turning with the head
        val bb = Geo.B(); val fret = Geo.box(.009f, .036f, .15f)
        for (i in 0 until Roulette.POCKETS) { val m = FloatArray(16); Matrix.setIdentityM(m, 0)
            Matrix.rotateM(m, 0, -(i + .5f) * (360f / Roulette.POCKETS), 0f, 1f, 0f); Matrix.translateM(m, 0, 0f, .078f, -.672f); bb.add(fret, m) }
        fun put(mesh: Mesh, x: Float, y: Float, z: Float, rz: Float = 0f, ry: Float = 0f) { val m = FloatArray(16); Matrix.setIdentityM(m, 0)
            Matrix.rotateM(m, 0, ry, 0f, 1f, 0f); Matrix.translateM(m, 0, x, y, z); if (rz != 0f) Matrix.rotateM(m, 0, rz, 0f, 0f, 1f); bb.add(mesh, m) }
        put(Geo.cylinder(.08f, .10f, .05f, 32), 0f, .18f, 0f)
        put(Geo.cylinder(.028f, .034f, .13f, 20), 0f, .27f, 0f)
        put(Geo.sphere(.048f), 0f, .345f, 0f)
        val arm = Geo.cylinder(.016f, .016f, .38f, 14); val knob = Geo.sphere(.03f, 14, 10)
        for (k in 0 until 2) put(arm, 0f, .235f, 0f, 90f, k * 90f + 45f)
        for (k in 0 until 4) { val a = Math.toRadians(k * 90.0 + 45.0); put(knob, (sin(a) * .19f).toFloat(), .235f, (-cos(a) * .19f).toFloat()) }
        brass = bb.mesh()
        ball = Geo.sphere(BALL, 18, 12)
        disc = Geo.ground(1f, 1f)
        label = Geo.card(1f, 1f)
    }
    private fun p(r: Float, y: Float, v: Float = 0f) = floatArrayOf(r, y, v)

    /** how high the wheel's surface is at this radius (R), for the ball and its shadow */
    private fun surfaceY(r: Float): Float = when {
        r >= .92f -> .158f
        r >= .86f -> .132f + (r - .86f) / .06f * .026f
        r >= .805f -> .104f + (r - .805f) / .055f * .028f
        r >= .745f -> .092f + (r - .745f) / .06f * .012f
        else -> .06f
    }

    // ------------------------------------------------------------------ the two ways in
    override fun drawAr(vp: FloatArray, table: FloatArray, eye: FloatArray) {
        System.arraycopy(vp, 0, this.vp, 0, 16); System.arraycopy(table, 0, this.table, 0, 16); System.arraycopy(eye, 0, this.eye, 0, 3)
        draw()
    }

    override fun drawLite(w: Int, h: Int) {
        // a fixed tilt, far enough that the felt is 94% of the screen wide, its middle where the felt was tapped
        val aspect = w / h.toFloat().coerceAtLeast(1f); val fov = 40f
        val tanH = tan(Math.toRadians(fov / 2.0)).toFloat() * aspect
        val d = FW / (2f * .94f * tanH); val elev = Math.toRadians(52.0)
        eye[0] = 0f; eye[1] = (d * sin(elev)).toFloat(); eye[2] = (d * cos(elev)).toFloat()
        Matrix.setLookAtM(liteV, 0, eye[0], eye[1], eye[2], 0f, 0f, 0f, 0f, 1f, 0f)
        Matrix.perspectiveM(liteP, 0, fov, aspect, .03f, 30f)
        Matrix.setIdentityM(shift, 0); shift[13] = 1f - 2f * liteCy
        Matrix.multiplyMM(pv, 0, shift, 0, liteP, 0); Matrix.multiplyMM(vp, 0, pv, 0, liteV, 0)
        Matrix.setIdentityM(table, 0)
        draw()
    }

    // ------------------------------------------------------------------ drawing
    private fun draw() {
        if (!ready) return
        GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_CULL_FACE)
        // the felt, flat on the table (no depth written, so nothing fights with it)
        felt?.let { b ->
            if (feltTex.bmp !== b) feltTex.bmp = b
            GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glDepthMask(false)
            Matrix.multiplyMM(mvp, 0, vp, 0, table, 0); picture(feltMesh, feltTex, mvp, feltAlpha)
            GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND)
        }
        if (!showGame) return

        Matrix.setIdentityM(tmp, 0); Matrix.translateM(tmp, 0, 0f, .001f, ZC); Matrix.scaleM(tmp, 0, RM, RM, RM)
        Matrix.multiplyMM(base, 0, table, 0, tmp, 0)
        // the wheel's soft shadow on the felt
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glDepthMask(false)
        shadow(0f, .0f, 0f, 2.5f, .55f)
        GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND)

        GLES20.glUseProgram(Shade.lit); lights()
        drawMesh(bowl, wood, base); drawMesh(track, maple, base); drawMesh(diamonds, chrome, base)
        val spun = FloatArray(16); Matrix.setIdentityM(tmp, 0); Matrix.rotateM(tmp, 0, -wheelDeg, 0f, 1f, 0f); Matrix.multiplyMM(spun, 0, base, 0, tmp, 0)
        drawMesh(head, headMat, spun); drawMesh(cone, coneMat, spun); drawMesh(brass, brassMat, spun)

        // the ball and the little shadow under it
        if (ballOn) {
            val u = ballU.coerceIn(0f, 1f)
            val r = TRACK_R + (POCKET_R - TRACK_R) * u
            val a = Math.toRadians(ballDeg.toDouble()); val x = (r * sin(a)).toFloat(); val z = (-r * cos(a)).toFloat()
            val ground = surfaceY(r)
            Matrix.setIdentityM(tmp, 0); Matrix.translateM(tmp, 0, x, ground + BALL + ballLift, z); Matrix.multiplyMM(mm, 0, base, 0, tmp, 0)
            drawMesh(ball, ivory, mm)
            GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glDepthMask(false)
            shadow(x, ground + .003f, z, BALL * (2.6f + ballLift * 8f), .6f / (1f + ballLift * 12f))
            GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND)
        }
        // the number, standing above the wheel and turned to face you
        val n = number
        if (n >= 0) {
            if (numShown != n) { numTex.bmp = paintNumber(n); numShown = n }
            val m = FloatArray(16); Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, 0f, .78f, 0f)
            val world = FloatArray(16); Matrix.multiplyMM(world, 0, base, 0, m, 0)
            // face the phone: the card's right = across the view, its up = the table's up
            val cx = world[12]; val cy = world[13]; val cz = world[14]
            var fx = eye[0] - cx; var fz = eye[2] - cz; val l = sqrt(fx * fx + fz * fz).coerceAtLeast(1e-5f); fx /= l; fz /= l
            val upx = table[4]; val upy = table[5]; val upz = table[6]
            val s = RM * .46f
            val bb = floatArrayOf(fz * s, 0f, -fx * s, 0f, upx * s, upy * s, upz * s, 0f, fx, 0f, fz, 0f, cx, cy, cz, 1f)
            Matrix.multiplyMM(mvp, 0, vp, 0, bb, 0)
            GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            picture(label, numTex, mvp, 1f)
            GLES20.glDisable(GLES20.GL_BLEND)
        }
    }

    private fun lights() {
        val p = Shade.lit
        GLES20.glUniform3f(Shade.u(p, "uEye"), eye[0], eye[1], eye[2])
        val k = floatArrayOf(.15f, 1f, .45f, 0f); val kw = FloatArray(4); Matrix.multiplyMV(kw, 0, table, 0, k, 0)
        val l = sqrt(kw[0] * kw[0] + kw[1] * kw[1] + kw[2] * kw[2]).coerceAtLeast(1e-5f)
        GLES20.glUniform3f(Shade.u(p, "uKey"), kw[0] / l, kw[1] / l, kw[2] / l)
        GLES20.glUniform3f(Shade.u(p, "uKeyCol"), 1.5f, 1.4f, 1.25f)
        GLES20.glUniform1f(Shade.u(p, "uExp"), 1.05f)
    }
    private fun drawMesh(mesh: Mesh, m: Mat, model: FloatArray) {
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
    /** a soft dark spot lying at (x, y, z) in the wheel's units, d across */
    private fun shadow(x: Float, y: Float, z: Float, d: Float, a: Float) {
        val p = Shade.flat; GLES20.glUseProgram(p)
        Matrix.setIdentityM(tmp, 0); Matrix.translateM(tmp, 0, x, y, z); Matrix.scaleM(tmp, 0, d, 1f, d)
        Matrix.multiplyMM(mm, 0, base, 0, tmp, 0); Matrix.multiplyMM(mvp, 0, vp, 0, mm, 0)
        GLES20.glUniformMatrix4fv(Shade.u(p, "uMVP"), 1, false, mvp, 0); GLES20.glUniform4f(Shade.u(p, "uC"), 0f, 0f, 0f, a)
        val aP = Shade.a(p, "aP"); val aT = Shade.a(p, "aT"); disc.bind(aP, -1, aT); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, disc.count); off(aP, -1, aT)
    }
    private fun off(a: Int, b: Int, c: Int) { if (a >= 0) GLES20.glDisableVertexAttribArray(a); if (b >= 0) GLES20.glDisableVertexAttribArray(b); if (c >= 0) GLES20.glDisableVertexAttribArray(c); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0) }

    // ------------------------------------------------------------------ pictures, painted once
    /**
     * The head's picture, all the way round (u = angle): the numbered band on the outside (v 0..0.38) and the pocket
     * floors (v 0.38..1), red, black and the green zero, with thin gold lines. The band is about 4 times wider in the
     * world than in the picture, so the numbers are painted squeezed and come out right.
     */
    private fun paintHead(): Bitmap {
        val w = 2048; val h = 256; val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(bmp)
        val pp = Paint(Paint.ANTI_ALIAS_FLAG); val cell = w / Roulette.POCKETS.toFloat(); val band = h * .38f
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER; textSize = band * .7f; textScaleX = .26f }
        for (i in 0 until Roulette.POCKETS) {
            val n = Roulette.WHEEL[i]
            val col = if (n == 0) 0xFF1F8A5B.toInt() else if (Roulette.red(n)) 0xFFB3263A.toInt() else 0xFF17171E.toInt()
            for (shift in floatArrayOf(0f, w.toFloat(), -w.toFloat())) {
                val x0 = (i - .5f) * cell + shift
                if (x0 > w || x0 + cell < 0) continue
                pp.color = col; c.drawRect(x0, 0f, x0 + cell, band, pp)
                pp.color = darker(col); c.drawRect(x0, band, x0 + cell, h.toFloat(), pp)
                c.drawText("$n", x0 + cell / 2, band * .78f, tp)
                pp.color = 0xFFD9B46A.toInt(); c.drawRect(x0 - 1.5f, 0f, x0 + 1.5f, band, pp)
            }
        }
        pp.color = 0xFFD9B46A.toInt(); c.drawRect(0f, band - 3f, w.toFloat(), band + 1f, pp); c.drawRect(0f, 0f, w.toFloat(), 3f, pp)
        return bmp
    }
    private fun darker(c: Int): Int { val r = ((c shr 16) and 255) * 3 / 4; val g = ((c shr 8) and 255) * 3 / 4; val b = (c and 255) * 3 / 4; return (0xFF shl 24) or (r shl 16) or (g shl 8) or b }

    /** the number in a round chip of its colour with a gold ring, on a see-through picture */
    private fun paintNumber(n: Int): Bitmap {
        val s = 256; val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); val pp = Paint(Paint.ANTI_ALIAS_FLAG)
        pp.color = if (n == 0) 0xFF1F8A5B.toInt() else if (Roulette.red(n)) 0xFFB3263A.toInt() else 0xFF1A1A22.toInt()
        pp.setShadowLayer(10f, 0f, 5f, 0xAA000000.toInt()); c.drawCircle(s / 2f, s / 2f, s * .40f, pp); pp.clearShadowLayer()
        pp.style = Paint.Style.STROKE; pp.strokeWidth = s * .035f; pp.color = 0xFFD9B46A.toInt(); c.drawCircle(s / 2f, s / 2f, s * .40f, pp)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER; textSize = s * .40f }
        c.drawText("$n", s / 2f, s / 2f + tp.textSize * .36f, tp)
        return bmp
    }
}
