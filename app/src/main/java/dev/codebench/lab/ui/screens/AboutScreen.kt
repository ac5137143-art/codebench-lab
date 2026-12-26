package dev.codebench.lab.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import dev.codebench.lab.catalog.CatalogRepository
import dev.codebench.lab.native.Core

@Composable
fun AboutScreen() {
    val context = LocalContext.current
    val catalog = remember { CatalogRepository.load(context) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text("CodeBench Lab", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Версия 0.1.x · лицензия MIT")
                Text("Каталог: ${catalog.languages.size} языков, ${catalog.platforms.size} платформ, " +
                    "${catalog.graphicsApis.size} графических API, ${catalog.totalVersions} версий, ${catalog.kernels.size} ядра бенчмарков.",
                    style = MaterialTheme.typography.bodySmall)
                Text("Ядро: ${Core.version()}", style = MaterialTheme.typography.bodySmall)
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text("Источники и проверка фактов", fontWeight = FontWeight.SemiBold)
                Text(
                    "Версии и характеристики собраны из официальной документации проектов и стандартов. " +
                        "Записи, которые не удалось независимо подтвердить, помечены как «не подтверждено» (verified=false). " +
                        "Состав каталога воспроизводим: scripts/gen_catalog.py собирает catalog.json из таблиц catalog_data/ " +
                        "и сверяется SHA-256 в CI.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text("Безопасность", fontWeight = FontWeight.SemiBold)
                Text(
                    "Приложение не требует root, не исполняет пользовательский код и не устанавливает компиляторы. " +
                        "Замеры выполняются в процессе приложения, с ограничением размера работы и возможностью остановки. " +
                        "Реальные изоляция и ограничения Android Sandbox описаны в docs/COMPATIBILITY.md.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text("Репозиторий", fontWeight = FontWeight.SemiBold)
                Text("https://github.com/ac5137143-art/codebench-lab", style = MaterialTheme.typography.bodySmall)
                Text("Сборка выполняется только в GitHub Actions. Смартфон не используется для сборки.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
