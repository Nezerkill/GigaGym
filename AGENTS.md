# GigaGym

Проект: офлайн-дневник тренировок для Android (Kotlin, Compose, Room).

## Документация для агентов

- [Agents/README.md](Agents/README.md) — краткое описание и сборка.
- [Agents/ARCHITECTURE.md](Agents/ARCHITECTURE.md) — стек, структура, модель
  данных, навигация и соглашения.
- [CHANGELOG.md](CHANGELOG.md) — история изменений.

## Инструменты

- **Android-эмулятор доступен субагентам.** Бинарник:
  `/home/nezerkill/android-sdk/emulator/emulator`, AVD: `schet`, `adb` в `PATH`.
  Запуск: `/home/nezerkill/android-sdk/emulator/emulator -avd schet`.
  Можно устанавливать APK и проверять UI, скриншоты и сценарии на устройстве.
- **Браузерный MCP** (`browser`, Playwright) подключён в `opencode.json`:
  можно открывать документацию, GitHub и веб-страницы. Figma MCP в проекте
  отключён из-за лимита запросов на бесплатном плане.

## Правила

- Не запускай несколько Gradle-сборок параллельно в одном дереве.
- Перед выводами о UI проверяй их на эмуляторе, когда это возможно.
- Не ослабляй тесты и сохраняй пользовательские изменения.
