package dev.codebench.lab.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import dev.codebench.lab.native.Core

@Composable
fun SettingsScreen() {
    var nativeEnabled by remember { mutableStateOf(true) }
    var confirmLongTests by remember { mutableStateOf(true) }
    var darkTheme by remember { mutableStateOf(true) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Настройки", fontWeight = FontWeight.Bold)
        SettingRow("Тёмная тема", "Использовать тёмную цветовую схему", darkTheme) { darkTheme = it }
        SettingRow("Нативные ядра (Rust)", "Использовать libcbench_core.so, когда он доступен (иначе Kotlin-движок)", nativeEnabled) { nativeEnabled = it }
        SettingRow("Предупреждать о долгих замерах", "Показывать оценку времени перед замером с большим n", confirmLongTests) { confirmLongTests = it }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text("Ограничения измерительной среды", fontWeight = FontWeight.SemiBold)
                Text(
                    "• Устройство может троттлить под нагрузкой — нагрев влияет на медиану.\n" +
                        "• Фоновые процессы влияют на замеры; приложение не пытается их останавливать.\n" +
                        "• GPU-замеры (Vulkan/GLES compute) в v0.1 не реализованы; доступен только GLES 3.0 рендер-демо.\n" +
                        "• Показатели, недоступные на устройстве, отображаются как «Недоступно», а не выдумываются.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun SettingRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
}
