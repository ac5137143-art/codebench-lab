# Сборка и релизы

Все сборки выполняются **только в GitHub Actions** (GitHub-hosted runners). На смартфоне не запускаются
Gradle/Cargo/NDK/CMake, не устанавливаются тулчейны, не используются self-hosted runners.

## Workflows

| Workflow | Триггер | Что делает | Артефакты |
|---|---|---|---|
| `core-build.yml` | push/PR по ядрам, `scripts/**`, `native/**`, `tests/**` | генерация каталога и проверка SHA-256; `cargo fmt --check`, `clippy -D warnings`, `cargo test`; сборка `libcbench_core.so` (arm64-v8a, armeabi-v7a) | `catalog-json`, `jnilibs-*` |
| `native-build.yml` | push/PR по `native/**`, `tests/refdata.tsv` | C self-test на x86_64 и arm64 (qemu) против `refdata.tsv`; сборка `libcbench_c.so` (NDK) | `cbench-c-arm64-v8a` |
| `android-build.yml` | push по `app/**`, `crates/**`, `scripts/**` и др. | `gradle testDebugUnitTest` (Kotlin-ядра ↔ refdata), `assembleRelease`, проверка APK (`apksigner`, содержимое JAR), rolling release `latest` | `codebench-lab-apk`, Release `latest/codebench-lab.apk` |
| `release.yml` | тег `v*` или ручной запуск | версионный релиз (см. ниже) | Release, AAB/APK |

При падении job'ы публикуют хвост лога в issue `CI: <job> log` — это позволяет диагностировать сборку без доступа
к логам Actions API.

## Подпись APK

`android-build.yml` самобутстрапит ключ: если в репозитории нет `keystore/dev.jks.b64`, он генерирует
PKCS12-ключ (`alias codebench`, пароль `codebench-2026-public`), коммитит `.b64` в `main` через `gh api`
и использует его для подписи. Это публичный dev-ключ для rolling release; для магазинной публикации
следует заменить его на секреты репозитория (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`).

## Версионирование

`versionCode = GITHUB_RUN_NUMBER`, `versionName = 0.1.<run>`. Тег `v0.1.0` — первый стабильный снимок.

## Локальные операции (разрешены)

Редактирование файлов, генерация каталога (`python3 scripts/gen_catalog.py`), эталонных векторов
(`python3 scripts/gen_refdata.py`), `cargo fmt --check`, `cargo metadata`, работа с Git — без сборки.

## Переменные и секреты

| Имя | Назначение |
|---|---|
| `GITHUB_TOKEN` (авто) | публикация release, коммит ключа, issue-отчёты |
| `KEYSTORE_PATH`, `KEYSTORE_PASSWORD` | (опционально) путь и пароль к keystore для подписи |
| `ANDROID_NDK_HOME` (в job) | NDK 27.3.13750724 |

## Инструменты

JDK 17 (temurin), Gradle 8.14.6, AGP 8.13.2, Kotlin 2.2.21, Compose BOM 2025.09.01,
Android SDK 35 / build-tools 35.0.0, NDK 27.3.13750724, Rust stable (`aarch64-linux-android`, `armv7-linux-androideabi`).
