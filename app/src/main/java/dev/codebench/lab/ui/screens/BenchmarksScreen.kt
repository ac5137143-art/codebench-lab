package dev.codebench.lab.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.codebench.lab.data.RunRecord
import dev.codebench.lab.engine.BenchEngine
import dev.codebench.lab.engine.EngineKind
import dev.codebench.lab.engine.KernelRunResult
import dev.codebench.lab.engine.Kernels
import dev.codebench.lab.native.Core
import dev.codebench.lab.ui.AppState
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** In-memory state of the benchmark screen. */
class BenchUiState {
    var kernelId by mutableStateOf(0)
    var engine by mutableStateOf(if (Core.available()) EngineKind.RUST else EngineKind.KOTLIN)
    var nText by mutableStateOf("")
    var warmup by mutableStateOf(2)
    var iters by mutableStateOf(7)
    var running by mutableStateOf(false)
    var progress by mutableStateOf(0f)
    var status by mutableStateOf("")
    var lastResult by mutableStateOf<KernelRunResult?>(null)
    var compared by mutableStateOf<List<KernelRunResult>>(emptyList())
    val cancel = AtomicBoolean(false)
}

private val benchExecutor = Executors.newSingleThreadExecutor { r ->
    Thread(r, "codebench-bench").apply { isDaemon = true }
}

@Composable
fun BenchmarksScreen(state: AppState) {
    val ui = remember { BenchUiState().also { it.nText = Kernels.defaultN(0).toString() } }
    val kernelNames = remember { state.catalog.kernels.ifEmpty { Kernels.NAMES.mapIndexed { i, n -> dev.codebench.lab.catalog.KernelInfo(i, n, "", "", Kernels.defaultN(i), Kernels.maxN(i)) } } }
    val current = kernelNames.firstOrNull { it.id == ui.kernelId } ?: kernelNames.first()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Ядро", fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            kernelNames.forEach { k ->
                FilterChip(
                    selected = ui.kernelId == k.id,
                    onClick = {
                        ui.kernelId = k.id
                        ui.nText = k.defaultN.toString()
                        ui.lastResult = null
                    },
                    label = { Text(k.name) },
                )
            }
        }
        Text(current.description, style = MaterialTheme.typography.bodySmall)
        Text("Единица работы: ${current.unit} · по умолчанию ${current.defaultN} · максимум ${current.maxN}",
            style = MaterialTheme.typography.labelSmall)

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = ui.engine == EngineKind.RUST, onClick = { ui.engine = EngineKind.RUST },
                label = { Text("Rust core") }, enabled = Core.available())
            FilterChip(selected = ui.engine == EngineKind.KOTLIN, onClick = { ui.engine = EngineKind.KOTLIN },
                label = { Text("Kotlin/JVM") })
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
                onValueChange = { ui.warmup = it.filter(Char::isDigit).toIntOrNull()?.coerceIn(0, 50) ?: 0 },
                label = { Text("Прогрев") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = ui.iters.toString(),
                onValueChange = { ui.iters = it.filter(Char::isDigit).toIntOrNull()?.coerceIn(1, 50) ?: 1 },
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
                    val n = ui.nText.toLongOrNull()?.coerceIn(1, current.maxN) ?: current.defaultN
                    ui.nText = n.toString()
                    ui.running = true
                    ui.cancel.set(false)
                    ui.progress = 0f
                    ui.status = "выполняется…"
                    ui.lastResult = null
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
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            ui.running = false
                            ui.progress = 1f
                            ui.lastResult = res
                            ui.status = if (res.ok) "готово" else "ошибка: ${res.error}"
                            if (res.ok) state.db.insert(res.toRecord())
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
                val n = ui.nText.toLongOrNull()?.coerceIn(1, current.maxN) ?: current.defaultN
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
                        res.filter { it.ok }.forEach { state.db.insert(it.toRecord()) }
                    }
                }
            },
            enabled = !ui.running && Core.available(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Сравнить: Rust core ↔ Kotlin/JVM") }

        ui.lastResult?.let { r -> ResultCard(r) }
        if (ui.compared.isNotEmpty()) {
            Text("Результаты сравнения", fontWeight = FontWeight.Bold)
            ui.compared.forEach { r -> ResultCard(r) }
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
        Text(
            "Методика: одинаковое n, warmup и число итераций; замер — System.nanoTime внутри цикла; " +
                "статистика — cb-stats (медиана, p95, stddev, отсечение выбросов по Тьюки). " +
                "Один и тот же дайджест на обоих движках подтверждает корректность вычислений.",
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

private fun KernelRunResult.toRecord(): RunRecord {
    val s = stats ?: return RunRecord(0, System.currentTimeMillis(), kernelId, kernelName, engine.name, n, warmup, iters,
        digest, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0, "", det(), detAbi(), cores(), error)
    return RunRecord(
        id = 0,
        createdAt = System.currentTimeMillis(),
        kernelId = kernelId,
        kernelName = kernelName,
        engine = engine.name,
        n = n,
        warmup = warmup,
        iters = iters,
        digest = digest,
        medianNs = s.median,
        meanNs = s.mean,
        minNs = s.min,
        maxNs = s.max,
        p95Ns = s.p95,
        stddevNs = s.stddev,
        outliersRemoved = s.outliersRemoved,
        samplesCsv = samplesNs.joinToString(",") { String.format(Locale.US, "%.1f", it) },
        deviceModel = det(),
        abi = detAbi(),
        cores = cores(),
        error = error,
    )
}

private fun det(): String = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
private fun detAbi(): String = android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
private fun cores(): Int = Runtime.getRuntime().availableProcessors()

@Composable
private fun ResultCard(r: KernelRunResult) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${r.kernelName} · ${r.engine.title} · n=${r.n}", fontWeight = FontWeight.Bold)
            if (!r.ok) {
                Text("Ошибка: ${r.error}", color = MaterialTheme.colorScheme.error)
                return@Column
            }
            val s = r.stats!!
            Text("Дайджест: ${r.digest?.let { java.lang.Long.toUnsignedString(it) }}  (итераций: ${r.iters}, прогрев: ${r.warmup})",
                style = MaterialTheme.typography.bodySmall)
            Text("Медиана: ${BenchEngine.formatMs(s.median)} · среднее: ${BenchEngine.formatMs(s.mean)}",
                style = MaterialTheme.typography.bodySmall)
            Text("min ${BenchEngine.formatMs(s.min)} · p95 ${BenchEngine.formatMs(s.p95)} · max ${BenchEngine.formatMs(s.max)} · σ ${String.format(Locale.US, "%.3f", s.stddev / 1e6)} мс",
                style = MaterialTheme.typography.bodySmall)
            Text("Отсечение выбросов (Тьюки): удалено ${s.outliersRemoved} из ${s.n}; " +
                "производительность ${BenchEngine.formatOps(r.opsPerSec)}",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}
