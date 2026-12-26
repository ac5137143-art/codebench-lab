package dev.codebench.lab.compat

import android.opengl.GLES30

/** Minimal standalone OpenGL ES 3.0 probe: compiles and links trivial shaders on a given EGL context. */
object GfxProbe {
    @Volatile
    var lastError: String = "не проверено"
        private set

    private const val VERT = """#version 300 es
in vec2 aPos;
void main() { gl_Position = vec4(aPos, 0.0, 1.0); }
"""
    private const val FRAG = """#version 300 es
precision mediump float;
out vec4 o;
void main() { o = vec4(0.1, 0.6, 0.9, 1.0); }
"""

    /** Compiles and links a trivial program. Requires a current GLES 3.0 context. */
    fun verifyShader(): Boolean {
        return try {
            val vs = compile(GLES30.GL_VERTEX_SHADER, VERT)
            val fs = compile(GLES30.GL_FRAGMENT_SHADER, FRAG)
            if (vs == 0 || fs == 0) return false
            val prog = GLES30.glCreateProgram()
            GLES30.glAttachShader(prog, vs)
            GLES30.glAttachShader(prog, fs)
            GLES30.glLinkProgram(prog)
            val status = IntArray(1)
            GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, status, 0)
            GLES30.glDeleteProgram(prog)
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteShader(fs)
            val ok = status[0] == GLES30.GL_TRUE
            if (!ok) lastError = "link failed"
            ok
        } catch (t: Throwable) {
            lastError = t.message ?: t.toString()
            false
        }
    }

    fun lastError(): String = lastError

    private fun compile(type: Int, src: String): Int {
        val sh = GLES30.glCreateShader(type)
        GLES30.glShaderSource(sh, src)
        GLES30.glCompileShader(sh)
        val status = IntArray(1)
        GLES30.glGetShaderiv(sh, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] != GLES30.GL_TRUE) {
            lastError = GLES30.glGetShaderInfoLog(sh)
            GLES30.glDeleteShader(sh)
            return 0
        }
        return sh
    }
}
