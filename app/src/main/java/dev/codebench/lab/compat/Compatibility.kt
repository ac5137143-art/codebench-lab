package dev.codebench.lab.compat

import android.app.ActivityManager
import android.content.Context
import android.content.pm.FeatureInfo
import android.content.pm.PackageManager
import android.opengl.EGL14
import android.opengl.GLES30
import android.os.Build
import dev.codebench.lab.engine.Kernels
import dev.codebench.lab.native.Core
import java.io.File
import java.util.concurrent.TimeUnit

/** Support status for one capability: declared by the platform, detected at runtime, or actually used. */
enum class SupportStatus(val title: String) {
    DECLARED("Заявлено"),
    DETECTED("Обнаружено"),
    VERIFIED("Проверено"),
    UNSUPPORTED("Не поддерживается"),
    UNAVAILABLE("Недоступно"),
}

data class Capability(
    val group: String,
    val name: String,
    val status: SupportStatus,
    val detail: String,
)

/**
 * Collects device capabilities: CPU architecture and ISA facts, OS, compiler/runtime tools
 * available on the device (via `which`, not installed by the app), GPU and graphics API
 * versions via EGL, plus the three status levels (declared / detected / verified).
 */
object Compatibility {
    private val ISA_CPUFEATURES = "/proc/cpuinfo"

    fun probe(context: Context): List<Capability> {
        val out = ArrayList<Capability>(48)
        cpu(out)
        os(out, context)
        memory(out, context)
        runtimes(out)
        graphics(out, context)
        return out
    }

    private fun cpu(out: MutableList<Capability>) {
        val abis = Build.SUPPORTED_ABIS.joinToString(", ")
        out.add(Capability("CPU", "ABI", SupportStatus.DETECTED, abis))
        out.add(Capability("CPU", "Ядер доступно процессу", SupportStatus.DETECTED, Runtime.getRuntime().availableProcessors().toString()))

        val features = readCpuFeatures()
        val isa = listOf("asimd", "neon", "fp", "aes", "sha1", "sha2", "crc32", "pmull", "atomics", "dotprod", "sve", "bf16", "i8mm")
        for (f in isa) {
            val has = features.contains(f)
            out.add(Capability("ISA", "ARM64 $f", if (has) SupportStatus.DETECTED else SupportStatus.UNSUPPORTED,
                if (has) "в /proc/cpuinfo" else "не заявлено"))
        }
        val hw = readCpuInfoValue("Hardware") ?: readCpuInfoValue("model name") ?: "unknown"
        out.add(Capability("CPU", "Модель (cpuinfo)", SupportStatus.DETECTED, hw))
        out.add(Capability("CPU", "Тип машины", SupportStatus.DETECTED, System.getProperty("os.arch") ?: "unknown"))
    }

    private fun readCpuFeatures(): Set<String> {
        return try {
            val text = File(ISA_CPUFEATURES).readText()
            val line = text.lineSequence().firstOrNull { it.startsWith("Features") || it.startsWith("flags") } ?: return emptySet()
            line.substringAfter(':').trim().split(Regex("\\s+")).toSet()
        } catch (_: Throwable) {
            emptySet()
        }
    }

    private fun readCpuInfoValue(key: String): String? {
        return try {
            File(ISA_CPUFEATURES).readLines().firstOrNull { it.startsWith("$key") }?.substringAfter(':')?.trim()
        } catch (_: Throwable) {
            null
        }
    }

    private fun os(out: MutableList<Capability>, context: Context) {
        out.add(Capability("ОС", "Android", SupportStatus.DETECTED, "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"))
        out.add(Capability("ОС", "Устройство", SupportStatus.DETECTED, "${Build.MANUFACTURER} ${Build.MODEL}"))
        val pm = context.packageManager
        val lowRam = (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).isLowRamDevice
        out.add(Capability("ОС", "Low RAM device", if (lowRam) SupportStatus.DETECTED else SupportStatus.DETECTED, lowRam.toString()))
        out.add(Capability("ОС", "Kernel", SupportStatus.DETECTED, System.getProperty("os.version") ?: "unknown"))
        val vulkanDeclared = pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION)
        out.add(Capability("GPU", "Vulkan (заявлено системой)", if (vulkanDeclared) SupportStatus.DECLARED else SupportStatus.UNSUPPORTED,
            if (vulkanDeclared) "FEATURE_VULKAN_HARDWARE_VERSION" else "нет feature"))
        val level = try {
            pm.systemAvailableFeatures.firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION }?.version
        } catch (_: Throwable) { null }
        if (level != null) {
            val major = (level shr 22) and 0x7F
            val minor = (level shr 12) and 0x3FF
            val patch = level and 0xFFF
            out.add(Capability("GPU", "Vulkan версия (declared)", SupportStatus.DECLARED, "$major.$minor.$patch"))
        }
        val glDeclared = pm.systemAvailableFeatures.any { it.name == PackageManager.FEATURE_OPENGLES_EXTENSION_PACK || it.name == PackageManager.FEATURE_OPENGLES_EXTENSIONS }
        out.add(Capability("GPU", "GLES extension pack", if (glDeclared) SupportStatus.DECLARED else SupportStatus.UNSUPPORTED,
            if (glDeclared) "FEATURE_OPENGLES_EXTENSION_PACK" else "нет feature"))
    }

    private fun memory(out: MutableList<Capability>, context: Context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        out.add(Capability("Память", "Всего RAM", SupportStatus.DETECTED, "${mi.totalMem / (1024 * 1024)} МБ"))
        out.add(Capability("Память", "Доступно RAM", SupportStatus.DETECTED, "${mi.availMem / (1024 * 1024)} МБ"))
        out.add(Capability("Память", "Java max heap", SupportStatus.DETECTED, "${Runtime.getRuntime().maxMemory() / (1024 * 1024)} МБ"))
    }

    private fun runtimes(out: MutableList<Capability>) {
        out.add(Capability("Native", "Rust core (libcbench_core.so)", if (Core.available()) SupportStatus.DETECTED else SupportStatus.UNAVAILABLE,
            Core.version()))
        for (tool in listOf("python3", "node", "go", "rustc", "gcc", "clang", "java", "javac", "lua", "ruby", "php", "perl")) {
            val path = findExecutable(tool)
            out.add(Capability("Runtime", tool, if (path != null) SupportStatus.DETECTED else SupportStatus.UNAVAILABLE, path ?: "не найден в PATH"))
        }
        out.add(Capability("Engine", "Kotlin/JVM ядра", SupportStatus.VERIFIED, "встроены в APK (${Kernels.NAMES.size} ядра)"))
    }

    private fun findExecutable(name: String): String? {
        val dirs = (System.getenv("PATH") ?: "/system/bin:/system/xbin:/vendor/bin").split(':')
        for (d in dirs) {
            val f = File(d, name)
            if (f.isFile && f.canExecute()) return f.absolutePath
        }
        return null
    }

    private fun graphics(out: MutableList<Capability>, context: Context) {
        val egl = try {
            EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        } catch (_: Throwable) { null }
        if (egl == null || egl == EGL14.EGL_NO_DISPLAY) {
            out.add(Capability("GPU", "EGL", SupportStatus.UNAVAILABLE, "eglGetDisplay failed"))
            return
        }
        val major = IntArray(1); val minor = IntArray(1)
        if (!EGL14.eglInitialize(egl, major, 0, minor, 0)) {
            out.add(Capability("GPU", "EGL", SupportStatus.UNAVAILABLE, "eglInitialize failed"))
            return
        }
        out.add(Capability("GPU", "EGL", SupportStatus.DETECTED, "${major[0]}.${minor[0]}"))
        try {
            val vendor = GLES30.glGetString(GLES30.GL_VENDOR) ?: "unknown"
            val renderer = GLES30.glGetString(GLES30.GL_RENDERER) ?: "unknown"
            val version = GLES30.glGetString(GLES30.GL_VERSION) ?: "unknown"
            out.add(Capability("GPU", "GPU vendor", SupportStatus.DETECTED, vendor))
            out.add(Capability("GPU", "GPU renderer", SupportStatus.DETECTED, renderer))
            out.add(Capability("GPU", "OpenGL ES (строка версии)", SupportStatus.DETECTED, version))
            val glMajor = IntArray(1); val glMinor = IntArray(1)
            val glVersion = glGetVersion(glMajor, glMinor)
            out.add(Capability("GPU", "OpenGL ES", SupportStatus.DETECTED, "$glVersion"))
        } catch (t: Throwable) {
            out.add(Capability("GPU", "OpenGL ES", SupportStatus.UNAVAILABLE, t.message ?: t.toString()))
        }
        // Real GLES 3.0 capability check: compile a trivial shader (verified, not just declared).
        val verified = GfxProbe.verifyShader()
        out.add(Capability("GPU", "GLES 3.0 шейдер (проверено)", if (verified) SupportStatus.VERIFIED else SupportStatus.UNSUPPORTED,
            if (verified) "вершинный и фрагментный шейдеры скомпилированы" else GfxProbe.lastError))
        val extCount = try { GLES30.glGetString(GLES30.GL_EXTENSIONS)?.split(' ')?.size ?: 0 } catch (_: Throwable) { 0 }
        out.add(Capability("GPU", "GLES расширений доступно", SupportStatus.DETECTED, extCount.toString()))
    }

    /** Returns the GLES version reported by the driver (`glGetString(GL_VERSION)` parsed). */
    private fun glGetVersion(major: IntArray, minor: IntArray): String {
        try {
            val s = GLES30.glGetString(GLES30.GL_VERSION) ?: return "unknown"
            val m = Regex("OpenGL ES (\\d+)\\.(\\d+)").find(s)
            if (m != null) {
                major[0] = m.groupValues[1].toInt()
                minor[0] = m.groupValues[2].toInt()
                return "OpenGL ES ${major[0]}.${minor[0]}"
            }
            return s
        } catch (_: Throwable) {
            return "unknown"
        }
    }

    /** Number of cores to use for parallel benchmark runs. */
    fun benchThreads(): Int = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)

    /** Formats a duration in seconds. */
    fun secs(ns: Long): String = String.format(java.util.Locale.US, "%.2f с", TimeUnit.NANOSECONDS.toMillis(ns) / 1000.0)
}
