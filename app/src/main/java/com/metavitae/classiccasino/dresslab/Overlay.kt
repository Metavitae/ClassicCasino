package com.metavitae.classiccasino.dresslab

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max

/**
 * Draws the outfits over the real people in the camera picture. No CGI people (founder's rule): only clothes and
 * accessories on top of real guests. The look is a simple test drawing, not the final art.
 */
class Overlay(ctx: Context) : View(ctx) {
    enum class Mode { HEAD, TUX, GOWN }

    @Volatile private var found: Found? = null
    private var mode = Mode.HEAD
    private var look = 0
    private var maskBmp: Bitmap? = null
    private var maskPx = IntArray(0)

    private val gowns = intArrayOf(0xFF9B111E.toInt(), 0xFF0B6E4F.toInt(), 0xFF1B1F4B.toInt(), 0xFFC9A227.toInt()) // ruby, emerald, midnight, gold
    private val gold = 0xFFD4AF37.toInt()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val maskPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    fun show(f: Found, m: Mode, lk: Int) { found = f; mode = m; look = lk; invalidate() }

    // picture -> screen (the camera preview fills the screen, centred, like PreviewView's FILL_CENTER)
    private var s = 1f; private var dx = 0f; private var dy = 0f; private var fw = 1; private var fh = 1
    private fun X(p: Pt) = p.x * fw * s + dx
    private fun Y(p: Pt) = p.y * fh * s + dy
    private class V(val x: Float, val y: Float) {
        operator fun plus(o: V) = V(x + o.x, y + o.y); operator fun minus(o: V) = V(x - o.x, y - o.y)
        operator fun times(k: Float) = V(x * k, y * k); fun len() = hypot(x, y)
        fun norm(): V { val l = max(len(), 1e-3f); return V(x / l, y / l) }
    }
    private fun v(p: Pt) = V(X(p), Y(p))
    private fun mid(a: V, b: V) = V((a.x + b.x) / 2, (a.y + b.y) / 2)

    override fun onDraw(c: Canvas) {
        val f = found ?: return
        fw = f.w; fh = f.h
        s = max(width / f.w.toFloat(), height / f.h.toFloat())
        dx = (width - f.w * s) / 2f; dy = (height - f.h * s) / 2f

        if (mode == Mode.GOWN && f.mask != null) drawMask(c, f)
        for (b in f.bodies) {
            if (b.size < 29) continue
            when (mode) { Mode.TUX -> tux(c, b); Mode.GOWN -> gown(c, b); else -> {} }
        }
        for (face in f.faces) {
            if (face.size < 455) continue
            when (mode) {
                Mode.HEAD -> { if (look % 2 == 0) { topHat(c, face); bowTieUnderChin(c, face) } else { tiara(c, face); necklace(c, face) } }
                Mode.TUX -> topHat(c, face)
                Mode.GOWN -> tiara(c, face)
            }
        }
    }

    // ---------- head (face points: 10 top of forehead, 152 chin, 234 / 454 the sides of the face) ----------
    private inner class FaceFrame(face: List<Pt>) {
        val top = v(face[10]); val chin = v(face[152])
        val w = (v(face[234]) - v(face[454])).len()
        val up = (top - chin).norm()
        val deg = Math.toDegrees(atan2(up.x.toDouble(), -up.y.toDouble())).toFloat()
    }

    private fun topHat(c: Canvas, face: List<Pt>) {
        val ff = FaceFrame(face); val w = ff.w
        c.save(); c.translate(ff.top.x, ff.top.y); c.rotate(ff.deg)
        fill.color = 0xFF111114.toInt()
        val crown = Path().apply { moveTo(-0.46f * w, -0.16f * w); lineTo(-0.50f * w, -1.10f * w); lineTo(0.50f * w, -1.10f * w); lineTo(0.46f * w, -0.16f * w); close() }
        c.drawPath(crown, fill)
        c.drawOval(RectF(-0.82f * w, -0.26f * w, 0.82f * w, -0.06f * w), fill)
        fill.color = gold
        c.drawRect(-0.47f * w, -0.40f * w, 0.47f * w, -0.27f * w, fill)
        c.restore()
    }

    private fun bowTieUnderChin(c: Canvas, face: List<Pt>) {
        val ff = FaceFrame(face)
        val neck = ff.chin - ff.up * (0.32f * ff.w)
        bowTie(c, neck, ff.deg, 0.55f * ff.w, 0xFF111114.toInt())
    }

    private fun bowTie(c: Canvas, at: V, deg: Float, w: Float, color: Int) {
        c.save(); c.translate(at.x, at.y); c.rotate(deg)
        fill.color = color
        val p = Path().apply {
            moveTo(0f, 0f); lineTo(-0.5f * w, -0.22f * w); lineTo(-0.5f * w, 0.22f * w); close()
            moveTo(0f, 0f); lineTo(0.5f * w, -0.22f * w); lineTo(0.5f * w, 0.22f * w); close()
        }
        c.drawPath(p, fill)
        fill.color = if (color == gold) 0xFF111114.toInt() else gold
        c.drawCircle(0f, 0f, 0.09f * w, fill)
        c.restore()
    }

    private fun tiara(c: Canvas, face: List<Pt>) {
        val ff = FaceFrame(face); val w = ff.w
        c.save(); c.translate(ff.top.x, ff.top.y); c.rotate(ff.deg)
        fill.color = gold
        val p = Path().apply {
            moveTo(-0.42f * w, -0.02f * w)
            lineTo(-0.30f * w, -0.16f * w); lineTo(-0.18f * w, -0.08f * w); lineTo(0f, -0.30f * w)
            lineTo(0.18f * w, -0.08f * w); lineTo(0.30f * w, -0.16f * w); lineTo(0.42f * w, -0.02f * w)
            lineTo(0.38f * w, 0.03f * w); lineTo(-0.38f * w, 0.03f * w); close()
        }
        c.drawPath(p, fill)
        fill.color = 0xFF7FDBFF.toInt(); c.drawCircle(0f, -0.20f * w, 0.04f * w, fill)
        c.restore()
    }

    private fun necklace(c: Canvas, face: List<Pt>) {
        val ff = FaceFrame(face); val w = ff.w
        val at = ff.chin - ff.up * (0.40f * ff.w)
        c.save(); c.translate(at.x, at.y); c.rotate(ff.deg)
        line.color = gold; line.strokeWidth = 0.035f * w
        c.drawArc(RectF(-0.45f * w, -0.35f * w, 0.45f * w, 0.20f * w), 20f, 140f, false, line)
        fill.color = 0xFF7FDBFF.toInt(); c.drawCircle(0f, 0.20f * w, 0.05f * w, fill)
        c.restore()
    }

    // ---------- body (pose points: 11 / 12 shoulders, 23 / 24 hips, 25 / 26 knees, 27 / 28 ankles) ----------
    private inner class BodyFrame(b: List<Pt>) {
        val ls = v(b[11]); val rs = v(b[12])
        val sw = (ls - rs).len()
        val across = (ls - rs).norm()
        val hipsSeen = b[23].seen > 0.5f && b[24].seen > 0.5f
        val lh = v(b[23]); val rh = v(b[24])
        val shoulders = mid(ls, rs)
        val down: V = run {
            if (hipsSeen) (mid(lh, rh) - shoulders).norm()
            else { val p = V(-across.y, across.x); if (p.y < 0) p * -1f else p }
        }
        val torso = if (hipsSeen) (mid(lh, rh) - shoulders).len() else 1.3f * sw
        val deg = Math.toDegrees(atan2(-down.x.toDouble(), down.y.toDouble())).toFloat()
        val neck = shoulders - down * (0.10f * sw)
    }

    private fun poly(c: Canvas, color: Int, vararg p: V) {
        fill.color = color
        val path = Path().apply { moveTo(p[0].x, p[0].y); for (i in 1 until p.size) lineTo(p[i].x, p[i].y); close() }
        c.drawPath(path, fill)
    }

    private fun tux(c: Canvas, b: List<Pt>) {
        val f = BodyFrame(b); val a = f.across * (0.12f * f.sw)
        val lOut = f.ls + a; val rOut = f.rs - a
        val bottomL = lOut + f.down * f.torso - a * 0.6f; val bottomR = rOut + f.down * f.torso + a * 0.6f
        poly(c, 0xF0111114.toInt(), lOut, rOut, bottomR, bottomL)                      // jacket
        val chest = f.neck + f.down * (0.55f * f.torso)
        val half = f.across * (0.16f * f.sw)
        poly(c, 0xFFF4F1EA.toInt(), f.neck + half, f.neck - half, chest)              // shirt
        poly(c, 0xFF2E2E33.toInt(), f.neck + half, f.neck + half * 2.2f, chest)        // lapels
        poly(c, 0xFF2E2E33.toInt(), f.neck - half, f.neck - half * 2.2f, chest)
        bowTie(c, f.neck + f.down * (0.06f * f.sw), f.deg, 0.34f * f.sw, if (look % 2 == 0) 0xFF111114.toInt() else gold)
    }

    private fun gown(c: Canvas, b: List<Pt>) {
        val f = BodyFrame(b); val color = gowns[look % gowns.size]
        val inL = f.ls - f.across * (0.22f * f.sw); val inR = f.rs + f.across * (0.22f * f.sw)
        val waistL = f.ls - f.across * (0.10f * f.sw) + f.down * f.torso
        val waistR = f.rs + f.across * (0.10f * f.sw) + f.down * f.torso
        poly(c, (color and 0x00FFFFFF) or 0xE6000000.toInt(), inL, inR, waistR, waistL)   // bodice
        // the skirt: from the hips to the ankles if seen, else the knees, else a cocktail length
        val hem: V; val len: Float
        when {
            b[27].seen > 0.5f && b[28].seen > 0.5f -> { hem = mid(v(b[27]), v(b[28])); len = 0f }
            b[25].seen > 0.5f && b[26].seen > 0.5f -> { hem = mid(v(b[25]), v(b[26])); len = 0f }
            else -> { hem = V(0f, 0f); len = 0.9f * f.torso }
        }
        val waist = mid(waistL, waistR)
        val bottom = if (len > 0f) waist + f.down * len else hem + f.down * (0.08f * f.sw)
        val flare = f.across * (1.1f * f.sw)
        poly(c, (color and 0x00FFFFFF) or 0xE6000000.toInt(), waistL, waistR, bottom - flare, bottom + flare)
        line.color = gold; line.strokeWidth = 0.04f * f.sw
        c.drawLine((bottom + flare).x, (bottom + flare).y, (bottom - flare).x, (bottom - flare).y, line)
        c.drawLine(waistL.x, waistL.y, waistR.x, waistR.y, line)
    }

    /** The segmenter's "clothes" pixels (class 4) painted in the gown colour, so the real clothes take the colour. */
    private fun drawMask(c: Canvas, f: Found) {
        val m = f.mask ?: return
        val n = f.maskW * f.maskH; if (n <= 0 || m.size < n) return
        if (maskPx.size != n) maskPx = IntArray(n)
        val color = (gowns[look % gowns.size] and 0x00FFFFFF) or 0xB4000000.toInt()
        for (i in 0 until n) maskPx[i] = if (m[i].toInt() == 4) color else Color.TRANSPARENT
        var bmp = maskBmp
        if (bmp == null || bmp.width != f.maskW || bmp.height != f.maskH) { bmp = Bitmap.createBitmap(f.maskW, f.maskH, Bitmap.Config.ARGB_8888); maskBmp = bmp }
        bmp!!.setPixels(maskPx, 0, f.maskW, 0, 0, f.maskW, f.maskH)
        val mx = Matrix().apply { postScale(f.w * s / f.maskW, f.h * s / f.maskH); postTranslate(dx, dy) }
        c.drawBitmap(bmp, mx, maskPaint)
    }
}
