package ru.gigagym.app.data.repo

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.BodyWeightEntity
import ru.gigagym.app.data.db.entity.BodyMeasurementEntity
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.GoalEntity
import ru.gigagym.app.data.db.entity.GoalCriterionEntity
import ru.gigagym.app.data.db.entity.GoalStatusHistoryEntity
import ru.gigagym.app.data.db.entity.GoalTestEntity
import ru.gigagym.app.data.db.entity.NutritionEntryEntity
import ru.gigagym.app.data.db.entity.PainMarkEntity
import ru.gigagym.app.data.db.entity.SessionEntity
import ru.gigagym.app.data.db.entity.SessionExerciseEntity
import ru.gigagym.app.data.db.entity.SetLogEntity
import ru.gigagym.app.data.db.entity.TemplateExerciseEntity
import ru.gigagym.app.data.db.entity.WorkoutTemplateEntity
import ru.gigagym.app.data.db.relation.SessionWithData
import ru.gigagym.app.data.db.relation.TemplateWithExercises
import ru.gigagym.app.data.db.relation.GoalWithCriteria
import ru.gigagym.app.data.model.RirLevel
import ru.gigagym.app.data.seed.ExerciseSeed
import ru.gigagym.app.data.seed.ProgramSeed
import ru.gigagym.app.data.seed.SeedExercise
import ru.gigagym.app.data.seed.SeedProgram
import ru.gigagym.app.data.settings.AppSettings
import ru.gigagym.app.domain.Deload
import ru.gigagym.app.domain.Schedule
import ru.gigagym.app.domain.model.SessionResult
import java.time.LocalDate
import java.time.ZoneId

/** Что осталось после полного сброса: восстановленный каталог и число шаблонов. */
data class DataResetResult(
    val exercises: Int,
    val templates: Int,
)

/** Результат добавления упражнения в тренировку дня из карты мышц. */
data class ProgramAddResult(
    val templateId: Long,
    val templateName: String,
    val dayOfWeek: Int,
    val createdTemplate: Boolean,
    val alreadyPresent: Boolean,
)

class GymRepository(
    private val db: AppDatabase,
    private val settings: AppSettings,
    /** Единая точка уведомления: виджет и другие слушатели обновляются после изменений. */
    private val onDataChanged: () -> Unit = {},
) {
    private val exerciseDao = db.exerciseDao()
    private val templateDao = db.templateDao()
    private val sessionDao = db.sessionDao()
    private val metricsDao = db.metricsDao()
    private val goalDao = db.goalDao()
    private val bodyMeasurementDao = db.bodyMeasurementDao()
    private val nutritionDao = db.nutritionDao()
    internal val seedMutex = Mutex()
    private val painToggleMutex = Mutex()

    private fun notifyChanged() {
        runCatching(onDataChanged)
    }

    val exercises: Flow<List<ExerciseEntity>> = exerciseDao.observeAll()
    /** Все отметки боли по всем упражнениям: свежие даты первыми. */
    val painMarks: Flow<List<PainMarkEntity>> = exerciseDao.observePainMarks()
    val templates: Flow<List<TemplateWithExercises>> = templateDao.observeAll()
    val sessions: Flow<List<SessionWithData>> = sessionDao.observeAll()
    val activeSession: Flow<SessionWithData?> = sessionDao.observeActive()
    val bodyWeights = metricsDao.observeWeights()
    val cardio = metricsDao.observeCardio()
    val goals: Flow<List<GoalEntity>> = goalDao.observeGoals()
    val goalsWithCriteria: Flow<List<GoalWithCriteria>> = goalDao.observeGoalsWithCriteria()
    val measurements: Flow<List<BodyMeasurementEntity>> = bodyMeasurementDao.observeAll()
    val goalTests: Flow<List<GoalTestEntity>> = goalDao.observeAllTests()

    fun goalWithCriteria(id: Long): Flow<GoalWithCriteria?> = goalDao.observeGoalWithCriteria(id)
    suspend fun goalWithCriteriaOnce(id: Long): GoalWithCriteria? = goalDao.goalWithCriteriaOnce(id)
    suspend fun goalsOnce(): List<GoalEntity> = goalDao.goalsOnce()

    /**
     * Updates only the review date so a concurrent status transition cannot be
     * overwritten by a stale full-row upsert.
     */
    suspend fun markGoalReviewed(goalId: Long, epochDay: Long): Boolean {
        val updated = goalDao.updateReviewDate(goalId, epochDay) > 0
        if (updated) notifyChanged()
        return updated
    }

    suspend fun saveGoal(goal: GoalEntity): Long {
        val id = goalDao.upsertGoal(goal)
        notifyChanged()
        // @Upsert возвращает -1 при UPDATE: отдаём id самой сущности.
        return if (id > 0) id else goal.id
    }

    /**
     * Replaces a goal and its complete criterion set as one database transaction.
     * Criterion IDs are accepted only when they already belong to this goal.
     */
    suspend fun saveGoalWithCriteria(goal: GoalEntity, criteria: List<GoalCriterionEntity>): Long {
        val id = db.withTransaction {
            val previous = if (goal.id > 0) goalDao.goalWithCriteriaOnce(goal.id) else null
            val savedGoalId = goalDao.upsertGoal(goal).takeIf { goal.id <= 0 } ?: goal.id
            val ownedIds = previous?.criteria?.mapTo(mutableSetOf()) { it.id }.orEmpty()
            val retainedIds = criteria.mapNotNull { it.id.takeIf(ownedIds::contains) }.toSet()
            previous?.criteria.orEmpty()
                .filterNot { it.id in retainedIds }
                .forEach { goalDao.deleteCriterionForGoal(it.id, savedGoalId) }
            criteria.forEach { criterion ->
                val safeId = criterion.id.takeIf(ownedIds::contains) ?: 0L
                goalDao.upsertCriterion(criterion.copy(id = safeId, goalId = savedGoalId))
            }
            savedGoalId
        }
        notifyChanged()
        return id
    }

    suspend fun saveGoalCriterion(criterion: GoalCriterionEntity): Long {
        val id = goalDao.upsertCriterion(criterion)
        notifyChanged()
        return if (id > 0) id else criterion.id
    }

    suspend fun deleteGoalCriterion(id: Long) {
        goalDao.deleteCriterion(id)
        notifyChanged()
    }

    suspend fun deleteGoal(id: Long) {
        db.withTransaction { goalDao.deleteGoal(id) }
        notifyChanged()
    }

    /** Change status and append its event atomically; repeated requests are no-ops. */
    suspend fun transitionGoalStatus(goalId: Long, status: String, epochDay: Long): Boolean {
        val changed = db.withTransaction {
            val goal = goalDao.goalWithCriteriaOnce(goalId)?.goal ?: return@withTransaction false
            if (goal.status == status) return@withTransaction false
            goalDao.upsertGoal(
                goal.copy(
                    status = status,
                    achievedAtEpochDay = if (status == "ACHIEVED") epochDay else goal.achievedAtEpochDay,
                    lastReviewedEpochDay = if (status == "ACTIVE") epochDay else goal.lastReviewedEpochDay,
                ),
            )
            goalDao.insertStatusHistory(
                GoalStatusHistoryEntity(goalId = goalId, status = status, epochDay = epochDay),
            )
            true
        }
        if (changed) notifyChanged()
        return changed
    }

    suspend fun saveGoalTest(test: GoalTestEntity): Long {
        val id = goalDao.upsertTest(test)
        notifyChanged()
        return if (id > 0) id else test.id
    }

    fun testsForCriterion(criterionId: Long): Flow<List<GoalTestEntity>> =
        goalDao.observeTestsForCriterion(criterionId)

    suspend fun deleteGoalTest(id: Long) {
        goalDao.deleteTest(id)
        notifyChanged()
    }

    /** Inserts history rows rather than upserting: repeated status/date events are meaningful. */
    suspend fun recordGoalStatus(history: GoalStatusHistoryEntity): Long {
        val id = goalDao.insertStatusHistory(history)
        notifyChanged()
        return id
    }

    suspend fun goalStatusHistory(goalId: Long): List<GoalStatusHistoryEntity> =
        goalDao.statusHistory(goalId)

    suspend fun upsertBodyMeasurement(measurement: BodyMeasurementEntity): Long =
        saveBodyMeasurement(measurement)

    /**
     * Atomically moves an existing measurement to a new key and saves its value.
     * If the destination key already exists, that row is updated and retains its ID.
     */
    suspend fun saveBodyMeasurement(
        measurement: BodyMeasurementEntity,
        replacingId: Long? = null,
    ): Long {
        val id = db.withTransaction {
            val beforeDelete = bodyMeasurementDao.byDayAndType(measurement.epochDay, measurement.type)
            if (replacingId != null && beforeDelete?.id != replacingId) {
                bodyMeasurementDao.delete(replacingId)
            }
            val destination = bodyMeasurementDao.byDayAndType(measurement.epochDay, measurement.type)
            val targetId = destination?.id ?: 0L
            val saved = bodyMeasurementDao.upsert(measurement.copy(id = targetId))
            // @Upsert возвращает -1 при UPDATE: сохраняем id существующей строки.
            if (saved > 0) saved else targetId
        }
        notifyChanged()
        return id
    }

    suspend fun deleteBodyMeasurement(id: Long) {
        bodyMeasurementDao.delete(id)
        notifyChanged()
    }

    // ---------------------------------------------------------------- база

    suspend fun exerciseById(id: Long): ExerciseEntity? = exerciseDao.byId(id)

    fun observeExercise(id: Long): Flow<ExerciseEntity?> = exerciseDao.observeById(id)

    suspend fun exercisesOnce(): List<ExerciseEntity> = exerciseDao.allOnce()

    suspend fun upsertExercise(exercise: ExerciseEntity): Long {
        val id = exerciseDao.upsert(exercise)
        notifyChanged()
        // @Upsert возвращает -1 при UPDATE: отдаём id самой сущности.
        return if (id > 0) id else exercise.id
    }

    suspend fun setExerciseArchived(id: Long, archived: Boolean) {
        exerciseDao.setArchived(id, archived)
        notifyChanged()
    }

    suspend fun setMachinePhoto(id: Long, path: String?) = exerciseDao.setMachinePhoto(id, path)

    suspend fun setTechniquePhoto(id: Long, path: String?) = exerciseDao.setTechniquePhoto(id, path)

    fun observePainMarksFor(exerciseId: Long): Flow<List<PainMarkEntity>> =
        exerciseDao.observePainMarksFor(exerciseId)

    suspend fun painMarksOnce(): List<PainMarkEntity> = exerciseDao.painMarksOnce()

    /** Один тап: ставит метку зоны на день, повторный тап её снимает. */
    suspend fun togglePainMark(exerciseId: Long, epochDay: Long, zone: String) =
        painToggleMutex.withLock {
            if (exerciseDao.countPainMark(exerciseId, epochDay, zone) > 0) {
                exerciseDao.deletePainMark(exerciseId, epochDay, zone)
            } else {
                exerciseDao.upsertPainMark(
                    PainMarkEntity(
                        exerciseId = exerciseId,
                        epochDay = epochDay,
                        zone = zone,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }
            notifyChanged()
        }

    /**
     * Досеивает встроенный каталог: новые упражнения после обновления
     * появляются и у тех, у кого база уже есть. Пользовательские упражнения
     * и архив не трогаются, дубли по имени не создаются.
     */
    suspend fun ensureCatalogSeeded(): Int = seedMutex.withLock {
        val existingNames = exerciseDao.allOnce()
            .filterNot { it.isCustom }
            .mapTo(mutableSetOf()) { it.name }
        val missing = ExerciseSeed.missing(existingNames)
        if (missing.isEmpty()) return@withLock 0
        val seeded = seedCatalog(System.currentTimeMillis(), missing)
        notifyChanged()
        seeded
    }

    /** Вставка встроенного каталога; вызывается только под [seedMutex]. */
    private suspend fun seedCatalog(now: Long, seeds: List<SeedExercise> = ExerciseSeed.all): Int {
        val entities = seeds.map { seed ->
            ExerciseEntity(
                name = seed.name,
                muscleGroup = seed.muscleGroup,
                equipment = seed.equipment,
                weightStepKg = seed.weightStepKg,
                repMin = seed.repMin,
                repMax = seed.repMax,
                restSeconds = seed.restSeconds,
                instructions = seed.instructions,
                isTimed = seed.isTimed,
                distanceCapable = seed.distanceCapable,
                createdAt = now,
            )
        }
        exerciseDao.insertAll(entities)
        return entities.size
    }

    /**
     * Полный сброс пользовательских данных одной транзакцией: дневник, история
     * подходов, шаблоны, метрики, цели, метки боли и свои упражнения. После
     * очистки заново засевается встроенный каталог и стартовая программа на тех
     * же днях недели, поэтому приложение остаётся рабочим. Фото удаляет
     * вызывающий через [ru.gigagym.app.data.media.PhotoStore].
     */
    suspend fun resetAllData(): DataResetResult = seedMutex.withLock {
        val result = db.withTransaction {
            val previousDays = templateDao.templatesOnce()
                .mapNotNull { it.dayOfWeek }
                .distinct()
                .sorted()
            val trainingDays = previousDays.ifEmpty { listOf(2, 4, 6) }
            goalDao.clearTests()
            goalDao.clearStatusHistory()
            goalDao.clearCriteria()
            goalDao.clearGoals()
            bodyMeasurementDao.clear()
            sessionDao.clearSets()
            sessionDao.clearSessionExercises()
            sessionDao.clearSessions()
            templateDao.clearItems()
            templateDao.clearTemplates()
            exerciseDao.clearPainMarks()
            exerciseDao.clear()
            metricsDao.clearWeights()
            metricsDao.clearCardio()
            nutritionDao.clear()

            val exercises = seedCatalog(System.currentTimeMillis())
            val byName = exerciseDao.allOnce().associateBy { it.name }
            var templates = 0
            ProgramSeed.starter.days.forEachIndexed { index, day ->
                val templateId = templateDao.upsertTemplate(
                    WorkoutTemplateEntity(
                        name = day.name,
                        dayOfWeek = trainingDays.getOrNull(index),
                        sortOrder = index,
                    ),
                )
                templates++
                day.items.forEachIndexed { itemIndex, item ->
                    val exercise = byName[item.exerciseName] ?: return@forEachIndexed
                    templateDao.upsertItem(
                        TemplateExerciseEntity(
                            templateId = templateId,
                            exerciseId = exercise.id,
                            sortOrder = itemIndex,
                            sets = item.sets,
                            repMin = item.repMin,
                            repMax = item.repMax,
                            note = item.note,
                            startWeightKg = item.startWeightKg,
                        ),
                    )
                }
            }
            trainingDays.drop(ProgramSeed.starter.days.size)
                .forEachIndexed { extraIndex, dayOfWeek ->
                    templateDao.upsertTemplate(
                        WorkoutTemplateEntity(
                            name = "Тренировка ${ProgramSeed.starter.days.size + extraIndex + 1}",
                            dayOfWeek = dayOfWeek,
                            sortOrder = ProgramSeed.starter.days.size + extraIndex,
                        ),
                    )
                    templates++
                }
            DataResetResult(exercises = exercises, templates = templates)
        }
        notifyChanged()
        result
    }

    /**
     * Раскладывает выбранную программу по дням недели.
     * Если пользователь выбрал больше дней — лишние остаются пустыми шаблонами.
     */
    suspend fun applyProgram(program: SeedProgram, trainingDays: List<Int>) {
        seedMutex.withLock {
            db.withTransaction {
                val existing = templateDao.templatesOnce()
                existing.forEach { templateDao.deleteTemplate(it.id) }

                val exercises = exerciseDao.allOnce().associateBy { it.name }
                val orderedDays = trainingDays.distinct().sorted()

                program.days.forEachIndexed { index, day ->
                    val dayOfWeek = orderedDays.getOrNull(index)
                    val templateId = templateDao.upsertTemplate(
                        WorkoutTemplateEntity(
                            name = day.name,
                            dayOfWeek = dayOfWeek,
                            sortOrder = index,
                        ),
                    )
                    day.items.forEachIndexed { itemIndex, item ->
                        val exercise = exercises[item.exerciseName] ?: return@forEachIndexed
                        templateDao.upsertItem(
                            TemplateExerciseEntity(
                                templateId = templateId,
                                exerciseId = exercise.id,
                                sortOrder = itemIndex,
                                sets = item.sets,
                                repMin = item.repMin,
                                repMax = item.repMax,
                                note = item.note,
                                startWeightKg = item.startWeightKg,
                            ),
                        )
                    }
                }
                orderedDays.drop(program.days.size).forEachIndexed { extraIndex, dayOfWeek ->
                    templateDao.upsertTemplate(
                        WorkoutTemplateEntity(
                            name = "Тренировка ${program.days.size + extraIndex + 1}",
                            dayOfWeek = dayOfWeek,
                            sortOrder = program.days.size + extraIndex,
                        ),
                    )
                }
            }
        }
        notifyChanged()
    }

    suspend fun createEmptyTemplates(trainingDays: List<Int>) {
        db.withTransaction {
            val ordered = trainingDays.distinct().sorted()
            ordered.forEachIndexed { index, day ->
                templateDao.upsertTemplate(
                    WorkoutTemplateEntity(name = "Тренировка ${index + 1}", dayOfWeek = day, sortOrder = index),
                )
            }
        }
        notifyChanged()
    }

    // ---------------------------------------------------------- шаблоны

    suspend fun template(id: Long): TemplateWithExercises? = templateDao.withExercises(id)

    suspend fun templatesOnce(): List<WorkoutTemplateEntity> = templateDao.templatesOnce()

    suspend fun templatesWithExercisesOnce(): List<TemplateWithExercises> =
        templateDao.allWithExercisesOnce()

    suspend fun sessionsWithDataOnce(): List<SessionWithData> = sessionDao.allWithDataOnce()

    suspend fun sessionsOnce(): List<SessionEntity> = sessionDao.allOnce()

    /** Замеры веса для экспорта в Health Connect. */
    suspend fun bodyWeightsOnce(): List<BodyWeightEntity> = metricsDao.weightsOnce()

    suspend fun saveTemplate(template: WorkoutTemplateEntity): Long {
        val id = templateDao.upsertTemplate(template)
        notifyChanged()
        // @Upsert возвращает -1 при UPDATE: отдаём id самой сущности.
        return if (id > 0) id else template.id
    }

    suspend fun deleteTemplate(id: Long) {
        templateDao.deleteTemplate(id)
        notifyChanged()
    }

    suspend fun setTemplateDay(id: Long, dayOfWeek: Int?) {
        templateDao.setDay(id, dayOfWeek)
        notifyChanged()
    }

    suspend fun addExerciseToTemplate(
        templateId: Long,
        exerciseId: Long,
        sets: Int = 3,
        repMin: Int = 8,
        repMax: Int = 12,
        note: String = "",
    ): Long {
        var added = false
        val id = db.withTransaction {
            val items = templateDao.items(templateId)
            // Одно и то же упражнение не дублируем: иначе ломаются ключи списка и подсчёт подходов.
            items.firstOrNull { it.exerciseId == exerciseId }?.let { return@withTransaction it.id }
            added = true
            templateDao.upsertItem(
                TemplateExerciseEntity(
                    templateId = templateId,
                    exerciseId = exerciseId,
                    sortOrder = (items.maxOfOrNull { it.sortOrder } ?: -1) + 1,
                    sets = sets,
                    repMin = repMin,
                    repMax = repMax,
                    note = note,
                ),
            )
        }
        if (added) notifyChanged()
        return id
    }

    /**
     * Добавляет упражнение в тренировку выбранного дня. Если дня нет в
     * расписании, создаёт шаблон с уникальным именем «Тренировка N» — то же
     * правило, что в экране «Расписание». Чтение и запись идут одной
     * транзакцией: быстрые повторные тапы не создают второй шаблон дня и
     * дубликат упражнения.
     */
    suspend fun addExerciseToProgram(exerciseId: Long, dayOfWeek: Int): ProgramAddResult? {
        val day = dayOfWeek.coerceIn(1, 7)
        val exercise = exerciseDao.byId(exerciseId) ?: return null
        val result = db.withTransaction {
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
                val usedNames = templates.mapTo(mutableSetOf()) { it.name }
                var number = templates.size + 1
                while ("Тренировка $number" in usedNames) number++
                templateName = "Тренировка $number"
                templateId = templateDao.upsertTemplate(
                    WorkoutTemplateEntity(
                        name = templateName,
                        dayOfWeek = day,
                        sortOrder = (templates.maxOfOrNull { it.sortOrder } ?: -1) + 1,
                    ),
                )
                created = true
            }
            val items = templateDao.items(templateId)
            val alreadyPresent = items.any { it.exerciseId == exerciseId }
            if (!alreadyPresent) {
                templateDao.upsertItem(
                    TemplateExerciseEntity(
                        templateId = templateId,
                        exerciseId = exerciseId,
                        sortOrder = (items.maxOfOrNull { it.sortOrder } ?: -1) + 1,
                        sets = 3,
                        repMin = exercise.repMin,
                        repMax = exercise.repMax,
                    ),
                )
            }
            ProgramAddResult(
                templateId = templateId,
                templateName = templateName,
                dayOfWeek = day,
                createdTemplate = created,
                alreadyPresent = alreadyPresent,
            )
        }
        notifyChanged()
        return result
    }

    suspend fun updateTemplateItem(item: TemplateExerciseEntity) {
        templateDao.upsertItem(item)
        notifyChanged()
    }

    suspend fun removeTemplateItem(itemId: Long) {
        templateDao.deleteItem(itemId)
        notifyChanged()
    }

    suspend fun replaceTemplateExercise(itemId: Long, exerciseId: Long, note: String = "") {
        val item = templateDao.item(itemId) ?: return
        // Замена на упражнение, которое уже есть в шаблоне, создала бы дубликат.
        if (templateDao.items(item.templateId).any { it.id != itemId && it.exerciseId == exerciseId }) return
        templateDao.replaceExercise(itemId, exerciseId, note)
        notifyChanged()
    }

    suspend fun moveTemplateItem(templateId: Long, from: Int, to: Int) {
        val items = templateDao.items(templateId).sortedBy { it.sortOrder }
        if (from !in items.indices || to !in items.indices) return
        val reordered = items.toMutableList()
        val moved = reordered.removeAt(from)
        reordered.add(to, moved)
        db.withTransaction {
            reordered.forEachIndexed { index, item -> templateDao.setItemOrder(item.id, index) }
        }
        notifyChanged()
    }

    // ---------------------------------------------------------- сессии

    suspend fun activeSessionOnce(): SessionWithData? = sessionDao.activeOnce()

    /** Стартовые времена завершённых тренировок — дешёвая выборка для серии недель. */
    suspend fun finishedSessionStartTimes(): List<Long> = sessionDao.finishedStartTimesOnce()

    /** Одна тренировка за интервал: виджету не нужна вся история. */
    suspend fun sessionBetween(fromMillis: Long, toMillis: Long): SessionWithData? =
        sessionDao.betweenOnce(fromMillis, toMillis)

    /** Стартует тренировку и снимает копию плана: правки шаблона не меняют историю. */
    suspend fun startSession(templateId: Long?, date: LocalDate = LocalDate.now()): Long {
        val template = templateId?.let { templateDao.withExercises(it) }
        val startedAt = date.atTime(java.time.LocalTime.now())
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val settingsState = settings.current
        val deloadActive = settingsState.deloadEnabled &&
            settingsState.deloadWeekStartEpochDay == Schedule.weekStart(date).toEpochDay()
        // Сессия и копия плана пишутся атомарно: смерть процесса посередине не
        // оставит активную тренировку без упражнений. Если активная сессия уже
        // открыта, возвращаем её id, чтобы не плодить «зомби»-сессии.
        var created = false
        val sessionId = db.withTransaction {
            sessionDao.activeOnce()?.session?.id?.let { return@withTransaction it }
            created = true
            val id = sessionDao.upsertSession(
                SessionEntity(
                    startedAt = startedAt,
                    templateId = templateId,
                    title = template?.template?.name ?: "Тренировка",
                    dayOfWeek = template?.template?.dayOfWeek,
                ),
            )
            // distinctBy: старые шаблоны могли остаться с дубликатами упражнения.
            template?.sortedItems?.distinctBy { it.exerciseId }?.forEachIndexed { index, item ->
                sessionDao.upsertSessionExercise(
                    SessionExerciseEntity(
                        sessionId = id,
                        exerciseId = item.exerciseId,
                        sortOrder = index,
                        plannedSets = if (deloadActive) Deload.reducedSets(item.sets) else item.sets,
                        repMin = item.repMin,
                        repMax = item.repMax,
                        note = item.note,
                        supersetGroup = item.supersetGroup,
                    ),
                )
            }
            id
        }
        if (created) notifyChanged()
        return sessionId
    }

    suspend fun addExerciseToSession(sessionId: Long, exerciseId: Long, supersetGroup: Int? = null) {
        val added = db.withTransaction {
            val plan = sessionDao.withData(sessionId)?.sessionExercises.orEmpty()
            // Одно и то же упражнение не дублируем: иначе подходы попадают в две карточки.
            if (plan.any { it.exerciseId == exerciseId }) return@withTransaction false
            val exercise = exerciseDao.byId(exerciseId) ?: return@withTransaction false
            sessionDao.upsertSessionExercise(
                SessionExerciseEntity(
                    sessionId = sessionId,
                    exerciseId = exerciseId,
                    sortOrder = (plan.maxOfOrNull { it.sortOrder } ?: -1) + 1,
                    plannedSets = 3,
                    repMin = exercise.repMin,
                    repMax = exercise.repMax,
                    supersetGroup = supersetGroup,
                ),
            )
            true
        }
        if (added) notifyChanged()
    }

    suspend fun removeSessionExercise(sessionExerciseId: Long) {
        db.withTransaction {
            sessionDao.deleteSetsForSessionExercise(sessionExerciseId)
            sessionDao.deleteSessionExercise(sessionExerciseId)
        }
        notifyChanged()
    }

    /** Помечает упражнение пропущенным (или возвращает его) только в текущей тренировке. */
    suspend fun setSessionExerciseSkipped(sessionExerciseId: Long, skipped: Boolean) {
        sessionDao.setSessionExerciseSkipped(sessionExerciseId, skipped)
        notifyChanged()
    }

    /**
     * Заметка упражнения: пишется в текущую тренировку и, если она из шаблона,
     * в сам шаблон, чтобы совет жил и в следующих тренировках.
     */
    suspend fun updateSessionExerciseNote(sessionExerciseId: Long, note: String) {
        val sessionId = sessionDao.sessionIdOfExercise(sessionExerciseId) ?: return
        val data = sessionDao.withData(sessionId) ?: return
        val trimmed = note.trim().take(200)
        sessionDao.setSessionExerciseNote(sessionExerciseId, trimmed)
        val templateId = data.session.templateId
        val exerciseId = data.sessionExercises.firstOrNull { it.id == sessionExerciseId }?.exerciseId
        if (templateId != null && exerciseId != null) {
            templateDao.items(templateId)
                .firstOrNull { it.exerciseId == exerciseId }
                ?.let { templateDao.upsertItem(it.copy(note = trimmed)) }
        }
        notifyChanged()
    }

    /** Замена «только сегодня». false — упражнение уже есть в этой тренировке. */
    suspend fun replaceExerciseForToday(sessionExerciseId: Long, newExerciseId: Long): Boolean {
        val sessionId = sessionDao.sessionIdOfExercise(sessionExerciseId) ?: return false
        val exercises = sessionDao.withData(sessionId)?.sessionExercises ?: return false
        val current = exercises.firstOrNull { it.id == sessionExerciseId } ?: return false
        if (exercises.any { it.id != sessionExerciseId && it.exerciseId == newExerciseId }) return false
        sessionDao.upsertSessionExercise(
            current.copy(
                exerciseId = newExerciseId,
                replacedFromExerciseId = current.replacedFromExerciseId ?: current.exerciseId,
            ),
        )
        notifyChanged()
        return true
    }

    /** Замена «навсегда»: правит упражнение в шаблоне этого дня. */
    suspend fun replaceExerciseForever(sessionId: Long, oldExerciseId: Long, newExerciseId: Long): Boolean {
        val session = sessionDao.withData(sessionId)?.session ?: return false
        val templateId = session.templateId ?: return false
        val items = templateDao.items(templateId)
        val item = items.firstOrNull { it.exerciseId == oldExerciseId } ?: return false
        // Не создаём дубликат, если новое упражнение уже стоит в шаблоне.
        if (items.any { it.id != item.id && it.exerciseId == newExerciseId }) return false
        templateDao.replaceExercise(item.id, newExerciseId, item.note)
        notifyChanged()
        return true
    }

    suspend fun logSet(
        sessionId: Long,
        sessionExerciseId: Long?,
        exerciseId: Long,
        setNumber: Int,
        weightKg: Double,
        reps: Int,
        rir: RirLevel?,
        isWarmup: Boolean = false,
        durationSeconds: Int? = null,
        distanceMeters: Double? = null,
    ): Long {
        val id = sessionDao.upsertSet(
            SetLogEntity(
                sessionId = sessionId,
                sessionExerciseId = sessionExerciseId,
                exerciseId = exerciseId,
                setNumber = setNumber,
                weightKg = weightKg,
                reps = reps,
                durationSeconds = durationSeconds,
                distanceMeters = distanceMeters,
                rir = rir,
                isWarmup = isWarmup,
                isCompleted = true,
                loggedAt = System.currentTimeMillis(),
            ),
        )
        notifyChanged()
        return id
    }

    suspend fun deleteSet(id: Long) {
        sessionDao.deleteSet(id)
        notifyChanged()
    }

    suspend fun setById(id: Long): SetLogEntity? = sessionDao.setById(id)

    /** Правка записанного подхода: вес, повторы/секунды/дистанция, RIR и заметка. */
    suspend fun updateSet(
        id: Long,
        weightKg: Double,
        reps: Int,
        rir: RirLevel?,
        note: String,
        distanceMeters: Double? = null,
    ): Boolean {
        val set = sessionDao.setById(id) ?: return false
        sessionDao.upsertSet(
            set.copy(
                weightKg = weightKg,
                reps = reps,
                rir = rir,
                note = note,
                // Для подходов на время репозиторий хранит секунды и в reps, и в durationSeconds.
                durationSeconds = if (set.durationSeconds != null) reps else set.durationSeconds,
                distanceMeters = if (set.distanceMeters != null && distanceMeters != null) {
                    distanceMeters.coerceAtLeast(0.0)
                } else {
                    set.distanceMeters
                },
            ),
        )
        notifyChanged()
        return true
    }

    /** Возвращает удалённый подход (отмена удаления) под новым id. */
    suspend fun restoreSet(set: SetLogEntity): Long {
        val id = sessionDao.upsertSet(set.copy(id = 0))
        notifyChanged()
        return id
    }

    /**
     * Завершает тренировку. Если рабочих подходов нет, сессия удаляется и не
     * попадает в историю, счётчики и серию; возвращает false в этом случае.
     */
    suspend fun finishSession(sessionId: Long, note: String = "", feeling: String = ""): Boolean {
        val kept = db.withTransaction {
            val data = sessionDao.withData(sessionId) ?: return@withTransaction null
            if (data.workingSets.isEmpty()) {
                sessionDao.deleteSession(sessionId)
                return@withTransaction false
            }
            sessionDao.upsertSession(
                data.session.copy(
                    finishedAt = System.currentTimeMillis(),
                    note = note,
                    feeling = feeling,
                ),
            )
            true
        } ?: return false
        notifyChanged()
        return kept
    }

    /** Отменяет активную тренировку, удаляя её упражнения и подходы. */
    suspend fun cancelSession(sessionId: Long) {
        sessionDao.deleteSession(sessionId)
        notifyChanged()
    }

    suspend fun setSessionNote(sessionId: Long, note: String) {
        val session = sessionDao.withData(sessionId)?.session ?: return
        sessionDao.upsertSession(session.copy(note = note))
    }

    suspend fun deleteSession(id: Long) {
        sessionDao.deleteSession(id)
        notifyChanged()
    }

    suspend fun sessionById(id: Long): SessionWithData? = sessionDao.withData(id)

    // ---------------------------------------------------------- питание

    fun nutritionEntries(epochDay: Long): Flow<List<NutritionEntryEntity>> =
        nutritionDao.observeDay(epochDay)

    suspend fun nutritionEntriesOnce(epochDay: Long): List<NutritionEntryEntity> =
        nutritionDao.dayOnce(epochDay)

    suspend fun addNutritionEntry(entry: NutritionEntryEntity): Long {
        val id = nutritionDao.upsert(entry)
        notifyChanged()
        return if (id > 0) id else entry.id
    }

    suspend fun deleteNutritionEntry(id: Long) {
        nutritionDao.delete(id)
        notifyChanged()
    }

    suspend fun clearNutrition() {
        nutritionDao.clear()
        notifyChanged()
    }

    // ---------------------------------------------------------- метрики

    /**
     * На одну дату — одна запись. @Upsert обновляет по primary key, поэтому
     * при повторной записи за тот же день переиспользуем id существующей строки.
     */
    suspend fun upsertBodyWeight(epochDay: Long, kg: Double) {
        db.withTransaction {
            val existing = metricsDao.weightByDay(epochDay)
            metricsDao.upsertWeight(
                ru.gigagym.app.data.db.entity.BodyWeightEntity(
                    id = existing?.id ?: 0,
                    epochDay = epochDay,
                    kg = kg,
                ),
            )
        }
        notifyChanged()
    }

    suspend fun deleteBodyWeight(id: Long) {
        metricsDao.deleteWeight(id)
        notifyChanged()
    }

    suspend fun upsertCardio(log: ru.gigagym.app.data.db.entity.CardioLogEntity): Long {
        val id = metricsDao.upsertCardio(log)
        notifyChanged()
        return if (id > 0) id else log.id
    }

    suspend fun deleteCardio(id: Long) {
        metricsDao.deleteCardio(id)
        notifyChanged()
    }

    // ---------------------------------------------------------- утилиты

    suspend fun allSetsHistory(): List<SessionResult> {
        val all = sessionDao.allOnce()
        val sets = sessionDao.allSetsOnce()
        val bySession = sets.groupBy { it.sessionId }
        return all.mapNotNull { session ->
            val sessionSets = bySession[session.id].orEmpty().map {
                ru.gigagym.app.domain.model.WorkSet(
                    weightKg = it.weightKg,
                    reps = it.reps,
                    rir = it.rir,
                    isWarmup = it.isWarmup,
                    setNumber = it.setNumber,
                    durationSeconds = it.durationSeconds,
                    distanceMeters = it.distanceMeters,
                )
            }
            SessionResult(
                sessionId = session.id,
                date = java.time.Instant.ofEpochMilli(session.startedAt)
                    .atZone(ZoneId.systemDefault()).toLocalDate(),
                sets = sessionSets,
            )
        }
    }
}
