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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.codebench.lab.compat.Capability
import dev.codebench.lab.compat.Compatibility
import dev.codebench.lab.compat.SupportStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Device capability screen. Capabilities are unique by (group, name) — the list uses a
 * composite key ("group/name#index") so Compose never receives duplicate keys and scrolling
 * cannot crash. Probing runs on Dispatchers.IO (EGL/package manager calls can block).
 */
@Composable
fun CompatibilityScreen() {
    val context = LocalContext.current
    var items by remember { mutableStateOf<List<Capability>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        try {
            items = withContext(Dispatchers.IO) { Compatibility.probe(context) }
        } catch (t: Throwable) {
            error = t.message ?: t.javaClass.simpleName
        } finally {
            loading = false
        }
    }

    if (loading) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Text("Определение возможностей устройства…")
        }
        return
    }
    if (error != null) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Text("Не удалось собрать сведения о совместимости: $error")
        }
        return
    }

    val grouped = items.groupBy { it.group }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(key = "header") {
            Column {
                Text("Совместимость устройства", fontWeight = FontWeight.Bold)
                Text(
                    "Три статуса: заявлено (декларирует система/платформа), обнаружено (прочитано в рантайме), " +
                        "проверено (фактически выполнено на устройстве). Наличие функции не считается гарантией её работы.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Legend(SupportStatus.DECLARED, Color(0xFF5CC8FF))
                    Legend(SupportStatus.DETECTED, Color(0xFF9BE7A8))
                    Legend(SupportStatus.VERIFIED, Color(0xFFFFC857))
                    Legend(SupportStatus.UNSUPPORTED, Color(0xFFE57373))
                }
            }
        }
        for ((groupIndex, entry) in grouped.entries.withIndex()) {
            val group = entry.key
            val list = entry.value
            item(key = "group/$groupIndex/$group") {
                Text(group, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            }
            items(
                items = list,
                key = { cap -> "cap/$groupIndex/${cap.name}#${cap.status.ordinal}#${cap.detail.hashCode()}" },
            ) { cap ->
                CapabilityCard(cap)
            }
        }
    }
}

@Composable
private fun CapabilityCard(cap: Capability) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Text(cap.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(cap.status.title, color = statusColor(cap.status), style = MaterialTheme.typography.labelMedium)
            }
            Text(cap.detail, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Legend(status: SupportStatus, color: Color) {
    Text("● ${status.title}", color = color, style = MaterialTheme.typography.labelSmall)
}

private fun statusColor(s: SupportStatus): Color = when (s) {
    SupportStatus.DECLARED -> Color(0xFF5CC8FF)
    SupportStatus.DETECTED -> Color(0xFF9BE7A8)
    SupportStatus.VERIFIED -> Color(0xFFFFC857)
    SupportStatus.UNSUPPORTED -> Color(0xFFE57373)
    SupportStatus.UNAVAILABLE -> Color(0xFF9E9E9E)
}
