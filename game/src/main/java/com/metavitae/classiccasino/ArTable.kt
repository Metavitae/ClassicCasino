package com.metavitae.classiccasino

import android.app.Activity
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.SystemClock
import com.google.ar.core.Anchor
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.sqrt

/**
 * Google AR for the table (phones that have it, like the 8T; the POCO has none and keeps tap-to-place).
 * Google AR shows the camera picture and finds the real table top; a tap pins the felt there at real size, and every
 * frame the four corners of the felt are worked out on screen, so TableView can draw the same table in true perspective.
 * Same pattern as Marblation's building screen.
 */
class ArTable(
    private val a: Activity,
    private val onCorners: (FloatArray?) -> Unit,
    /** pinned = a felt is on the table; missed = a tap just now found no table top. */
    private val onPinned: (pinned: Boolean, missed: Boolean) -> Unit,
    /** lostLong = the table has been out of sight a while (the guest may tap to put it back); note = a diary line. */
    private val onLost: (lostLong: Boolean, note: String?) -> Unit = { _, _ -> },
    /** a game drawn in 3D on the table, in this same picture (so it never trails behind the camera); null = 2D felt */
    private val scene: com.metavitae.classiccasino.gl.Scene3D? = null
) : GLSurfaceView.Renderer {
    companion object {
        /** True only when Google AR is on this phone and ready (it may answer "still checking" at first). */
        fun status(a: Activity): ArCoreApk.Availability = runCatching { ArCoreApk.getInstance().checkAvailability(a) }.getOrDefault(ArCoreApk.Availability.UNSUPPORTED_DEVICE_NOT_CAPABLE)
        /** The felt in metres: a small bar table top. */
        const val FELT_W = 0.70f
        const val FELT_D = FELT_W * 0.66f
    }

    val view: GLSurfaceView = GLSurfaceView(a).apply {
        preserveEGLContextOnPause = true; setEGLContextClientVersion(2); setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        setRenderer(this@ArTable); renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
    }
    private var session: Session? = null
    var failed: String? = null; private set

    @Volatile private var tap: FloatArray? = null
    @Volatile private var clearAsked = false
    private var anchor: Anchor? = null
    private val fwd = FloatArray(3); private val right = FloatArray(3)
    /** Where the felt's middle was last seen on screen, to find the table again by itself. */
    private var lastCenter: FloatArray? = null
    private var lostSince = 0L; private var lostWhy = ""; private var lostLong = false; private var lastFind = 0L

    private var tex = 0; private var prog = 0; private var w = 1; private var h = 1
    @Volatile private var geoSet = false
    private val quad: FloatBuffer = buf(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    private val uv: FloatBuffer = buf(FloatArray(8))
    private val viewM = FloatArray(16); private val proj = FloatArray(16); private val vp = FloatArray(16)
    private val tableM = FloatArray(16); private val eye = FloatArray(3)
    /** vp / tableM / eye hold the last good view of the table */
    private var haveLast = false

    fun tapAt(x: Float, y: Float) { tap = floatArrayOf(x, y) }
    fun clear() { clearAsked = true }

    fun resume(): Boolean {
        if (session == null) {
            try {
                session = Session(a).also { s ->
                    val c = Config(s)
                    c.focusMode = Config.FocusMode.AUTO
                    c.planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
                    c.updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                    c.lightEstimationMode = Config.LightEstimationMode.DISABLED
                    c.instantPlacementMode = Config.InstantPlacementMode.DISABLED
                    s.configure(c)
                }
            } catch (e: Exception) { failed = e.javaClass.simpleName; return false }
            geoSet = false
        }
        try { session?.resume() } catch (e: Exception) { failed = e.javaClass.simpleName; return false }
        view.onResume()
        return true
    }
    fun pause() { view.onPause(); session?.pause() }
    fun close() { session?.close(); session = null }

    override fun onSurfaceCreated(g: GL10?, c: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        val t = IntArray(1); GLES20.glGenTextures(1, t, 0); tex = t[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        prog = program("attribute vec2 p; attribute vec2 t; varying vec2 v; void main(){ v=t; gl_Position=vec4(p,0.0,1.0); }",
            "#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying vec2 v; uniform samplerExternalOES s; void main(){ gl_FragColor=vec4(texture2D(s,v).rgb,1.0); }")
        scene?.glInit()
    }

    override fun onSurfaceChanged(g: GL10?, width: Int, height: Int) {
        w = width; h = height; GLES20.glViewport(0, 0, w, h)
        geoSet = false
    }

    override fun onDrawFrame(g: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val s = session ?: return
        try {
            if (!geoSet) { @Suppress("DEPRECATION") s.setDisplayGeometry(a.windowManager.defaultDisplay.rotation, w, h); geoSet = true }
            s.setCameraTextureName(tex)
            val frame = s.update()
            if (frame.hasDisplayGeometryChanged()) { quad.position(0); uv.position(0); frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, quad, Coordinates2d.TEXTURE_NORMALIZED, uv) }
            if (frame.timestamp != 0L) drawCamera()
            val cam = frame.camera

            if (clearAsked) { clearAsked = false; anchor?.detach(); anchor = null; lastCenter = null; haveLast = false; onPinned(false, false) }
            tap?.let { t ->
                tap = null
                if (cam.trackingState == TrackingState.TRACKING) {
                    // only a real table top (founder Nov 24: a best guess at a metre drifted as Google AR firmed it up);
                    // inside the part of the table it has seen first, else anywhere on that same table top
                    val hit = planeHit(frame, t[0], t[1]) ?: planeHit(frame, t[0], t[1], inside = false)
                    if (pin(hit, cam)) onPinned(true, false) else onPinned(anchor != null, true)
                } else onPinned(anchor != null, true)
            }

            val now = SystemClock.uptimeMillis()
            // Google AR gave up on this anchor for good (a long loss resets its map): drop it and look for the table again
            anchor?.let { if (it.trackingState == TrackingState.STOPPED) { it.detach(); anchor = null; lostWhy += " · anchor stopped" } }
            val an = anchor
            if (cam.trackingState != TrackingState.TRACKING || an == null || an.trackingState != TrackingState.TRACKING) {
                if (lastCenter != null && lostSince == 0L) { lostSince = now; lostWhy = "camera ${cam.trackingState}" + (if (cam.trackingState != TrackingState.TRACKING) " (${cam.trackingFailureReason})" else "") + ", anchor ${an?.trackingState ?: "none"}" }
                if (lostSince != 0L && !lostLong && now - lostSince > 2500) { lostLong = true; onLost(true, "lost the table: $lostWhy") }
                // the anchor is gone but the camera sees again: put the felt back on the table top where it was last seen
                val c = lastCenter
                if (anchor == null && c != null && cam.trackingState == TrackingState.TRACKING && now - lastFind > 400) {
                    lastFind = now
                    if (pin(planeHit(frame, c[0], c[1]), cam)) lostWhy += " · found again by itself"
                }
                onCorners(null)
                if (scene != null && lastCenter != null) {
                    // a short loss (too close, a quick swing): the table stays where it was last seen, no jump;
                    // a long one: the game goes on at a fixed tilt over the camera picture
                    if (!lostLong && haveLast) scene.drawAr(vp, tableM, eye) else scene.drawLite(w, h)
                }
                return
            }
            if (lostSince != 0L) {
                val ms = now - lostSince
                if (ms > 1000) onLost(false, "table back after ${"%.1f".format(ms / 1000f)} s ($lostWhy)") else if (lostLong) onLost(false, null)
                lostSince = 0L; lostLong = false; lostWhy = ""
            }
            haveLast = true
            cam.getViewMatrix(viewM, 0); cam.getProjectionMatrix(proj, 0, 0.03f, 60f)
            Matrix.multiplyMM(vp, 0, proj, 0, viewM, 0)
            val p = an.pose
            val cx = p.tx(); val cy = p.ty(); val cz = p.tz()
            val hw = FELT_W / 2; val hd = FELT_D / 2
            // far-left, far-right, near-right, near-left: the same order as TableView's felt rectangle
            val pts = arrayOf(
                floatArrayOf(cx + fwd[0] * hd - right[0] * hw, cy, cz + fwd[2] * hd - right[2] * hw),
                floatArrayOf(cx + fwd[0] * hd + right[0] * hw, cy, cz + fwd[2] * hd + right[2] * hw),
                floatArrayOf(cx - fwd[0] * hd + right[0] * hw, cy, cz - fwd[2] * hd + right[2] * hw),
                floatArrayOf(cx - fwd[0] * hd - right[0] * hw, cy, cz - fwd[2] * hd - right[2] * hw))
            val out = FloatArray(8); val v = FloatArray(4); val r = FloatArray(4)
            for (i in 0..3) {
                v[0] = pts[i][0]; v[1] = pts[i][1]; v[2] = pts[i][2]; v[3] = 1f
                Matrix.multiplyMV(r, 0, vp, 0, v, 0)
                if (r[3] <= 0.01f) { onCorners(null); return }
                out[i * 2] = (r[0] / r[3] + 1f) / 2f * w
                out[i * 2 + 1] = (1f - r[1] / r[3]) / 2f * h
            }
            lastCenter = floatArrayOf((out[0] + out[2] + out[4] + out[6]) / 4f, (out[1] + out[3] + out[5] + out[7]) / 4f)
            onCorners(out)
            if (scene != null) {
                // the felt's own frame: x = right, y = up, z = toward you (-fwd), at the anchor
                java.util.Arrays.fill(tableM, 0f)
                tableM[0] = right[0]; tableM[2] = right[2]; tableM[5] = 1f; tableM[8] = -fwd[0]; tableM[10] = -fwd[2]
                tableM[12] = cx; tableM[13] = cy; tableM[14] = cz; tableM[15] = 1f
                val cp = cam.pose; eye[0] = cp.tx(); eye[1] = cp.ty(); eye[2] = cp.tz()
                scene.drawAr(vp, tableM, eye)
            }
        } catch (e: Exception) { onCorners(null) }
    }

    private fun planeHit(frame: com.google.ar.core.Frame, x: Float, y: Float, inside: Boolean = true): HitResult? = frame.hitTest(x, y).firstOrNull { r ->
        val tr = r.trackable
        tr is Plane && tr.type == Plane.Type.HORIZONTAL_UPWARD_FACING && tr.trackingState == TrackingState.TRACKING && (!inside || tr.isPoseInPolygon(r.hitPose))
    }

    /** Pins the felt at this hit, its guest edge facing the phone. False when there was nothing to pin to. */
    private fun pin(hit: HitResult?, cam: com.google.ar.core.Camera): Boolean {
        // pinned to the room, not to Google AR's idea of the table top (that one pauses and shifts as the table is re-measured)
        val made = hit?.let { h -> runCatching { session?.createAnchor(h.hitPose) }.getOrNull() } ?: return false
        anchor?.detach(); anchor = made
        val p = made.pose; val c = cam.pose
        var fx = p.tx() - c.tx(); var fz = p.tz() - c.tz()
        val l = sqrt(fx * fx + fz * fz).coerceAtLeast(1e-4f); fx /= l; fz /= l
        fwd[0] = fx; fwd[1] = 0f; fwd[2] = fz
        right[0] = -fz; right[1] = 0f; right[2] = fx
        return true
    }

    private fun drawCamera() {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(false)
        GLES20.glUseProgram(prog)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "s"), 0)
        val ap = GLES20.glGetAttribLocation(prog, "p"); val at = GLES20.glGetAttribLocation(prog, "t")
        quad.position(0); uv.position(0)
        GLES20.glVertexAttribPointer(ap, 2, GLES20.GL_FLOAT, false, 0, quad); GLES20.glEnableVertexAttribArray(ap)
        GLES20.glVertexAttribPointer(at, 2, GLES20.GL_FLOAT, false, 0, uv); GLES20.glEnableVertexAttribArray(at)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(ap); GLES20.glDisableVertexAttribArray(at)
        GLES20.glDepthMask(true)
    }

    private fun buf(f: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(f.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(f); position(0) }
    private fun program(vs: String, fs: String): Int {
        fun sh(type: Int, src: String) = GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it) }
        return GLES20.glCreateProgram().also { GLES20.glAttachShader(it, sh(GLES20.GL_VERTEX_SHADER, vs)); GLES20.glAttachShader(it, sh(GLES20.GL_FRAGMENT_SHADER, fs)); GLES20.glLinkProgram(it) }
    }
}
