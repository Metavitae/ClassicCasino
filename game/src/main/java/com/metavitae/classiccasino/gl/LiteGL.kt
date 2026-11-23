package com.metavitae.classiccasino.gl

import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Phones without Google AR (the POCO): a see-through GL picture over the camera picture, the table drawn at a fixed
 * tilt where the felt was tapped. 30 pictures a second, like the AR picture (cooler phone).
 */
class LiteGL(c: Context, private val scene: Scene3D) : GLSurfaceView(c), GLSurfaceView.Renderer {
    private var w = 1; private var h = 1; private var last = 0L
    init {
        setEGLContextClientVersion(2); setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        holder.setFormat(PixelFormat.TRANSLUCENT); setZOrderMediaOverlay(true)
        preserveEGLContextOnPause = true
        setRenderer(this); renderMode = RENDERMODE_CONTINUOUSLY
    }
    override fun onSurfaceCreated(g: GL10?, c: EGLConfig?) { GLES20.glClearColor(0f, 0f, 0f, 0f); scene.glInit() }
    override fun onSurfaceChanged(g: GL10?, width: Int, height: Int) { w = width; h = height; GLES20.glViewport(0, 0, w, h) }
    override fun onDrawFrame(g: GL10?) {
        val since = System.nanoTime() - last
        if (since in 0 until 31_000_000L) try { Thread.sleep((31_000_000L - since) / 1_000_000L) } catch (_: InterruptedException) {}
        last = System.nanoTime()
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        scene.drawLite(w, h)
    }
}
