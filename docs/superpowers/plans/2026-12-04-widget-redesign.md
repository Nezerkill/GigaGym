# Редизайн виджета «Сегодня» — план реализации

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Виджет в Material You (динамические цвета от обоев на Android 12+), визуальные акценты и кнопка «Начать/Продолжить тренировку» с прямым стартом сессии.

**Architecture:** Цвета — theme-атрибуты (`?android:attr/...`) + тема корня `WidgetTheme`: values/v31 — `Theme.DeviceDefault.DayNight` (monet), values/values-night — overlay фирменной палитры для API 26–30. Логика состояния кнопки — чистая функция `widgetButton(...)`, покрытая JVM-тестом; провайдер только применяет снапшот.

**Tech Stack:** RemoteViews, theme overlays (values-v31), AppWidgetProvider, PendingIntent, JUnit.

**Spec:** `docs/superpowers/specs/2026-12-04-widget-redesign-design.md`

## Global Constraints

- Проект НЕ git-репозиторий — шагов commit нет; верификация `./gradlew testDebugUnitTest assembleDebug lintDebug`.
- minSdk 26, targetSdk 36; новых зависимостей не добавлять.
- RemoteViews: никаких кастомных view; разделители — TextView (не `android.view.View`).
- Цвета в layout — только через `?android:attr/...` (фреймворк-атрибуты), бренд подкладывается overlay-темами.

## Review Focus

- API 26–28: `Theme.DeviceDefault.DayNight` отсутствует — тема задана по версиям (values / values-night / values-v31). Проверка сборкой + lint.
- Если `?android:attr` не резолвится в RemoteViews-инфляции (drawable/прогресс) → виджет отрисуется без акцентов; fallback — фирменные `@color` в drawable. Ручная проверка на устройстве.
- Двойной старт: `EXTRA_START_TEMPLATE_ID` перечитывается в `onCreate` — но активити не пересоздаётся при повороте (configChanges); повторная навигация безвредна (guard `activeSessionOnce()` + `launchSingleTop`). Тест — JVM на guard-функции невозможен (навигация), ручная проверка.
- Тап по кнопке перекрывает корневой тап: request code 2 не конфликтует с 0/1. Ручная проверка.
- День с завершённой тренировкой: кнопка скрыта (не предлагаем вторую сессию). Тест в Task 1.

---

### Task 1: состояние кнопки (TDD)

**Files:**
- Modify: `app/src/main/java/ru/gigagym/app/ui/widget/GigaGymWidgetProvider.kt` (enum + функция, 1-я половина файла)
- Test: `app/src/test/java/ru/gigagym/app/ui/widget/WidgetButtonTest.kt`

**Interfaces:**
- Consumes: ничего.
- Produces:
  ```kotlin
  internal enum class WidgetButton(val label: String) { START("Начать тренировку"), RESUME("Продолжить") }
  internal fun widgetButton(active: Boolean, finishedToday: Boolean, todayTemplateId: Long?): WidgetButton?
  // RESUME если active; START если !active && !finishedToday && todayTemplateId != null; иначе null
  ```

- [ ] **Step 1: failing-тесты** (`WidgetButtonTest`, 4 кейса): активная → RESUME; план без активной → START; завершённая сегодня без активной → null; день отдыха → null.
- [ ] **Step 2: запустить** `./gradlew testDebugUnitTest` — FAIL (символов нет).
- [ ] **Step 3: реализовать** enum + функцию в `GigaGymWidgetProvider.kt`.
- [ ] **Step 4: запустить** `./gradlew testDebugUnitTest` — PASS (все 61 тест).

### Task 2: темы, drawable, layouts

**Files:**
- Create: `app/src/main/res/values/widget_themes.xml`, `values-night/widget_themes.xml`, `values-v31/widget_themes.xml`
- Create: `app/src/main/res/drawable/widget_progress.xml` (layer-list: track `?android:attr/colorPrimaryDark`, fill `?android:attr/colorPrimary`, corners 4dp)
- Create: `app/src/main/res/drawable/widget_button.xml` (shape, solid `?android:attr/colorPrimary`, corners 20dp)
- Modify: `app/src/main/res/drawable/widget_background.xml` (solid → `?android:attr/colorBackground`)
- Modify: `app/src/main/res/layout/widget_today.xml`, `widget_today_large.xml`

**Interfaces:**
- Consumes: существующие `@color/widget_*` (overlay), `@drawable/ic_dumbbell`.
- Produces: id `widget_icon`, `widget_button` (+ существующие `widget_status/title/progress/bar/streak/upcoming_*`); тема `WidgetTheme`.

- [ ] **Step 1: overlay-темы.** values: `WidgetTheme` parent `@android:style/Theme.DeviceDefault` с items: `android:colorPrimary`=@color/widget_accent, `android:colorPrimaryDark`=@color/widget_track, `android:colorBackground`=@color/widget_background, `android:colorForeground`=@color/widget_divider, `android:textColorPrimary`=@color/widget_text, `android:textColorSecondary`=@color/widget_muted, `android:textColorPrimaryInverse`=@color/widget_background. values-night — тёмная палитра тех же items. values-v31: parent `@android:style/Theme.DeviceDefault.DayNight`, items не переопределять.
- [ ] **Step 2: drawables** — `widget_background.xml`: solid `?android:attr/colorBackground`, corners 24dp; `widget_progress.xml` как выше.
- [ ] **Step 3: layout `widget_today.xml`** (маленький):
  - корень: `android:theme="@style/WidgetTheme"`, padding 14dp;
  - строка-шапка (horizontal LinearLayout): ImageView `widget_icon` (`ic_dumbbell`, 16dp, `android:tint="?android:attr/colorPrimary"`) + `widget_status` (12sp, `?android:attr/textColorSecondary`);
  - `widget_title`: 16sp bold, `?android:attr/textColorPrimary`;
  - строка прогресса: `widget_progress` 22sp bold `?android:attr/colorPrimary` (текст вида «12 / 24»);
  - `widget_bar`: 8dp, `android:progressDrawable="@drawable/widget_progress"`;
  - `widget_streak`: 12sp `?android:attr/textColorSecondary`;
  - `widget_button`: TextView-капсула, height 36dp, gravity center, background — новый drawable `widget_button.xml` (shape, solid `?android:attr/colorPrimary`, corners 20dp), textColor `?android:attr/textColorPrimaryInverse`, 14sp bold; по умолчанию `visibility="gone"`.
- [ ] **Step 4: layout `widget_today_large.xml`** — как маленький + существующие разделитель и 3 строки upcoming (разделитель: background `?android:attr/colorForeground`).
- [ ] **Step 5: верификация** `./gradlew assembleDebug lintDebug` — PASS.

### Task 3: провайдер и старт из виджета

**Files:**
- Modify: `app/src/main/java/ru/gigagym/app/ui/widget/GigaGymWidgetProvider.kt` (snapshot, updateOne, PendingIntents)
- Modify: `app/src/main/java/ru/gigagym/app/MainActivity.kt`
- Modify: `app/src/main/java/ru/gigagym/app/ui/navigation/GigaGymNav.kt`

**Interfaces:**
- Consumes: `widgetButton(...)` / `WidgetButton` (Task 1), `Routes.WORKOUT`, `repository.startSession(templateId, date)`, `repository.activeSessionOnce()`.
- Produces: `MainActivity.EXTRA_START_TEMPLATE_ID`; `GigaGymNav(container, openWorkout, openStartTemplateId: Long? = null)`.

- [ ] **Step 1: снапшот.** В `WidgetSnapshot` добавить `button: WidgetButton?`, `buttonTemplateId: Long?`; в `loadSnapshot` вычислить `finishedToday = todaySession?.session?.finishedAt != null` и заполнить через `widgetButton(active != null, finishedToday, todayTemplate?.template?.id)`.
- [ ] **Step 2: `updateOne`.** Кнопка: GONE если `snapshot.button == null`; иначе VISIBLE + `setTextViewText(R.id.widget_button, snapshot.button!!.label)` + `setOnClickPendingIntent(R.id.widget_button, startTemplate(context, snapshot.buttonTemplateId))`. Серия: `setTextColor(R.id.widget_streak, colorPrimary-ресурс)` при streak > 0. Intent: `MainActivity` c `putExtra(EXTRA_START_TEMPLATE_ID, templateId ?: -1L)`, request code 2.
- [ ] **Step 3: `MainActivity`** — `openStartTemplateId = mutableStateOf<Long?>(null)`; в `onCreate`/`onNewIntent`: `intent?.getLongExtra(EXTRA_START_TEMPLATE_ID, -1L)?.takeIf { it > 0 }`; передать в `GigaGymNav`; const в companion.
- [ ] **Step 4: `GigaGymNav`** — параметр `openStartTemplateId: Long? = null`; `LaunchedEffect(openStartTemplateId)`: если `!= null` и `onboardingDone` и `> 0` — `activeSessionOnce() ?: repository.startSession(id, LocalDate.now())`, затем `navigate(Routes.WORKOUT) { launchSingleTop = true }`.
- [ ] **Step 5: верификация** `./gradlew testDebugUnitTest assembleDebug lintDebug` — PASS.

### Task 4: документация

**Files:**
- Modify: `CHANGELOG.md` ([Unreleased] / Изменено), `Agents/ARCHITECTURE.md` (раздел про виджет: WidgetTheme, Material You, кнопка, EXTRA_START_TEMPLATE_ID)

- [ ] **Step 1:** обновить оба документа.
- [ ] **Step 2:** финальная верификация `./gradlew testDebugUnitTest assembleDebug lintDebug` — PASS.
