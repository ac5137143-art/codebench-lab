# CodeBench Lab

Интерактивная лаборатория программных технологий для Android: каталог языков, форматов и графических API,
реальные бенчмарки на Rust-ядре и Kotlin/JVM, определение совместимости устройства и история измерений.

**Сборка — только в GitHub Actions.** Смартфон используется исключительно как устройство управления:
локально не выполняются Gradle/Cargo/NDK-сборки, не устанавливаются тулчейны, не останавливаются посторонние процессы.

## Что уже работает (v0.1)

| Компонент | Статус | Где |
|---|---|---|
| Каталог технологий (71 язык, 10 платформ: форматы/VM/toolchain, 6 графических API, 298 версий) | готово | `scripts/catalog_data/` → `catalog.json` |
| Rust-ядро: 10 детерминированных ядер (CPU + GPU oracle), статистика (медиана/p95/stddev/выбросы Тьюки), валидатор каталога | готово, CI зелёный | `crates/cb-bench`, `crates/cb-stats`, `crates/cb-catalog` |
| C-модуль с теми же ядрами (сверка дайджестов с эталоном) | готово, CI зелёный | `native/cbench/` |
| JNI-мост `libcbench_core.so` (arm64-v8a, armeabi-v7a) | собирается в CI | `crates/cb-jni` |
| Android-приложение: Compose UI, 11 разделов, JNI-движок, SQLite-история, Kotlin-ядра, GLES 3.0 демо | в сборке | `app/` |
| Android-сборка APK + rolling release `latest` | workflow `android-build.yml` | GitHub Releases |
| Совместимость устройства: CPU/ISA, ОС, GPU/EGL/GLES, GLES 3.1 compute (verified), Vulkan (declared+library), рантаймы | готово | `app/.../compat/` |

## Разделы приложения

1. **Dashboard** — сводка каталога, статус ядра, быстрый переход.
2. **Технологии** — каталог по категориям: описание, модель выполнения, особенности, преимущества, ограничения,
   версии (год, заметки, удалённое, компиляторы/среды, совместимость, флаг «не подтверждено»), примеры кода, ссылки.
3. **Графические API** — OpenGL, OpenGL ES, Vulkan, Direct3D, WebGPU, Metal: версии, платформы, возможности,
   накладные расходы, расширения + GLES 3.0 демо (Mandelbrot-шейдер, pan/zoom).
4. **Бенчмарки** — 10 ядер: `int_sum`, `fp_poly`, `mem_copy`, `sort`, `mandelbrot`, `scene_render` (рендер сцены 64×64 с z-буфером),
   `sha256`, `ray_trace` (трассировка лучей), `image_filter` (обработка изображения), `gpu_compute` (GLES 3.1 compute).
   Движки Rust core (JNI), Kotlin/JVM (ART) и GPU compute; уровни S/M/L, баллы 0–1000, оценки S/A/B/C/D,
   полный прогон, прогресс, остановка, сравнение движков на одинаковых входных данных.
5. **Сравнения** — пары результатов из истории: абсолютные медианы, отношение и разница в процентах,
   достоверность (совпадение дайджестов, число итераций, удалённые выбросы).
6. **Совместимость** — три статуса: заявлено / обнаружено / проверено (см. `docs/COMPATIBILITY.md`).
7. **История** — SQLite (`codebench.db`): все замеры с сырыми сэмплами (CSV), устройством и ABI.
8. **Исходный код** — примеры кода из каталога и описание Kotlin-ядер.
9. **Среды** — что поставляется (Rust core, Kotlin/JVM) и что в roadmap (внешние runtime-паки).
10. **Настройки** — тема, переключатели; ограничения измерительной среды.
11. **О программе** — версии, источники фактов, безопасность, репозиторий.

## Бенчмарки: методика и достоверность

* **Ядра** — спецификация v1 (`crates/cb-bench/src/lib.rs`): чистая функция `f(kernel, n) -> u64` с дайджестом.
  Один и тот же алгоритм реализован на Rust, C, Kotlin и Python; все четыре обязаны дать одинаковый дайджест
  на 33 контрольных векторах (`tests/refdata.tsv`). Проверка — в CI (`core-build`, `native-build`, `android-build`).
* **GPU** — `gpu_compute` выполняется compute-шейдером GLES 3.1; результат сравнивается с CPU-эталоном
  (дайджест XOR), расхождение считается ошибкой.
* **Измерение** — `Instant::now()` / `System.nanoTime()` вокруг одного вызова; время компиляции не смешивается
  со временем исполнения; прогрев отдельно от измерительных итераций.
* **Статистика** — `cb-stats`: min, max, mean, median, p95, p99, stddev (популяционное), trimmed mean
  с отсечением выбросов по Тьюки (`[Q1 − 1.5·IQR, Q3 + 1.5·IQR]`).
* **Ограничения** — троттлинг и нагрев, фоновые процессы, отсутствие pinning; GPU- и энергозамеры в v0.1
  не реализованы (показываются как «Недоступно», а не выдумываются). Подробнее — `docs/BENCHMARKS.md`.

## Структура репозитория

```
crates/cb-stats        статистика (медиана, p95, stddev, отсечение выбросов)
crates/cb-bench        ядра и таймер (Rust — эталон)
crates/cb-catalog      встроенный catalog.json + валидатор схемы
crates/cb-jni          JNI-мост libcbench_core.so
native/cbench          C-реализация тех же ядер + host self-test
scripts/               генераторы каталога и эталонных векторов, ci_report.sh
scripts/catalog_data/  декларативный каталог (TSV + graphics.json + kernels.json + samples)
tests/refdata.*        20 эталонных векторов (Rust, C, Kotlin, Python сверяются)
app/                   Android-приложение (Kotlin, Compose, JNI, SQLite, GLES 3.0)
docs/                  ARCHITECTURE, BENCHMARKS, COMPATIBILITY, BUILD, ROADMAP, CHANGELOG
.github/workflows/     core-build, native-build, android-build, release
```

## Сборка

Всё — в GitHub Actions (`.github/workflows/`). Локально на телефоне сборка не выполняется.

* `core-build.yml` — генерация и проверка каталога (SHA-256), `cargo fmt/clippy/test`, сборка `libcbench_core.so`
  для `aarch64-linux-android` и `armv7-linux-androideabi`.
* `native-build.yml` — C-модуль: self-test на x86_64 и arm64 (qemu), сборка `libcbench_c.so` через NDK.
* `android-build.yml` — Gradle `testDebugUnitTest` (Kotlin-ядра ↔ `refdata.json`) и `assembleRelease`;
  подпись самобутстрапится (`keystore/dev.jks.b64`), APK публикуется в rolling release `latest`.
* `release.yml` — версия по тегу (см. `docs/BUILD.md`).

## Документация

* [ARCHITECTURE.md](docs/ARCHITECTURE.md) — модули, контракты, поток данных
* [BENCHMARKS.md](docs/BENCHMARKS.md) — спецификация ядер, методика, статистика, ограничения
* [COMPATIBILITY.md](docs/COMPATIBILITY.md) — модель трёх статусов, что проверяется и как
* [BUILD.md](docs/BUILD.md) — CI, релизы, ключи подписи
* [ROADMAP.md](docs/ROADMAP.md) — что дальше (runtime-паки, GPU-профили, новые языки)
* [CHANGELOG.md](CHANGELOG.md) — история версий

## Лицензия

MIT
