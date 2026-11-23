package com.metavitae.classiccasino.gl

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Classic Casino's native 3D (the Six Suns GP / Rumble way: the camera picture and the 3D in ONE GL picture, so what
 * stands on the table never trails behind it). Copied from Rumble's gl/ (Mesh, shapes, shading), not shared with it:
 * Rumble is never edited from here. Each mesh is plain triangles: position (3), normal (3), texture (2).
 */
class Mesh(val data: FloatArray) {
    val count = data.size / 8
    private val buf: FloatBuffer = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(data); position(0) }
    private var vbo = 0
    fun bind(aP: Int, aN: Int, aT: Int) {
        if (vbo == 0) { val b = IntArray(1); GLES20.glGenBuffers(1, b, 0); vbo = b[0]; GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo); GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, count * 32, buf, GLES20.GL_STATIC_DRAW) }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glVertexAttribPointer(aP, 3, GLES20.GL_FLOAT, false, 32, 0); GLES20.glEnableVertexAttribArray(aP)
        if (aN >= 0) { GLES20.glVertexAttribPointer(aN, 3, GLES20.GL_FLOAT, false, 32, 12); GLES20.glEnableVertexAttribArray(aN) }
        if (aT >= 0) { GLES20.glVertexAttribPointer(aT, 2, GLES20.GL_FLOAT, false, 32, 24); GLES20.glEnableVertexAttribArray(aT) }
    }
    /** after the GL picture is made again (app paused) the buffer must be made again */
    fun lost() { vbo = 0 }
}

/** A surface: colour, how metal it is, how rough, how much glossy clear coat, and an optional picture. */
class Mat(val r: Float, val g: Float, val b: Float, val metal: Float, val rough: Float, val coat: Float = 0f, var tex: Tex? = null) {
    companion object {
        fun rgb(hex: Int, metal: Float, rough: Float, coat: Float = 0f, tex: Tex? = null) =
            Mat(((hex shr 16) and 255) / 255f, ((hex shr 8) and 255) / 255f, (hex and 255) / 255f, metal, rough, coat, tex)
    }
}

/** A picture for GL (sides must be powers of two: 128, 256, 1024, 2048...). Set a new bitmap to change it. */
class Tex(@Volatile var bmp: Bitmap) {
    private var id = 0; private var shown: Bitmap? = null
    fun bind(unit: Int) {
        if (id == 0) { val t = IntArray(1); GLES20.glGenTextures(1, t, 0); id = t[0]; shown = null }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        val b = bmp
        if (b !== shown) {
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0); GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D); shown = b
        }
    }
    fun lost() { id = 0; shown = null }
}

object Geo {
    class B {
        val f = ArrayList<Float>(4096)
        fun v(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, w: Float) { f.add(x); f.add(y); f.add(z); f.add(nx); f.add(ny); f.add(nz); f.add(u); f.add(w) }
        fun mesh() = Mesh(f.toFloatArray())
        /** adds another mesh moved by matrix m (its normals turned with it) */
        fun add(src: Mesh, m: FloatArray) {
            val p = FloatArray(4); val o = FloatArray(4); val d = src.data
            for (i in 0 until src.count) { val k = i * 8
                p[0] = d[k]; p[1] = d[k + 1]; p[2] = d[k + 2]; p[3] = 1f; Matrix.multiplyMV(o, 0, m, 0, p, 0); val x = o[0]; val y = o[1]; val z = o[2]
                p[0] = d[k + 3]; p[1] = d[k + 4]; p[2] = d[k + 5]; p[3] = 0f; Matrix.multiplyMV(o, 0, m, 0, p, 0)
                val l = sqrt(o[0] * o[0] + o[1] * o[1] + o[2] * o[2]).coerceAtLeast(1e-6f)
                v(x, y, z, o[0] / l, o[1] / l, o[2] / l, d[k + 6], d[k + 7]) }
        }
    }

    /**
     * A shape turned round the up axis from a side outline (a lathe): each point is (radius, height, picture v).
     * Angle 0 is the far side (-z) and it goes clockwise seen from above; picture u = angle / 360.
     */
    fun lathe(pts: List<FloatArray>, seg: Int): Mesh {
        val b = B()
        for (j in 0 until pts.size - 1) {
            val p0 = pts[j]; val p1 = pts[j + 1]
            val dr = p1[0] - p0[0]; val dy = p1[1] - p0[1]; val l = sqrt(dr * dr + dy * dy).coerceAtLeast(1e-6f)
            val nr = dy / l; val ny = -dr / l
            for (i in 0 until seg) {
                val a0 = (i / seg.toFloat() * 2 * PI).toFloat(); val a1 = ((i + 1) / seg.toFloat() * 2 * PI).toFloat()
                fun pt(p: FloatArray, a: Float, u: Float) = b.v(p[0] * sin(a), p[1], -p[0] * cos(a), nr * sin(a), ny, -nr * cos(a), u, p[2])
                val u0 = i / seg.toFloat(); val u1 = (i + 1) / seg.toFloat()
                pt(p0, a0, u0); pt(p1, a0, u0); pt(p1, a1, u1)
                pt(p0, a0, u0); pt(p1, a1, u1); pt(p0, a1, u1)
            }
        }
        return b.mesh()
    }

    /** A box (w across, h up, d deep), centred. */
    fun box(w: Float, h: Float, d: Float): Mesh {
        val b = B(); val x = w / 2; val y = h / 2; val z = d / 2
        fun q(nx: Float, ny: Float, nz: Float, c: Array<FloatArray>) { for (i in intArrayOf(0, 1, 2, 0, 2, 3)) b.v(c[i][0], c[i][1], c[i][2], nx, ny, nz, if (i == 1 || i == 2) 1f else 0f, if (i >= 2) 1f else 0f) }
        q(0f, 1f, 0f, arrayOf(floatArrayOf(-x, y, z), floatArrayOf(x, y, z), floatArrayOf(x, y, -z), floatArrayOf(-x, y, -z)))
        q(0f, -1f, 0f, arrayOf(floatArrayOf(-x, -y, -z), floatArrayOf(x, -y, -z), floatArrayOf(x, -y, z), floatArrayOf(-x, -y, z)))
        q(0f, 0f, 1f, arrayOf(floatArrayOf(-x, -y, z), floatArrayOf(x, -y, z), floatArrayOf(x, y, z), floatArrayOf(-x, y, z)))
        q(0f, 0f, -1f, arrayOf(floatArrayOf(x, -y, -z), floatArrayOf(-x, -y, -z), floatArrayOf(-x, y, -z), floatArrayOf(x, y, -z)))
        q(1f, 0f, 0f, arrayOf(floatArrayOf(x, -y, z), floatArrayOf(x, -y, -z), floatArrayOf(x, y, -z), floatArrayOf(x, y, z)))
        q(-1f, 0f, 0f, arrayOf(floatArrayOf(-x, -y, -z), floatArrayOf(-x, -y, z), floatArrayOf(-x, y, z), floatArrayOf(-x, y, -z)))
        return b.mesh()
    }

    /** A tube along y (radius at the top and at the bottom), with flat caps. */
    fun cylinder(rt: Float, rb: Float, h: Float, seg: Int = 24): Mesh =
        lathe(listOf(floatArrayOf(0f, -h / 2, 0f), floatArrayOf(rb, -h / 2, 0f), floatArrayOf(rt, h / 2, 0f), floatArrayOf(0f, h / 2, 0f)), seg)

    fun sphere(r: Float, ws: Int = 20, hs: Int = 14): Mesh {
        val b = B()
        fun p(i: Int, j: Int): FloatArray { val th = (j / hs.toFloat() * PI).toFloat(); val ph = (i / ws.toFloat() * 2 * PI).toFloat()
            val x = sin(th) * cos(ph); val y = cos(th); val z = sin(th) * sin(ph); return floatArrayOf(x * r, y * r, z * r, x, y, z, i / ws.toFloat(), j / hs.toFloat()) }
        for (j in 0 until hs) for (i in 0 until ws) {
            val a = p(i, j); val c = p(i + 1, j); val d = p(i + 1, j + 1); val e = p(i, j + 1)
            for (q in listOf(a, d, c, a, e, d)) b.v(q[0], q[1], q[2], q[3], q[4], q[5], q[6], q[7])
        }
        return b.mesh()
    }

    /** A flat card lying on the ground (y up), w across and d deep; picture v grows toward you (+z). */
    fun ground(w: Float, d: Float): Mesh {
        val b = B(); val x = w / 2; val z = d / 2
        b.v(-x, 0f, -z, 0f, 1f, 0f, 0f, 0f); b.v(-x, 0f, z, 0f, 1f, 0f, 0f, 1f); b.v(x, 0f, z, 0f, 1f, 0f, 1f, 1f)
        b.v(-x, 0f, -z, 0f, 1f, 0f, 0f, 0f); b.v(x, 0f, z, 0f, 1f, 0f, 1f, 1f); b.v(x, 0f, -z, 0f, 1f, 0f, 1f, 0f)
        return b.mesh()
    }

    /** A flat card facing +z (for a word that turns to face you). */
    fun card(w: Float, h: Float): Mesh {
        val b = B(); val x = w / 2; val y = h / 2
        b.v(-x, -y, 0f, 0f, 0f, 1f, 0f, 1f); b.v(x, -y, 0f, 0f, 0f, 1f, 1f, 1f); b.v(x, y, 0f, 0f, 0f, 1f, 1f, 0f)
        b.v(-x, -y, 0f, 0f, 0f, 1f, 0f, 1f); b.v(x, y, 0f, 0f, 0f, 1f, 1f, 0f); b.v(-x, y, 0f, 0f, 0f, 1f, 0f, 0f)
        return b.mesh()
    }
}

/**
 * Rumble's shading (the three.js look, by hand), copied: a warm key light from above, a cool fill, a sky/floor ambient,
 * and a made-up studio around every shiny part, so brass reflects and lacquered wood has a clear-coat shine.
 * Colours are worked out in linear light and tone-mapped. Plus: a flat colour (shadows), and a picture (felt, words).
 */
object Shade {
    var lit = 0; var flat = 0; var tex = 0
    private const val LIT_V = """
uniform mat4 uMVP; uniform mat4 uM; attribute vec3 aP; attribute vec3 aN; attribute vec2 aT;
varying vec3 vW; varying vec3 vN; varying vec2 vT;
void main(){ vec4 w = uM * vec4(aP,1.0); vW = w.xyz; vN = mat3(uM) * aN; vT = aT; gl_Position = uMVP * vec4(aP,1.0); }"""
    private const val LIT_F = """
precision mediump float;
uniform vec3 uCol; uniform float uMetal; uniform float uRough; uniform float uCoat;
uniform vec3 uEye; uniform vec3 uKey; uniform vec3 uKeyCol; uniform float uExp;
uniform sampler2D uTex; uniform float uUseTex;
varying vec3 vW; varying vec3 vN; varying vec2 vT;
vec3 lin(vec3 c){ return c*c; }
vec3 studio(vec3 r){
  float up = r.y;
  vec3 c = mix(vec3(0.05,0.05,0.08), vec3(0.75,0.78,0.9), smoothstep(-0.25, 0.55, up));
  c += vec3(2.4) * smoothstep(0.92, 0.98, abs(sin(r.x*3.0 + r.z*1.3))) * smoothstep(0.35, 0.8, up);
  c += vec3(1.6,1.5,1.3) * pow(max(0.0, dot(r, normalize(vec3(0.1,0.9,0.4)))), 40.0);
  return c;
}
void main(){
  vec3 N = normalize(vN); vec3 V = normalize(uEye - vW); if (dot(N,V) < 0.0) N = -N;
  vec3 base = lin(uCol); if (uUseTex > 0.5) base *= lin(texture2D(uTex, vT).rgb);
  vec3 L = normalize(uKey); vec3 H = normalize(L + V);
  float nl = max(dot(N,L), 0.0), nh = max(dot(N,H), 0.0);
  float shin = mix(180.0, 8.0, uRough);
  vec3 amb = mix(vec3(0.05,0.04,0.03), vec3(0.22,0.22,0.30), N.y*0.5+0.5);
  vec3 diff = base * (amb + uKeyCol*nl + vec3(0.18,0.2,0.28)*max(0.0, dot(N, normalize(vec3(-0.5,0.4,0.9)))));
  vec3 R = reflect(-V, N);
  vec3 env = studio(R);
  float fres = 0.04 + 0.96*pow(1.0 - max(dot(N,V),0.0), 5.0);
  vec3 spec = uKeyCol * pow(nh, shin) * (1.0 - uRough*0.8);
  vec3 col = mix(diff, base*env*mix(1.0, 0.55, uRough) + spec*base*2.0, uMetal);
  col += (1.0-uMetal) * (spec*0.5 + env*fres*(0.08 + 0.6*uCoat)*(1.0-uRough*0.7));
  col *= uExp;
  col = (col*(2.51*col+0.03))/(col*(2.43*col+0.59)+0.14);
  gl_FragColor = vec4(sqrt(clamp(col,0.0,1.0)), 1.0);
}"""
    private const val FLAT_V = """uniform mat4 uMVP; attribute vec3 aP; attribute vec2 aT; varying vec2 vT; void main(){ vT = aT; gl_Position = uMVP*vec4(aP,1.0); }"""
    /** a soft round shadow: dark in the middle, fading to nothing at the edge */
    private const val FLAT_F = """precision mediump float; uniform vec4 uC; varying vec2 vT;
void main(){ float d = length(vT - vec2(0.5))*2.0; float a = uC.a * smoothstep(1.0, 0.0, d); gl_FragColor = vec4(uC.rgb*a, a); }"""
    /** a picture with see-through parts (Android pictures arrive premultiplied) */
    private const val TEX_F = """precision mediump float; uniform sampler2D uTex; uniform float uA; varying vec2 vT;
void main(){ gl_FragColor = texture2D(uTex, vT) * uA; }"""

    /** a card: one cell of the card sheet (uRect), lit by hand (uShade), its round corners cut out */
    private const val CARD_V = """uniform mat4 uMVP; uniform vec4 uRect; attribute vec3 aP; attribute vec2 aT; varying vec2 vT; void main(){ vT = uRect.xy + aT*uRect.zw; gl_Position = uMVP*vec4(aP,1.0); }"""
    private const val CARD_F = """precision mediump float; uniform sampler2D uTex; uniform float uShade; varying vec2 vT;
void main(){ vec4 c = texture2D(uTex, vT); if (c.a < 0.5) discard; gl_FragColor = vec4(c.rgb / c.a * uShade, 1.0); }"""
    var card = 0

    fun init() { lit = program(LIT_V, LIT_F); flat = program(FLAT_V, FLAT_F); tex = program(FLAT_V, TEX_F); card = program(CARD_V, CARD_F); loc.clear() }
    private val loc = HashMap<String, Int>()
    fun u(p: Int, n: String): Int = loc.getOrPut("$p/$n") { GLES20.glGetUniformLocation(p, n) }
    fun a(p: Int, n: String): Int = loc.getOrPut("$p@$n") { GLES20.glGetAttribLocation(p, n) }
    /** the last shader that would not build (written in the diary), or null */
    @Volatile var error: String? = null

    private fun program(vs: String, fs: String): Int {
        fun sh(type: Int, src: String) = GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it)
            val ok = IntArray(1); GLES20.glGetShaderiv(it, GLES20.GL_COMPILE_STATUS, ok, 0); if (ok[0] == 0) error = GLES20.glGetShaderInfoLog(it) }
        return GLES20.glCreateProgram().also { GLES20.glAttachShader(it, sh(GLES20.GL_VERTEX_SHADER, vs)); GLES20.glAttachShader(it, sh(GLES20.GL_FRAGMENT_SHADER, fs)); GLES20.glLinkProgram(it) }
    }
}

/** What a game draws in 3D on the table. ArTable calls it inside Google AR's picture; LiteGL over the camera elsewhere. */
interface Scene3D {
    /** the GL picture was (re)made: build shaders, forget old buffers */
    fun glInit()
    /** Google AR: vp = the camera's view and lens, table = where the felt's middle is (x across, y up, z toward you), eye = the phone */
    fun drawAr(vp: FloatArray, table: FloatArray, eye: FloatArray)
    /** no Google AR (or the table is lost): the table seen from a fixed tilt, where the felt sits on screen */
    fun drawLite(w: Int, h: Int)
}

/**
 * The fixed tilt used where there is no Google AR (or it lost the table): the felt 94% of the screen wide, its middle
 * at cy (0 top .. 1 bottom), seen from 52 degrees up. Shared by the 3D picture and the words drawn over it.
 */
object LiteCam {
    const val FOV = 40f
    private const val ELEV = 52.0
    /** fills vp (lens x view) and eye for a w x h screen */
    fun make(w: Int, h: Int, cy: Float, vp: FloatArray, eye: FloatArray) {
        val aspect = w / h.toFloat().coerceAtLeast(1f)
        val tanH = kotlin.math.tan(Math.toRadians(FOV / 2.0)).toFloat() * aspect
        val d = com.metavitae.classiccasino.ArTable.FELT_W / (2f * .94f * tanH); val e = Math.toRadians(ELEV)
        eye[0] = 0f; eye[1] = (d * sin(e)).toFloat(); eye[2] = (d * cos(e)).toFloat()
        val v = FloatArray(16); val p = FloatArray(16); val s = FloatArray(16); val pv = FloatArray(16)
        Matrix.setLookAtM(v, 0, eye[0], eye[1], eye[2], 0f, 0f, 0f, 0f, 1f, 0f)
        Matrix.perspectiveM(p, 0, FOV, aspect, .03f, 30f)
        Matrix.setIdentityM(s, 0); s[13] = 1f - 2f * cy
        Matrix.multiplyMM(pv, 0, s, 0, p, 0); Matrix.multiplyMM(vp, 0, pv, 0, v, 0)
    }
    /** the felt's four corners on screen (far-left, far-right, near-right, near-left), as ArTable gives them */
    fun quad(w: Int, h: Int, cy: Float): FloatArray {
        val vp = FloatArray(16); make(w, h, cy, vp, FloatArray(3))
        val hw = com.metavitae.classiccasino.ArTable.FELT_W / 2; val hd = com.metavitae.classiccasino.ArTable.FELT_D / 2
        val pts = arrayOf(floatArrayOf(-hw, -hd), floatArrayOf(hw, -hd), floatArrayOf(hw, hd), floatArrayOf(-hw, hd))
        val out = FloatArray(8); val r = FloatArray(4)
        for (i in 0..3) { Matrix.multiplyMV(r, 0, vp, 0, floatArrayOf(pts[i][0], 0f, pts[i][1], 1f), 0)
            out[i * 2] = (r[0] / r[3] + 1f) / 2f * w; out[i * 2 + 1] = (1f - r[1] / r[3]) / 2f * h }
        return out
    }
}
