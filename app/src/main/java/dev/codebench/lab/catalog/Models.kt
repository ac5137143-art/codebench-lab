package dev.codebench.lab.catalog

/** One version entry of a technology (language, format, VM or toolchain). */
data class VersionInfo(
    val version: String,
    val year: String,
    val verified: Boolean,
    val notes: List<String>,
    val removed: List<String>,
    val toolchains: List<String>,
    val compat: String?,
)

data class CodeSample(val title: String, val lang: String, val code: String)

data class RuntimeFlags(
    val compiled: Boolean,
    val jit: Boolean,
    val vm: Boolean,
    val gc: Boolean,
    val managed: Boolean,
)

/** A catalog technology: language, format (WebAssembly/SPIR-V/LLVM IR), VM or toolchain. */
data class Technology(
    val id: String,
    val name: String,
    val short: String,
    val description: String,
    val kind: String,
    val category: String,
    val sites: List<String>,
    val runtime: RuntimeFlags,
    val paradigms: List<String>,
    val typing: String,
    val memory: String,
    val features: List<String>,
    val advantages: List<String>,
    val limitations: List<String>,
    val versions: List<VersionInfo>,
    val codeSamples: List<CodeSample>,
)

data class GfxVersion(val version: String, val year: String, val notes: List<String>)

data class GraphicsApi(
    val id: String,
    val name: String,
    val short: String,
    val description: String,
    val platforms: List<String>,
    val versions: List<GfxVersion>,
    val features: List<String>,
    val advantages: List<String>,
    val limitations: List<String>,
    val cpuOverhead: String,
    val gpuOverhead: String,
    val extensions: List<String>,
)

data class KernelInfo(
    val id: Int,
    val name: String,
    val description: String,
    val unit: String,
    val defaultN: Long,
    val maxN: Long,
)

data class Catalog(
    val technologies: List<Technology>,
    val graphicsApis: List<GraphicsApi>,
    val kernels: List<KernelInfo>,
) {
    val languages: List<Technology> get() = technologies.filter { it.kind == "language" }
    val platforms: List<Technology> get() = technologies.filter { it.kind != "language" }
    val totalVersions: Int get() = technologies.sumOf { it.versions.size }

    fun technology(id: String): Technology? = technologies.firstOrNull { it.id == id }
}

/** Category metadata for the catalog UI. */
object Categories {
    val order = listOf(
        "system", "compiled", "jvm", "dotnet", "scripting", "functional",
        "embedded", "gpu", "shader", "format", "vm", "toolchain",
    )

    fun title(category: String): String = when (category) {
        "system" -> "Системные языки"
        "compiled" -> "Компилируемые языки"
        "jvm" -> "JVM"
        "dotnet" -> ".NET"
        "scripting" -> "Интерпретируемые и JIT"
        "functional" -> "Функциональные и логические"
        "embedded" -> "Встраиваемые и специализированные"
        "gpu" -> "GPU и шейдерные языки"
        "shader" -> "Шейдеры"
        "format" -> "Форматы и IR"
        "vm" -> "Виртуальные машины"
        "toolchain" -> "Инструменты"
        else -> category
    }

    fun kindTitle(kind: String): String = when (kind) {
        "language" -> "Язык"
        "format" -> "Формат / IR"
        "virtual_machine" -> "Виртуальная машина"
        "toolchain" -> "Инструмент"
        else -> kind
    }
}
