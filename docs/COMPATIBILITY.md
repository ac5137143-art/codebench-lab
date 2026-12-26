# Совместимость: модель и что проверяется

## Три статуса

| Статус | Значение | Как получено |
|---|---|---|
| **Заявлено** (DECLARED) | Платформа/система декларирует возможность | `PackageManager.systemAvailableFeatures` (Vulkan version, GLES extension pack), Build.SUPPORTED_ABIS |
| **Обнаружено** (DETECTED) | Прочитано в рантайме на этом устройстве | `/proc/cpuinfo`, `ActivityManager.getMemoryInfo`, `EGL14.eglInitialize`, `glGetString`, поиск исполняемых файлов в PATH |
| **Проверено** (VERIFIED) | Фактически выполнено в приложении | Компиляция и линковка GLES 3.0 шейдеров (`GfxProbe`), рендер GLES-демо; расчёт ядер Kotlin-движком |
| **Не поддерживается** (UNSUPPORTED) | Возможность отсутствует | Отрицательный результат проверки |
| **Недоступно** (UNAVAILABLE) | Не удалось определить/не применимо | Ошибка API или отсутствие инструмента |

Наличие расширения/декларации **не считается** гарантией работы функции: для GPU это проверяется реальной
компиляцией шейдеров.

## Что проверяется

* **CPU**: ABI (SUPPORTED_ABIS), число ядер для процесса, модель, набор ISA-флагов ARM64 из `/proc/cpuinfo`
  (asimd, aes, sha1, sha2, crc32, pmull, atomics, dotprod, sve, bf16, i8mm и др.).
* **ОС**: версия Android/API, устройство, low-RAM флаг, версия ядра.
* **Память**: всего RAM, доступно RAM, max heap Java.
* **GPU**: EGL версия, vendor/renderer/GLES version, число расширений, GLES 3.0 шейдеры (verified),
  Vulkan: объявленная версия из systemAvailableFeatures (только DECLARED — реального Vulkan-теста в v0.1 нет).
* **Рантаймы**: libcbench_core.so (DETECTED/UNAVAILABLE + версия), Kotlin/JVM ядра (VERIFIED),
  внешние инструменты (python3, node, go, rustc, gcc, clang, java, javac, lua, ruby, php, perl) — только
  поиск в PATH (DETECTED/UNAVAILABLE); приложение их не устанавливает и не запускает для замеров.

## Графические API: что проверяется на устройстве

| API | Статус в v0.1 |
|---|---|
| OpenGL ES 3.x | EGL + GLES 3.0 шейдеры (VERIFIED), демо Mandelbrot |
| Vulkan 1.x | только DECLARED (systemAvailableFeatures); тест-рендера нет |
| OpenGL (dektop), Direct3D, WebGPU, Metal | в каталоге (описание, версии, возможности), на Android не применимы |

## Ограничения Android Sandbox

* Приложение не может исполнять сторонние компиляторы/интерпретаторы без их установки; v0.1 их не устанавливает.
* Нет доступа к системным счётчикам GPU/энергии без root или специальных API.
* Процессы других приложений не останавливаются; на замеры может влиять фон.
* APK: `minSdk 26`, `targetSdk 34`, `compileSdk 35`, ABI `arm64-v8a` (+ `armeabi-v7a` у нативной библиотеки).

## Откуда берутся данные о технологиях

Каталог (`scripts/catalog_data/`) собран из официальной документации и стандартов. Записи, которые не удалось
независимо подтвердить, помечены `verified: false` и отображаются как «не подтверждено». Версии, помеченные
`verified: true`, — публичные стабильные выпуски по данным проектов.
