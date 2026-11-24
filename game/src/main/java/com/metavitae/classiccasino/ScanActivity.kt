package com.metavitae.classiccasino

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.Executors

/**
 * Joining a friend's table: point the camera at the QR code on the host's phone. Only a Classic Casino table code is
 * taken (TableLink.read); anything else (a menu, a web link) is ignored. Opens the right game at that table.
 */
class ScanActivity : ComponentActivity() {
    private lateinit var preview: PreviewView
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var done = false
    private val askCam = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) start() else { Toast.makeText(this, say("The camera is needed to read the code", "Se necesita la cámara para leer el código"), Toast.LENGTH_LONG).show(); finish() } }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = FrameLayout(this).apply { setBackgroundColor(Look.NIGHT) }
        preview = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))
        root.addView(Frame(this), FrameLayout.LayoutParams(-1, -1))
        val m = Look.dpi(this, 14f)
        root.addView(Look.button(this, "←", Look.Kind.GLASS, 18f) { finish() }.apply { setPadding(0, 0, 0, 0) },
            FrameLayout.LayoutParams(Look.dpi(this, 48f), Look.dpi(this, 48f), Gravity.TOP or Gravity.START).apply { setMargins(m, m, m, m) })
        root.addView(Look.text(this, say("Scan the code on your friend's phone", "Escanea el código del teléfono de tu amigo"), 16f, true).apply {
            gravity = Gravity.CENTER; background = Look.glass(this@ScanActivity, 20f, 0xC00B0E17.toInt()); setPadding(m, m * 2 / 3, m, m * 2 / 3)
        }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = Look.dpi(this@ScanActivity, 48f) })
        setContentView(root)
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) start() else askCam.launch(Manifest.permission.CAMERA)
    }

    /** a gold square to aim with */
    private class Frame(c: android.content.Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = Look.dp(c, 3f); color = Look.GOLD }
        override fun onDraw(cv: Canvas) {
            val s = width * .66f; val l = (width - s) / 2; val t = height * .42f - s / 2
            cv.drawRoundRect(RectF(l, t, l + s, t + s), Look.dp(context, 18f), Look.dp(context, 18f), p)
        }
    }

    private fun start() {
        val f = ProcessCameraProvider.getInstance(this)
        f.addListener({
            runCatching {
                val pro = f.get()
                val pre = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                val an = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                val reader = QRCodeReader()
                an.setAnalyzer(worker) { img ->
                    try {
                        if (done) return@setAnalyzer
                        val plane = img.planes[0]; val buf = plane.buffer
                        val data = ByteArray(buf.remaining()).also { buf.get(it) }
                        val src = PlanarYUVLuminanceSource(data, plane.rowStride, img.height, 0, 0, img.width, img.height, false)
                        val text = try { reader.decode(BinaryBitmap(HybridBinarizer(src))).text } catch (_: Exception) { null } finally { reader.reset() }
                        if (text != null) runOnUiThread { found(text) }
                    } finally { img.close() }
                }
                pro.unbindAll(); pro.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, pre, an)
            }.onFailure { Toast.makeText(this, say("The camera would not start", "La cámara no arrancó"), Toast.LENGTH_LONG).show(); finish() }
        }, mainExecutor)
    }

    private fun found(text: String) {
        if (done) return
        val j = TableLink.read(text)
        if (j == null) { Toast.makeText(this, say("That is not a Classic Casino table", "Ese no es una mesa de Classic Casino"), Toast.LENGTH_SHORT).show(); return }
        done = true
        window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
        startActivity(Intent(this, gameActivity(j.game)).putExtra("join", text))
        finish()
    }

    override fun onDestroy() { super.onDestroy(); worker.shutdown() }

    companion object {
        fun gameActivity(game: String): Class<*> = when (game) {
            "holdem" -> HoldemActivity::class.java
            "roulette" -> RouletteActivity::class.java
            "chess" -> ChessActivity::class.java
            "backgammon" -> BackgammonActivity::class.java
            "domino" -> DominoActivity::class.java
            else -> TableActivity::class.java
        }
    }
}
