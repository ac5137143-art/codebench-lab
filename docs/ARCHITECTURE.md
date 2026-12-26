# CodeBench Lab — архитектура

## Слои

```
┌─────────────────────────── Android app (Kotlin, Compose) ───────────────────────────┐
│ ui/ (11 экранов, App.kt, Theme.kt)                                                   │
│    │                                                                                 │
│ engine/  BenchEngine ─┤ Kernels.kt (Kotlin/JVM ядра)  ├─ Stats.kt (cb-stats-эквивалент)│
│                       └ BenchSpec.kt (10 ядер, уровни, баллы/оценки)  SuiteRunner.kt   │
│    │                   │                                                            │
│ native/  Core.kt ──JNI──► crates/cb-jni (libcbench_core.so)                          │
│ catalog/ Models.kt, CatalogRepository.kt ← assets/catalog.json                       │
│ data/    ResultsDb.kt (SQLite)                                                       │
│ compat/  Compatibility.kt, GfxProbe.kt (EGL/GLES3), VulkanProbe.kt (declared/libvulkan)│
│ gfx/     GfxDemoView.kt (GLES 3.0 Mandelbrot), GlCompute.kt (GLES 3.1 compute)        │
└──────────────────────────────────────────────────────────────────────────────────────┘
                                   │
┌───────────────────────── Rust workspace (хост и Android) ───────────────────────────┐
│ cb-stats    Summary { n, min, max, mean, median, stddev, p95, p99, trimmed_mean }   │
│ cb-bench    KERNEL_NAMES[5], validate(), digest(), bench() → (digest, samples_ns)   │
│ cb-catalog  CATALOG_JSON = include_str!(catalog.json), validate_str()/validate_embedded() │
│ cb-jni      Java_dev_codebench_lab_native_Core_native* (string-in/string-out JSON)  │
└──────────────────────────────────────────────────────────────────────────────────────┘
                                   │
┌──────────────────────────── C-модуль (native/cbench) ───────────────────────────────┐
│ cbench.c: те же 10 ядер (спека v1), cbench_bench() с CLOCK_MONOTONIC, host_selftest │
└──────────────────────────────────────────────────────────────────────────────────────┘
```

## Поток данных бенчмарка

1. `BenchmarksScreen` → `BenchEngine.run(kernel, engine, n, warmup, iters)` на фоновом потоке.
2. **Rust**: один вызов `Core.nativeRunKernel` → `cb_bench::bench` делает warmup и все iters внутри Rust
   (таймер `Instant::now()`), возвращает JSON `{ok, digest, samples[]}`.
3. **Kotlin**: `Kernels.digest(id, n)` в цикле, таймер `System.nanoTime()`.
4. `StatsMath.summarize` (Kotlin) или `cb_stats::summary` (Rust) — одинаковая арифметика.
5. `ResultsDb.insert(RunRecord)` → SQLite (сэмплы CSV, медиана, p95, σ, дайджест, устройство, ABI).
6. `CompareScreen` строит пары «последний замер каждого движка для (kernel, n)» и считает отношение/проценты.

## Контракты

### Kernel spec v1

Чистая функция `f(kernel, n) -> u64`, детерминированная, без I/O и без зависимости от времени.
Спецификация — doc-комментарий `crates/cb-bench/src/lib.rs`; `scripts/gen_refdata.py` — независимая
реализация на Python; `tests/refdata.json/.tsv` — 20 векторов; `KernelSpecTest` (JVM),
`cb-bench/tests/reference_vectors.rs`, `native/cbench/host_selftest.c` сверяют свои движки с векторами.

### JNI (`dev.codebench.lab.native.Core`)

| Kotlin | Rust (`cb-jni`) | Формат |
|---|---|---|
| `nativeKernelInfo()` | `Java_..._nativeKernelInfo` | JSON-массив ядер |
| `nativeRunKernel(k, n, warmup, iters)` | `..._nativeRunKernel` | `{ok, digest, samples[]}` или `{ok:false,error}` |
| `nativeCatalog()` | `..._nativeCatalog` | catalog.json (строкой) |
| `nativeValidateCatalog(json)` | `..._nativeValidateCatalog` | отчёт валидации JSON |
| `nativeSummary(samples)` | `..._nativeSummary` | объект статистики или `null` |
| `nativeHostSelfTest()` | `..._nativeHostSelfTest` | дайджесты малых n (диагностика) |
| `nativeVersion()` | `..._nativeVersion` | строка версии |
| `nativeInitLogging()` | `..._nativeInitLogging` | android_logger (no-op на хосте) |

`Core.ensureLoaded()` никогда не бросает: при недоступной `.so` приложение работает на Kotlin-движке.

### Каталог (schema v1)

`catalog.json`: `{schema:1, generated, technologies[], graphics_apis[], kernels[]}`.
Генерируется `scripts/gen_catalog.py` из `scripts/catalog_data/`:

* `catalog_*.tsv` — 15 колонок через `§` (U+00A7): id, name, category, kind, runtime, typing, memory,
  paradigms, sites, short, description, features, advantages, limitations, versions.
  Списки — ` ; `, версии — ` ~ `, поля версии — `¦` (U+00A6): version, year, verified, notes, removed,
  toolchains, compat.
* `samples_*.json` — примеры кода по id.
* `graphics.json`, `kernels.json`.

Инварианты: уникальные id; `kind ∈ {language, format, virtual_machine, toolchain}`; runtime — 5 булевых флагов;
у каждой технологии непустые `features/advantages/limitations/description`; версии — с годом, заметками и `verified`.
Формат проверяется `cb_catalog::validate_*` (Rust) и тестом JVM-сборки не требуется.

## Расширение

* **Новый язык** — добавить строку в `catalog_*.tsv` (и, по желанию, `samples_*.json`), `python3 scripts/gen_catalog.py`,
  обновить `catalog.sha256`. Код приложения не меняется.
* **Новое ядро** — добавить в `cb-bench` (константы, функция, ветку `digest`), повторить в `native/cbench/cbench.c`,
  `Kernels.kt`, `gen_refdata.py`; обновить `tests/refdata.*`; CI сам поймает расхождение.
* **Новый графический API** — запись в `graphics.json`; UI читает его динамически.

## Безопасность

* Нет root, нет исполнения пользовательского кода, нет загрузки и установки компиляторов.
* Размер работы ограничен `KERNEL_MAX_N`; `iters` и `warmup` ≤ 10000 (в UI ≤ 50); остановка — флаг отмены,
  проверяемый на каждой итерации Kotlin-движка; Rust-вызов ограничен разумными n.
* libcbench_core.so не содержит JNI-вызовов из `nativeInitLogging()` на хосте (cfg target_os = "android").
* APK: `allowBackup=false`, нет сетевых разрешений, нет доступа к внешнему хранилищу.
