# GigaGym — карта проекта для агентов

Кратко: офлайн-дневник тренировок для Android. Один пользователь, без аккаунта,
сервера и рекламы. Всё хранится в Room + приватной папке приложения.

## Стек и сборка

- Kotlin 2.x, Jetpack Compose, Material 3, Navigation Compose.
- Room (KSP), DataStore-подобные настройки на SharedPreferences + kotlinx.serialization.
- minSdk 26, targetSdk 36, Java 17.
- Тесты JVM: JUnit + sqlite-jdbc (миграции) + Robolectric (Room и Android-зависимости).
- Сборка: `./gradlew testDebugUnitTest assembleDebug` (если wrapper не создан —
  `gradle testDebugUnitTest assembleDebug`). Android SDK путь — `local.properties`.

## Структура

```
app/src/main/java/ru/gigagym/app/
├── MainActivity.kt          вход, тема, GigaGymNav
├── GigaGymApp.kt            Application + AppContainer (ручной DI)
├── data/
│   ├── db/                  Room: AppDatabase, Entities, Daos, Relations,
│   │                        Migrations/MigrationSql, схемы в app/schemas
│   ├── repo/                GymRepository (единая точка данных), HistoryMapper,
│   │                        GoalObservationMapper (источники → ряды критериев)
│   ├── backup/              BackupManager: JSON-бэкап/импорт и CSV
│   ├── seed/                ExerciseSeed, ExerciseSeedExtra, ExerciseSeedExtra2
│   │                        (351 упражнение), ProgramSeed (готовые программы)
│   ├── settings/            AppSettings (StateFlow<SettingsState>)
│   ├── media/               PhotoStore (фото файлами, в БД — пути),
│   │                        ExerciseMedia (встроенные public-domain фото)
│   ├── nutrition/           GeminiKeyStore (Android Keystore AES/GCM),
│   │                        GeminiNutritionClient (оценка еды по тексту/фото)
│   ├── reminder/            ExactAlarms, AlarmManager-напоминания, каналы,
│   │                        boot-receiver, WorkoutStatusNotifier, RestTimer +
│   │                        RestTimerController (будильник и уведомление-отсчёт)
│   ├── health/              HealthConnectExporter (запись тренировок/веса и
│   │                        чтение сна, шагов, пульса покоя и веса)
│   ├── update/              проверка GitHub Releases, загрузка и проверка APK,
│   │                        системный установщик, кэш в отдельных prefs
│   └── model/               Enums: MuscleGroup, Equipment, RirLevel, Progression, ThemeMode
├── domain/                  чистая логика: Schedule, Streak, Metrics (e1RM, ACWR),
│                            PlateCalculator, WeightSuggestionEngine, WarmupCalculator,
│                            PlanGenerator, PainTracking, WorkoutDomain; goals/ —
│                            GoalProgressCalculator, BodyMeasurementMapper
├── ui/
│   ├── navigation/          Routes + GigaGymNav (5 нижних вкладок, все маршруты)
│   ├── AppSupport.kt        rememberAppContainer(), appViewModelFactory()
│   ├── today/               главный экран: день, прогресс, питание, готовность,
│   │                        интерактивная карта мышц (MuscleBodyDiagram, MuscleSheet)
│   ├── workout/             запись подходов, отдых, разминка, замена, пропуск, итог
│   ├── schedule/            дни недели, суперсеты, генератор плана, состав и порядок
│   ├── library/             база, карточка, выбор, редактор упражнения
│   ├── history/             календарь, список с поиском, сессии, график упражнения
│   ├── nutrition/           дневник питания (ручной ввод + оценка Gemini по тексту/фото)
│   ├── progress/            рекорды, вес тела, объём, ACWR, серия, кардио, обхваты, «Цели»
│   ├── goals/               список, карточка и редактор целей, критерии, ручные тесты
│   ├── settings/            тема, Material You, отдых, напоминания, разгрузка,
│   │                        ключ Gemini, экспорт/импорт, Health Connect, обновления
│   ├── widget/              AppWidgetProvider «Сегодня» на RemoteViews
│   ├── health/              rationale-активность для разрешений Health Connect
│   ├── onboarding/          первый запуск: дни, стартовая программа или импорт бэкапа
│   ├── components/          общие Compose-компоненты и графики
│   ├── util/                общие диалоги (Dialogs.kt)
│   └── theme/               светлая/тёмная схемы, Material You, типографика
└── util/                    русские даты и время (Dates.kt), склонения (Plural.kt)
```

## Поток данных

`AppContainer` создаёт `AppDatabase`, `GymRepository`, `AppSettings`,
`PhotoStore`, `ReminderScheduler`, `GoalReminderScheduler`, `BackupManager`,
`HealthConnectExporter`, `RestTimer`, `WorkoutStatusNotifier`, `GeminiKeyStore`,
`UrlConnectionHttpTransport` и `UpdateManager`.
Экраны получают контейнер через `rememberAppContainer()` и создают ViewModel
через `viewModel(factory = appViewModelFactory { ... })`.

`GymRepository` отдаёт `Flow`-источники (`exercises`, `templates`, `sessions`,
`activeSession`, `bodyWeights`, `cardio`, `measurements`, `goals`,
`goalsWithCriteria`, `goalTests`) и методы записи. ViewModel комбинирует
их в `StateFlow<UiState>`, а прогресс целей собирает из тех же Flow через
`GoalObservationMapper` и `GoalProgressCalculator`. После записи вручную ничего
не перезагружается — Room эмитит обновление. Любое изменение тренировок/шаблонов/упражнений вызывает
`onDataChanged` → `WidgetUpdater.request()`, поэтому виджет обновляется без
фонового сервиса.

## Модель данных (Room, версия 8)

- `exercises` — каталог; `isCustom`, `isTimed`, `isArchived`, `distanceCapable`
  (переноска может хранить метры), фото-пути, шаг веса, диапазон повторов,
  отдых, инструкция, вес грифа.
- `workout_templates` — тренировка, её день недели (`dayOfWeek`, nullable) и
  программа (`programId`, по умолчанию `1`). `training_programs` — именованные
  программы/сплиты с флагом `isActive`.
- `template_exercises` — состав шаблона: подходы, диапазон, заметка, порядок.
- `sessions` — факт тренировки; `finishedAt = null` — активная.
- `session_exercises` — снимок плана на старте (замена «только сегодня»,
  `isSkipped` — пропуск только в этой тренировке).
- `set_logs` — подходы; `isWarmup` не входит в объём и рекорды. Обычные повторы
  лежат в `reps`, длительность — в `durationSeconds`, расстояние — в
  `distanceMeters`; единицы не смешиваются. Для старых timed-подходов миграция
  копирует `reps` в `durationSeconds`, сохраняя прежние `reps`.
- `body_weights`, `cardio_logs` — метрики. `body_measurements` — журнал обхватов
  (`SHOULDERS`/`CHEST`/`WAIST`/`HIPS`/`ARM`/`THIGH`/`CALF`, см), уникальный по
  дате и типу: повторный ввод обновляет значение. `progress_photos` — фото
  прогресса тела (`FRONT`/`SIDE`/`BACK`) с путями в `PhotoStore`.
- `goals` — цель: статус `ACTIVE`/`ACHIEVED`/`DEFERRED`, дата достижения,
  агрегация `AVERAGE`/`MINIMUM`, напоминания (`remindersEnabled`,
  `reminderIntervalDays`, `lastReviewedEpochDay`). `goal_criteria` — критерии
  упражнения/E1RM/веса/обхвата/кардио/ручного теста; `goal_tests` — ручные
  тесты критерия; `goal_status_history` — переходы статусов.
- `pain_marks` хранит отметки зон боли по упражнению и дате. Поток и
  переключение отметок доступны через `GymRepository`; доменная логика
  повторяющейся зоны находится в `PainTracking`.
- `nutrition_entries` хранит записи дневника питания по дате (`epochDay`),
  приёму пищи (`BREAKFAST`/`LUNCH`/`DINNER`/`SNACK`), граммам, калориям и БЖУ.
  `food_products` кэширует продукты по штрихкоду (`barcode`, unique) для
  офлайн-повтора и поиска Open Food Facts.
- Миграции обязательны с первой версии: `Migrations.ALL`, SQL в `MigrationSql.kt`,
  экспортированные схемы в `app/schemas`. Тест: `MigrationTest` (все переходы
  v1→v2 … v7→v8 и сквозная цепочка v1→v8).
- JSON-бэкап: схема 8, все сущности + программы, архивные шаблоны, метки боли, цели,
  критерии, ручные тесты, обхваты, дневник питания (`nutrition`), кэш продуктов
  (`foodProducts`), фото прогресса (`progressPhotos`),
  `durationSeconds`/`distanceMeters` и `distanceCapable`; фото передаются в
  base64 и восстанавливаются в приватную папку. Импорт транзакционный, проверяет
  схему и порядок FK, дедуплицирует уникальные ключи и откатывает временные фото
  при ошибке; ссылки на отсутствующие упражнения/цели отбрасываются. Автобэкап
  в SAF-папку (`AutoBackupManager` + `AutoBackupWorker`) сохраняет копии по
  расписанию с ротацией N последних файлов. Старые payload schema 4..7 читаются
  через defaults. Ключ Gemini API в бэкап не попадает.

## Ключевая логика

- `Schedule` — день недели, ближайшая тренировка, начало недели, серия.
- `Streak` — серия недель подряд с хотя бы одной завершённой тренировкой;
  пустая текущая неделя серию не обнуляет. Тесты в `domain/StreakTest`.
- `WeightSuggestionEngine` — двойная прогрессия по ТЗ, раздел 7; причины
  формулируются простым текстом. Тесты в `domain/WeightSuggestionEngineTest`.
- `Metrics` — Эпли, объём, рекорды, недельный объём, серия, темп. Объём и
  рекорды игнорируют разминочные и подходы на время.
- `PlateCalculator` — блины на сторону с учётом грифа.
- Цели: `GoalObservationMapper` (`data/repo/`) превращает подходы завершённых
  тренировок, вес тела, обхваты, кардио и ручные тесты в хронологический ряд
  критерия. `GoalProgressCalculator` (`domain/goals/`) считает `AT_LEAST`,
  `AT_MOST` и `RANGE`: база — последнее значение на/до старта, внутри диапазона
  сразу 100%, ручной тест берёт последний пост-стартовый результат, составной
  `EXERCISE` — минимум отношений одной тренировки, агрегация цели — среднее или
  минимум. Все 100% автоматически архивируют активную цель; повторный переход
  идемпотентен и пишет одну строку истории, а возобновление сохраняет прежнюю
  дату достижения. Тесты: `GoalProgressCalculatorTest`, `GoalObservationMapperTest`,
  `GoalRepositoryTest`, `GoalIntegrationTest`.
- Напоминания целей: `GoalReminderScheduler` использует `AlarmManager` и
  стабильный URI на цель; первый срок — интервал (по умолчанию 14 дней) от
  максимума старта/последнего просмотра/последней доставки, в 09:00 локального
  времени. Достигнутая, отложенная цель и цель с выключенным переключателем
  alarm не получают; уведомление открывает карточку и отмечает просмотр, а
  `BootReceiver`/импорт восстанавливают расписание. Чистые правила —
  `GoalReminderSchedule`, тест `GoalReminderScheduleTest`.
- Разгрузка: `Deload` в `domain/PlateCalculator.kt` (6 недель, 75 %, −1 подход);
  флаги и snooze хранятся в `SettingsState`.
- Пропуск упражнения: `WorkoutViewModel.setSkipped` разрешён только без
  записанных подходов; `plannedSets` и прогресс исключают пропущенные, итог
  показывает их отдельным блоком. Шаблон и история не меняются.
- Карта мышц: `MuscleBodyPaths` хранит вендоренные SVG-пути MuscleMap (MIT),
  `MuscleBodyDiagram` рисует фигуру спереди/сзади, подсвечивает группу и
  определяет тап по цветовой маске; чипы групп — доступная альтернатива.
  Тап открывает `MuscleSheet` с упражнениями группы.
  `TodayViewModel.addExerciseToProgram` вызывает
  `GymRepository.addExerciseToProgram`, который переиспользует шаблон дня или
  создаёт «Тренировка N» и добавляет упражнение без дубликатов.
  Лицензия путей: `app/src/main/assets/licenses/MuscleMap-LICENSE.txt`.
- Отдых: `RestTimer` (в `data/reminder/`) — единый источник состояния отдыха
  (`StateFlow`), живёт в `AppContainer`, тик в application-scope. Ставит
  AlarmManager-сигнал конца отдыха и ongoing-уведомление с хронометром
  обратного отсчёта (тихий канал `rest_timer_countdown`); финишное уведомление
  (канал `rest_timer`) заменяет отсчёт по тому же id. `WorkoutViewModel`
  подписан на `RestTimer.state/finished`, собственных корутин отдыха нет —
  «Пропустить» из уведомления и с экрана синхронны. Оставшееся время считается
  от дедлайна по монотонным часам (`SystemClock.elapsedRealtime`, в тестах часы
  инжектируются), а не вычитанием за тик: после заморозки процесса тик
  пересчитывает значение, а `MainActivity.onResume` вызывает `RestTimer.refresh()`,
  поэтому экран не показывает устаревший отсчёт.
- Виджет: `GigaGymWidgetProvider` строит снимок из репозитория, выбирает
  `widget_today` (2×2) или `widget_today_large` по `minHeight/minWidth`, тап
  открывает `MainActivity` (при активной тренировке — сразу `WORKOUT`).
  Цвета — theme-атрибуты `?android:attr/...` с темой корня `WidgetTheme`:
  на Android 12+ динамическая палитра Material You (`values-v31`), на API
  26–30 — фирменная зелёная (`values`/`values-night`). Кнопка «Начать/
  Продолжить» (id `widget_button`) стартует сессию через
  `EXTRA_START_TEMPLATE_ID` → `GigaGymNav(openStartTemplateId)`, состояние —
  `widgetButton(...)` (покрыто тестом). «Продолжить» идёт через
  `EXTRA_OPEN_WORKOUT` и не зависит от шаблона; extra стартового шаблона
  поглощается после обработки. Серия перекрашивается фирменным
  `@color/widget_accent` (RemoteViews не резолвит `?attr` из кода) — на
  Android 12+ рядом с динамической палитрой она остаётся бренд-зелёной.
  В RemoteViews нельзя использовать
  `android.view.View` — разделители делать `TextView`.
- Обновления: `UpdateManager` (`data/update/`) — машина состояний
  `Idle → Checking → UpToDate/Available → Downloading → ReadyToInstall` с
  `Error(message, retry)`. Ручная проверка из настроек обходит троттлинг, тихая
  (`checkInBackground`) выполняется при запуске не чаще раза в 24 часа, при
  ошибке молчит и не показывает уведомлений. `GitHubReleaseSource` читает
  `/releases/latest` (HTTPS, только хосты GitHub), `ReleaseInfo` содержит тег,
  `versionName` без `v`, страницу, URL/имя/размер APK и digest. Кэш последнего
  релиза и время проверки лежат в отдельных prefs `gigagym_update`; JSON-бэкап
  не меняется. `HttpApkDownloader` пишет `.part` с лимитом 200 МиБ, ручными
  редиректами и повторной проверкой HTTPS/хостов; `AndroidApkVerifier`
  проверяет package name, строго больший `versionCode`, SHA-256 (если GitHub его
  вернул) и совпадение набора подписей; при ошибке файл удаляется. Установка —
  только через системный установщик (`REQUEST_INSTALL_PACKAGES`,
  `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES`, FileProvider
  `${applicationId}.fileprovider`). Сеть ограничена `INTERNET`; телеметрии нет.
- Health Connect: `HealthConnectExporter` пишет завершённые тренировки
  (`EXERCISE_TYPE_STRENGTH_TRAINING`) и замеры веса, с
  `Metadata.activelyRecorded(Device.TYPE_PHONE, clientRecordId)` для
  идемпотентности. По явному действию пользователя умеет читать сон, шаги,
  пульс покоя и вес и импортировать их в приложение; автоматически (при наличии
  разрешений) на «Сегодня» подтягивается вес. Разрешения записи и чтения
  объявлены в manifest вместе с rationale-активностью.

## Навигация

`Routes`: onboarding, today (вкладка), workout, summary/{sessionId}, history
(вкладка, `?exerciseId=`), nutrition (вкладка), progress (вкладка), goals,
goal/{goalId}, goalEdit/{goalId} (0 — новая), settings (вкладка), schedule,
library, exercise/{id}, exerciseEdit/{id} (0 — новое).

Нижние вкладки видны только на today/history (без фильтра упражнения)/nutrition/progress/settings.
Экраны возвращают результат через колбэки, навигацию знает только `GigaGymNav`.
Клик по вкладке: `navigate(target) { popUpTo(Routes.TODAY); launchSingleTop }`
без `saveState/restoreState` — с ними стартовая вкладка маппилась на
выталкиваемый нетабовый стек (summary/exercise) и `restoreState`
возвращал пользователя на него вместо вкладки.
`MainActivity` принимает `EXTRA_OPEN_WORKOUT` от виджета и через
`GigaGymNav(openWorkout = true)` сразу открывает активную тренировку;
`EXTRA_OPEN_GOAL_ID` из напоминания открывает карточку цели.

## Соглашения UI

- Русский интерфейс. Единицы: кг для веса, секунды для времени, км/м для
  расстояния, см для обхватов; повторы, секунды и метры — отдельные величины.
- Только `MaterialTheme.colorScheme` (светлая/тёмная темы), крупные кнопки
  (56 dp), минимум мелких нажатий на подход.
- Общие компоненты: `ScreenTopBar`, `AppCard`, `BigButton`, `QuietButton`,
  `SectionTitle`, `StatTile`, `EmptyState`, `ExercisePhoto`, `LineChart`,
  `BarChart`, диалоги в `ui/util/Dialogs.kt`.
- Иконки — только `material-icons-core` (в зависимостях нет extended).

## Производительность

- Секундные тики тренировки живут в отдельных `StateFlow` (`WorkoutViewModel.elapsedSec`,
  `RestTimer.state`) — экран подписан на них точечно, общий `WorkoutUiState`
  не пересоздаёт списки каждую секунду.
- Фото (`ui/components/Common.kt`) декодируются с `inSampleSize` и кэшируются
  в `LruCache` (24 МБ); крупные файлы передаются с downsample до 192 px.
  Поддерживаются пути `asset:exercises/...`.
- Встроенные фото каталога — `data/media/ExerciseMedia.kt` + 307 WebP в
  `assets/exercises` (Free Exercise DB, Unlicense/public domain). Своё фото
  упражнения важнее встроенного; в базу и бэкап асесты не попадают.
- Переходы `NavHost` — fade 150/100 мс; тяжёлые расчёты (`WorkoutSummary`,
  фото-операции) уходят в `Dispatchers.Default`/`IO`.
- Release собирается с R8 (`isMinifyEnabled`/`isShrinkResources`) и подписан
  локальным debug-keystore (`signingConfigs.localRelease`) — только для
  локальной установки, не для публикации.

## Проверки

```bash
./gradlew --no-daemon --no-parallel -Pksp.incremental=false \
  testDebugUnitTest assembleDebug lintDebug :app:assembleRelease
```

Покрыто тестами: подсказка веса, день недели/смена недели, серия недель,
миграции Room (все переходы v1→v7 и сквозная v1→v7), калькулятор блинов,
разминка, генератор плана, метрики/ACWR, JSON-бэкап schema 7, 6, 5 и 4, сброс
всех данных с повторным сидом, пропуск упражнения, питание и Gemini-клиент,
прогресс/условия/агрегация целей, маппинг источников, правила напоминаний,
таймер отдыха и интеграция Room+repository (реактивный прогресс, автоархивация,
возобновление, ручные тесты, обхваты и кардио), обновления (парсинг версий и
релиза, GitHub-источник, кэш, машина состояний и троттлинг, загрузка/отмена,
digest и установщик). Новую доменную логику добавлять с тестами. `lintDebug`
должен проходить без ошибок.
