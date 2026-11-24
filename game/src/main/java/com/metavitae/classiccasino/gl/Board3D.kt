package com.metavitae.classiccasino.gl

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.Matrix
import kotlin.math.sqrt

/**
 * What the board games (Chess, Backgammon, Domino) share in real 3D: the felt on the table, lights, lit shapes,
 * soft shadows and glows. The same drawing as the cards and the wheel (Rumble's shading), so every game in the
 * app looks like one set. Each game says what stands on its board in [drawGame]. Metres: x across, y up, z toward you.
 */
abstract class Board3D : Scene3D {
    @Volatile var felt: Bitmap? = null
    @Volatile var feltAlpha = 1f
    @Volatile var showGame = false
    @Volatile var liteCy = 0.56f

    private var ready = false
    private lateinit var feltMesh: Mesh
    protected lateinit var disc: Mesh
    protected lateinit var quad: Mesh
    private val feltTex = Tex(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888))

    protected val vp = FloatArray(16); protected val table = FloatArray(16); protected val eye = FloatArray(3)
    protected val mm = FloatArray(16); protected val mvp = FloatArray(16); protected val tmp = FloatArray(16)
    protected val key = FloatArray(3)

    /** make shapes the first time (first = true), or tell them the GL picture was made again */
    protected abstract fun glReady(first: Boolean)
    protected abstract fun drawGame()

    final override fun glInit() {
        Shade.init(); feltTex.lost()
        if (!ready) {
            feltMesh = Geo.ground(Wheel3D.FW * Wheel3D.MARGIN, Wheel3D.FD * Wheel3D.MARGIN)
            disc = Geo.ground(1f, 1f); quad = Geo.ground(1f, 1f)
            glReady(true); ready = true
        } else { feltMesh.lost(); disc.lost(); quad.lost(); glReady(false) }
    }
    final override fun drawAr(vp: FloatArray, table: FloatArray, eye: FloatArray) {
        System.arraycopy(vp, 0, this.vp, 0, 16); System.arraycopy(table, 0, this.table, 0, 16); System.arraycopy(eye, 0, this.eye, 0, 3)
        draw()
    }
    final override fun drawLite(w: Int, h: Int) { LiteCam.make(w, h, liteCy, vp, eye); Matrix.setIdentityM(table, 0); draw() }

    // ------------------------------------------------------------------ taps: what your finger is on, the way you see it
    /** something a tap can hit: a standing shape round (x, z) from y0 up to y1, r wide; a hit tells the game (x, z) */
    class Pick(val x: Float, val z: Float, val y0: Float, val y1: Float, val r: Float)
    /** the shapes a tap can hit (the game's own pieces); a miss falls through to the board's top */
    protected open fun picks(): List<Pick> = emptyList()
    /** the height of the board's playing top, where a tap that hits no piece lands */
    protected open fun topY(): Float = 0f
    private val pickLock = Any(); private val pickM = FloatArray(16); private var pickW = 0; private var pickH = 0
    private val vpI = IntArray(4)

    /**
     * Where a tap at screen (sx, sy) lands, in metres on the felt, as seen in the 3D picture last drawn: on the piece
     * the finger covers (so a standing piece's head counts, from any angle), else on the board's top. Null = nothing drawn yet.
     */
    fun pick(sx: Float, sy: Float): FloatArray? {
        val inv = FloatArray(16); val w: Int; val h: Int
        synchronized(pickLock) { if (pickW == 0 || !Matrix.invertM(inv, 0, pickM, 0)) return null; w = pickW; h = pickH }
        val nx = sx / w * 2f - 1f; val ny = 1f - sy / h * 2f
        val a = FloatArray(4); val b = FloatArray(4)
        Matrix.multiplyMV(a, 0, inv, 0, floatArrayOf(nx, ny, -1f, 1f), 0); Matrix.multiplyMV(b, 0, inv, 0, floatArrayOf(nx, ny, 1f, 1f), 0)
        if (a[3] == 0f || b[3] == 0f) return null
        val ox = a[0] / a[3]; val oy = a[1] / a[3]; val oz = a[2] / a[3]
        val dx = b[0] / b[3] - ox; val dy = b[1] / b[3] - oy; val dz = b[2] / b[3] - oz
        // the nearest piece the ray passes through (an upright cylinder, a little wider than the piece: fingers are big)
        var best: Pick? = null; var bt = Float.MAX_VALUE
        val aa = dx * dx + dz * dz
        for (pk in picks()) {
            val r = pk.r * 1.3f
            val ex = ox - pk.x; val ez = oz - pk.z
            var t = Float.MAX_VALUE
            if (aa > 1e-12f) {
                val bb = 2f * (ex * dx + ez * dz); val cc = ex * ex + ez * ez - r * r
                val disc = bb * bb - 4f * aa * cc
                if (disc >= 0f) {
                    val sq = sqrt(disc)
                    for (tt in floatArrayOf((-bb - sq) / (2f * aa), (-bb + sq) / (2f * aa))) { val y = oy + dy * tt; if (tt > 0f && y >= pk.y0 && y <= pk.y1 + .004f && tt < t) t = tt }
                }
            }
            // its top, seen from above
            if (dy != 0f) { val tt = (pk.y1 - oy) / dy; if (tt > 0f) { val qx = ox + dx * tt - pk.x; val qz = oz + dz * tt - pk.z; if (qx * qx + qz * qz <= r * r && tt < t) t = tt } }
            if (t < bt) { bt = t; best = pk }
        }
        best?.let { return floatArrayOf(it.x, it.z) }
        if (dy == 0f) return null
        val t = (topY() - oy) / dy
        if (t <= 0f) return null
        return floatArrayOf(ox + dx * t, oz + dz * t)
    }

    private fun draw() {
        if (!ready) return
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, vpI, 0)
        synchronized(pickLock) { Matrix.multiplyMM(pickM, 0, vp, 0, table, 0); pickW = vpI[2]; pickH = vpI[3] }
        GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_CULL_FACE)
        felt?.let { b ->
            if (feltTex.bmp !== b) feltTex.bmp = b
            blend(true); Matrix.multiplyMM(mvp, 0, vp, 0, table, 0); picture(feltMesh, feltTex, mvp, feltAlpha); blend(false)
        }
        if (!showGame) return
        val kw = FloatArray(4); Matrix.multiplyMV(kw, 0, table, 0, floatArrayOf(.15f, 1f, .45f, 0f), 0)
        val kl = sqrt(kw[0] * kw[0] + kw[1] * kw[1] + kw[2] * kw[2]).coerceAtLeast(1e-5f); key[0] = kw[0] / kl; key[1] = kw[1] / kl; key[2] = kw[2] / kl
        drawGame()
    }

    // ------------------------------------------------------------------ helpers for the games
    /** a model matrix on the table: moved to (x, y, z), turned ry degrees round the up axis, scaled s */
    protected fun place(x: Float, y: Float, z: Float, ry: Float = 0f, s: Float = 1f, sy: Float = s, sz: Float = s, rx: Float = 0f, rz: Float = 0f): FloatArray {
        Matrix.setIdentityM(tmp, 0); Matrix.translateM(tmp, 0, x, y, z)
        if (ry != 0f) Matrix.rotateM(tmp, 0, ry, 0f, 1f, 0f)
        if (rx != 0f) Matrix.rotateM(tmp, 0, rx, 1f, 0f, 0f)
        if (rz != 0f) Matrix.rotateM(tmp, 0, rz, 0f, 0f, 1f)
        Matrix.scaleM(tmp, 0, s, sy, sz)
        val out = FloatArray(16); Matrix.multiplyMM(out, 0, table, 0, tmp, 0); return out
    }

    protected fun beginLit() {
        val p = Shade.lit; GLES20.glUseProgram(p)
        GLES20.glUniform3f(Shade.u(p, "uEye"), eye[0], eye[1], eye[2]); GLES20.glUniform3f(Shade.u(p, "uKey"), key[0], key[1], key[2])
        GLES20.glUniform3f(Shade.u(p, "uKeyCol"), 1.5f, 1.4f, 1.25f); GLES20.glUniform1f(Shade.u(p, "uExp"), 1.05f)
    }
    /** a lit shape (call beginLit first) */
    protected fun lit(mesh: Mesh, m: Mat, model: FloatArray) {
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
    protected fun picture(mesh: Mesh, t: Tex, mvp: FloatArray, alpha: Float) {
        val p = Shade.tex; GLES20.glUseProgram(p)
        t.bind(0); GLES20.glUniform1i(Shade.u(p, "uTex"), 0); GLES20.glUniform1f(Shade.u(p, "uA"), alpha)
        GLES20.glUniformMatrix4fv(Shade.u(p, "uMVP"), 1, false, mvp, 0)
        val aP = Shade.a(p, "aP"); val aT = Shade.a(p, "aT"); mesh.bind(aP, -1, aT); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.count); off(aP, -1, aT)
    }
    /** a soft round patch lying on the table (a shadow in black, a glow in colour); call inside blend(true) */
    protected fun softDisc(x: Float, y: Float, z: Float, dx: Float, dz: Float, r: Float, g: Float, b: Float, a: Float) {
        val p = Shade.flat; GLES20.glUseProgram(p)
        Matrix.setIdentityM(tmp, 0); Matrix.translateM(tmp, 0, x, y, z); Matrix.scaleM(tmp, 0, dx, 1f, dz)
        Matrix.multiplyMM(mm, 0, table, 0, tmp, 0); Matrix.multiplyMM(mvp, 0, vp, 0, mm, 0)
        GLES20.glUniformMatrix4fv(Shade.u(p, "uMVP"), 1, false, mvp, 0); GLES20.glUniform4f(Shade.u(p, "uC"), r, g, b, a)
        val aP = Shade.a(p, "aP"); val aT = Shade.a(p, "aT"); disc.bind(aP, -1, aT); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, disc.count); off(aP, -1, aT)
    }
    /** a flat picture lying on the table (a board's top, a glow), w across and d deep; call inside blend(true) for see-through ones */
    protected fun flatPicture(t: Tex, x: Float, y: Float, z: Float, w: Float, d: Float, ry: Float, alpha: Float) {
        Matrix.setIdentityM(tmp, 0); Matrix.translateM(tmp, 0, x, y, z); if (ry != 0f) Matrix.rotateM(tmp, 0, ry, 0f, 1f, 0f); Matrix.scaleM(tmp, 0, w, 1f, d)
        Matrix.multiplyMM(mm, 0, table, 0, tmp, 0); Matrix.multiplyMM(mvp, 0, vp, 0, mm, 0)
        picture(quad, t, mvp, alpha)
    }
    protected fun blend(on: Boolean) {
        if (on) { GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glDepthMask(false) }
        else { GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND) }
    }
    private fun off(a: Int, b: Int, c: Int) { if (a >= 0) GLES20.glDisableVertexAttribArray(a); if (b >= 0) GLES20.glDisableVertexAttribArray(b); if (c >= 0) GLES20.glDisableVertexAttribArray(c); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0) }

    companion object {
        /** a side outline for Geo.lathe from (radius, height) pairs in units of u */
        fun outline(u: Float, vararg rh: Float): List<FloatArray> = (0 until rh.size / 2).map { floatArrayOf(rh[it * 2] * u, rh[it * 2 + 1] * u, 0f) }
        /** part of a circle for an outline: centre height ch, radius r, from angle a0 to a1 (degrees, -90 = bottom, 90 = top) */
        fun arc(u: Float, ch: Float, r: Float, rx: Float, a0: Float, a1: Float, steps: Int): List<FloatArray> = (0..steps).map {
            val a = Math.toRadians((a0 + (a1 - a0) * it / steps).toDouble())
            floatArrayOf((kotlin.math.cos(a) * rx).toFloat().coerceAtLeast(0f) * u, (ch + kotlin.math.sin(a) * r).toFloat() * u, 0f)
        }
    }
}
