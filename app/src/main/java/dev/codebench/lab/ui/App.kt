package dev.codebench.lab.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Phonelink
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Star
import dev.codebench.lab.catalog.Catalog
import dev.codebench.lab.catalog.CatalogRepository
import dev.codebench.lab.data.ResultsDb
import dev.codebench.lab.native.Core
import dev.codebench.lab.ui.screens.AboutScreen
import dev.codebench.lab.ui.screens.BenchmarksScreen
import dev.codebench.lab.ui.screens.CompareScreen
import dev.codebench.lab.ui.screens.CompatibilityScreen
import dev.codebench.lab.ui.screens.DashboardScreen
import dev.codebench.lab.ui.screens.HistoryScreen
import dev.codebench.lab.ui.screens.LanguagesScreen
import dev.codebench.lab.ui.screens.RuntimeManagerScreen
import dev.codebench.lab.ui.screens.SettingsScreen
import dev.codebench.lab.ui.screens.SourceScreen
import dev.codebench.lab.gfx.GfxDemoView
import kotlinx.coroutines.launch

/** Top-level sections of the app (drawer entries). */
enum class Section(val title: String, val icon: ImageVector) {
    DASHBOARD("Dashboard", Icons.Filled.Dashboard),
    LANGUAGES("Технологии", Icons.Filled.Code),
    GRAPHICS("Графические API", Icons.Filled.Star),
    BENCHMARKS("Бенчмарки", Icons.Filled.Speed),
    COMPARE("Сравнения", Icons.Filled.Compare),
    COMPATIBILITY("Совместимость", Icons.Filled.Phonelink),
    HISTORY("История", Icons.Filled.History),
    SOURCE("Исходный код", Icons.Filled.Extension),
    RUNTIMES("Среды", Icons.Filled.Memory),
    SETTINGS("Настройки", Icons.Filled.Settings),
    ABOUT("О программе", Icons.Filled.Info),
}

/** In-app state shared across sections. */
class AppState(catalog: Catalog, val db: ResultsDb) {
    var catalog by mutableStateOf(catalog)
    var selectedTech by mutableStateOf<String?>(null)
    var selectedGfx by mutableStateOf<String?>(null)
    var gfxDemo by mutableStateOf(false)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App() {
    val context = LocalContext.current
    val catalog = remember { CatalogRepository.load(context) }
    val db = remember { ResultsDb(context) }
    val state = remember { AppState(catalog, db) }
    var section by remember { mutableStateOf(Section.DASHBOARD) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    // Kick off native library loading off the main thread path on first composition.
    remember { Core.ensureLoaded() }

    CodeBenchTheme {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet {
                    Column(Modifier.padding(16.dp)) {
                        Text("CodeBench Lab", fontWeight = FontWeight.Bold)
                        Text("0.1.x · каталог, бенчмарки, совместимость",
                            style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                    }
                    Section.entries.forEach { s ->
                        NavigationDrawerItem(
                            label = { Text(s.title) },
                            selected = section == s,
                            onClick = {
                                section = s
                                scope.launch { drawerState.close() }
                            },
                            icon = { Icon(s.icon, contentDescription = null) },
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                        )
                    }
                }
            },
        ) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text(section.title) },
                        navigationIcon = {
                            IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                Icon(Icons.Filled.Menu, contentDescription = "Меню")
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(),
                    )
                },
            ) { padding ->
                Column(Modifier.fillMaxSize().padding(padding)) {
                    when (section) {
                        Section.DASHBOARD -> DashboardScreen(state, onOpenSection = { section = it })
                        Section.LANGUAGES -> LanguagesScreen(state)
                        Section.GRAPHICS -> if (state.gfxDemo) {
                            Column(Modifier.fillMaxSize()) {
                                Row(
                                    Modifier.fillMaxWidth().padding(8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("OpenGL ES 3.0 · Mandelbrot-демо", fontWeight = FontWeight.Bold)
                                    androidx.compose.material3.TextButton(onClick = { state.gfxDemo = false }) {
                                        Text("Закрыть")
                                    }
                                }
                                androidx.compose.ui.viewinterop.AndroidView(
                                    factory = { ctx -> GfxDemoView(ctx) },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        } else {
                            dev.codebench.lab.ui.screens.GraphicsScreen(state)
                        }
                        Section.BENCHMARKS -> BenchmarksScreen(state)
                        Section.COMPARE -> CompareScreen(state)
                        Section.COMPATIBILITY -> CompatibilityScreen()
                        Section.HISTORY -> HistoryScreen(state)
                        Section.SOURCE -> SourceScreen(state)
                        Section.RUNTIMES -> RuntimeManagerScreen()
                        Section.SETTINGS -> SettingsScreen()
                        Section.ABOUT -> AboutScreen()
                    }
                }
            }
        }
    }
}
