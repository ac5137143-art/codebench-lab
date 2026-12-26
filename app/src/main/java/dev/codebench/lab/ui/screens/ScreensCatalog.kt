package dev.codebench.lab.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.codebench.lab.catalog.Categories
import dev.codebench.lab.catalog.Catalog
import dev.codebench.lab.catalog.GraphicsApi
import dev.codebench.lab.catalog.Technology
import dev.codebench.lab.catalog.VersionInfo
import dev.codebench.lab.compat.Compatibility
import dev.codebench.lab.compat.SupportStatus
import dev.codebench.lab.engine.Kernels
import dev.codebench.lab.native.Core
import dev.codebench.lab.ui.AppState
import dev.codebench.lab.ui.Section

@Composable
fun DashboardScreen(state: AppState, onOpenSection: (Section) -> Unit) {
    val c: Catalog = state.catalog
    val nativeOk = Core.available()
    var runCount by remember { mutableStateOf(-1) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        runCount = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try { state.db.count() } catch (_: Throwable) { 0 }
        }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("CodeBench Lab", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Лаборатория программных технологий: каталог, бенчмарки, совместимость.")
                Text("Версия приложения: 0.1 · ядро: ${Core.version()}", style = MaterialTheme.typography.bodySmall)
                Text(
                    if (nativeOk) "Rust-ядро загружено (libcbench_core.so)" else "Rust-ядро недоступно — используется Kotlin-движок (${Core.loadError ?: "?"})",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (nativeOk) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard("Языков", c.languages.size.toString(), Modifier.weight(1f))
            StatCard("Платформ", c.platforms.size.toString(), Modifier.weight(1f))
            StatCard("Версий", c.totalVersions.toString(), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard("Граф. API", c.graphicsApis.size.toString(), Modifier.weight(1f))
            StatCard("Ядер", Kernels.NAMES.size.toString(), Modifier.weight(1f))
            StatCard("Запусков", if (runCount < 0) "…" else runCount.toString(), Modifier.weight(1f))
        }
        Text("Разделы", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        listOf(
            Section.LANGUAGES to "Каталог технологий, версии, примеры кода",
            Section.GRAPHICS to "OpenGL/GLES/Vulkan/D3D/WebGPU/Metal и GLES-демо",
            Section.BENCHMARKS to "Реальные замеры ядер: Rust core и Kotlin/JVM",
            Section.COMPARE to "Сравнение движков и версий результатов",
            Section.COMPATIBILITY to "CPU, GPU, OpenGL ES, Vulkan, рантаймы",
            Section.HISTORY to "Сохранённые результаты (SQLite)",
        ).forEach { (sec, desc) ->
            Card(Modifier.fillMaxWidth().clickable { onOpenSection(sec) }) {
                Row(
                    Modifier.padding(12.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(sec.title, fontWeight = FontWeight.SemiBold)
                        Text(desc, style = MaterialTheme.typography.bodySmall)
                    }
                    Icon(Icons.Filled.ChevronRight, contentDescription = null)
                }
            }
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun LanguagesScreen(state: AppState) {
    val selected = state.selectedTech
    if (selected != null) {
        val tech = state.catalog.technology(selected)
        if (tech != null) {
            TechnologyDetail(tech, onBack = { state.selectedTech = null })
            return
        }
    }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    val cats = Categories.order.filter { cat -> state.catalog.technologies.any { it.category == cat } }
    val filtered = state.catalog.technologies.filter { t ->
        (category == null || t.category == category) &&
            (query.isBlank() || t.name.contains(query, ignoreCase = true) || t.id.contains(query, ignoreCase = true))
    }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Поиск технологии") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                LazyRowOfChips(cats, category) { category = it }
            }
            items(filtered, key = { it.id }) { t ->
                Card(Modifier.fillMaxWidth().clickable { state.selectedTech = t.id }) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t.name, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(8.dp))
                            Text(Categories.kindTitle(t.kind), style = MaterialTheme.typography.labelSmall)
                        }
                        Text(t.short, style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(Categories.title(t.category), style = MaterialTheme.typography.labelSmall)
                            Text("· версий: ${t.versions.size}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LazyRowOfChips(cats: List<String>, selected: String?, onSelect: (String?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text("Все") })
        cats.take(3).forEach { cat ->
            FilterChip(selected = selected == cat, onClick = { onSelect(cat) }, label = { Text(Categories.title(cat)) })
        }
    }
}

@Composable
private fun TechnologyDetail(t: Technology, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, contentDescription = "Назад") }
            Text(t.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(t.short, style = MaterialTheme.typography.titleSmall)
            Text(t.description)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AssistChip(onClick = {}, label = { Text(Categories.title(t.category)) })
                AssistChip(onClick = {}, label = { Text(Categories.kindTitle(t.kind)) })
            }
            val rt = t.runtime
            if (t.kind == "language") {
                SectionCard("Модель выполнения") {
                    Text(
                        buildString {
                            append("Компиляция: ${yesNo(rt.compiled)} · JIT: ${yesNo(rt.jit)} · VM: ${yesNo(rt.vm)}\n")
                            append("GC: ${yesNo(rt.gc)} · Managed: ${yesNo(rt.managed)}\n")
                            append("Типизация: ${t.typing} · Память: ${t.memory}\n")
                            append("Парадигмы: ${t.paradigms.joinToString(", ")}")
                        },
                    )
                }
            }
            BulletCard("Особенности", t.features)
            BulletCard("Преимущества", t.advantages)
            BulletCard("Ограничения", t.limitations)
            if (t.versions.isNotEmpty()) {
                SectionCard("Версии (${t.versions.size})") {
                    t.versions.forEach { v -> VersionRow(v) }
                }
            }
            if (t.codeSamples.isNotEmpty()) {
                SectionCard("Примеры кода") {
                    t.codeSamples.forEach { s ->
                        Text(s.title, fontWeight = FontWeight.SemiBold)
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(10.dp),
                        ) {
                            Text(s.code, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if (t.sites.isNotEmpty()) {
                SectionCard("Ссылки") {
                    t.sites.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}

@Composable
private fun VersionRow(v: VersionInfo) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(v.version, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Text(v.year, style = MaterialTheme.typography.labelSmall)
            if (!v.verified) {
                Spacer(Modifier.width(8.dp))
                Text("не подтверждено", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
            }
        }
        v.notes.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
        if (v.removed.isNotEmpty()) {
            Text("Удалено: ${v.removed.joinToString("; ")}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)
        }
        if (v.toolchains.isNotEmpty()) {
            Text("Компиляторы/среды: ${v.toolchains.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
        }
        v.compat?.let { Text("Совместимость: $it", style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
fun SectionCard(title: String, body: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontWeight = FontWeight.Bold)
            body()
        }
    }
}

@Composable
private fun BulletCard(title: String, items: List<String>) {
    if (items.isEmpty()) return
    SectionCard(title) {
        items.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
    }
}

private fun yesNo(b: Boolean) = if (b) "да" else "нет"

@Composable
fun GraphicsScreen(state: AppState) {
    val selected = state.selectedGfx
    if (selected != null) {
        val api = state.catalog.graphicsApis.firstOrNull { it.id == selected }
        if (api != null) {
            GraphicsDetail(api, onBack = { state.selectedGfx = null }, onDemo = {
                state.gfxDemo = true
            })
            return
        }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("Графические API", fontWeight = FontWeight.Bold)
                    Text("Профили совместимости и сравнение возможностей. Фактическая проверка — на устройстве (EGL/GLES3).",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        items(state.catalog.graphicsApis, key = { it.id }) { api ->
            Card(Modifier.fillMaxWidth().clickable { state.selectedGfx = api.id }) {
                Column(Modifier.padding(12.dp)) {
                    Text(api.name, fontWeight = FontWeight.Bold)
                    Text(api.short, style = MaterialTheme.typography.bodySmall)
                    Text("Платформы: ${api.platforms.joinToString(", ")}", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        item {
            Button(onClick = { state.gfxDemo = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("GLES 3.0 демо (Mandelbrot)")
            }
        }
    }
}

@Composable
private fun GraphicsDetail(api: GraphicsApi, onBack: () -> Unit, onDemo: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, contentDescription = "Назад") }
            Text(api.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(api.description)
            SectionCard("Платформы") { Text(api.platforms.joinToString(", ")) }
            SectionCard("Версии") {
                api.versions.forEach { v ->
                    Text("${v.version} (${v.year})", fontWeight = FontWeight.SemiBold)
                    v.notes.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                }
            }
            BulletCard("Возможности", api.features)
            BulletCard("Преимущества", api.advantages)
            BulletCard("Ограничения", api.limitations)
            SectionCard("Накладные расходы и расширения") {
                Text("CPU overhead: ${api.cpuOverhead} · GPU overhead: ${api.gpuOverhead}")
                Text("Ключевые расширения: ${api.extensions.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = onDemo, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Проверить GLES 3.0 на устройстве")
            }
        }
    }
}
