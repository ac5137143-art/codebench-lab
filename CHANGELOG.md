# Changelog

## 0.1.0 (2026-12-26)

### Добавлено
* Каталог технологий (schema v1): 71 язык (системные, компилируемые, JVM, .NET, интерпретируемые/JIT,
  функциональные/логические, встраиваемые, GPU/шейдерные), 10 платформ (WebAssembly, SPIR-V, LLVM IR, JVM,
  CLR, BEAM, Wasmtime/Wasmer, LLVM/Clang, GCC, GraalVM), 6 графических API, 298 версий.
  У каждой версии: год, заметки, удалённые возможности, компиляторы/среды, совместимость, флаг `verified`.
* Rust-ядро: `cb-stats` (медиана, p95/p99, stddev, отсечение выбросов по Тьюки), `cb-bench` (5 ядер
  `int_sum`, `fp_poly`, `mem_copy`, `sort`, `mandelbrot`), `cb-catalog` (валидатор схемы), `cb-jni` (8 JNI-функций).
* C-модуль `native/cbench`: те же 5 ядер, `cbench_bench()` на `CLOCK_MONOTONIC`, host self-test.
* Эталонные векторы `tests/refdata.*`: независимая реализация на Python, сверка Rust/C/Kotlin в CI.
* Android-приложение (Kotlin, Compose): 11 разделов — Dashboard, Технологии, Графические API, Бенчмарки,
  Сравнения, Совместимость, История, Исходный код, Среды, Настройки, О программе.
* Бенчмарк-движок: движки Rust core (JNI) и Kotlin/JVM, прогресс, отмена, сравнение Rust ↔ Kotlin.
* SQLite-история (`codebench.db`): статистика + сырые сэмплы + устройство/ABI.
* Совместимость: CPU/ISA, ОС, память, EGL/GLES (с реальной проверкой шейдеров), Vulkan (declared), рантаймы.
* GLES 3.0 демо (Mandelbrot-шейдер, pan/zoom).
* GitHub Actions: `core-build`, `native-build`, `android-build`; отчёт о падении в issue; rolling release `latest`.

### Известные ограничения
* GPU/энергозамеры и внешние runtime-паки — только в roadmap.
* Vulkan-тест фактически не выполняется (только declared-статус).
* Внешние компиляторы на устройстве не используются (и не устанавливаются).

## 0.0.1
* Пустой репозиторий и корневые файлы конфигурации.
