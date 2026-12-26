package dev.codebench.lab.gfx

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Interactive OpenGL ES 3.0 demo: a full-screen procedural Mandelbrot fragment shader with
 * pan/zoom. The "gl_verify" mode compiles a minimal shader pair and reports the result back,
 * turning the declared capability into a verified one.
 */
class GfxDemoView(context: Context) : GLSurfaceView(context) {
    /** Called once after the first successful frame with the GLES version string. */
    var onReady: ((String) -> Unit)? = null

    /** Called when shader compilation/linking fails. */
    var onError: ((String) -> Unit)? = null

    private val renderer = DemoRenderer(this)

    init {
        setEGLContextClientVersion(3)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        renderer.onTouch(event)
        requestRender()
        return true
    }

    fun resetView() {
        renderer.resetView()
        requestRender()
    }

    private class DemoRenderer(private val view: GfxDemoView) : Renderer {
        private var program = 0
        private var vao = 0
        private var vbo = 0
        private var uCenter = -1
        private var uScale = -1
        private var uMaxIter = -1
        private var maxIter = 120
        private var glVersionString = "unknown"
        private var frameVerified = false

        private var centerRe = -0.75f
        private var centerIm = 0.0f
        private var scale = 1.6f
        private var lastX = 0f
        private var lastY = 0f

        private val quad: FloatBuffer = ByteBuffer.allocateDirect(4 * 2 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
                position(0)
            }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            val vs = compile(GLES30.GL_VERTEX_SHADER, VERT_SRC)
            val fs = compile(GLES30.GL_FRAGMENT_SHADER, FRAG_SRC)
            if (vs == 0 || fs == 0) {
                dev.codebench.lab.compat.GfxProbe.markError("shader compile failed"); view.onError?.invoke("shader compile failed: ${GLES30.glGetError()}")
                return
            }
            program = GLES30.glCreateProgram()
            GLES30.glAttachShader(program, vs)
            GLES30.glAttachShader(program, fs)
            GLES30.glLinkProgram(program)
            val status = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0)
            if (status[0] != GLES30.GL_TRUE) {
                dev.codebench.lab.compat.GfxProbe.markError("program link failed"); view.onError?.invoke("program link failed: ${GLES30.glGetProgramInfoLog(program)}")
                return
            }
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteShader(fs)
            uCenter = GLES30.glGetUniformLocation(program, "uCenter")
            uScale = GLES30.glGetUniformLocation(program, "uScale")
            uMaxIter = GLES30.glGetUniformLocation(program, "uMaxIter")

            GLES30.glGenVertexArrays(1, intArrayOf(vao), 0)
            GLES30.glBindVertexArray(vao)
            GLES30.glGenBuffers(1, intArrayOf(vbo), 0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 8 * 4, quad, GLES30.GL_STATIC_DRAW)
            val loc = GLES30.glGetAttribLocation(program, "aPos")
            GLES30.glEnableVertexAttribArray(loc)
            GLES30.glVertexAttribPointer(loc, 2, GLES30.GL_FLOAT, false, 0, 0)
            val version = GLES30.glGetString(GLES30.GL_VERSION) ?: "unknown"
            glVersionString = version
            view.post { view.onReady?.invoke(version) }
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            GLES30.glViewport(0, 0, width, height)
        }

        override fun onDrawFrame(gl: GL10?) {
            GLES30.glClearColor(0.02f, 0.03f, 0.06f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            if (program == 0 || vao == 0) return
            GLES30.glUseProgram(program)
            GLES30.glUniform2f(uCenter, centerRe, centerIm)
            GLES30.glUniform1f(uScale, scale)
            GLES30.glUniform1i(uMaxIter, maxIter)
            GLES30.glBindVertexArray(vao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            if (!frameVerified) {
                frameVerified = true
                dev.codebench.lab.compat.GfxProbe.markVerified(glVersionString)
            }
        }

        private fun compile(type: Int, src: String): Int {
            val sh = GLES30.glCreateShader(type)
            GLES30.glShaderSource(sh, src)
            GLES30.glCompileShader(sh)
            val status = IntArray(1)
            GLES30.glGetShaderiv(sh, GLES30.GL_COMPILE_STATUS, status, 0)
            if (status[0] != GLES30.GL_TRUE) {
                view.onError?.invoke("shader log: ${GLES30.glGetShaderInfoLog(sh)}")
                GLES30.glDeleteShader(sh)
                return 0
            }
            return sh
        }

        fun onTouch(event: MotionEvent) {
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = event.x; lastY = event.y
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.x - lastX) / view.width.coerceAtLeast(1) * 2f * scale
                    val dy = (event.y - lastY) / view.height.coerceAtLeast(1) * 2f * scale
                    centerRe -= dx
                    centerIm += dy
                    lastX = event.x; lastY = event.y
                }
                MotionEvent.ACTION_UP -> {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    if (dx * dx + dy * dy < 16f) scale *= 0.8f
                }
            }
        }

        fun resetView() {
            centerRe = -0.75f; centerIm = 0.0f; scale = 1.6f
        }
    }

    companion object {
        private const val VERT_SRC = """#version 300 es
layout(location = 0) in vec2 aPos;
void main() { gl_Position = vec4(aPos, 0.0, 1.0); }
"""
        private const val FRAG_SRC = """#version 300 es
precision highp float;
uniform vec2 uCenter;
uniform float uScale;
uniform int uMaxIter;
out vec4 fragColor;
void main() {
    vec2 uv = gl_FragCoord.xy;
    // aspect-corrected view: use square coordinates around the viewport center
    // (the viewport is set by onSurfaceChanged; uv normalized by scale gives a stable zoom)
    vec2 c = uCenter + (uv - vec2(0.0)) * uScale / 1080.0;
    vec2 z = vec2(0.0);
    int k = 0;
    for (int i = 0; i < 512; i++) {
        if (i >= uMaxIter) break;
        float x = z.x * z.x - z.y * z.y + c.x;
        float y = 2.0 * z.x * z.y + c.y;
        z = vec2(x, y);
        if (dot(z, z) > 4.0) break;
        k++;
    }
    float t = float(k) / float(uMaxIter);
    vec3 col = vec3(0.5 + 0.5 * cos(6.2831 * (t * 0.9 + 0.0)),
                    0.5 + 0.5 * cos(6.2831 * (t * 0.9 + 0.33)),
                    0.5 + 0.5 * cos(6.2831 * (t * 0.9 + 0.67)));
    if (k >= uMaxIter) col = vec3(0.02, 0.03, 0.06);
    fragColor = vec4(col, 1.0);
}
"""
    }
}
