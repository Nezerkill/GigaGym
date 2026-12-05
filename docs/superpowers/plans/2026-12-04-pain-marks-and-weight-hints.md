# Боль по упражнениям и подсказки веса — план реализации

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Показывать расчёт следующего веса с причиной на «Сегодня» и привязывать боль к упражнению/дате одним тапом, с предупреждением после двух тренировок подряд и отметками на графике.

**Architecture:** Новые метки боли — отдельная таблица Room `pain_marks` (версия БД 3), доступ через `ExerciseDao` и `GymRepository`; доменная функция `PainTracking` ищет повтор зоны. UI тренировки получает отдельный `StateFlow` с метками на сегодня и предупреждениями, карточка упражнения показывает чипы; экран упражнения дорисовывает точки боли на `LineChart`. Бэкап расширяется `painMarks` (схема 4).

**Tech Stack:** Kotlin, Jetpack Compose, Room, kotlinx.serialization, JUnit4.

**Spec:** `docs/superpowers/specs/2026-12-04-pain-marks-and-weight-hints-design.md`

## Global Constraints

- Тексты интерфейса — по-русски, в стиле существующих экранов.
- Миграции Room только вперёд, пользовательские данные не удаляются.
- Подходы на время не входят в тоннаж (уже сделано, не ломать).
- Метка боли — один тап по зоне, без силы боли и текста.
- Зоны: `KNEE` Колено, `LOWER_BACK` Поясница, `SHOULDER` Плечо, `ELBOW` Локоть, `WRIST` Запястье, `FOOT` Стопа, `NECK` Шея.
- Существующие тесты не ослаблять.

## Review Focus

- Повторный тап по той же зоне в тот же день снимает метку, а не создаёт дубль.
- Предупреждение появляется только когда зона совпала в двух последних *разных датах* с метками, а не при двух метках за один день.
- Старый бэкап без `painMarks` импортируется, метки просто пустые.
- Неизвестная зона при импорте пропускается, а не роняет импорт.
- Точки боли на графике выровнены по датам тренировок, а не по порядку меток.

---

### Task 1: Доменная модель боли

**Files:**
- Create: `app/src/main/java/ru/gigagym/app/domain/PainTracking.kt`
- Test: `app/src/test/java/ru/gigagym/app/domain/PainTrackingTest.kt`

**Interfaces:**
- Produces: `enum class PainZone(val label: String)`, `data class PainMark(val exerciseId: Long, val epochDay: Long, val zone: PainZone)`, `fun PainTracking.warningZone(marks: List<PainMark>): PainZone?`

- [ ] **Step 1: Написать падающий тест**

```kotlin
@Test fun `зона повторяется в двух последних датах`() {
    val marks = listOf(
        PainMark(7, 100, PainZone.KNEE),
        PainMark(7, 103, PainZone.KNEE),
    )
    assertEquals(PainZone.KNEE, PainTracking.warningZone(marks))
}

@Test fun `две метки в один день не дают предупреждения`() {
    val marks = listOf(PainMark(7, 103, PainZone.KNEE), PainMark(7, 103, PainZone.SHOULDER))
    assertNull(PainTracking.warningZone(marks))
}

@Test fun `разные зоны в последних датах не дают предупреждения`() {
    val marks = listOf(PainMark(7, 100, PainZone.KNEE), PainMark(7, 103, PainZone.SHOULDER))
    assertNull(PainTracking.warningZone(marks))
}
```

- [ ] **Step 2: Запустить тест, убедиться что не компилируется/падает**

Run: `./gradlew testDebugUnitTest --tests 'ru.gigagym.app.domain.PainTrackingTest'`

- [ ] **Step 3: Реализовать `PainTracking`**

`warningZone`: взять `marks.sortedByDescending { it.epochDay }.groupBy { it.epochDay }.values.take(2)`; если дат меньше двух — `null`; вернуть первую зону из пересечения множеств зон этих двух дат (порядок `PainZone.entries`).

- [ ] **Step 4: Тест зелёный**

Run: `./gradlew testDebugUnitTest --tests 'ru.gigagym.app.domain.PainTrackingTest'`

### Task 2: Таблица, DAO и миграция 2→3

**Files:**
- Modify: `app/src/main/java/ru/gigagym/app/data/db/entity/Entities.kt`
- Modify: `app/src/main/java/ru/gigagym/app/data/db/dao/Daos.kt`
- Modify: `app/src/main/java/ru/gigagym/app/data/db/AppDatabase.kt`
- Modify: `app/src/main/java/ru/gigagym/app/data/db/MigrationSql.kt`
- Modify: `app/src/main/java/ru/gigagym/app/data/db/Migrations.kt`
- Test: `app/src/test/java/ru/gigagym/app/data/db/MigrationTest.kt`

**Interfaces:**
- Produces: `PainMarkEntity(id, exerciseId, epochDay, zone: String, createdAt)`;
  DAO: `observePainMarks(): Flow<List<PainMarkEntity>>`, `observePainMarksFor(exerciseId): Flow<List<PainMarkEntity>>`, `painMarksOnce()`, `upsertPainMark()`, `deletePainMark()`, `clearPainMarks()`, `countPainMark(exerciseId, epochDay, zone): Int`.

- [ ] **Step 1: Добавить entity с индексами**

```kotlin
@Entity(
    tableName = "pain_marks",
    foreignKeys = [ForeignKey(ExerciseEntity::class, ["id"], ["exerciseId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("exerciseId"), Index(value = ["exerciseId", "epochDay", "zone"], unique = true)],
)
data class PainMarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val exerciseId: Long,
    val epochDay: Long,
    val zone: String,
    val createdAt: Long = 0,
)
```

- [ ] **Step 2: Добавить DAO-методы в `ExerciseDao`**

`@Upsert` для вставки, `DELETE WHERE exerciseId/epochDay/zone`, `SELECT COUNT(*)`.

- [ ] **Step 3: Поднять версию БД до 3 и добавить entity в `@Database`**

- [ ] **Step 4: Написать миграцию в `MigrationSql.V2_TO_V3`**

```sql
CREATE TABLE IF NOT EXISTS `pain_marks` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  `exerciseId` INTEGER NOT NULL,
  `epochDay` INTEGER NOT NULL,
  `zone` TEXT NOT NULL,
  `createdAt` INTEGER NOT NULL DEFAULT 0,
  FOREIGN KEY(`exerciseId`) REFERENCES `exercises`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS `index_pain_marks_exerciseId` ON `pain_marks` (`exerciseId`);
CREATE UNIQUE INDEX IF NOT EXISTS `index_pain_marks_exerciseId_epochDay_zone` ON `pain_marks` (`exerciseId`, `epochDay`, `zone`);
```

- [ ] **Step 5: Добавить `MIGRATION_2_3` в `Migrations.ALL`**

- [ ] **Step 6: Тест миграции**

Создать схему версии 2, вставить упражнение, прогнать `V2_TO_V3`, вставить метку, проверить `COUNT(*) = 1`, уникальность (повторная вставка той же метки должна упасть), `assertSchemaMatches(schema(3))`.

- [ ] **Step 7: Собрать и прогнать тесты**

Run: `./gradlew testDebugUnitTest --tests 'ru.gigagym.app.data.db.MigrationTest'`

### Task 3: Репозиторий

**Files:**
- Modify: `app/src/main/java/ru/gigagym/app/data/repo/GymRepository.kt`

**Interfaces:**
- Produces: `val painMarks: Flow<List<PainMarkEntity>>`, `suspend fun togglePainMark(exerciseId: Long, epochDay: Long, zone: String)`, `suspend fun painMarksOnce(): List<PainMarkEntity>`.

- [ ] **Step 1: Добавить поток и toggle** (проверка `countPainMark`, затем delete/upsert)
- [ ] **Step 2: Компиляция**

Run: `./gradlew :app:compileDebugKotlin`

### Task 4: Чипы боли в тренировке

**Files:**
- Modify: `app/src/main/java/ru/gigagym/app/ui/workout/WorkoutViewModel.kt`
- Modify: `app/src/main/java/ru/gigagym/app/ui/workout/WorkoutScreen.kt`

**Interfaces:**
- Consumes: `repository.painMarks`, `repository.togglePainMark`, `PainTracking.warningZone`, `PainZone`.
- Produces: `WorkoutViewModel.painState: StateFlow<PainUiState>`; `fun togglePain(exerciseId: Long, zone: PainZone)`.
  `PainUiState(today: Map<Long, Set<PainZone>>, warnings: Map<Long, PainZone>)`.

- [ ] **Step 1: ViewModel: поток меток**

`combine(repository.painMarks)` в отдельный `StateFlow`: `today` — метки с `epochDay == LocalDate.now().toEpochDay()`; `warnings` — для каждого exerciseId `PainTracking.warningZone(marks.map { PainMark(it.exerciseId, it.epochDay, parseZone(it.zone)) })`.

- [ ] **Step 2: ViewModel: toggle**

`viewModelScope.launch { repository.togglePainMark(exerciseId, LocalDate.now().toEpochDay(), zone.name) }`.

- [ ] **Step 3: Screen: собрать состояние и передать в карточку**

- [ ] **Step 4: UI карточки**

Под заголовком упражнения — `Row` из `FilterChip` по всем `PainZone.entries`; выбранные зоны — из `painToday`. Тап вызывает `onTogglePain(zone)`. Ниже — предупреждение, если `warning != null`: `«${zone.label} отмечено 2 тренировки подряд — снизь вес на шаг или замени упражнение»`.

- [ ] **Step 5: Компиляция**

Run: `./gradlew :app:compileDebugKotlin`

### Task 5: Подсказка в «Сегодня» и перечисление подходов

**Files:**
- Modify: `app/src/main/java/ru/gigagym/app/domain/WeightSuggestionEngine.kt`
- Modify: `app/src/main/java/ru/gigagym/app/ui/today/TodayScreen.kt`
- Test: `app/src/test/java/ru/gigagym/app/domain/WeightSuggestionEngineTest.kt`

- [ ] **Step 1: Тест на текст причины**

Подходы 8, 6, 5 с отказом → `reason` содержит `8, 6, 5` и `до отказа`.

- [ ] **Step 2: Реализовать перечисление**

В `lastLine` заменить `topWeightSets.size×max` на `topWeightSets.sortedBy { it.setNumber }.joinToString(", ") { it.reps.toString() }`.

- [ ] **Step 3: Показать в «Сегодня»**

В `TodayExerciseRow` под «Прошлый раз» добавить `item.suggestion.reason` и `item.suggestion.advice`, если `suggestion.reason` не пустой.

- [ ] **Step 4: Тесты**

Run: `./gradlew testDebugUnitTest --tests 'ru.gigagym.app.domain.WeightSuggestionEngineTest'`

### Task 6: Боль на экране упражнения и на графике

**Files:**
- Modify: `app/src/main/java/ru/gigagym/app/ui/library/ExerciseDetailViewModel.kt`
- Modify: `app/src/main/java/ru/gigagym/app/ui/library/ExerciseDetailScreen.kt`
- Modify: `app/src/main/java/ru/gigagym/app/ui/components/Charts.kt`

**Interfaces:**
- `LineChart(points, markers: List<Boolean> = emptyList(), ...)`.

- [ ] **Step 1: ViewModel: метки упражнения**

Добавить `repository.painMarksFor(exerciseId)` или фильтр общего потока; в состоянии `painMarks: List<PainMark>` и `painWarning: PainZone?`.

- [ ] **Step 2: `LineChart` — маркеры**

Для `index` с `markers[index] == true` рисовать круг цвета `MaterialTheme.colorScheme.error` радиусом 7f поверх линии.

- [ ] **Step 3: Экран**

Вычислить `markers` по датам `state.history.reversed()`; передать в `LineChart`; под графиком — строку последних меток `«Колено · 4 дек»` и предупреждение.

- [ ] **Step 4: Компиляция**

Run: `./gradlew :app:compileDebugKotlin`

### Task 7: Бэкап меток боли

**Files:**
- Modify: `app/src/main/java/ru/gigagym/app/data/backup/BackupManager.kt`
- Test: `app/src/test/java/ru/gigagym/app/data/backup/BackupPayloadTest.kt`

**Interfaces:**
- `PainMarkDto(id, exerciseId, epochDay, zone, createdAt)`; `BackupPayload.painMarks`; `SCHEMA_VERSION = 4`.

- [ ] **Step 1: DTO и поле с дефолтом `emptyList()`**
- [ ] **Step 2: Экспорт меток**
- [ ] **Step 3: Импорт: фильтр по `exerciseId`, валидная зона из `PainZone.entries`, очистка и вставка**
- [ ] **Step 4: Тест round-trip и импорт старого payload без поля**

Run: `./gradlew testDebugUnitTest --tests 'ru.gigagym.app.data.backup.BackupPayloadTest'`

### Task 8: Документация и полная проверка

**Files:**
- Modify: `CHANGELOG.md`
- Modify: `Agents/ARCHITECTURE.md`

- [ ] **Step 1: Обновить CHANGELOG и ARCHITECTURE**
- [ ] **Step 2: Полная сборка**

Run: `./gradlew testDebugUnitTest assembleDebug lintDebug :app:assembleRelease`

- [ ] **Step 3: Эмулятор**

Проверить: чип добавляет/снимает метку, предупреждение на второй дате, точки на графике.
