package com.metavitae.classiccasino

import android.content.Context
import android.graphics.Canvas
import android.view.MotionEvent
import com.metavitae.classiccasino.gl.Board3D
import com.metavitae.classiccasino.gl.Wheel3D

/**
 * The felt for the board games (Chess, Backgammon, Domino): always real 3D (a Board3D scene under this view), with
 * words laid on the table the way it is seen, and taps on the table turned into where on the felt they landed (metres:
 * x across, z toward you), so you touch the 3D board itself to play.
 */
abstract class BoardView(c: Context, val scene: Board3D) : FeltView(c) {
    /** a tap on the table while playing, in metres on the felt */
    var onTableTap: ((Float, Float) -> Unit)? = null
    private var feltKey = ""
    private var lastWarp: android.graphics.Matrix? = null
    private var lastGeo: Geo? = null

    init { gl3d = true }

    /** put where everything stands into the scene (each frame); return true to keep drawing (something moves) */
    protected abstract fun prepare(now: Long): Boolean
    /** words on the table (names, a total, "Check"), drawn in felt layout pixels */
    protected open fun drawWords(cv: Canvas, g: Geo, now: Long) {}

    /** where the buttons start (screen pixels from the top): the tray sits just above them; 0 = the view's bottom */
    var trayBottom = 0f
    /** a strip just above the buttons, in screen space (never tilted), for what must read at a glance: your tiles, the dice */
    protected open fun drawTray(cv: Canvas, bottom: Float, now: Long) {}
    /** a tap on the tray: true = it was for the tray */
    protected open fun tray(x: Float, y: Float): Boolean = false
    protected fun trayFloor() = if (trayBottom > 0f) trayBottom - dp(10f) else height - dp(10f)

    override fun hasGame() = true
    override fun drawGame(cv: Canvas, g: Geo, now: Long) {}

    /** felt pixels per metre for this layout */
    protected fun ppm(g: Geo) = g.fw / Wheel3D.FW
    protected fun fx(g: Geo, xm: Float) = g.cx + xm * ppm(g)
    protected fun fz(g: Geo, zm: Float) = g.cy + zm * ppm(g)

    override fun draw3d(cv: Canvas, g: Geo, now: Long) {
        val sc = scene
        val key = "$placing|${feltWords()}"
        if (key != feltKey || sc.felt == null) { feltKey = key; sc.felt = paintFelt3d() }
        sc.feltAlpha = if (placing) (if (arMode) 0.75f else 0.55f) else 1f
        sc.liteCy = if (height > 0) g.cy / height else 0.56f
        sc.showGame = !placing
        if (placing) { if (!arMode) postInvalidateOnAnimation(); return }
        val moving = prepare(now)
        val w = warpFor(g); lastWarp = w; lastGeo = g
        cv.save(); cv.concat(w)
        try { drawWords(cv, g, now) } finally { cv.restore() }
        drawTray(cv, trayFloor(), now)
        if (tableLost()) {
            pillCentered(cv, width / 2f, g.cy - g.fh / 2 - dp(26f),
                if (arLostLong) context.say("Lost the table. Aim at it and tap it", "Perdí la mesa. Apunta a ella y tócala")
                else context.say("Point back at the table", "Apunta otra vez a la mesa"), true)
            postInvalidateDelayed(250)
        }
        if (moving) postInvalidateOnAnimation() else postInvalidateDelayed(120)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (placing || (arMode && arLostLong && arQuad == null)) return super.onTouchEvent(e)
        if (e.action == MotionEvent.ACTION_DOWN) return true
        if (e.action != MotionEvent.ACTION_UP) return true
        if (tray(e.x, e.y)) { performClick(); return true }
        // the 3D picture says what the finger is on (a piece's head counts, from any angle)
        val hit = scene.pick(e.x, e.y)
        if (hit != null) { performClick(); onTableTap?.invoke(hit[0], hit[1]); return true }
        val w = lastWarp ?: return true; val g = lastGeo ?: return true
        val inv = android.graphics.Matrix(); if (!w.invert(inv)) return true
        val pt = floatArrayOf(e.x, e.y); inv.mapPoints(pt)
        performClick()
        onTableTap?.invoke((pt[0] - g.cx) / ppm(g), (pt[1] - g.cy) / ppm(g))
        return true
    }
}
