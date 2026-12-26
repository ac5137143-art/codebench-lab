package dev.codebench.lab.gfx

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLES31
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Headless OpenGL ES 3.1 compute-shader benchmark: "gpu_compute".
 *
 * One dispatch runs `data[i] = rotl(data[i] * 1664525 + 1013904223, 13)` twice per element
 * over [elements] u32 values on the GPU (compute shader, local_size 64). The digest is the XOR
 * of all output values, so it is deterministic and comparable with a CPU implementation of the
 * same transform. If the device has no GLES 3.1 (or compute shaders), [available] is false and
 * the caller must report "Недоступно" instead of inventing numbers.
 */
object GlCompute {
    const val WORKGROUP = 64
    private const val EGL_CONTEXT_MINOR_VERSION = 0x30FB

    @Volatile
    var lastError: String? = null
        private set

    @Volatile
    var glesVersion: String = ""
        private set

    data class Result(
        val ok: Boolean,
        val digest: Long,
        val samplesNs: DoubleArray,
        val elements: Int,
        val error: String? = null,
    )

    /**
     * Times [iters] dispatches after one warmup dispatch.
     * Not thread-safe: creates its own EGL pbuffer context on the calling thread.
     */
    fun bench(elements: Int, iters: Int): Result {
        val n = elements.coerceIn(WORKGROUP, 4_000_000).let { (it / WORKGROUP) * WORKGROUP }
        return try {
            var digest = 0L
            val out = DoubleArray(iters.coerceAtLeast(1))
            val err = runOnContext(n) { program, ssbo, count ->
                val groups = n / WORKGROUP
                // seed buffer: data[i] = (i*31+7) & 0xFFFFFFFF (deterministic input)
                val seed = IntArray(n) { (it * 31 + 7) }
                val buf = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())
                buf.asIntBuffer().put(seed)
                GLES31.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, ssbo)
                GLES31.glBufferSubData(GLES31.GL_SHADER_STORAGE_BUFFER, 0, n * 4, buf)
                GLES31.glUseProgram(program)
                GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 0, ssbo)
                GLES31.glUniform1ui(GLES31.glGetUniformLocation(program, "n"), count)

                // Each measured dispatch starts from the fixed seed, so every sample does the
                // same work and the final digest equals the CPU oracle (one pass over the seed).
                // The seed upload (n*4 bytes) is part of the measured region as in "render a
                // frame from scratch"; its cost is negligible for n >= 64K.
                fun seedAndDispatch() {
                    GLES31.glBufferSubData(GLES31.GL_SHADER_STORAGE_BUFFER, 0, n * 4, buf)
                    GLES31.glDispatchCompute(groups, 1, 1)
                    GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT)
                    GLES31.glFinish()
                }

                // warmup (untimed)
                seedAndDispatch()

                for (it in 0 until iters) {
                    val t0 = System.nanoTime()
                    seedAndDispatch()
                    out[it] = (System.nanoTime() - t0).toDouble()
                }

                // final pass from the seed: digest must equal the CPU oracle of one pass
                GLES31.glBufferSubData(GLES31.GL_SHADER_STORAGE_BUFFER, 0, n * 4, buf)
                GLES31.glDispatchCompute(groups, 1, 1)
                GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT)
                GLES31.glFinish()
                // Android GLES30 has no glGetBufferSubData; map the SSBO for reading instead.
                GLES31.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, ssbo)
                // Android GLES30.glMapBufferRange returns java.nio.Buffer; cast to ByteBuffer.
                val mapped = GLES31.glMapBufferRange(
                    GLES31.GL_SHADER_STORAGE_BUFFER, 0, n * 4, GLES31.GL_MAP_READ_BIT,
                ) as? ByteBuffer
                if (mapped == null) {
                    throw IllegalStateException("glMapBufferRange failed: 0x${Integer.toHexString(GLES31.glGetError())}")
                }
                try {
                    mapped.order(ByteOrder.nativeOrder())
                    var acc = 0
                    for (i in 0 until n) acc = acc xor mapped.int
                    digest = acc.toLong() and 0xFFFFFFFFL
                } finally {
                    GLES31.glUnmapBuffer(GLES31.GL_SHADER_STORAGE_BUFFER)
                }
            }
            if (err != null) {
                lastError = err
                Result(false, 0L, DoubleArray(0), n, err)
            } else {
                lastError = null
                Result(true, digest, out, n)
            }
        } catch (t: Throwable) {
            lastError = t.message ?: t.javaClass.simpleName
            Result(false, 0L, DoubleArray(0), n, lastError)
        }
    }

    /** True when a headless GLES 3.1 context with a compiled compute shader can be created. */
    fun available(): Boolean {
        var ok = false
        val err = runOnContext(WORKGROUP) { _, _, _ -> ok = true }
        if (err != null) lastError = err
        return ok && err == null
    }

    private const val COMPUTE_SRC = """#version 310 es
layout(local_size_x = 64) in;
layout(std430, binding = 0) buffer Buf { uint data[]; };
uniform uint n;
void main() {
    uint i = gl_GlobalInvocationID.x;
    if (i >= n) return;
    uint x = data[i];
    x = x * 1664525u + 1013904223u;
    x = (x << 13) | (x >> 19);
    x = x * 1664525u + 1013904223u;
    x = (x << 13) | (x >> 19);
    data[i] = x;
}
"""

    /**
     * Creates a 1x1 pbuffer GLES 3.1 context, compiles the compute program, allocates the
     * SSBO of [elements] u32, runs [block], and always releases every resource.
     * Returns null on success or an error string.
     */
    private fun runOnContext(elements: Int, block: (program: Int, ssbo: Int, count: Int) -> Unit): String? {
        var display: EGLDisplay? = null
        var ctx: EGLContext? = null
        var surf: EGLSurface? = null
        var program = 0
        var ssbo = 0
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) return "eglGetDisplay failed"
            val ver = IntArray(2)
            if (!EGL14.eglInitialize(display, ver, 0, ver, 1)) return "eglInitialize failed"
            val attribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, 0x40, // EGL_OPENGL_ES3_BIT_KHR
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_NONE,
            )
            val cfg = arrayOfNulls<EGLConfig>(1)
            val num = IntArray(1)
            if (!EGL14.eglChooseConfig(display, attribs, 0, cfg, 0, 1, num, 0) || num[0] == 0) {
                return "eglChooseConfig failed (ES3 config not found)"
            }
            // EGL 1.5: EGL_CONTEXT_MAJOR_VERSION (= EGL_CONTEXT_CLIENT_VERSION, 0x3098) and
            // EGL_CONTEXT_MINOR_VERSION (0x30FB). Asking for 3.1 is required for compute shaders.
            val ctxAttribs = intArrayOf(
                EGL14.EGL_CONTEXT_CLIENT_VERSION, 3,
                EGL_CONTEXT_MINOR_VERSION, 1,
                EGL14.EGL_NONE,
            )
            ctx = EGL14.eglCreateContext(display, cfg[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (ctx == null || ctx == EGL14.EGL_NO_CONTEXT) return "eglCreateContext failed"
            val surfAttribs = intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE)
            surf = EGL14.eglCreatePbufferSurface(display, cfg[0], surfAttribs, 0)
            if (surf == null || surf == EGL14.EGL_NO_SURFACE) return "eglCreatePbufferSurface failed"
            if (!EGL14.eglMakeCurrent(display, surf, surf, ctx)) return "eglMakeCurrent failed"

            glesVersion = GLES30.glGetString(GLES30.GL_VERSION) ?: ""
            val m = Regex("OpenGL ES (\\d+)\\.(\\d+)").find(glesVersion)
            val major = m?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val minor = m?.groupValues?.get(2)?.toIntOrNull() ?: 0
            if (major < 3 || (major == 3 && minor < 1)) {
                return "нужен OpenGL ES 3.1+, драйвер сообщает $major.$minor ($glesVersion)"
            }

            val sh = GLES31.glCreateShader(GLES31.GL_COMPUTE_SHADER)
            GLES31.glShaderSource(sh, COMPUTE_SRC)
            GLES31.glCompileShader(sh)
            val st = IntArray(1)
            GLES31.glGetShaderiv(sh, GLES31.GL_COMPILE_STATUS, st, 0)
            if (st[0] != GLES31.GL_TRUE) {
                val log = GLES31.glGetShaderInfoLog(sh)
                GLES31.glDeleteShader(sh)
                return "compute shader: $log"
            }
            program = GLES31.glCreateProgram()
            GLES31.glAttachShader(program, sh)
            GLES31.glLinkProgram(program)
            GLES31.glGetProgramiv(program, GLES31.GL_LINK_STATUS, st, 0)
            if (st[0] != GLES31.GL_TRUE) {
                return "compute link: ${GLES31.glGetProgramInfoLog(program)}"
            }
            GLES31.glDeleteShader(sh)

            GLES31.glGenBuffers(1, intArrayOf(ssbo), 0)
            GLES31.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, ssbo)
            GLES31.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, elements * 4, null, GLES31.GL_DYNAMIC_DRAW)

            block(program, ssbo, elements)
            return null
        } catch (t: Throwable) {
            return t.message ?: t.javaClass.simpleName
        } finally {
            try {
                if (display != null && display != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    if (ctx != null && ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, ctx)
                    if (surf != null && surf != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surf)
                    EGL14.eglTerminate(display)
                }
            } catch (_: Throwable) {
            }
            if (program != 0) try { GLES31.glDeleteProgram(program) } catch (_: Throwable) {}
        }
    }
}
