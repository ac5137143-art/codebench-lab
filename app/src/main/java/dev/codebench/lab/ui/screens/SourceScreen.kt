package dev.codebench.lab.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.codebench.lab.engine.Kernels
import dev.codebench.lab.ui.AppState

/** Shows source code samples from the catalog plus the Kotlin reference kernel sources. */
@Composable
fun SourceScreen(state: AppState) {
    var techId by remember { mutableStateOf<String?>(null) }
    val withSamples = state.catalog.technologies.filter { it.codeSamples.isNotEmpty() }

    if (techId == "__kernels__") {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                FilterChip(selected = false, onClick = { techId = null }, label = { Text("К списку") })
            }
            KernelSourceScreen()
        }
        return
    }
    if (techId != null) {
        val t = state.catalog.technology(techId ?: "")
        if (t != null) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(t.name, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    FilterChip(selected = false, onClick = { techId = null }, label = { Text("К списку") })
                }
                t.codeSamples.forEach { s ->
                    Text(s.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant).padding(10.dp),
                    ) {
                        Text(s.code, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            return
        }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item {
            Column {
                Text("Примеры кода из каталога", fontWeight = FontWeight.Bold)
                Text("${withSamples.size} технологий с эталонными примерами. Примеры — иллюстративные и не запускаются на устройстве.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            Card(Modifier.fillMaxWidth().clickable { techId = "__kernels__" }) {
                Column(Modifier.padding(12.dp)) {
                    Text("Kotlin/JVM: эталонные ядра бенчмарков", fontWeight = FontWeight.SemiBold)
                    Text("Исходники движка, который считает те же дайджесты, что Rust и C.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        items(withSamples, key = { it.id }) { t ->
            Card(Modifier.fillMaxWidth().clickable { techId = t.id }) {
                Column(Modifier.padding(12.dp)) {
                    Text(t.name, fontWeight = FontWeight.SemiBold)
                    Text(t.codeSamples.first().title, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/** Source of the Kotlin kernel implementation, shown on demand. */
@Composable
fun KernelSourceScreen() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        Text("Kotlin/JVM ядра (kernel spec v1)", fontWeight = FontWeight.Bold)
        Text("Дайджесты: ${Kernels.NAMES.joinToString(", ")}. Точные значения сверяются тестом KernelSpecTest с tests/refdata.json.",
            style = MaterialTheme.typography.bodySmall)
        Box(Modifier.fillMaxWidth().padding(top = 8.dp).background(MaterialTheme.colorScheme.surfaceVariant).padding(10.dp)) {
            Text(
                "intSum(n): x = x * 1664525 + 1013904223 (u32); acc ^= rotl(x,13)\n" +
                    "fpPoly(n): x = x*1.0000001 - 0.0000001; acc += x*0.9999999 (f64)\n" +
                    "memCopy(n): copy + FNV-1a u64 LE\n" +
                    "sort(n): xorshift32 + heapsort + FNV-1a u32\n" +
                    "mandelbrot(n): n×n grid, 60 iter max, sum of escape iterations",
                fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
