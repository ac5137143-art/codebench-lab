# Бенчмарки: ядра, методика, ограничения

## Ядра (kernel spec v1)

| id | имя | n = единица работы | операция | дайджест |
|----|-----|--------------------|----------|----------|
| 0 | `int_sum` | итерации | `x = x*1664525 + 1013904223 (u32); acc ^= rotl(x,13)` | u32 `acc` |
| 1 | `fp_poly` | итерации | `t = x*1.0000001; x = t − 0.0000001; acc += x*0.9999999` (f64) | биты f64 `acc` |
| 2 | `mem_copy` | байты | заполнение `i*31+7 mod 256`, копия, FNV-1a по u64 LE | u64 |
| 3 | `sort` | элементы | xorshift32 (seed 0x9E3779B9), heapsort (u32), FNV-1a | u64 |
| 4 | `mandelbrot` | сторона сетки n×n | f64, ≤ 60 итераций, сумма числа итераций | u64 |

Лимиты: `int_sum/fp_poly ≤ 2e9`, `mem_copy ≤ 64 MiB`, `sort ≤ 16M`, `mandelbrot ≤ 4096`; `iters, warmup ≤ 10000`.

Требования к реализации:
* целые — с переполнением по модулю 2³²/2⁶⁴ (u32/u64);
* `fp_poly` — IEEE-754 double, без FMA-контракции (C: `-ffp-contract=off`), без fast-math;
* `mem_copy`/`sort` — представление little-endian для FNV-слов; в Kotlin heapsort сравнивает значения
  как беззнаковые (`Integer.compareUnsigned`).

## Реализации и сверка

| Реализация | Где | Проверка |
|---|---|---|
| Rust (эталон) | `crates/cb-bench` | `cargo test -p cb-bench` (`digests_match_refdata_if_present`) |
| C | `native/cbench` | `host_selftest` в `native-build.yml` (x86_64 и arm64/qemu) |
| Kotlin/JVM | `app/.../engine/Kernels.kt` | `KernelSpecTest` в `android-build.yml` |
| Python (независимая) | `scripts/gen_refdata.py` | генерирует `tests/refdata.*` |

Все четыре обязаны воспроизвести 20 векторов из `tests/refdata.tsv`. Любое расхождение ломает CI.

## Измерение

* **Прогрев** `warmup` вызовов (без замера) → **iters** замеров, каждый — время одного вызова `f(kernel, n)`.
* **Таймер**: Rust `std::time::Instant`, Kotlin `System.nanoTime()`.
* **Сэмплы** хранятся сырыми (нс) в SQLite (`samples_csv`) — для повторного анализа.
* **Time vs compilation time**: время сборки/компиляции в приложении не измеряется и не смешивается с исполнением.

## Статистика (`cb-stats`)

* `min`, `max`, `mean`, `stddev` (популяционное, деление на N), `median`, `p95`, `p99`
  (линейная интерполяция между порядковыми статистиками).
* `trimmed_mean` — среднее после удаления выбросов по Тьюки: `[Q1 − 1.5·IQR, Q3 + 1.5·IQR]`;
  `outliers_removed` — сколько сэмплов исключено.
* Пустой набор или не-конечные значения → `None/null`.

## Что НЕ измеряется в v0.1 (показывается как «Недоступно»)

CPU utilization, RAM пиковое потребление (доступно только `Runtime.maxMemory`), GPU utilization/FPS,
энергопотребление, memory bandwidth, размер бинарника компилятора, compile time. Эти показатели требуют
системных счётчиков/root или внешних компиляторов и в приложении не выдумываются.

## Ограничения измерительной среды

1. Троттлинг и нагрев: на смартфоне медиана может «уплывать» со временем; длинные тесты — по явной команде.
2. Фоновые процессы не останавливаются (запрещено правилами проекта) и могут влиять на замеры.
3. Нет привязки к ядру (CPU affinity) — планировщик Android может мигрировать поток.
4. Кросс-языковое сравнение (Rust ↔ Kotlin) честно только при одинаковых `n`, `warmup`, `iters`
   и одинаковом дайджесте; оно и делается в экране «Бенчмарки» (кнопка «Сравнить»).
5. Между устройствами сравнивать можно только одинаковые (kernel, n, движок, версия), иначе сравнение не строится.

## Как добавить своё ядро

1. `crates/cb-bench/src/lib.rs`: константы `KERNEL_NAMES/DESCRIPTIONS/UNITS/DEFAULT_N/MAX_N`, функция, ветка `digest`.
2. `native/cbench/cbench.c` + `cbench.h` — та же арифметика.
3. `app/.../engine/Kernels.kt` — реализация и `digest()`.
4. `scripts/gen_refdata.py` — эталон и векторы; `python3 scripts/gen_refdata.py`.
5. `scripts/catalog_data/kernels.json` — описание для UI.
6. CI поймает любое расхождение.
