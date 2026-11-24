package com.metavitae.classiccasino.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.opengl.Matrix

/**
 * Chess in real 3D on the felt (founder, Nov 23: "remember the 3D aspect of it all"): a lacquered walnut-and-maple
 * board standing on the table, turned pieces in ivory and ebony (lathe shapes like the roulette wheel's, the knight
 * carved from blocks), soft shadows, a gold glow on the piece you hold and teal dots where it can go.
 * ChessView decides where everything is (and the moves' glides); this only draws it.
 */
class Chess3D : Board3D() {
    /** one piece: type 1-6 (pawn..king), white or not, where (metres on the felt), lifted, turned, scaled, how visible */
    class Piece(val type: Int, val white: Boolean, val x: Float, val z: Float, val lift: Float = 0f, val ry: Float = 0f, val s: Float = 1f, val alpha: Float = 1f)
    /** a glow on the board: kind 0 = held (gold), 1 = can go (teal dot), 2 = can take (red ring), 3 = last move (faint gold), 4 = check (red) */
    class Mark(val kind: Int, val x: Float, val z: Float)

    @Volatile var pieces: List<Piece> = emptyList()
    @Volatile var marks: List<Mark> = emptyList()
    /** the board turned round for the black player */
    @Volatile var flipped = false

    /** taps: each piece on the board, as tall as it stands (a piece's head counts, from any angle) */
    override fun picks(): List<Pick> {
        val hgt = floatArrayOf(0f, .85f, 1.15f, 1.25f, 1.0f, 1.45f, 1.65f)
        return pieces.filter { it.alpha > .5f && kotlin.math.abs(it.x) < S * 4 && kotlin.math.abs(it.z) < S * 4 }
            .map { Pick(it.x, it.z, TOP, TOP + hgt[it.type] * S * it.s + it.lift, S * .40f) }
    }
    override fun topY() = TOP

    companion object {
        /** one square, in metres (a real club board: 4.5 cm) */
        const val S = 0.045f
        /** the board: 8 squares and a frame */
        const val BOARD = S * 8 + 0.036f
        const val TOP = 0.017f
    }

    private val meshes = arrayOfNulls<Mesh>(7)
    private lateinit var frame: Mesh
    private val topTex = Tex(paintTop())
    private val ivory = Mat.rgb(0xEFE4CC, 0f, .30f, .75f)
    private val ebony = Mat.rgb(0x241B17, 0f, .26f, .9f)
    private val walnut = Mat.rgb(0x5A3A26, 0f, .34f, .7f)
    private val baize = Mat.rgb(0x1E4A3A, 0f, .95f, 0f)

    override fun glReady(first: Boolean) {
        topTex.lost()
        if (first) {
            frame = Geo.box(BOARD, TOP, BOARD)
            for (t in 1..6) meshes[t] = pieceMesh(t)
        } else { frame.lost(); meshes.forEach { it?.lost() } }
    }

    override fun drawGame() {
        val list = pieces; val ms = marks
        // the board: a lacquered frame, the squares on its top
        beginLit()
        lit(frame, walnut, place(0f, TOP / 2, 0f))
        blend(true)
        softDisc(.006f, .0004f, .012f, BOARD * 1.22f, BOARD * 1.22f, 0f, 0f, 0f, .5f)
        blend(false)
        flatPicture(topTex, 0f, TOP + .0003f, 0f, S * 8 + .02f, S * 8 + .02f, if (flipped) 180f else 0f, 1f)
        // glows on the squares, then the pieces' shadows
        blend(true)
        for (m in ms) {
            val y = TOP + .0007f
            when (m.kind) {
                0 -> softDisc(m.x, y, m.z, S * 1.25f, S * 1.25f, .85f, .7f, .35f, .75f)
                1 -> softDisc(m.x, y, m.z, S * .42f, S * .42f, .37f, .82f, .77f, .9f)
                2 -> softDisc(m.x, y, m.z, S * 1.3f, S * 1.3f, .85f, .25f, .25f, .7f)
                3 -> softDisc(m.x, y, m.z, S * 1.15f, S * 1.15f, .85f, .7f, .35f, .35f)
                4 -> softDisc(m.x, y, m.z, S * 1.5f, S * 1.5f, .95f, .15f, .12f, .85f)
            }
        }
        for (p in list) if (p.alpha > .05f) {
            val base = if (onBoard(p)) TOP else 0f
            val sz = S * .95f * p.s * (1f + p.lift * 6f)
            softDisc(p.x + .004f + p.lift * .3f, base + .0009f, p.z + .007f + p.lift * .5f, sz, sz, 0f, 0f, 0f, .55f * p.alpha / (1f + p.lift * 40f))
        }
        blend(false)
        // the pieces
        beginLit()
        for (p in list) if (p.alpha > .05f) {
            val base = if (onBoard(p)) TOP else 0f
            val face = (if (p.white) 0f else 180f) + p.ry
            lit(meshes[p.type]!!, if (p.white) ivory else ebony, place(p.x, base + p.lift, p.z, face + (if (flipped) 180f else 0f), p.s))
        }
    }
    private fun onBoard(p: Piece) = kotlin.math.abs(p.x) < BOARD / 2 && kotlin.math.abs(p.z) < BOARD / 2

    // ------------------------------------------------------------------ the pieces, turned on a lathe (units of one square)
    private fun pieceMesh(t: Int): Mesh {
        val u = S
        val seg = 28
        fun foot(r: Float) = Board3D.outline(u, 0f, 0f, r, 0f, r, .055f, r - .04f, .085f, r - .04f, .115f, r - .12f, .155f)
        val b = Geo.B()
        val id = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
        when (t) {
            1 -> { // pawn
                val pts = foot(.36f) + Board3D.outline(u, .2f, .2f, .14f, .36f, .12f, .45f, .21f, .48f, .21f, .52f, .11f, .55f) + Board3D.arc(u, .69f, .16f, .16f, -62f, 90f, 10)
                b.add(Geo.lathe(pts, seg), id)
            }
            2 -> { // knight: a turned foot and a horse's head carved from blocks, looking forward (-z)
                b.add(Geo.lathe(foot(.38f) + Board3D.outline(u, .27f, .2f, .26f, .26f, 0f, .26f), seg), id)
                fun blockAt(w: Float, h: Float, d: Float, x: Float, y: Float, z: Float, tilt: Float) {
                    val m = FloatArray(16); Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x * u, y * u, z * u); Matrix.rotateM(m, 0, tilt, 1f, 0f, 0f)
                    b.add(Geo.box(w * u, h * u, d * u), m)
                }
                blockAt(.30f, .62f, .40f, 0f, .54f, .05f, -14f)       // neck
                blockAt(.26f, .24f, .50f, 0f, .90f, -.14f, 28f)       // head, nose down and forward
                blockAt(.20f, .14f, .22f, 0f, .80f, -.38f, 40f)       // muzzle
                blockAt(.07f, .16f, .07f, .08f, 1.08f, .02f, -10f)    // ears
                blockAt(.07f, .16f, .07f, -.08f, 1.08f, .02f, -10f)
                blockAt(.10f, .66f, .14f, 0f, .70f, .24f, -18f)       // mane
                b.add(Geo.cylinder(.27f * u, .29f * u, .06f * u, seg), FloatArray(16).also { Matrix.setIdentityM(it, 0); Matrix.translateM(it, 0, 0f, .28f * u, 0f) })
            }
            3 -> { // bishop: a mitre and a little ball on top
                val pts = foot(.37f) + Board3D.outline(u, .19f, .22f, .12f, .56f, .22f, .6f, .22f, .64f, .12f, .67f) + Board3D.arc(u, .86f, .22f, .17f, -60f, 90f, 10) +
                    Board3D.outline(u, .03f, 1.08f) + Board3D.arc(u, 1.14f, .06f, .06f, -90f, 90f, 6)
                b.add(Geo.lathe(pts, seg), id)
            }
            4 -> { // rook: a tower with four battlements
                val pts = foot(.4f) + Board3D.outline(u, .23f, .22f, .22f, .62f, .31f, .66f, .31f, .70f, .29f, .72f, .29f, .92f, .2f, .92f, .2f, .86f, 0f, .86f)
                b.add(Geo.lathe(pts, seg), id)
                for (k in 0 until 4) {
                    val m = FloatArray(16); Matrix.setIdentityM(m, 0); Matrix.rotateM(m, 0, 45f + k * 90f, 0f, 1f, 0f); Matrix.translateM(m, 0, 0f, 1.0f * u, -.245f * u)
                    b.add(Geo.box(.17f * u, .16f * u, .09f * u), m)
                }
            }
            5 -> { // queen: a crown of little balls
                val pts = foot(.42f) + Board3D.outline(u, .2f, .3f, .14f, .78f, .26f, .83f, .26f, .87f, .15f, .91f, .24f, 1.14f, .16f, 1.14f) + Board3D.arc(u, 1.14f, .12f, .16f, 0f, 90f, 6) +
                    Board3D.arc(u, 1.31f, .065f, .065f, -90f, 90f, 6)
                b.add(Geo.lathe(pts, seg), id)
                val ball = Geo.sphere(.045f * u, 10, 7)
                for (k in 0 until 9) { val m = FloatArray(16); Matrix.setIdentityM(m, 0); Matrix.rotateM(m, 0, k * 40f, 0f, 1f, 0f); Matrix.translateM(m, 0, 0f, 1.16f * u, -.225f * u); b.add(ball, m) }
            }
            6 -> { // king: the tallest, with a cross
                val pts = foot(.43f) + Board3D.outline(u, .21f, .3f, .15f, .86f, .27f, .91f, .27f, .95f, .16f, .99f, .22f, 1.22f, .12f, 1.27f, .09f, 1.31f, 0f, 1.31f)
                b.add(Geo.lathe(pts, seg), id)
                val m1 = FloatArray(16); Matrix.setIdentityM(m1, 0); Matrix.translateM(m1, 0, 0f, 1.45f * u, 0f); b.add(Geo.box(.075f * u, .3f * u, .075f * u), m1)
                val m2 = FloatArray(16); Matrix.setIdentityM(m2, 0); Matrix.translateM(m2, 0, 0f, 1.48f * u, 0f); b.add(Geo.box(.22f * u, .075f * u, .075f * u), m2)
            }
        }
        return b.mesh()
    }

    // ------------------------------------------------------------------ the board's top: maple and walnut squares in a gold line
    private fun paintTop(): Bitmap {
        val n = 1024; val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val m = n * .01f / (S * 8 + .02f)   // the thin rim round the squares (the picture is 1 cm bigger than the 8 squares each side)
        p.color = 0xFF3B2618.toInt(); c.drawRect(0f, 0f, n.toFloat(), n.toFloat(), p)
        val sq = (n - 2 * m) / 8f
        for (r in 0 until 8) for (f in 0 until 8) {
            val light = (r + f) % 2 == 1   // a1 is dark
            val x = m + f * sq; val y = m + (7 - r) * sq
            p.shader = LinearGradient(x, y, x + sq, y + sq, if (light) intArrayOf(0xFFEAD7B0.toInt(), 0xFFDCC395.toInt()) else intArrayOf(0xFF7A4F33.toInt(), 0xFF5E3B25.toInt()), null, Shader.TileMode.CLAMP)
            c.drawRect(x, y, x + sq, y + sq, p)
            // a little grain
            p.shader = null; p.color = if (light) 0x14000000 else 0x10FFFFFF
            for (k in 0 until 5) { val yy = y + sq * (k + .5f) / 5f + ((f * 7 + r * 3 + k) % 3) * 2f; c.drawRect(x, yy, x + sq, yy + 1.5f, p) }
        }
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = 0xFFD9B46A.toInt()
        c.drawRect(RectF(m - 3f, m - 3f, n - m + 3f, n - m + 3f), p)
        p.style = Paint.Style.FILL
        return bmp
    }
}
