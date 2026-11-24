package com.metavitae.classiccasino.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.opengl.GLES20
import android.opengl.Matrix
import com.metavitae.classiccasino.engine.Domino

/**
 * Domino in real 3D on the felt: thick ivory tiles with black pips and a brass pin in the middle, the line snaking
 * across the table, your hand standing up in front of you (faces to you), the others' hands standing with their backs
 * to you, and the boneyard face down. DominoView decides where every tile is; this only draws.
 */
class Domino3D : Board3D() {
    /**
     * one tile: which (0-27), where (metres), turned ry degrees, lying (face up / face down) or standing (faces toward
     * +z when facing = true, away when false), lifted, and glowing (0 none, 1 gold = picked, 2 teal = can go here)
     */
    class Tile(val tile: Int, val x: Float, val z: Float, val ry: Float, val standing: Boolean = false, val faceUp: Boolean = true, val facing: Boolean = true, val lift: Float = 0f, val glow: Int = 0)
    /** an open end of the line you can put a tile on (a teal glow) */
    class End(val x: Float, val z: Float, val ry: Float)

    @Volatile var tiles: List<Tile> = emptyList()
    @Volatile var ends: List<End> = emptyList()
    /** your standing tiles, for taps (DominoView fills it with the tiles) */
    @Volatile var handPicks: List<Pick> = emptyList()
    override fun picks() = handPicks

    companion object {
        const val TW = 0.046f; const val TD = 0.023f; const val TT = 0.009f
        const val COLS = 8; const val CW = 256; const val CHT = 128; const val SHEET_W = 2048; const val SHEET_H = 512
    }

    private lateinit var body: Mesh; private lateinit var face: Mesh; private lateinit var pin: Mesh
    private val sheetTex = Tex(paintSheet())
    private val ivory = Mat.rgb(0xF2EADB, 0f, .26f, .85f)
    private val brass = Mat.rgb(0xD9B46A, 1f, .28f)

    override fun glReady(first: Boolean) {
        sheetTex.lost()
        if (first) { body = Geo.box(TW, TT, TD); face = Geo.ground(1f, 1f); pin = Geo.cylinder(TD * .09f, TD * .09f, .0012f, 12) }
        else { body.lost(); face.lost(); pin.lost() }
    }

    /** the tile's frame: on the table at (x, z), turned, standing or lying; the face is the box's top (+y) */
    private fun frame(t: Tile): FloatArray {
        Matrix.setIdentityM(tmp, 0)
        if (t.standing) {
            Matrix.translateM(tmp, 0, t.x, TD / 2 + t.lift, t.z); Matrix.rotateM(tmp, 0, t.ry, 0f, 1f, 0f)
            Matrix.rotateM(tmp, 0, if (t.facing) 90f else -90f, 1f, 0f, 0f)
            // the long side stays across (so its numbers read left to right)
        } else {
            Matrix.translateM(tmp, 0, t.x, TT / 2 + t.lift, t.z); Matrix.rotateM(tmp, 0, t.ry, 0f, 1f, 0f)
            if (!t.faceUp) Matrix.rotateM(tmp, 0, 180f, 1f, 0f, 0f)
        }
        val out = FloatArray(16); Matrix.multiplyMM(out, 0, table, 0, tmp, 0); return out
    }

    override fun drawGame() {
        val list = tiles; val es = ends
        blend(true)
        for (t in list) {
            if (t.standing) softDisc(t.x + .002f, .0005f, t.z + .004f, TW * 1.3f, TT * 3.2f, 0f, 0f, 0f, .42f)
            else softDisc(t.x + .002f, .0005f, t.z + .003f, (if (kotlin.math.abs(t.ry % 180f) == 90f) TD else TW) * 1.35f, (if (kotlin.math.abs(t.ry % 180f) == 90f) TW else TD) * 1.45f, 0f, 0f, 0f, .45f / (1f + t.lift * 40f))
            if (t.glow == 1) softDisc(t.x, .0007f, t.z, TW * 1.7f, TW * 1.2f, .85f, .7f, .35f, .7f)
        }
        for (e in es) softDisc(e.x, .0008f, e.z, TW * 1.2f, TW * 1.2f, .37f, .82f, .77f, .8f)
        blend(false)
        beginLit()
        for (t in list) {
            val m = frame(t)
            lit(body, ivory, m)
            if (t.faceUp || t.standing) {
                // the brass pin in the middle of the face
                val pm = FloatArray(16); Matrix.translateM(pm, 0, m, 0, 0f, TT / 2 + .0004f, 0f); lit(pin, brass, pm)
            }
        }
        // the faces: one picture with all 28, each tile shows its own cell
        val p = Shade.card; GLES20.glUseProgram(p)
        sheetTex.bind(0); GLES20.glUniform1i(Shade.u(p, "uTex"), 0); GLES20.glUniform1f(Shade.u(p, "uShade"), 1f)
        val aP = Shade.a(p, "aP"); val aT = Shade.a(p, "aT")
        for (t in list) {
            if (!t.faceUp && !t.standing) continue
            if (t.standing && !t.facing) continue          // their hands: you see the backs
            val m = frame(t)
            val fm = FloatArray(16); Matrix.translateM(fm, 0, m, 0, 0f, TT / 2 + .0002f, 0f); Matrix.scaleM(fm, 0, TW * .98f, 1f, TD * .96f)
            Matrix.multiplyMM(mvp, 0, vp, 0, fm, 0)
            val col = t.tile % COLS; val row = t.tile / COLS
            GLES20.glUniform4f(Shade.u(p, "uRect"), col * CW / SHEET_W.toFloat(), row * CHT / SHEET_H.toFloat(), CW / SHEET_W.toFloat(), CHT / SHEET_H.toFloat())
            GLES20.glUniformMatrix4fv(Shade.u(p, "uMVP"), 1, false, mvp, 0)
            face.bind(aP, -1, aT); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, face.count)
        }
        GLES20.glDisableVertexAttribArray(aP); GLES20.glDisableVertexAttribArray(aT); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    /** every tile's face: ivory, a thin line across the middle, the low number on the left half, the high on the right */
    private fun paintSheet(): Bitmap {
        val bmp = Bitmap.createBitmap(SHEET_W, SHEET_H, Bitmap.Config.ARGB_8888); val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (t in 0 until Domino.TILES) {
            val x0 = (t % COLS) * CW.toFloat(); val y0 = (t / COLS) * CHT.toFloat()
            p.color = 0xFFF2EADB.toInt(); c.drawRect(x0, y0, x0 + CW, y0 + CHT, p)
            p.color = 0xFF2A2A30.toInt(); c.drawRect(x0 + CW / 2f - 2f, y0 + 14f, x0 + CW / 2f + 2f, y0 + CHT - 14f, p)
            pips(c, p, x0, y0, Domino.lo(t)); pips(c, p, x0 + CW / 2f, y0, Domino.hi(t))
        }
        return bmp
    }
    private fun pips(c: Canvas, p: Paint, x0: Float, y0: Float, n: Int) {
        val cx = x0 + CW / 4f; val cy = y0 + CHT / 2f; val o = CHT * .26f; val r = CHT * .105f
        val pts = when (n) {
            0 -> emptyList(); 1 -> listOf(0f to 0f); 2 -> listOf(-o to -o, o to o); 3 -> listOf(-o to -o, 0f to 0f, o to o)
            4 -> listOf(-o to -o, o to -o, -o to o, o to o); 5 -> listOf(-o to -o, o to -o, 0f to 0f, -o to o, o to o)
            else -> listOf(-o to -o, o to -o, -o to 0f, o to 0f, -o to o, o to o)
        }
        p.color = 0xFF16161C.toInt()
        for ((u, v) in pts) c.drawOval(RectF(cx + u - r, cy + v - r, cx + u + r, cy + v + r), p)
    }
}
