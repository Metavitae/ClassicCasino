package com.metavitae.classiccasino

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView

/**
 * What every game table shares: the camera picture behind, the felt placed on a real table (Google AR on phones
 * that have it, like the 8T; tap-to-place on the others, like the POCO), back and help buttons, and the hint line.
 */
abstract class FeltActivity : ComponentActivity() {
    protected lateinit var root: FrameLayout
    protected lateinit var preview: PreviewView
    protected lateinit var hint: TextView
    protected val ui = Handler(Looper.getMainLooper())
    protected var ar: ArTable? = null
    protected var tapAsked = false
    protected abstract val felt: FeltView
    /** Which diary file this game writes to. */
    protected abstract val diaryName: String
    protected abstract fun refresh()
    protected abstract fun placingNow(): Boolean
    protected abstract fun help()
    /** A game drawn in real 3D on the table (Roulette's wheel); null = the 2D felt as before. */
    protected open val scene: com.metavitae.classiccasino.gl.Scene3D? get() = null
    private var lite: com.metavitae.classiccasino.gl.LiteGL? = null

    private val askCam = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) noCamera() else if (ar == null) startCamera() // with Google AR, onResume starts it
    }

    protected fun dp(v: Float) = Look.dpi(this, v)
    protected fun diary(lines: List<String>) = Diary.write(this, lines, diaryName)

    /** Call from onCreate after `felt` exists: camera, felt, top buttons. */
    protected fun buildFelt() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Sfx.init(this)
        root = FrameLayout(this).apply { setBackgroundColor(Look.NIGHT) }
        preview = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; implementationMode = PreviewView.ImplementationMode.PERFORMANCE }
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))
        root.addView(felt, FrameLayout.LayoutParams(-1, -1))
        felt.gl3d = scene != null
        val m = dp(14f)
        val back = Look.button(this, "←", Look.Kind.GLASS, 18f) { finish() }.apply { minHeight = dp(48f); minWidth = dp(48f); setPadding(0, 0, 0, 0) }
        root.addView(back, FrameLayout.LayoutParams(dp(48f), dp(48f), Gravity.TOP or Gravity.START).apply { setMargins(m, m, m, m) })
        val q = Look.button(this, "?", Look.Kind.GLASS, 18f) { help() }.apply { minHeight = dp(48f); minWidth = dp(48f); setPadding(0, 0, 0, 0) }
        root.addView(q, FrameLayout.LayoutParams(dp(48f), dp(48f), Gravity.TOP or Gravity.END).apply { setMargins(m, m, m, m) })
        hint = Look.text(this, "", 14f, true).apply {
            background = Look.glass(this@FeltActivity, 20f, 0xB30B0E17.toInt()); gravity = Gravity.CENTER
            setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
        }
        root.addView(hint, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(76f) })
    }

    /** The hint for the placing step, the same in every game. */
    protected fun placeHint() = when {
        !felt.arMode -> say("Aim at a table top, then tap it", "Apunta a una mesa y tócala")
        felt.arPinned -> say("There it is. Tap again to move it", "Ahí está. Toca otra vez para moverla")
        else -> say("Move the phone slowly over the table, then tap it", "Mueve el teléfono despacio sobre la mesa y tócala")
    }
    /** the board games' tray sits just above this panel of buttons */
    protected fun trayAbove(v: View) { (felt as? BoardView)?.let { it.trayBottom = v.top.toFloat() + v.paddingTop; it.invalidate() } }
    protected fun moveTable() { val a = ar; if (a != null) a.clear() else { felt.anchorY = -1f; felt.invalidate() } }
    /** True when the table may be left as placed (Google AR needs a tap on the real table first). */
    protected fun placeOk(): Boolean {
        if (felt.arMode && !felt.arPinned) { Toast.makeText(this, say("Tap the table top first", "Primero toca la mesa"), Toast.LENGTH_SHORT).show(); return false }
        felt.placing = false; return true
    }

    // ------------------------------------------------------------------ Google AR (8T) or tap-to-place (POCO)
    protected fun hasCam() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    protected fun decideAr(tries: Int, forceLite: Boolean) {
        val st = ArTable.status(this)
        if (st.isTransient && tries < 15) { ui.postDelayed({ decideAr(tries + 1, forceLite) }, 200); return }
        if (!forceLite && st == com.google.ar.core.ArCoreApk.Availability.SUPPORTED_INSTALLED) startAr()
        else { diary(listOf("camera: tap-to-place (Google AR: $st)")); addLite(); if (hasCam()) startCamera() else askCam.launch(Manifest.permission.CAMERA) }
    }

    private fun startAr() {
        val a = ArTable(this, scene = scene,
            onCorners = { q -> felt.arQuad = q; felt.postInvalidate() },
            onPinned = { ok, missed -> runOnUiThread {
                felt.arPinned = ok
                if (missed && tapAsked) Toast.makeText(this, say("Can't see the table yet. Move the phone slowly over it, then tap.", "Aún no veo la mesa. Mueve el teléfono despacio sobre ella y toca."), Toast.LENGTH_SHORT).show()
                tapAsked = false
                refresh()
            } },
            onLost = { long, note -> runOnUiThread {
                felt.arLostLong = long; felt.invalidate()
                if (note != null) diary(listOf("Google AR: $note"))
            } })
        ar = a
        preview.visibility = View.GONE
        root.addView(a.view, 0, FrameLayout.LayoutParams(-1, -1))
        felt.arMode = true
        felt.onArTap = { x, y -> tapAsked = true; a.tapAt(x, y) }
        diary(listOf("camera: Google AR"))
        // onResume starts it; only start here if the screen is already showing (the AR check took a moment)
        if (!hasCam()) askCam.launch(Manifest.permission.CAMERA)
        else if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) && !a.resume()) arFailed()
    }

    private fun arFailed() {
        val a = ar ?: return
        diary(listOf("Google AR could not start: ${a.failed} · tap-to-place instead"))
        root.removeView(a.view); a.close(); ar = null
        felt.arMode = false; felt.arQuad = null; preview.visibility = View.VISIBLE
        addLite()
        if (hasCam()) startCamera()
        refresh()
    }

    /** No Google AR: the 3D table goes in a see-through picture between the camera and the felt's words. */
    private fun addLite() {
        val sc = scene ?: return
        if (lite != null) return
        val v = com.metavitae.classiccasino.gl.LiteGL(this, sc); lite = v
        root.addView(v, root.indexOfChild(felt), FrameLayout.LayoutParams(-1, -1))
        diary(listOf("3D: drawn over the camera at a fixed tilt"))
    }

    override fun onResume() {
        super.onResume()
        ar?.let { if (hasCam() && !it.resume()) arFailed() }
        lite?.onResume()
    }
    override fun onPause() {
        super.onPause(); ar?.pause(); lite?.onPause()
        com.metavitae.classiccasino.gl.Shade.error?.let { diary(listOf("3D shader would not build: $it")); com.metavitae.classiccasino.gl.Shade.error = null }
    }
    override fun onDestroy() { super.onDestroy(); ar?.close() }

    // ------------------------------------------------------------------ camera (picture only, nothing is saved)
    private fun startCamera() {
        val f = ProcessCameraProvider.getInstance(this)
        f.addListener({
            runCatching {
                val pro = f.get()
                val pre = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                pro.unbindAll(); pro.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, pre)
            }.onFailure { noCamera() }
        }, mainExecutor)
    }
    private fun noCamera() {
        root.background = Look.ambient(); preview.visibility = View.GONE
        Toast.makeText(this, say("No camera: the table shows on its own", "Sin cámara: la mesa se muestra sola"), Toast.LENGTH_LONG).show()
    }
}
