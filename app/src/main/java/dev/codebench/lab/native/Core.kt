package dev.codebench.lab.native

import org.json.JSONObject

/**
 * JNI bridge to the Rust core (`libcbench_core.so`).
 *
 * Contract (see crates/cb-jni/src/lib.rs):
 *  - every native method is string-in / string-out (compact JSON), so the ABI is tiny;
 *  - [ensureLoaded] never throws: failures are reported via [loadError] and the app
 *    degrades to the Kotlin engine instead of crashing.
 */
object Core {
    @Volatile
    private var loaded = false

    @Volatile
    var loadError: String? = null
        private set

    private external fun nativeKernelInfo(): String
    private external fun nativeRunKernel(kernel: Int, n: Long, warmup: Int, iters: Int): String
    private external fun nativeCatalog(): String
    private external fun nativeValidateCatalog(json: String): String
    private external fun nativeSummary(samples: DoubleArray): String
    private external fun nativeHostSelfTest(): String
    private external fun nativeVersion(): String
    private external fun nativeInitLogging()

    /** Loads the native library once. Returns false when the library is unavailable. */
    fun ensureLoaded(): Boolean {
        if (loaded) return true
        synchronized(this) {
            if (loaded) return true
            return try {
                System.loadLibrary("cbench_core")
                loaded = true
                try {
                    nativeInitLogging()
                } catch (_: Throwable) {
                    // logging init is optional
                }
                true
            } catch (t: Throwable) {
                loadError = t.message ?: t.toString()
                false
            }
        }
    }

    fun available(): Boolean = ensureLoaded()

    fun version(): String =
        if (ensureLoaded()) nativeVersion() else "native core unavailable (${loadError ?: "unknown"})"

    fun kernelInfo(): String? = if (ensureLoaded()) nativeKernelInfo() else null

    fun runKernel(kernel: Int, n: Long, warmup: Int, iters: Int): JSONObject? {
        if (!ensureLoaded()) return null
        return try {
            JSONObject(nativeRunKernel(kernel, n, warmup, iters))
        } catch (t: Throwable) {
            null
        }
    }

    fun catalog(): String? = if (ensureLoaded()) nativeCatalog() else null

    fun validateCatalog(json: String): String? = if (ensureLoaded()) nativeValidateCatalog(json) else null

    fun summary(samples: DoubleArray): JSONObject? {
        if (!ensureLoaded()) return null
        return try {
            JSONObject(nativeSummary(samples))
        } catch (t: Throwable) {
            null
        }
    }

    fun hostSelfTest(): String? = if (ensureLoaded()) nativeHostSelfTest() else null
}
