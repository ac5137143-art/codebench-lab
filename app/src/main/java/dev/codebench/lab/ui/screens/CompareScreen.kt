package dev.codebench.lab.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.codebench.lab.data.RunRecord
import dev.codebench.lab.engine.BenchEngine
import dev.codebench.lab.ui.AppState
import java.util.Locale

/**
 * Comparison of stored results: pairs the latest run of each engine for the same kernel and
 * reports absolute medians, the ratio and the speedup/difference in percent.
 */
@Composable
fun CompareScreen(state: AppState) {
    var runs by remember { mutableStateOf(state.db.list(200)) }
    val pairs = remember(runs) { buildPairs(runs) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column {
                Text("Сравнение результатов", fontWeight = FontWeight.Bold)
                Text(
                    "Пары берутся из истории (SQLite): последний замер каждого движка для одного ядра и одинакового n. " +
                        "Несопоставимые параметры не сравниваются.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (pairs.isEmpty()) {
            item { Text("Нет пар для сравнения. Запустите «Сравнить: Rust core ↔ Kotlin/JVM» в разделе Бенчмарки.") }
        }
        items(pairs, key = { "${it.kernel}-${it.n}" }) { p ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("${p.kernel} · n=${p.n}", fontWeight = FontWeight.Bold)
                    for (r in p.records) {
                        Text(
                            "${r.engine}: медиана ${BenchEngine.formatMs(r.medianNs)} · p95 ${BenchEngine.formatMs(r.p95Ns)} · σ ${String.format(Locale.US, "%.3f", r.stddevNs / 1e6)} мс",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (p.records.size >= 2) {
                        val a = p.records[0]
                        val b = p.records[1]
                        val ratio = a.medianNs / b.medianNs
                        val pct = (ratio - 1.0) * 100.0
                        Text(
                            if (ratio >= 1.0) "${a.engine} быстрее, чем ${b.engine}, на ${String.format(Locale.US, "%.1f", pct)}% (в ${String.format(Locale.US, "%.2f", ratio)}×)"
                            else "${a.engine} медленнее, чем ${b.engine}, на ${String.format(Locale.US, "%.1f", -pct)}% (в ${String.format(Locale.US, "%.2f", 1 / ratio)}×)",
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Достоверность: дайджесты ${if (a.digest == b.digest) "совпадают" else "различаются"} · " +
                                "итераций ${a.iters} против ${b.iters} · выбросов удалено ${a.outliersRemoved} и ${b.outliersRemoved}",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}

private data class Pair(val kernel: String, val n: Long, val records: List<RunRecord>)

private fun buildPairs(runs: List<RunRecord>): List<Pair> {
    val out = ArrayList<Pair>()
    val byKey = runs.groupBy { it.kernelName to it.n }
    for ((key, list) in byKey) {
        val latest = list.groupBy { it.engine }.mapValues { it.value.maxByOrNull { r -> r.createdAt } ?: it.value.first() }
        if (latest.size >= 2) {
            out.add(Pair(key.first, key.second, latest.values.sortedBy { it.engine }))
        }
    }
    return out.sortedByDescending { it.records.maxOf { r -> r.createdAt } }
}
