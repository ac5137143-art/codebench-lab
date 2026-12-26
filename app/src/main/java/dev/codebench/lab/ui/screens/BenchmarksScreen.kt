package dev.codebench.lab.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.codebench.lab.engine.BenchEngine
import dev.codebench.lab.engine.BenchGrade
import dev.codebench.lab.engine.BenchSpec
import dev.codebench.lab.engine.EngineKind
import dev.codebench.lab.engine.KernelRunResult
import dev.codebench.lab.engine.KernelScore
import dev.codebench.lab.engine.Kernels
import dev.codebench.lab.engine.SuiteResult
import dev.codebench.lab.engine.SuiteRunner
import dev.codebench.lab.engine.Tier
import dev.codebench.lab.engine.toRecord
import dev.codebench.lab.native.Core
import dev.codebench.lab.ui.AppState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** UI state of the benchmark screen. */
class BenchUiState {
    var kernelId by mutableStateOf(0)
    var tier by mutableStateOf(Tier.M)
    var engine by mutableStateOf(if (Core.available()) EngineKind.RUST else EngineKind.KOTLIN)
    var nText by mutableStateOf("")
    var warmup by mutableStateOf(1)
    var iters by mutableStateOf(5)
    var running by mutableStateOf(false)
    var progress by mutableStateOf(0f)
    var status by mutableStateOf("")
    var lastResult by mutableStateOf<KernelRunResult?>(null)
    var lastScore by mutableStateOf<Int?>(null)
    var lastRelative by mutableStateOf<Int?>(null)
    var compared by mutableStateOf<List<KernelRunResult>>(emptyList())
    var suite by mutableStateOf<SuiteResult?>(null)
    var suiteLive by mutableStateOf<List<KernelScore>>(emptyList())
    var suiteLiveScore by mutableStateOf(0)
    var suiteProgress by mutableStateOf(0f)
    var suiteStage by mutableStateOf("")
    val cancel = AtomicBoolean(false)
}

private val benchExecutor = Executors.newSingleThreadExecutor { r ->
    Thread(r, "codebench-bench").apply { isDaemon = true }
}

@Composable
fun BenchmarksScreen(state: AppState) {
    val ui = remember {
        BenchUiState().also { it.nText = BenchSpec.byId[0]?.work(Tier.M)?.toString() ?: Kernels.defaultN(0).toString() }
    }
    val spec = BenchSpec.byId[ui.kernelId] ?: BenchSpec.kernels.first()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Уровень нагрузки", fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Tier.entries.forEach { t ->
                FilterChip(
                    selected = ui.tier == t,
                    onClick = {
                        ui.tier = t
                        ui.nText = spec.work(t).toString()
                        ui.lastResult = null
                    },
                    label = { Text("${t.title} (×${t.scale})") },
                )
            }
        }

        Text("Ядро", fontWeight = FontWeight.Bold)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BenchSpec.kernels.forEach { k ->
                FilterChip(
                    selected = ui.kernelId == k.id,
                    onClick = {
                        ui.kernelId = k.id
                        ui.nText = k.work(ui.tier).toString()
                        ui.lastResult = null
                    },
                    label = { Text(BenchSpec.shortName(k.id)) },
                )
            }
        }
        Text(BenchSpec.label(spec.id), fontWeight = FontWeight.SemiBold)
        Text(spec.description, style = MaterialTheme.typography.bodySmall)
        Text("Категория: ${BenchSpec.category(spec.id)} · единица работы: ${spec.unit} · n=${spec.work(ui.tier)} · максимум ${spec.maxN}",
            style = MaterialTheme.typography.labelSmall)

        Text("Движок", fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = ui.engine == EngineKind.RUST, onClick = { ui.engine = EngineKind.RUST },
                label = { Text("Rust core") }, enabled = Core.available())
            FilterChip(selected = ui.engine == EngineKind.KOTLIN, onClick = { ui.engine = EngineKind.KOTLIN },
                label = { Text("Kotlin/JVM") })
            FilterChip(selected = ui.engine == EngineKind.GPU, onClick = {
                ui.engine = EngineKind.GPU
                ui.kernelId = 9
                BenchSpec.byId[9]?.let { ui.nText = it.work(ui.tier).toString() }
                ui.lastResult = null
            }, label = { Text("GPU (GLES 3.1)") })
        }
        if (ui.engine == EngineKind.GPU && ui.kernelId != 9) {
            Text("GPU-движок выполняет только ядро gpu_compute — выбрано автоматически.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
        }

        OutlinedTextField(
            value = ui.nText,
            onValueChange = { ui.nText = it.filter(Char::isDigit) },
            label = { Text("Размер работы (n)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = ui.warmup.toString(),
                onValueChange = { ui.warmup = it.filter(Char::isDigit).toIntOrNull()?.coerceIn(0, 20) ?: 0 },
                label = { Text("Прогрев") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = ui.iters.toString(),
                onValueChange = { ui.iters = it.filter(Char::isDigit).toIntOrNull()?.coerceIn(1, 30) ?: 1 },
                label = { Text("Итераций") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }

        if (ui.running) {
            LinearProgressIndicator(progress = { ui.progress }, modifier = Modifier.fillMaxWidth())
            Text(ui.status, style = MaterialTheme.typography.bodySmall)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val n = ui.nText.toLongOrNull()?.coerceIn(1, spec.maxN) ?: spec.work(ui.tier)
                    ui.nText = n.toString()
                    ui.running = true
                    ui.cancel.set(false)
                    ui.progress = 0f
                    ui.status = "выполняется…"
                    ui.lastResult = null
                    ui.lastScore = null
                    ui.lastRelative = null
                    benchExecutor.execute {
                        val res = BenchEngine.run(
                            kernelId = ui.kernelId,
                            engine = ui.engine,
                            n = n,
                            warmup = ui.warmup,
                            iters = ui.iters,
                            isCancelled = { ui.cancel.get() },
                            onProgress = { d, t -> ui.progress = d.toFloat() / t.coerceAtLeast(1) },
                        )
                        val median = res.stats?.median ?: 0.0
                        val sc = if (res.ok) BenchSpec.score(median, spec, n) else 0
                        val best = state.db.bestMedianByKernel(ui.tier.id, ui.engine.name)[ui.kernelId]
                        val rel = if (res.ok) BenchSpec.relativeScore(median, best ?: median) else 0
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            ui.running = false
                            ui.progress = 1f
                            ui.lastResult = res
                            ui.lastScore = sc
                            ui.lastRelative = rel
                            ui.status = if (res.ok) "готово: ${sc} баллов (${BenchGrade.of(sc).letter})" else "ошибка: ${res.error}"
                            if (res.ok) state.db.insert(res.toRecord(ui.tier.id, sc))
                        }
                    }
                },
                enabled = !ui.running,
                modifier = Modifier.weight(1f),
            ) { Text("Запустить") }

            OutlinedButton(
                onClick = {
                    ui.cancel.set(true)
                    ui.status = "остановка…"
                },
                enabled = ui.running,
                modifier = Modifier.weight(1f),
            ) { Text("Остановить") }
        }

        Button(
            onClick = {
                val n = ui.nText.toLongOrNull()?.coerceIn(1, spec.maxN) ?: spec.work(ui.tier)
                ui.nText = n.toString()
                ui.running = true
                ui.cancel.set(false)
                ui.progress = 0f
                ui.compared = emptyList()
                ui.status = "сравнение Rust core ↔ Kotlin/JVM…"
                benchExecutor.execute {
                    val res = BenchEngine.runBoth(
                        kernelId = ui.kernelId,
                        n = n,
                        warmup = ui.warmup,
                        iters = ui.iters,
                        isCancelled = { ui.cancel.get() },
                        onProgress = { d, t -> ui.progress = d.toFloat() / t.coerceAtLeast(1) },
                        onResult = { },
                    )
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        ui.running = false
                        ui.progress = 1f
                        ui.compared = res
                        ui.status = "сравнение завершено (${res.size} движка)"
                        res.filter { it.ok }.forEach { r ->
                            val sc = BenchSpec.score(r.stats?.median ?: 0.0, spec, n)
                            state.db.insert(r.toRecord(ui.tier.id, sc))
                        }
                    }
                }
            },
            enabled = !ui.running && Core.available(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Сравнить: Rust core ↔ Kotlin/JVM") }

        // ---- Full suite with scores ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val suiteCount = if (ui.engine == EngineKind.GPU) 1 else BenchSpec.cpuKernels.size
                Text("Полный прогон ($suiteCount ${if (suiteCount == 1) "ядро" else "ядер"}, уровень ${ui.tier.title})",
                    fontWeight = FontWeight.Bold)
                Text("Каждое ядро оценивается 0–1000 баллов относительно эталонной таблицы и получает оценку S/A/B/C/D. " +
                    "Итог — средневзвешенная оценка набора.",
                    style = MaterialTheme.typography.bodySmall)

                if (ui.running && ui.suiteLive.isNotEmpty()) {
                    LinearProgressIndicator(progress = { ui.suiteProgress }, modifier = Modifier.fillMaxWidth())
                    Text(ui.suiteStage, style = MaterialTheme.typography.bodySmall)
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            ui.running = true
                            ui.cancel.set(false)
                            ui.suite = null
                            ui.suiteLive = emptyList()
                            ui.suiteLiveScore = 0
                            ui.suiteProgress = 0f
                            ui.suiteStage = "подготовка…"
                            benchExecutor.execute {
                                val suiteList = if (ui.engine == EngineKind.GPU) BenchSpec.kernels.filter { it.id == 9 }
                                else BenchSpec.cpuKernels
                                val res = SuiteRunner.run(
                                    tier = ui.tier,
                                    engine = ui.engine,
                                    warmup = ui.warmup,
                                    iters = ui.iters,
                                    db = state.db,
                                    isCancelled = { ui.cancel.get() },
                                    onProgress = { _, _, idx, frac ->
                                        val total = suiteList.size
                                        ui.suiteProgress = (idx + frac) / total
                                        ui.suiteStage = "ядро ${idx + 1}/$total: ${suiteList.getOrNull(idx)?.name ?: ""}"
                                    },
                                    onKernel = { ks ->
                                        ui.suiteLive = ui.suiteLive + ks
                                        ui.suiteLiveScore = SuiteRunner.partialAggregate(ui.suiteLive)
                                    },
                                )
                                android.os.Handler(android.os.Looper.getMainLooper()).post {
                                    ui.running = false
                                    ui.suiteProgress = 1f
                                    ui.suite = res
                                    ui.suiteStage = "прогон завершён"
                                }
                            }
                        },
                        enabled = !ui.running,
                        modifier = Modifier.weight(1f),
                    ) { Text("Полный прогон") }

                    OutlinedButton(
                        onClick = {
                            ui.cancel.set(true)
                            ui.suiteStage = "остановка…"
                        },
                        enabled = ui.running,
                        modifier = Modifier.weight(0.6f),
                    ) { Text("Стоп") }
                }

                if (ui.running && ui.suiteLive.isNotEmpty()) {
                    ScoreHeaderRow(
                        score = ui.suiteLiveScore,
                        grade = BenchGrade.of(ui.suiteLiveScore),
                        label = "промежуточная оценка",
                    )
                    ui.suiteLive.forEach { KernelScoreRow(it) }
                } else {
                    ui.suite?.let { suite -> SuiteSummary(suite) }
                }
            }
        }

        if (ui.compared.isNotEmpty()) {
            Text("Результаты сравнения", fontWeight = FontWeight.Bold)
            ui.compared.forEach { r ->
                val sc = BenchSpec.score(r.stats?.median ?: 0.0, spec, r.n)
                ResultCard(r, sc)
            }
            val a = ui.compared.firstOrNull { it.ok }
            val b = ui.compared.getOrNull(1)?.takeIf { it.ok }
            if (a != null && b != null && a.engine != b.engine) {
                val ratio = a.stats!!.median / b.stats!!.median
                Text(
                    "Медиана: ${a.engine.title} = ${BenchEngine.formatMs(a.stats!!.median)}, " +
                        "${b.engine.title} = ${BenchEngine.formatMs(b.stats!!.median)} " +
                        "(отношение ${String.format(Locale.US, "%.2f", ratio)}×)",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        ui.lastResult?.let { r -> ResultCard(r, ui.lastScore ?: 0, ui.lastRelative) }

        Text(
            "Методика: одинаковое n, warmup и число итераций; замер — System.nanoTime/Instant внутри цикла; " +
                "статистика — медиана, p95, σ, отсечение выбросов по Тьюки. Баллы: 500 = эталонный медианный замер, " +
                "+120 баллов за каждое удвоение скорости (см. docs/BENCHMARKS.md); относительный балл — 1000 = лучший " +
                "результат на этом устройстве для ядра и уровня. Дайджест подтверждает корректность.",
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun SuiteSummary(suite: SuiteResult) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScoreHeaderRow(
            score = suite.aggregate,
            grade = suite.grade,
            label = "итог: ${suite.tier.title} · ${suite.engine.title} · ${suite.passed}/${suite.scores.size} ядер · " +
                "${String.format(Locale.US, "%.1f", suite.elapsedMs / 1000.0)} с",
        )
        suite.scores.forEach { KernelScoreRow(it) }
    }
}

@Composable
private fun ScoreHeaderRow(score: Int, grade: BenchGrade, label: String) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
    )) {
        Row(Modifier.padding(12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("$score / 1000", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(label, style = MaterialTheme.typography.bodySmall)
            }
            Text(grade.letter, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold,
                color = gradeColor(grade))
            Spacer(Modifier.width(8.dp))
            Text(grade.title, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun KernelScoreRow(ks: KernelScore) {
    if (!ks.result.ok) {
        Text("${ks.kernelName}: ошибка (${ks.result.error ?: "?"})", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error)
        return
    }
    val s = ks.result.stats!!
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("${ks.kernelName} · n=${ks.n}", style = MaterialTheme.typography.bodyMedium)
            Text("медиана ${BenchEngine.formatMs(s.median)} · ${BenchSpec.formatThroughput(ks.kernelId, ks.result.opsPerSec)} · " +
                "отн. ${ks.relative}/1000",
                style = MaterialTheme.typography.labelSmall)
        }
        Text("${ks.score}", fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(8.dp))
        Text(ks.grade.letter, fontWeight = FontWeight.Bold, color = gradeColor(ks.grade))
    }
}

private fun gradeColor(g: BenchGrade): Color = when (g) {
    BenchGrade.S -> Color(0xFF7CE38B)
    BenchGrade.A -> Color(0xFF9BE7A8)
    BenchGrade.B -> Color(0xFFFFC857)
    BenchGrade.C -> Color(0xFFFF9E6D)
    BenchGrade.D -> Color(0xFFE57373)
}

@Composable
private fun ResultCard(r: KernelRunResult, score: Int, relative: Int? = null) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${r.kernelName} · ${r.engine.title} · n=${r.n}", fontWeight = FontWeight.Bold)
            if (!r.ok) {
                Text("Ошибка: ${r.error}", color = MaterialTheme.colorScheme.error)
                return@Column
            }
            val s = r.stats!!
            Text("Оценка: $score / 1000 (${BenchGrade.of(score).letter} · ${BenchGrade.of(score).title})" +
                (relative?.let { " · отн. $it/1000" } ?: ""), fontWeight = FontWeight.SemiBold)
            Text("Дайджест: ${r.digest?.let { java.lang.Long.toUnsignedString(it) }}  (итераций: ${r.iters}, прогрев: ${r.warmup})",
                style = MaterialTheme.typography.bodySmall)
            Text("Медиана: ${BenchEngine.formatMs(s.median)} · среднее: ${BenchEngine.formatMs(s.mean)}",
                style = MaterialTheme.typography.bodySmall)
            Text("min ${BenchEngine.formatMs(s.min)} · p95 ${BenchEngine.formatMs(s.p95)} · max ${BenchEngine.formatMs(s.max)} · σ ${String.format(Locale.US, "%.3f", s.stddev / 1e6)} мс",
                style = MaterialTheme.typography.bodySmall)
            Text("Отсечение выбросов (Тьюки): удалено ${s.outliersRemoved} из ${s.n}; " +
                "производительность ${BenchSpec.formatThroughput(r.kernelId, r.opsPerSec)} (${s.n} ${BenchSpec.byId[r.kernelId]?.unit ?: "ед."})",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}
