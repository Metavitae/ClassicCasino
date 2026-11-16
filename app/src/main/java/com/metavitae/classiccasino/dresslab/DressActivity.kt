package com.metavitae.classiccasino.dresslab

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Size
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * DRESS LAB: Classic Casino's feasibility test (Gate 1, founder's go Nov 16). Can the phone dress up to 4 real
 * people in the camera, how fast, in what light? HEAD = bow tie (or tiara + necklace), TUX = jacket,
 * shirt and bow tie from the body points (no hats: founder, Nov 16), GOWN = the real clothes painted + a skirt from the hips.
 * Every 2 seconds one line of numbers goes to the diary file (Android/data/<this app>/files/dresslab.csv).
 * Test door for CC: adb shell am start -n com.metavitae.classiccasino.dresslab/.DressActivity --es mode TUX --es cam back
 */
class DressActivity : ComponentActivity() {
    @Volatile private var mode = Overlay.Mode.HEAD
    @Volatile private var back = true
    @Volatile private var look = 0
    private lateinit var preview: PreviewView
    private lateinit var overlay: Overlay
    private lateinit var stats: TextView
    private val work = Executors.newSingleThreadExecutor()
    @Volatile private var trackers: Trackers? = null

    private val gold = 0xFFD4AF37.toInt()
    private val ink = 0xFF0E0E10.toInt()

    private val ask = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) start() else stats.text = "Dress Lab needs the camera. Nothing is saved or sent: the picture stays on the phone."
    }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        intent.getStringExtra("mode")?.let { m -> Overlay.Mode.values().firstOrNull { it.name.equals(m, true) }?.let { mode = it } }
        intent.getStringExtra("cam")?.let { back = !it.equals("front", true) }

        val root = FrameLayout(this).apply { setBackgroundColor(ink) }
        preview = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        overlay = Overlay(this)
        stats = TextView(this).apply {
            setTextColor(0xFFF4F1EA.toInt()); textSize = 13f; typeface = Typeface.MONOSPACE
            setPadding(dp(14), dp(14), dp(14), dp(12))
            background = GradientDrawable().apply { setColor(0xB30E0E10.toInt()); cornerRadius = dp(14).toFloat(); setStroke(dp(1), 0x66D4AF37) }
            text = "DRESS LAB\nLoading the three models…"
        }
        val top = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply { setMargins(dp(12), dp(36), dp(12), 0) }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(10))
            background = GradientDrawable().apply { setColor(0xD90E0E10.toInt()); cornerRadius = dp(18).toFloat() }
        }
        val modeButtons = Overlay.Mode.values().map { m -> button(m.name) { mode = m; paint(); } .also { it.tag = m } }
        modeButtons.forEach { bar.addView(it) }
        bar.addView(button("LOOK") { look++ })
        bar.addView(button("FLIP") { back = !back; bindCamera() })
        val bottom = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), dp(28)) }

        root.addView(preview); root.addView(overlay); root.addView(stats, top); root.addView(bar, bottom)
        setContentView(root)
        this.modeButtons = modeButtons
        paint()

        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) start() else ask.launch(Manifest.permission.CAMERA)
    }

    private var modeButtons: List<Button> = emptyList()
    private fun paint() {
        for (b in modeButtons) {
            val on = b.tag == mode
            b.setTextColor(if (on) ink else gold)
            (b.background as GradientDrawable).setColor(if (on) gold else 0x00000000)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun button(label: String, onTap: () -> Unit) = Button(this).apply {
        text = label; textSize = 13f; isAllCaps = true; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setTextColor(gold); minWidth = 0; minimumWidth = 0; minHeight = dp(44); minimumHeight = dp(44)
        setPadding(dp(10), 0, dp(10), 0); stateListAnimator = null
        background = GradientDrawable().apply { setColor(0x00000000); cornerRadius = dp(12).toFloat(); setStroke(dp(1), gold) }
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, dp(3), 0) }
        setOnClickListener { onTap() }
    }

    private fun start() {
        work.execute {
            val t = Trackers(this, 4)
            trackers = t
            runOnUiThread { bindCamera() }
        }
    }

    private fun bindCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            provider.unbindAll()
            val sel = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                .build()
            val pv = Preview.Builder().setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()).build()
            pv.setSurfaceProvider(preview.surfaceProvider)
            val an = ImageAnalysis.Builder().setResolutionSelector(sel)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888).build()
            an.setAnalyzer(work) { analyze(it) }
            val cam = if (back) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
            try { provider.bindToLifecycle(this, cam, pv, an) } catch (e: Exception) { stats.text = "Camera failed: ${e.message}" }
        }, mainExecutor)
    }

    // ---------- each frame ----------
    private var frames = 0
    private var windowStart = SystemClock.elapsedRealtime()
    private var sumFace = 0L; private var sumPose = 0L; private var sumSeg = 0L
    private var maxFaces = 0; private var maxBodies = 0; private var sumLight = 0L
    private var classes = sortedSetOf<Int>()
    private var clothesPct = 0f

    private fun analyze(px: ImageProxy) {
        val t = trackers
        if (t == null) { px.close(); return }
        val raw = px.toBitmap(); val rot = px.imageInfo.rotationDegrees; val front = !back
        px.close()
        val m = Matrix().apply { postRotate(rot.toFloat()); if (front) postScale(-1f, 1f) }
        val frame = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        val md = mode
        val f = t.run(frame, useFace = true, usePose = md != Overlay.Mode.HEAD, useSeg = md == Overlay.Mode.GOWN)
        val lk = look
        overlay.post { overlay.show(f, md, lk) }

        frames++
        if (f.faceMs >= 0) sumFace += f.faceMs; if (f.poseMs >= 0) sumPose += f.poseMs; if (f.segMs >= 0) sumSeg += f.segMs
        maxFaces = maxOf(maxFaces, f.faces.size); maxBodies = maxOf(maxBodies, f.bodies.size)
        sumLight += light(frame)
        f.mask?.let { mk -> var c4 = 0; var n = 0; var i = 0; while (i < mk.size) { val v = mk[i].toInt(); classes.add(v); if (v == 4) c4++; n++; i += 37 }; clothesPct = 100f * c4 / maxOf(n, 1) }

        val now = SystemClock.elapsedRealtime()
        val span = now - windowStart
        if (span >= 2000) {
            val fps = frames * 1000f / span
            fun avg(sum: Long) = if (sum == 0L) "-" else "${sum / frames}"
            val lightAvg = sumLight / frames
            val chips = t.chips.entries.joinToString(" ") { "${it.key}:${it.value}" }
            val cam = if (back) "back" else "front"
            val text = "DRESS LAB · $md · $cam camera\n" +
                String.format(Locale.US, "%.1f", fps) + " frames/s · face ${avg(sumFace)} ms · body ${avg(sumPose)} ms · dress ${avg(sumSeg)} ms\n" +
                "faces $maxFaces · bodies $maxBodies · light $lightAvg/255" + (if (md == Overlay.Mode.GOWN) " · clothes ${clothesPct.toInt()}%" else "") + "\n" +
                "$chips\nPoint at 1–4 people. LOOK changes the outfit."
            runOnUiThread { stats.text = text }
            diary(fps, md, cam, avg(sumFace), avg(sumPose), avg(sumSeg), maxFaces, maxBodies, lightAvg, chips, frame.width, frame.height)
            frames = 0; windowStart = now; sumFace = 0; sumPose = 0; sumSeg = 0; maxFaces = 0; maxBodies = 0; sumLight = 0; classes = sortedSetOf()
        }
    }

    /** Average brightness 0..255 from a 24 x 24 grid of pixels. */
    private fun light(b: Bitmap): Long {
        var sum = 0L; var n = 0
        for (gy in 0 until 24) for (gx in 0 until 24) {
            val c = b.getPixel(gx * (b.width - 1) / 23, gy * (b.height - 1) / 23)
            sum += (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000; n++
        }
        return sum / n
    }

    private fun diary(fps: Float, md: Overlay.Mode, cam: String, face: String, pose: String, seg: String, faces: Int, bodies: Int, lightAvg: Long, chips: String, w: Int, h: Int) {
        try {
            val file = File(getExternalFilesDir(null), "dresslab.csv")
            val head = !file.exists()
            file.appendText(
                (if (head) "time,phone,mode,camera,fps,face_ms,body_ms,dress_ms,faces,bodies,light,clothes_pct,classes_seen,frame,chips\n" else "") +
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()) + "," + Build.MODEL + "," + md + "," + cam + "," +
                String.format(Locale.US, "%.1f", fps) + ",$face,$pose,$seg,$faces,$bodies,$lightAvg," +
                (if (md == Overlay.Mode.GOWN) clothesPct.toInt().toString() else "") + "," + classes.joinToString("/") + ",${w}x$h," + chips + "\n")
        } catch (e: Exception) { }
    }

    override fun onDestroy() {
        super.onDestroy()
        work.execute { trackers?.close() }
        work.shutdown()
    }
}
