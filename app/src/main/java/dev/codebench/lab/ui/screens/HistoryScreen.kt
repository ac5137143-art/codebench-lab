package dev.codebench.lab.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.codebench.lab.engine.BenchEngine
import dev.codebench.lab.engine.BenchGrade
import dev.codebench.lab.engine.Tier
import dev.codebench.lab.ui.AppState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(state: AppState) {
    var runs by remember { mutableStateOf<List<dev.codebench.lab.data.RunRecord>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val fmt = remember { SimpleDateFormat("dd.MM HH:mm:ss", Locale.US) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        runs = withContext(Dispatchers.IO) { state.db.list(200) }
        loading = false
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("История (${runs.size})", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    scope.launch {
                        runs = withContext(Dispatchers.IO) { state.db.list(200) }
                    }
                }) { Text("Обновить") }
                Button(onClick = {
                    scope.launch {
                        runs = withContext(Dispatchers.IO) {
                            state.db.clear()
                            state.db.list(200)
                        }
                    }
                }) { Text("Очистить") }
            }
        }
        if (loading) {
            Text("Загрузка истории…", modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
        } else if (runs.isEmpty()) {
            Text("Запусков пока нет. Результаты замеров сохраняются в SQLite (codebench.db).",
                modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(runs, key = { it.id }) { r ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("${fmt.format(Date(r.createdAt))} · ${r.kernelName} · ${r.engine} · n=${r.n} · ${Tier.byId(r.tier).title}",
                            fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                        if (r.error != null) {
                            Text("Ошибка: ${r.error}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        } else {
                            Text("оценка ${r.score}/1000 (${BenchGrade.of(r.score).letter}) · медиана ${BenchEngine.formatMs(r.medianNs)} · p95 ${BenchEngine.formatMs(r.p95Ns)} · σ ${String.format(Locale.US, "%.3f", r.stddevNs / 1e6)} мс · выбросов ${r.outliersRemoved}",
                                style = MaterialTheme.typography.bodySmall)
                            Text("дайджест ${r.digest?.let { java.lang.Long.toUnsignedString(it) }} · итераций ${r.iters} · прогрев ${r.warmup} · ${r.deviceModel} (${r.abi}, ${r.cores} ядер)",
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}
