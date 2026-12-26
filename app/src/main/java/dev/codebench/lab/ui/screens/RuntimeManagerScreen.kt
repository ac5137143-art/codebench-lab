package dev.codebench.lab.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.codebench.lab.engine.EngineKind
import dev.codebench.lab.native.Core

/**
 * Runtime/compiler manager. This release ships the Rust core and the built-in Kotlin engine;
 * external runtimes and compiler packs are not downloaded (README: Runtime Packs — roadmap).
 */
@Composable
fun RuntimeManagerScreen() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Среды выполнения", fontWeight = FontWeight.Bold)
        Text("В этой версии поставляются только собственные движки приложения. Внешние компиляторы и интерпретаторы " +
            "не загружаются и не устанавливаются на устройство; их наличие можно проверить в разделе Совместимость.",
            style = MaterialTheme.typography.bodySmall)

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text("Rust core (libcbench_core.so)", fontWeight = FontWeight.SemiBold)
                Text("Статус: ${if (Core.available()) "загружено" else "недоступно (${Core.loadError ?: "?"})"}",
                    style = MaterialTheme.typography.bodySmall)
                Text(Core.version(), style = MaterialTheme.typography.bodySmall)
                Text("Назначение: ядра бенчмарков, валидация каталога, статистика. Размер: ~${estimatedSoSizeMb()} МБ (оценка).",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text("Kotlin/JVM (ART) — встроенный движок", fontWeight = FontWeight.SemiBold)
                Text("Статус: поставляется в APK. Назначение: резервный движок и вторая сторона сравнения языков.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text("Внешние runtime-паки (roadmap)", fontWeight = FontWeight.SemiBold)
                Text("Python, Lua, Node.js, Go, компиляторы C/C++/Rust — в планах как отдельные пакеты с явной установкой. " +
                    "Пакеты требуют проверки и изоляции; в v0.1 не реализованы.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun estimatedSoSizeMb(): String {
    // The .so file lives in the APK; this is a rough placeholder only if not readable.
    return "2–3"
}
