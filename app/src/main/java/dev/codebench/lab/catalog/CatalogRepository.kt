package dev.codebench.lab.catalog

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Loads the technology catalog.
 *
 * Source of truth is the embedded catalog JSON (the same bytes Rust core embeds via
 * `cb_catalog::CATALOG_JSON`), read from assets as a fallback when the native library
 * is unavailable. Both copies are byte-identical (checked in CI).
 */
object CatalogRepository {
    @Volatile
    private var cache: Catalog? = null

    @Volatile
    private var lastError: String? = null

    fun load(context: Context): Catalog {
        cache?.let { return it }
        synchronized(this) {
            cache?.let { return it }
            val text = try {
                context.assets.open("catalog.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            } catch (t: Throwable) {
                lastError = "catalog.json не найден в assets: ${t.message}"
                val empty = Catalog(emptyList(), emptyList(), emptyList())
                cache = empty
                return empty
            }
            val parsed = try {
                parse(text)
            } catch (t: Throwable) {
                lastError = "catalog.json не разобран: ${t.message}"
                Catalog(emptyList(), emptyList(), emptyList())
            }
            cache = parsed
            return parsed
        }
    }

    fun error(): String? = lastError

    fun parse(text: String): Catalog {
        val root = JSONObject(text)
        return Catalog(
            technologies = root.optJSONArray("technologies").objects().map { parseTechnology(it) },
            graphicsApis = root.optJSONArray("graphics_apis").objects().map { parseGraphicsApi(it) },
            kernels = root.optJSONArray("kernels").objects().map { parseKernel(it) },
        )
    }

    private fun parseTechnology(o: JSONObject): Technology {
        val rt = o.optJSONObject("runtime") ?: JSONObject()
        return Technology(
            id = o.getString("id"),
            name = o.getString("name"),
            short = o.optString("short"),
            description = o.optString("description"),
            kind = o.optString("kind", "language"),
            category = o.optString("category"),
            sites = o.optJSONArray("sites").strings(),
            runtime = RuntimeFlags(
                compiled = rt.optBoolean("compiled"),
                jit = rt.optBoolean("jit"),
                vm = rt.optBoolean("vm"),
                gc = rt.optBoolean("gc"),
                managed = rt.optBoolean("managed"),
            ),
            paradigms = o.optJSONArray("paradigms").strings(),
            typing = o.optString("typing"),
            memory = o.optString("memory"),
            features = o.optJSONArray("features").strings(),
            advantages = o.optJSONArray("advantages").strings(),
            limitations = o.optJSONArray("limitations").strings(),
            versions = o.optJSONArray("versions").objects().map { v ->
                VersionInfo(
                    version = v.getString("version"),
                    year = v.optString("year"),
                    verified = v.optBoolean("verified", true),
                    notes = v.optJSONArray("notes").strings(),
                    removed = v.optJSONArray("removed").strings(),
                    toolchains = v.optJSONArray("toolchains").strings(),
                    compat = v.optString("compat").ifEmpty { null },
                )
            },
            codeSamples = o.optJSONArray("code_samples").objects().map { s ->
                CodeSample(s.optString("title"), s.optString("lang"), s.optString("code"))
            },
        )
    }

    private fun parseGraphicsApi(o: JSONObject): GraphicsApi = GraphicsApi(
        id = o.getString("id"),
        name = o.getString("name"),
        short = o.optString("short"),
        description = o.optString("description"),
        platforms = o.optJSONArray("platforms").strings(),
        versions = o.optJSONArray("versions").objects().map { v ->
            GfxVersion(v.optString("version"), v.optString("year"), v.optJSONArray("notes").strings())
        },
        features = o.optJSONArray("features").strings(),
        advantages = o.optJSONArray("advantages").strings(),
        limitations = o.optJSONArray("limitations").strings(),
        cpuOverhead = o.optString("cpuOverhead"),
        gpuOverhead = o.optString("gpuOverhead"),
        extensions = o.optJSONArray("extensions").strings(),
    )

    private fun parseKernel(o: JSONObject): KernelInfo = KernelInfo(
        id = o.getInt("id"),
        name = o.getString("name"),
        description = o.optString("description"),
        unit = o.optString("unit"),
        defaultN = o.optLong("default_n"),
        maxN = o.optLong("max_n"),
    )

    private fun JSONArray?.objects(): List<JSONObject> {
        if (this == null) return emptyList()
        val out = ArrayList<JSONObject>(length())
        for (i in 0 until length()) optJSONObject(i)?.let { out.add(it) }
        return out
    }

    private fun JSONArray?.strings(): List<String> {
        if (this == null) return emptyList()
        val out = ArrayList<String>(length())
        for (i in 0 until length()) {
            val s = optString(i)
            if (s.isNotEmpty()) out.add(s)
        }
        return out
    }
}
