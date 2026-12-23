package com.canis.hejje.ui.live

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

/** One picture of the tiger: nothing in it changes once it is handed over. */
internal class TigerFrame(
    val pose: FloatArray, val tail: Double, val breath: Double, val shut: Boolean,
    /** Which way it faces on screen (radians clockwise from up), and how far it is seen from above (0: straight down). */
    val yaw: Double, val pitch: Double,
    /** Pixels to its unit, and of its outline. */
    val scale: Double, val outline: Double,
    val dark: Boolean,
)

/**
 * Draws the tiger into a see-through surface with OpenGL ES 2, all on one thread of its own: the page
 * never waits for it. Whatever fails throws, and the caller shows an arrow instead.
 */
internal class TigerGl(private val body: TigerBody, surface: SurfaceTexture) {
    private val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var window: EGLSurface = EGL14.EGL_NO_SURFACE

    private class Program(vertex: String, fragment: String) {
        val id = glCreateProgram()
        private val places = HashMap<String, Int>()

        init {
            for ((type, source) in listOf(GL_VERTEX_SHADER to vertex, GL_FRAGMENT_SHADER to fragment)) {
                val s = glCreateShader(type)
                glShaderSource(s, source)
                glCompileShader(s)
                val ok = IntArray(1)
                glGetShaderiv(s, GL_COMPILE_STATUS, ok, 0)
                check(ok[0] == GL_TRUE) { "Shader: " + glGetShaderInfoLog(s) }
                glAttachShader(id, s)
            }
            glLinkProgram(id)
            val ok = IntArray(1)
            glGetProgramiv(id, GL_LINK_STATUS, ok, 0)
            check(ok[0] == GL_TRUE) { "Program: " + glGetProgramInfoLog(id) }
        }

        fun uniform(name: String) = places.getOrPut(name) { glGetUniformLocation(id, name) }
        fun attribute(name: String) = places.getOrPut("a:$name") { glGetAttribLocation(id, name) }
        fun set(name: String, v: Double) = glUniform1f(uniform(name), v.toFloat())
        fun set4(name: String, a: Double, b: Double, c: Double, d: Double) = glUniform4f(uniform(name), a.toFloat(), b.toFloat(), c.toFloat(), d.toFloat())
    }

    private val drawn: Program
    private val tail: Program
    private val shade: Program
    private val vertices: Int
    private val indices: Int
    private val square: Int
    private val tailPoints: Int
    private val tailData = ByteBuffer.allocateDirect(Tiger.TAIL * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val matrices = FloatArray(Tiger.BONES * 12)

    init {
        try {
            check(display != EGL14.EGL_NO_DISPLAY && EGL14.eglInitialize(display, IntArray(1), 0, IntArray(1), 0)) { "No display" }
            // Smooth edges where the phone has them.
            val config = config(4) ?: config(0) ?: error("No surface format")
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            check(context != EGL14.EGL_NO_CONTEXT) { "No context" }
            window = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
            check(window != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display, window, window, context)) { "No surface" }
            drawn = Program(TigerShaders.BODY_V, TigerShaders.BODY_F)
            tail = Program(TigerShaders.TAIL_V, TigerShaders.TAIL_F)
            shade = Program(TigerShaders.SHADE_V, TigerShaders.SHADE_F)
            val b = IntArray(4)
            glGenBuffers(4, b, 0)
            vertices = b[0]; indices = b[1]; square = b[2]; tailPoints = b[3]
            glBindBuffer(GL_ARRAY_BUFFER, vertices)
            glBufferData(GL_ARRAY_BUFFER, body.vertices.capacity(), body.vertices, GL_STATIC_DRAW)
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, indices)
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, body.indices.capacity(), body.indices, GL_STATIC_DRAW)
            val corners = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
            corners.put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).position(0)
            glBindBuffer(GL_ARRAY_BUFFER, square)
            glBufferData(GL_ARRAY_BUFFER, 32, corners, GL_STATIC_DRAW)
        } catch (e: Throwable) {
            release()
            throw e
        }
    }

    private fun config(samples: Int): EGLConfig? {
        val want = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_DEPTH_SIZE, 16,
            EGL14.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL14.EGL_SAMPLES, samples, EGL14.EGL_NONE,
        )
        val found = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        return if (EGL14.eglChooseConfig(display, want, 0, found, 0, 1, n, 0) && n[0] > 0) found[0] else null
    }

    private fun attribute(p: Program, name: String, buffer: Int, size: Int, type: Int, normal: Boolean, stride: Int, from: Int) {
        val a = p.attribute(name)
        if (a < 0) return
        glBindBuffer(GL_ARRAY_BUFFER, buffer)
        glEnableVertexAttribArray(a)
        glVertexAttribPointer(a, size, type, normal, stride, from)
    }

    fun draw(f: TigerFrame, width: Int, height: Int) {
        glViewport(0, 0, width, height)
        glClearColor(0f, 0f, 0f, 0f)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        val m = Tiger.bones(f.pose, body)
        val sy = sin(f.yaw); val cy = cos(f.yaw); val sp = sin(f.pitch); val cp = cos(f.pitch)
        fun view(p: Program) {
            glUseProgram(p.id)
            p.set4("V", sy, cy, sp, cp)
            p.set4("C", 2 * f.scale / width, 2 * f.scale / height, .0, .0)
            p.set("dark", if (f.dark) 1.0 else .0)
        }

        // The shadow it stands in, and one under each paw that is down.
        glEnable(GL_BLEND)
        glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
        glDisable(GL_DEPTH_TEST)
        view(shade)
        attribute(shade, "p", square, 2, GL_FLOAT, false, 0, 0)
        fun shadow(x: Double, y: Double, w: Double, h: Double, strength: Double) {
            shade.set4("E", x, y, w, h)
            shade.set("al", strength)
            glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
        }
        val mid = Tiger.apply(m[1], -.1, .0, .8)
        val head = Tiger.apply(m[4], .98, .0, .98)
        val hips = Tiger.apply(m[0], -.5, .0, .8)
        val flat = if (mid[2] < .5) 1.15 else 1.0
        shadow((hips[0] + head[0]) / 2 - .08, (hips[1] + head[1]) / 2, 1.05 * flat, .50 * flat * .85, .62)
        shadow(hips[0], hips[1], .5, .42 * .85, .62)
        shadow(mid[0] + .35, mid[1], .5, .42 * .85, .62)
        for (l in 0..3) {
            val p = Tiger.LEGS[l][3].let { (x, y, _) -> Tiger.apply(m[7 + 3 * l], x + .05, y, .0) }
            shadow(p[0], p[1], .20, .15, 1.1 * exp(-max(.0, p[2]) * 14))
        }

        // Each part twice: a little wider in the outline's colour, then itself.
        glEnable(GL_DEPTH_TEST)
        val rims = doubleArrayOf(f.outline / f.scale, .0)
        fun line(p: Program) = if (f.dark) glUniform3f(p.uniform("line"), .06f, .09f, .07f) else glUniform3f(p.uniform("line"), 1f, 1f, 1f)
        view(tail)
        line(tail)
        tailData.clear()
        tailData.put(Tiger.tail(f.pose, m[0], f.tail)).flip()
        glBindBuffer(GL_ARRAY_BUFFER, tailPoints)
        glBufferData(GL_ARRAY_BUFFER, Tiger.TAIL * 4, tailData, GL_DYNAMIC_DRAW)
        attribute(tail, "p", tailPoints, 3, GL_FLOAT, false, 32, 0)
        attribute(tail, "n", tailPoints, 3, GL_FLOAT, false, 32, 12)
        attribute(tail, "t", tailPoints, 2, GL_FLOAT, false, 32, 24)
        for (w in rims) {
            tail.set("ol", w); tail.set("mode", if (w > 0) 1.0 else .0)
            glDrawArrays(GL_TRIANGLE_STRIP, 0, Tiger.TAIL / 8)
        }

        view(drawn)
        line(drawn)
        m.forEachIndexed { i, b -> for (k in 0..11) matrices[i * 12 + k] = b[k].toFloat() }
        glUniform4fv(drawn.uniform("B"), Tiger.BONES * 3, matrices, 0)
        drawn.set("shut", if (f.shut) 1.0 else .0)
        drawn.set("br", f.breath)
        val ik = f.pose[Tiger.IK]
        glUniform2f(drawn.uniform("bl"), f.pose[Tiger.leg(0, Tiger.W)] * ik, f.pose[Tiger.leg(1, Tiger.W)] * ik)
        attribute(drawn, "p", vertices, 3, GL_SHORT, true, TigerBody.STRIDE, 0)
        attribute(drawn, "n", vertices, 3, GL_BYTE, true, TigerBody.STRIDE, TigerBody.NORMAL)
        attribute(drawn, "j", vertices, 4, GL_UNSIGNED_BYTE, false, TigerBody.STRIDE, TigerBody.BONE)
        attribute(drawn, "w", vertices, 4, GL_UNSIGNED_BYTE, true, TigerBody.STRIDE, TigerBody.SHARE)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, indices)
        for (w in rims) {
            drawn.set("ol", w); drawn.set("mode", if (w > 0) 1.0 else .0)
            glDrawElements(GL_TRIANGLES, body.count, GL_UNSIGNED_SHORT, 0)
        }
        check(EGL14.eglSwapBuffers(display, window)) { "Not shown: " + EGL14.eglGetError() }
    }

    fun release() {
        if (display == EGL14.EGL_NO_DISPLAY) return
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (window != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, window)
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        window = EGL14.EGL_NO_SURFACE; context = EGL14.EGL_NO_CONTEXT
        EGL14.eglReleaseThread()
    }
}
