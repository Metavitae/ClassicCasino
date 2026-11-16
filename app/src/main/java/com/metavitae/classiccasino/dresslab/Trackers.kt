package com.metavitae.classiccasino.dresslab

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker

/** One point on the picture, 0..1 across and down, plus how sure the model is that it can see it. */
class Pt(val x: Float, val y: Float, val seen: Float = 1f)

/** What one frame found. Masks are one byte per pixel (the class of that pixel), same size as the frame. */
class Found(
    val w: Int, val h: Int,
    val faces: List<List<Pt>>, val bodies: List<List<Pt>>,
    val mask: ByteArray?, val maskW: Int, val maskH: Int,
    val faceMs: Long, val poseMs: Long, val segMs: Long,
)

/**
 * The three Google MediaPipe models (all run on the phone, no internet): face points, body points and the
 * "selfie multiclass" segmenter that paints each pixel as hair, skin, clothes or background.
 * Each tries the phone's graphics chip (GPU) first and falls back to the main chip (CPU).
 */
class Trackers(private val ctx: Context, people: Int) {
    var face: FaceLandmarker? = null; private set
    var pose: PoseLandmarker? = null; private set
    var seg: ImageSegmenter? = null; private set
    val chips = mutableMapOf<String, String>()   // model -> "GPU" / "CPU" / "failed: ..."

    init {
        face = make("face") { d ->
            FaceLandmarker.createFromOptions(ctx, FaceLandmarker.FaceLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").setDelegate(d).build())
                .setRunningMode(RunningMode.VIDEO).setNumFaces(people).build())
        }
        pose = make("pose") { d ->
            PoseLandmarker.createFromOptions(ctx, PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("pose_landmarker_lite.task").setDelegate(d).build())
                .setRunningMode(RunningMode.VIDEO).setNumPoses(people).build())
        }
        seg = make("dress") { d ->
            ImageSegmenter.createFromOptions(ctx, ImageSegmenter.ImageSegmenterOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("selfie_multiclass_256x256.tflite").setDelegate(d).build())
                .setRunningMode(RunningMode.VIDEO).setOutputCategoryMask(true).setOutputConfidenceMasks(false).build())
        }
    }

    private fun <T> make(name: String, build: (Delegate) -> T): T? {
        for (d in listOf(Delegate.GPU, Delegate.CPU)) {
            try { val t = build(d); chips[name] = d.name; return t } catch (e: Throwable) { chips[name] = "failed: ${e.message?.take(60)}" }
        }
        return null
    }

    private var lastTs = 0L

    fun run(frame: Bitmap, useFace: Boolean, usePose: Boolean, useSeg: Boolean): Found {
        val img = BitmapImageBuilder(frame).build()
        var ts = SystemClock.uptimeMillis(); if (ts <= lastTs) ts = lastTs + 1; lastTs = ts
        var faces: List<List<Pt>> = emptyList(); var bodies: List<List<Pt>> = emptyList()
        var mask: ByteArray? = null; var mw = 0; var mh = 0
        var fMs = -1L; var pMs = -1L; var sMs = -1L
        if (useFace) face?.let { f ->
            val t0 = SystemClock.elapsedRealtime()
            val r = f.detectForVideo(img, ts)
            faces = r.faceLandmarks().map { l -> l.map { Pt(it.x(), it.y()) } }
            fMs = SystemClock.elapsedRealtime() - t0
        }
        if (usePose) pose?.let { p ->
            val t0 = SystemClock.elapsedRealtime()
            val r = p.detectForVideo(img, ts)
            bodies = r.landmarks().map { l -> l.map { Pt(it.x(), it.y(), it.visibility().orElse(1f)) } }
            pMs = SystemClock.elapsedRealtime() - t0
        }
        if (useSeg) seg?.let { s ->
            val t0 = SystemClock.elapsedRealtime()
            val r = s.segmentForVideo(img, ts)
            val cm = r.categoryMask()
            if (cm.isPresent) {
                val m = cm.get(); mw = m.width; mh = m.height
                val buf = ByteBufferExtractor.extract(m); buf.rewind()
                mask = ByteArray(buf.remaining()).also { buf.get(it) }
                m.close()
            }
            sMs = SystemClock.elapsedRealtime() - t0
        }
        return Found(frame.width, frame.height, faces, bodies, mask, mw, mh, fMs, pMs, sMs)
    }

    fun close() { face?.close(); pose?.close(); seg?.close() }
}
