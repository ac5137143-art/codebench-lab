# Contributing

## Правила

* Сборка и тесты — только в GitHub Actions (`.github/workflows/`). Локально на телефоне Gradle/Cargo/NDK не запускаются.
* Не оставлять фиктивных реализаций и выдуманных данных: недоступный показатель — «Недоступно», а не оценка.
* Версии и факты каталога — только из официальной документации; неподтверждённое помечать `verified=false`.
* Не останавливать посторонние процессы и не менять системные настройки устройства ради замеров.

## Добавить язык / платформу

1. Добавьте строку в `scripts/catalog_data/catalog_<группа>.tsv` (15 колонок через `§`; списки — ` ; `;
   версии — ` ~ `; поля версии — `¦`: version, year, verified, notes, removed, toolchains, compat).
2. (Опционально) пример кода — в `scripts/catalog_data/samples_<группа>.json` (`{id: [{title, lang, code}]}`).
3. `python3 scripts/gen_catalog.py` → обновите `crates/cb-catalog/catalog/catalog.sha256`.
4. `cargo test -p cb-catalog` (валидатор схемы).

## Добавить ядро бенчмарка

1. `crates/cb-bench/src/lib.rs` — константы и функция (спецификация v1).
2. `native/cbench/cbench.c` — та же арифметика, `host_selftest` сверит.
3. `app/.../engine/Kernels.kt` — реализация + `digest()`, `DEFAULT_N/MAX_N`.
4. `scripts/gen_refdata.py` → `python3 scripts/gen_refdata.py` (эталонные векторы).
5. `scripts/catalog_data/kernels.json` — описание для UI.

## Стиль

* Rust: `cargo fmt --all`, `cargo clippy --workspace --all-targets -- -D warnings`.
* Kotlin: официальный стиль Kotlin, без лишних зависимостей.
* Коммиты: `feat(scope): ...`, `fix(scope): ...`, `ci: ...`, `docs: ...`.

## Проверка перед PR

CI запускает `core-build` (fmt/clippy/test, каталог, cdylib), `native-build` (C self-test), `android-build`
(юнит-тесты Kotlin ↔ refdata, APK). Все три должны быть зелёными.
