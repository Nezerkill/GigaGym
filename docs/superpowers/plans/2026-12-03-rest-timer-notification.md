# Уведомление таймера отдыха с обратным отсчётом — план реализации

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Отдых виден как ongoing-уведомление с системным хронометром-обратным отсчётом (работает при выключенном экране), с кнопкой «Пропустить»; сигнал в конце отдыха — существующий AlarmManager.

**Architecture:** Владение состоянием отдыха переносится из корутин `WorkoutViewModel` в новый `RestTimer` (живёт в `AppContainer`, scope приложения). Побочные эффекты (AlarmManager, уведомления) изолированы за интерфейсом `RestTimerHost` для JVM-тестов. Уведомление-отсчёт и финишное делят один id — финишное заменяет отсчёт.

**Tech Stack:** Kotlin, Coroutines (`StateFlow`/`SharedFlow`), NotificationCompat + `setChronometerCountDown`, AlarmManager, JUnit + kotlinx-coroutines-test.

**Spec:** `docs/superpowers/specs/2026-12-03-rest-timer-notification-design.md`

## Global Constraints

- Это НЕ git-репозиторий — шагов commit нет; вместо них шаги верификации `./gradlew testDebugUnitTest`.
- Русский интерфейс; только `MaterialTheme.colorScheme`; minSdk 26, targetSdk 36.
- Иконки — только `material-icons-core`; новые runtime-зависимости не добавлять. Для тестов Task 1 добавить `testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")` (версия совпадает с runtime 1.10.2).
- Никаких foreground service, full-screen intent, новых permissions в манифесте (`POST_NOTIFICATIONS` уже есть).

## Review Focus

- `POST_NOTIFICATIONS` не выдано → ничего не падает, уведомления просто нет (`NotificationChannels.canPost` guard). Тест: JVM-тесты не покрывают — проверка ручная; guard уже в коде, сохранить его в новых путях постинга.
- Процесс убит во время отдыха → при будильнике `RestTimerReceiver` всё равно постит «Отдых закончился» (extras в intent), `restTimer.onAlarmFired()` на свежем процессе — безопасный no-op. Тест в Task 3 (вызов `onAlarmFired` без активного отдыха не эмитит finished).
- «+30 с» несколько раз подряд → будильник перепостановляется, уведомление перепостовляется с новым `setWhen`. Тест в Task 1.
- Пропуск из уведомления при свёрнутом приложении → при возврате `RestBar` скрыт (единый `StateFlow`). Тест в Task 1.
- OEM-оболочки: хронометр может не тикать на локскрине — сигнал в конце приходит независимо (AlarmManager). Ручная проверка.

---

### Task 1: `RestTimer` — состояние и тик (TDD)

**Files:**
- Create: `app/src/main/java/ru/gigagym/app/data/reminder/RestTimer.kt`
- Test: `app/src/test/java/ru/gigagym/app/data/reminder/RestTimerTest.kt`

**Interfaces:**
- Consumes: ничего.
- Produces:
  ```kotlin
  data class RestTimerState(remaining: Int = 0, total: Int = 0, exerciseName: String? = null) {
      val isResting: Boolean get() = remaining > 0
  }
  interface RestTimerHost {
      fun scheduleAlarm(seconds: Int, exerciseName: String)
      fun cancelAlarm()
      fun showCountdown(remaining: Int, total: Int, exerciseName: String?)
      fun hideCountdown()
  }
  class RestTimer(scope: CoroutineScope, host: RestTimerHost) {
      val state: StateFlow<RestTimerState>
      val finished: SharedFlow<Unit>   // один раз на переход отдых→конец
      fun start(seconds: Int, exerciseName: String)
      fun skip()
      fun add(seconds: Int)
      fun onAlarmFired()               // вызывается из RestTimerReceiver
  }
  ```

- [ ] **Step 1: написать failing-тесты** (`RestTimerTest.kt`, `TestScope` + `runTest`, fake `RestTimerHost` со списками вызовов):
  - `start(90, "Жим")` → `state.value == RestTimerState(90, 90, "Жим")`; host: `showCountdown(90, 90, "Жим")`, `scheduleAlarm(90, "Жим")`.
  - тик: `advanceTimeBy(90_000)` → состояние не активное, `finished` эмитился ровно один раз.
  - `skip()` → состояние пустое, host: `cancelAlarm()`, `hideCountdown()`; после skip тик не доэмитил finished.
  - `start(60)`; `advanceTimeBy(10_000)`; `add(30)` → `remaining == 80`, `total == 90`; host: `scheduleAlarm(80, ...)`, повторный `showCountdown`.
  - `onAlarmFired()` без активного отдыха → finished НЕ эмитится.
- [ ] **Step 2: запустить** `./gradlew testDebugUnitTest` — ожидается FAIL (класс не существует).
- [ ] **Step 3: реализовать** `RestTimer.kt`: тик — `scope.launch { while(true) { delay(1_000); ... } }`, при `remaining - 1 <= 0` → `finalize()`; `finalize()` сбрасывает state и эмитит finished только если был переход (guard от двойного срабатывания тик+будильник); `start()` перезапускает тик и вызывает `showCountdown` + `scheduleAlarm`; `add()` — `remaining + seconds`, `total = max(total, new)`, `scheduleAlarm(remaining)`, `showCountdown`; `skip()` — сброс + `cancelAlarm` + `hideCountdown`; `onAlarmFired()` → `finalize()` без hide.
- [ ] **Step 4: запустить** `./gradlew testDebugUnitTest` — PASS (все, включая старые).

### Task 2: уведомление-отсчёт и «Пропустить» из уведомления

**Files:**
- Modify: `app/src/main/java/ru/gigagym/app/data/reminder/Reminders.kt` (канал, `RestTimerController`, `RestTimerReceiver`)
- Modify: `app/src/main/AndroidManifest.xml:63-69` (action `REST_SKIP` у `RestTimerReceiver`)

**Interfaces:**
- Consumes: `RestTimerHost` (Task 1), `NotificationChannels.canPost`, `openAppIntent`, `NOTIFICATION_REST = 2002`.
- Produces: `class RestTimerController(context, scheduler: ReminderScheduler) : RestTimerHost`; const `NotificationChannels.REST_COUNTDOWN = "rest_timer_countdown"`; `ReminderScheduler.ACTION_REST_SKIP = "ru.gigagym.app.REST_SKIP"`.

- [ ] **Step 1: канал** `REST_COUNTDOWN` («Отдых — таймер», `IMPORTANCE_LOW`, без вибрации) в `NotificationChannels.ensure` + const. Тихий, чтобы перепостановка не озвучивалась.
- [ ] **Step 2: `RestTimerController`** (в `Reminders.kt`): `showCountdown` — если `canPost`, постит в канал `REST_COUNTDOWN` уведомление id `NOTIFICATION_REST`: `setOngoing(true)`, `setOnlyAlertOnce(true)`, `visibility = PUBLIC`, `category = CATEGORY_STOPWATCH` (строка, guard не нужен), `setUsesChronometer(true)`, `setChronometerCountDown(true)`, `setWhen(now + remaining*1000)`, заголовок «Отдых», текст — имя упражнения или «Следующий подход», `setContentIntent(openAppIntent)`, action-кнопка «Пропустить» → broadcast `ACTION_REST_SKIP` на `RestTimerReceiver`; `hideCountdown` — `NotificationManagerCompat.cancel(NOTIFICATION_REST)`; `scheduleAlarm`/`cancelAlarm` → делегируют `scheduler.scheduleRest/cancelRest`.
- [ ] **Step 3: `RestTimerReceiver`**: обрабатывает `ACTION_REST_SKIP` → `restTimer(skip)` через `GigaGymApp.container` (см. Task 3 wiring: receiver получает `RestTimer` из `container`); `ACTION_REST` — как сейчас постит финишное уведомление (id 2002, заменяет отсчёт) и затем `container.restTimer.onAlarmFired()`.
- [ ] **Step 4: манифест** — добавить `<action android:name="ru.gigagym.app.REST_SKIP" />` в intent-filter `RestTimerReceiver`.
- [ ] **Step 5: верификация** `./gradlew testDebugUnitTest assembleDebug` — PASS.

### Task 3: wiring — `AppContainer` и `WorkoutViewModel`

**Files:**
- Modify: `app/src/main/java/ru/gigagym/app/GigaGymApp.kt:32-36` (создание `restTimer`)
- Modify: `app/src/main/java/ru/gigagym/app/ui/workout/WorkoutViewModel.kt:97-146,150-176,197-232,270-277,290-355`
- Modify: `app/src/main/java/ru/gigagym/app/ui/navigation/GigaGymNav.kt:175-178` (аргумент конструктора VM)

**Interfaces:**
- Consumes: `RestTimer` (Task 1), `RestTimerController` (Task 2).
- Produces: `AppContainer.restTimer: RestTimer`; `WorkoutViewModel(repository, settings, restTimer: RestTimer)`.

- [ ] **Step 1: `AppContainer`** — перенести объявление `scope` выше зависимостей и добавить `val restTimer = RestTimer(scope, RestTimerController(context, reminders))` (после `reminders` и `scope`).
- [ ] **Step 2: `WorkoutViewModel`** — параметр `reminders: ReminderScheduler` заменить на `restTimer: RestTimer`; удалить `rest`, `restJob`, `startRest/skipRest/addRest`-логику; `logSet` → `restTimer.start(item.restSeconds, item.exercise.name)`; `skipRest()`/`addRest()` → делегирование в `restTimer` (сохранить публичные имена — их вызывает `WorkoutScreen.kt:149-150`); в `init` — `viewModelScope.launch { restTimer.finished.collect { _events.tryEmit(WorkoutEvent.RestFinished) } }`; в `build()` принимать `RestTimerState`; `finish()` вызывает `restTimer.skip()`.
- [ ] **Step 3: `GigaGymNav`** — фабрика VM: `WorkoutViewModel(container.repository, container.settings, container.restTimer)`.
- [ ] **Step 4: верификация** `./gradlew testDebugUnitTest assembleDebug lintDebug` — PASS; вручную: экран тренировки, тик RestBar, «Пропустить», «+30 с» работают как раньше.

### Task 4: запрос `POST_NOTIFICATIONS` при старте тренировки

**Files:**
- Modify: `app/src/main/java/ru/gigagym/app/ui/today/TodayScreen.kt` (3 места вызова `viewModel.startWorkout`: строки ~202, ~224-225, ~248)

**Interfaces:**
- Consumes: `ActivityResultContracts.RequestPermission`, `ContextCompat.checkSelfPermission`.
- Produces: локальная функция-обёртка `startWorkoutWithPermission(templateId: Long?)` в `TodayScreen`.

- [ ] **Step 1:** в `TodayScreen` добавить `val context = LocalContext.current` (если нет), `rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }` и обёртку: если SDK ≥ 33 и permission не выдан — `launch(POST_NOTIFICATIONS)`; затем `viewModel.startWorkout(templateId, onStartWorkout)`. Заменить все три вызова.
- [ ] **Step 2: верификация** `./gradlew testDebugUnitTest assembleDebug lintDebug` — PASS.

### Task 5: документация и финальная проверка

**Files:**
- Modify: `CHANGELOG.md` (раздел «Добавлено» в [Unreleased])
- Modify: `Agents/ARCHITECTURE.md` (разделы «Структура»/«Ключевая логика» — RestTimer как владелец состояния отдыха)

- [ ] **Step 1:** CHANGELOG: пункт про уведомление-отсчёт, «Пропустить», запрос разрешений, перенос таймера в `RestTimer` (работает при погашенном экране).
- [ ] **Step 2:** ARCHITECTURE: `data/reminder/` — `RestTimer` + `RestTimerHost`; VM подписан, тик живёт в application-scope.
- [ ] **Step 3:** финальная верификация `./gradlew testDebugUnitTest assembleDebug lintDebug` — PASS.
