package dev.codebench.lab.compat

/**
 * Shared GLES verification state. Shader compilation requires a current EGL/GLES context, so the
 * "verified" status is set by [dev.codebench.lab.gfx.GfxDemoView] after it really compiles the
 * shader program and renders a frame. Until then the compatibility screen reports "не проверено".
 */
object GfxProbe {
    @Volatile
    var verifiedVersion: String? = null
        private set

    @Volatile
    var lastError: String? = null
        private set

    fun markVerified(version: String) {
        verifiedVersion = version
        lastError = null
    }

    fun markError(message: String) {
        lastError = message
    }
}
