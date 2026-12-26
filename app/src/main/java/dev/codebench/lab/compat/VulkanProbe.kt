package dev.codebench.lab.compat

import android.content.Context
import android.content.pm.PackageManager

/**
 * Vulkan capability probe without a native Vulkan test (v0.2 honestly has no renderer in Vulkan):
 *  - DECLARED: `FEATURE_VULKAN_HARDWARE_VERSION` + version number, `FEATURE_VULKAN_HARDWARE_COMPUTE`,
 *    `FEATURE_VULKAN_HARDWARE_LEVEL` (level from systemAvailableFeatures);
 *  - DETECTED: `libvulkan.so` can be loaded by the process (the driver library is present).
 *
 * Anything beyond this (real queues, extensions, shader compilation) is NOT tested here and is
 * reported as "не проверяется" rather than fabricated.
 */
object VulkanProbe {
    data class Info(
        val featureDeclared: Boolean,
        val version: String?,
        val computeDeclared: Boolean,
        val level: Int?,
        val libraryLoaded: Boolean,
        val libraryError: String?,
    )

    @Volatile
    private var cached: Info? = null

    fun probe(context: Context): Info {
        cached?.let { return it }
        val pm = context.packageManager
        val hasVersion = pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION)
        val versionInt = try {
            pm.systemAvailableFeatures.firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION }?.version
        } catch (_: Throwable) { null }
        val version = versionInt?.let { v ->
            "${(v shr 22) and 0x7F}.${(v shr 12) and 0x3FF}.${v and 0xFFF}"
        }
        val hasCompute = try {
            pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_COMPUTE)
        } catch (_: Throwable) { false }
        val level = try {
            pm.systemAvailableFeatures.firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL }?.version
        } catch (_: Throwable) { null }
        var loaded = false
        var err: String? = null
        try {
            System.loadLibrary("vulkan")
            loaded = true
        } catch (t: Throwable) {
            err = t.message ?: t.javaClass.simpleName
        }
        val info = Info(hasVersion, version, hasCompute, level, loaded, err)
        cached = info
        return info
    }

    /** Capability rows for the Compatibility screen (unique names, see CompatibilityScreen keys). */
    fun capabilities(context: Context): List<Capability> {
        val i = probe(context)
        val out = ArrayList<Capability>(6)
        out.add(Capability("Vulkan", "Vulkan API (заявлено)",
            if (i.featureDeclared) SupportStatus.DECLARED else SupportStatus.UNSUPPORTED,
            if (i.featureDeclared) "FEATURE_VULKAN_HARDWARE_VERSION" else "система не заявляет Vulkan"))
        out.add(Capability("Vulkan", "Vulkan версия (заявлено)",
            if (i.version != null) SupportStatus.DECLARED else SupportStatus.UNAVAILABLE,
            i.version ?: "версия не передана системой"))
        out.add(Capability("Vulkan", "Vulkan compute (заявлено)",
            if (i.computeDeclared) SupportStatus.DECLARED else SupportStatus.UNSUPPORTED,
            if (i.computeDeclared) "FEATURE_VULKAN_HARDWARE_COMPUTE" else "нет feature"))
        out.add(Capability("Vulkan", "Vulkan hardware level (заявлено)",
            if (i.level != null) SupportStatus.DECLARED else SupportStatus.UNAVAILABLE,
            i.level?.let { "level $it" } ?: "не передано"))
        out.add(Capability("Vulkan", "libvulkan.so (обнаружено)",
            if (i.libraryLoaded) SupportStatus.DETECTED else SupportStatus.UNAVAILABLE,
            if (i.libraryLoaded) "библиотека загружена процессом" else "не загружается: ${i.libraryError ?: "?"}"))
        out.add(Capability("Vulkan", "Vulkan-рендер (проверено)",
            SupportStatus.UNAVAILABLE, "реального Vulkan-рендера в v0.2 нет; статус честно «не проверено»"))
        return out
    }
}
