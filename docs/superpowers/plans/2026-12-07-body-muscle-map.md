# Карта мышц на «Сегодня» — план реализации

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** На экране «Сегодня» показать интерактивную фигуру человека, по тапу на группу мышц открывать упражнения и добавлять их в тренировку выбранного дня.

**Architecture:** Карточка с Compose Canvas-фигурой и переключателем «спереди/сзади»; зоны — овалы/прямоугольники с прозрачными clickable-оверлеями и `contentDescription`. Нижний лист показывает упражнения группы; добавление идёт через новый метод `GymRepository.addExerciseToProgram`, который переиспользует или создаёт шаблон дня.

**Tech Stack:** Kotlin, Jetpack Compose (Canvas, ModalBottomSheet), Room, Robolectric, JUnit.

**Spec:** `docs/superpowers/specs/2026-12-07-body-muscle-map-design.md`

## Global Constraints

- Не менять `MuscleGroup`, схему Room, JSON-бэкап и версию БД.
- Не добавлять зависимости и растровые/векторные ассеты.
- Все 7 групп `MuscleGroup` должны быть достижимы с фигуры.
- Тач-цель не меньше 44 dp; у каждой зоны есть `contentDescription`.
- Новые строки интерфейса — на русском, стиль существующих экранов.
- После записи данных Room сам обновляет UI; ручных перезагрузок нет.

## Review Focus

- Упражнение уже есть в шаблоне дня: повторного добавления быть не должно, пользователь видит сообщение.
- На выбранном дне нет тренировки: создаётся ровно одна с уникальным именем «Тренировка N».
- Смена «спереди/сзади» не теряет выбранную группу и открытый лист.
- Тёмная тема: контур и заливки читаемы, выделенная группа контрастна.
- Быстрые повторные тапы по «Добавить» не создают дубликаты и не ломают список.

---

### Task 1: Добавление упражнения в программу на уровне репозитория

**Files:**
- Modify: `app/src/main/java/ru/gigagym/app/data/repo/GymRepository.kt` (рядом с `addExerciseToTemplate`, ~строка 356)
- Test: `app/src/test/java/ru/gigagym/app/data/repo/AddToProgramTest.kt`

**Interfaces:**
- Consumes: `templateDao.templatesOnce()`, `saveTemplate`, `addExerciseToTemplate`, `exerciseById`.
- Produces:
  ```kotlin
  data class ProgramAddResult(
      val templateId: Long,
      val templateName: String,
      val dayOfWeek: Int,
      val createdTemplate: Boolean,
      val alreadyPresent: Boolean,
  )
  suspend fun addExerciseToProgram(exerciseId: Long, dayOfWeek: Int): ProgramAddResult?
  ```
  Возвращает `null`, если упражнение не найдено; `dayOfWeek` приводится в 1..7.

- [ ] **Step 1: Написать падающий тест**

`AddToProgramTest` — Robolectric, in-memory Room, как в `GoalRepositoryTest`:
```kotlin
@Test fun createsTemplateForEmptyDayWithUniqueName()
// пустая БД, addExerciseToProgram(exerciseId, 3)
// createdTemplate == true, name == "Тренировка 1", dayOfWeek == 3
// в repo.templates.first() ровно один шаблон, в нём одно упражнение

@Test fun reusesTemplateForDayAndDoesNotDuplicateExercise()
// заранее saveTemplate(WorkoutTemplateEntity(name = "Ноги", dayOfWeek = 3))
// первый вызов alreadyPresent == false, второй — true
// items(templateId).size == 1

@Test fun createsNextNumberedTemplateWhenNamesTaken()
// шаблоны "Тренировка 1", "Тренировка 2" без дня
// addExerciseToProgram(exerciseId, 5) -> name == "Тренировка 3"
// шаблон дня 5 ровно один

@Test fun returnsNullForUnknownExercise()
```

- [ ] **Step 2: Запустить тест и убедиться, что он падает**

Run: `./gradlew testDebugUnitTest --tests 'ru.gigagym.app.data.repo.AddToProgramTest'`
Expected: FAIL — `addExerciseToProgram` не существует.

- [ ] **Step 3: Реализовать метод**

В `GymRepository`:
```kotlin
data class ProgramAddResult(
    val templateId: Long,
    val templateName: String,
    val dayOfWeek: Int,
    val createdTemplate: Boolean,
    val alreadyPresent: Boolean,
)

suspend fun addExerciseToProgram(exerciseId: Long, dayOfWeek: Int): ProgramAddResult? {
    val day = dayOfWeek.coerceIn(1, 7)
    val exercise = exerciseDao.byId(exerciseId) ?: return null
    val templates = templateDao.templatesOnce()
    val existing = templates.firstOrNull { it.dayOfWeek == day }
    val templateId: Long
    val templateName: String
    val created: Boolean
    if (existing != null) {
        templateId = existing.id
        templateName = existing.name
        created = false
    } else {
        val used = templates.mapTo(mutableSetOf()) { it.name }
        var number = templates.size + 1
        while ("Тренировка $number" in used) number++
        templateName = "Тренировка $number"
        templateId = saveTemplate(
            WorkoutTemplateEntity(name = templateName, dayOfWeek = day, sortOrder = (templates.maxOfOrNull { it.sortOrder } ?: -1) + 1),
        )
        created = true
    }
    val already = templateDao.items(templateId).any { it.exerciseId == exerciseId }
    if (!already) {
        addExerciseToTemplate(
            templateId = templateId,
            exerciseId = exerciseId,
            sets = 3,
            repMin = exercise.repMin,
            repMax = exercise.repMax,
        )
    }
    return ProgramAddResult(templateId, templateName, day, created, already)
}
```

- [ ] **Step 4: Запустить тест и убедиться, что он проходит**

Run: `./gradlew testDebugUnitTest --tests 'ru.gigagym.app.data.repo.AddToProgramTest'`
Expected: PASS, 4 теста.

- [ ] **Step 5: Коммит**

```bash
git add app/src/main/java/ru/gigagym/app/data/repo/GymRepository.kt app/src/test/java/ru/gigagym/app/data/repo/AddToProgramTest.kt
git commit -m "feat: add exercise to day program from repository"
```

---

### Task 2: Состояние каталога и добавление в `TodayViewModel`

**Files:**
- Modify: `app/src/main/java/ru/gigagym/app/ui/today/TodayViewModel.kt`

**Interfaces:**
- Consumes: `GymRepository.addExerciseToProgram` и `ProgramAddResult` из Task 1.
- Produces:
  - `TodayUiState.catalog: List<ExerciseEntity>` — неархивные упражнения каталога.
  - `fun TodayViewModel.addExerciseToProgram(exerciseId: Long, dayOfWeek: Int, onDone: (ProgramAddResult) -> Unit)`
  - `fun TodayViewModel.exercisesFor(group: MuscleGroup): List<ExerciseEntity>` не нужен: фильтрация в UI по `state.catalog`.

- [ ] **Step 1: Расширить состояние**

В `TodayUiState` добавить `val catalog: List<ExerciseEntity> = emptyList()`. В `build(...)` заполнить:
```kotlin
catalog = base.exercises.filter { !it.isArchived }.sortedBy { it.name },
```
(в `Base` уже есть `exercises`).

- [ ] **Step 2: Добавить метод**

```kotlin
fun addExerciseToProgram(
    exerciseId: Long,
    dayOfWeek: Int,
    onDone: (ProgramAddResult) -> Unit,
) {
    viewModelScope.launch {
        repository.addExerciseToProgram(exerciseId, dayOfWeek)?.let(onDone)
    }
}
```
Импортировать `ProgramAddResult`.

- [ ] **Step 3: Собрать модуль**

Run: `./gradlew compileDebugKotlin`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 4: Коммит**

```bash
git add app/src/main/java/ru/gigagym/app/ui/today/TodayViewModel.kt
git commit -m "feat: expose catalog and program add in today view model"
```

---

### Task 3: Компоненты фигуры и листа упражнений

**Files:**
- Create: `app/src/main/java/ru/gigagym/app/ui/today/MuscleBodyDiagram.kt`
- Create: `app/src/main/java/ru/gigagym/app/ui/today/MuscleSheet.kt`

**Interfaces:**
- Produces:
  ```kotlin
  enum class BodySide { FRONT, BACK }
  @Composable fun MuscleBodyDiagram(
      selected: MuscleGroup?,
      side: BodySide,
      onSelect: (MuscleGroup) -> Unit,
      modifier: Modifier = Modifier,
  )
  @Composable fun MuscleSheet(
      group: MuscleGroup,
      exercises: List<ExerciseEntity>,
      plans: List<PlanDay>,
      defaultDay: Int,
      onDismiss: () -> Unit,
      onAdd: (ExerciseEntity, Int) -> Unit,
  )
  ```
- `MuscleBodyDiagram`: `BoxWithConstraints`, Canvas рисует силуэт и зоны, поверх — прозрачные `Box` с `clickable`/`semantics`; фиксированные пропорции зон (см. ниже).
- `MuscleSheet`: `ModalBottomSheet`, `LazyColumn` упражнений; у строки кнопка-иконка `Add`; тап открывает `AlertDialog` с 7 чипами дней; подтверждение вызывает `onAdd(exercise, day)`.

- [ ] **Step 1: Описать зоны фигуры**

Проценты от размера фигуры (x/y/w/h), обе стороны:

Спереди:
- `SHOULDERS`: (0.30, 0.18, 0.12, 0.10), (0.58, 0.18, 0.12, 0.10)
- `CHEST`: (0.37, 0.23, 0.26, 0.13)
- `ARMS`: (0.24, 0.28, 0.12, 0.16), (0.64, 0.28, 0.12, 0.16)
- `CORE`: (0.39, 0.37, 0.22, 0.15)
- `LEGS`: (0.37, 0.53, 0.12, 0.20), (0.51, 0.53, 0.12, 0.20)
- `CALVES`: (0.39, 0.74, 0.10, 0.13), (0.51, 0.74, 0.10, 0.13)

Сзади:
- `SHOULDERS`: те же
- `BACK`: (0.37, 0.23, 0.26, 0.17)
- `ARMS`: те же
- `LEGS`: ягодицы (0.40, 0.42, 0.20, 0.08) + бёдра (0.37, 0.52, 0.26, 0.16)
- `CALVES`: те же

Силуэт рисуется под зонами: голова-круг (0.5, 0.09, r 0.055), шея, торс, руки, ноги, стопы. Заливка зоны: `primary` при `selected == group`, иначе `surfaceContainerHighest`; контур `outlineVariant`, выбранная — `primary`.

- [ ] **Step 2: Реализовать `MuscleBodyDiagram`**

`Canvas` в `aspectRatio(0.55f)` (высота ≈ 1.8 ширины). Рисовать зоны как `drawOval`/`drawRoundRect` по тем же fractional rect. Поверх — `Canvas`-подобный `Box` с дочерними `Box` по тем же координатам (`offset` + `size`), `Modifier.clickable(role = Role.Button)` и `semantics { contentDescription = ... }`. Описания: «Грудь», «Спина», «Плечи», «Руки», «Кор», «Ноги и ягодицы», «Икры».

- [ ] **Step 3: Реализовать `MuscleSheet`**

Заголовок — `group.label`, подзаголовок «Упражнения на группу». Строки: имя, оборудование, диапазон повторов, иконка `Icons.Filled.Add` с `contentDescription = "Добавить в программу"`. Пустой список — текст «В каталоге пока нет упражнений этой группы». Диалог дня: заголовок «Куда добавить?», `FlowRow`/две строки чипов с `Schedule.dayShortName(day)` и названием плана дня (`plan.name`), выбранный по умолчанию `defaultDay`, кнопки «Добавить» / «Отмена».

- [ ] **Step 4: Собрать модуль**

Run: `./gradlew compileDebugKotlin`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Коммит**

```bash
git add app/src/main/java/ru/gigagym/app/ui/today/MuscleBodyDiagram.kt app/src/main/java/ru/gigagym/app/ui/today/MuscleSheet.kt
git commit -m "feat: add interactive muscle body diagram and exercise sheet"
```

---

### Task 4: Интеграция в «Сегодня»

**Files:**
- Modify: `app/src/main/java/ru/gigagym/app/ui/today/TodayScreen.kt`

**Interfaces:**
- Consumes: `MuscleBodyDiagram`, `MuscleSheet`, `BodySide`, `TodayUiState.catalog`, `TodayViewModel.addExerciseToProgram`.

- [ ] **Step 1: Добавить состояние и snackbar**

В `TodayScreen`: `SnackbarHostState`, `rememberCoroutineScope`, `var bodySide`, `var selectedGroup`, `var lastAdded`. Добавить `snackbarHost = { SnackbarHost(hostState) }` в `Scaffold`.

- [ ] **Step 2: Вставить карточку после `DaySwitcher`**

`item { AppCard { ... } }`:
- заголовок «Мышцы» и подпись «Нажми на группу, чтобы увидеть упражнения»;
- `SingleChoiceSegmentedButtonRow` или две `FilterChip` «Спереди» / «Сзади»;
- `MuscleBodyDiagram(selectedGroup, bodySide, onSelect = { selectedGroup = it }, Modifier.fillMaxWidth())`.

- [ ] **Step 3: Показать лист и обработать добавление**

```kotlin
selectedGroup?.let { group ->
    MuscleSheet(
        group = group,
        exercises = state.catalog.filter { it.muscleGroup == group },
        plans = state.plans,
        defaultDay = state.selectedDay,
        onDismiss = { selectedGroup = null },
        onAdd = { exercise, day ->
            viewModel.addExerciseToProgram(exercise.id, day) { result ->
                lastAdded = result
            }
        },
    )
}
LaunchedEffect(lastAdded) {
    lastAdded?.let {
        hostState.showSnackbar(
            if (it.alreadyPresent) "Уже есть в «${it.templateName}»"
            else "Добавлено в «${it.templateName}»",
        )
        lastAdded = null
    }
}
```

- [ ] **Step 4: Собрать и прогнать тесты**

Run: `./gradlew testDebugUnitTest assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Коммит**

```bash
git add app/src/main/java/ru/gigagym/app/ui/today/TodayScreen.kt
git commit -m "feat: show muscle map on today screen"
```

---

### Task 5: Документация и релиз 1.2.0

**Files:**
- Modify: `CHANGELOG.md`
- Modify: `Agents/ARCHITECTURE.md` (раздел про `ui/today`)
- Modify: `app/build.gradle.kts` (`versionCode = 3`, `versionName = "1.2.0"`)

- [ ] **Step 1: Обновить CHANGELOG и карту проекта**

В `## [Unreleased]` → `### Добавлено`: карточка «Мышцы» на «Сегодня», фигура
спереди/сзади, все группы, лист упражнений, добавление в день с созданием
тренировки. В `Agents/ARCHITECTURE.md` дополнить строку `ui/today/`:
`интерактивная карта мышц (MuscleBodyDiagram, MuscleSheet)`.

- [ ] **Step 2: Поднять версию до 1.2.0**

`app/build.gradle.kts`: `versionCode = 3`, `versionName = "1.2.0"`; в CHANGELOG
заменить `[Unreleased]` на `[1.2.0]` с датой `2026-12-07`.

- [ ] **Step 3: Полная проверка**

Run:
```bash
./gradlew --no-daemon --no-parallel -Pksp.incremental=false testDebugUnitTest assembleDebug lintDebug :app:assembleRelease
```
Expected: BUILD SUCCESSFUL, все unit-тесты зелёные.

- [ ] **Step 4: Проверить APK и коммит**

```bash
apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
sha256sum app/build/outputs/apk/release/app-release.apk
git add CHANGELOG.md Agents/ARCHITECTURE.md app/build.gradle.kts
git commit -m "chore: release 1.2.0"
```

- [ ] **Step 5: Push, тег и GitHub Release**

```bash
git tag v1.2.0
git push origin main
git push origin v1.2.0
cp app/build/outputs/apk/release/app-release.apk GigaGym-1.2.0.apk
gh release create v1.2.0 GigaGym-1.2.0.apk --repo Nezerkill/GigaGym \
  --title "GigaGym 1.2.0" --notes "Карта мышц на «Сегодня»: ..."
gh release view v1.2.0 --repo Nezerkill/GigaGym
```
Если push или `gh` не авторизованы/тег занят — не форсить, остановиться и
сообщить точную ошибку.
