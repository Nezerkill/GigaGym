package ru.gigagym.app.data.repo

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.BodyWeightEntity
import ru.gigagym.app.data.db.entity.BodyMeasurementEntity
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.FoodProductEntity
import ru.gigagym.app.data.db.entity.MealTemplateEntity
import ru.gigagym.app.data.db.entity.GoalEntity
import ru.gigagym.app.data.db.entity.GoalCriterionEntity
import ru.gigagym.app.data.db.entity.GoalStatusHistoryEntity
import ru.gigagym.app.data.db.entity.GoalTestEntity
import ru.gigagym.app.data.db.entity.NutritionEntryEntity
import ru.gigagym.app.data.db.entity.PainMarkEntity
import ru.gigagym.app.data.db.entity.ProgressPhotoEntity
import ru.gigagym.app.data.db.entity.SessionEntity
import ru.gigagym.app.data.db.entity.SessionExerciseEntity
import ru.gigagym.app.data.db.entity.SetLogEntity
import ru.gigagym.app.data.db.entity.TemplateExerciseEntity
import ru.gigagym.app.data.db.entity.TrainingProgramEntity
import ru.gigagym.app.data.db.entity.WaterLogEntity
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
    /** Колбэк активности тренировочной сессии (старт, подход, завершение) для автозавершения. */
    private val onSessionActivity: () -> Unit = {},
) {
    private val exerciseDao = db.exerciseDao()
    private val templateDao = db.templateDao()
    private val programDao = db.trainingProgramDao()
    private val sessionDao = db.sessionDao()
    private val metricsDao = db.metricsDao()
    private val goalDao = db.goalDao()
    private val bodyMeasurementDao = db.bodyMeasurementDao()
    private val nutritionDao = db.nutritionDao()
    private val foodProductDao = db.foodProductDao()
    private val progressPhotoDao = db.progressPhotoDao()
    private val goalStore = GoalStore(db, ::notifyChanged)
    private val nutritionStore = NutritionStore(db, ::notifyChanged)
    internal val seedMutex = Mutex()
    private val painToggleMutex = Mutex()

    private fun notifyChanged() {
        runCatching(onDataChanged)
    }

    private fun notifySessionActivity() {
        runCatching(onSessionActivity)
    }

    val exercises: Flow<List<ExerciseEntity>> = exerciseDao.observeAll()
    /** Все отметки боли по всем упражнениям: свежие даты первыми. */
    val painMarks: Flow<List<PainMarkEntity>> = exerciseDao.observePainMarks()
    val programs: Flow<List<TrainingProgramEntity>> = programDao.observeAll()
    val templates: Flow<List<TemplateWithExercises>> = templateDao.observeAll()
    val sessions: Flow<List<SessionWithData>> = sessionDao.observeAll()
    val activeSession: Flow<SessionWithData?> = sessionDao.observeActive()
    val bodyWeights = metricsDao.observeWeights()
    val cardio = metricsDao.observeCardio()
    val goals: Flow<List<GoalEntity>> = goalStore.goals
    val goalsWithCriteria: Flow<List<GoalWithCriteria>> = goalStore.goalsWithCriteria
    val measurements: Flow<List<BodyMeasurementEntity>> = bodyMeasurementDao.observeAll()
    val goalTests: Flow<List<GoalTestEntity>> = goalStore.goalTests
    val allNutrition: Flow<List<NutritionEntryEntity>> = nutritionStore.allNutrition
    val foodProducts: Flow<List<FoodProductEntity>> = nutritionStore.foodProducts
    val mealTemplates: Flow<List<MealTemplateEntity>> = nutritionStore.mealTemplates
    val progressPhotos: Flow<List<ProgressPhotoEntity>> = progressPhotoDao.observeAll()

    fun goalWithCriteria(id: Long): Flow<GoalWithCriteria?> = goalStore.goalWithCriteria(id)
    suspend fun goalWithCriteriaOnce(id: Long): GoalWithCriteria? = goalStore.goalWithCriteriaOnce(id)
    suspend fun goalsOnce(): List<GoalEntity> = goalStore.goalsOnce()

    /**
     * Updates only the review date so a concurrent status transition cannot be
     * overwritten by a stale full-row upsert.
     */
    suspend fun markGoalReviewed(goalId: Long, epochDay: Long): Boolean =
        goalStore.markReviewed(goalId, epochDay)

    suspend fun saveGoal(goal: GoalEntity): Long = goalStore.saveGoal(goal)

    /**
     * Replaces a goal and its complete criterion set as one database transaction.
     * Criterion IDs are accepted only when they already belong to this goal.
     */
    suspend fun saveGoalWithCriteria(goal: GoalEntity, criteria: List<GoalCriterionEntity>): Long =
        goalStore.saveGoalWithCriteria(goal, criteria)

    suspend fun saveGoalCriterion(criterion: GoalCriterionEntity): Long =
        goalStore.saveCriterion(criterion)

    suspend fun deleteGoalCriterion(id: Long) = goalStore.deleteCriterion(id)

    suspend fun deleteGoal(id: Long) = goalStore.deleteGoal(id)

    /** Change status and append its event atomically; repeated requests are no-ops. */
    suspend fun transitionGoalStatus(goalId: Long, status: String, epochDay: Long): Boolean =
        goalStore.transitionStatus(goalId, status, epochDay)

    suspend fun saveGoalTest(test: GoalTestEntity): Long = goalStore.saveTest(test)

    fun testsForCriterion(criterionId: Long): Flow<List<GoalTestEntity>> =
        goalStore.testsForCriterion(criterionId)

    suspend fun deleteGoalTest(id: Long) = goalStore.deleteTest(id)

    /** Inserts history rows rather than upserting: repeated status/date events are meaningful. */
    suspend fun recordGoalStatus(history: GoalStatusHistoryEntity): Long =
        goalStore.recordStatus(history)

    suspend fun goalStatusHistory(goalId: Long): List<GoalStatusHistoryEntity> =
        goalStore.statusHistory(goalId)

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

    /** Меняет шаг веса конкретного упражнения в допустимых пределах (0,25–50 кг). */
    suspend fun updateExerciseWeightStep(id: Long, weightStepKg: Double) {
        if (!weightStepKg.isFinite()) return
        val clamped = weightStepKg.coerceIn(0.25, 50.0)
        exerciseDao.setWeightStep(id, clamped)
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
        ensureDefaultProgramLocked()
        val existingNames = exerciseDao.allOnce()
            .filterNot { it.isCustom }
            .mapTo(mutableSetOf()) { it.name }
        val missing = ExerciseSeed.missing(existingNames)
        if (missing.isEmpty()) return@withLock 0
        val seeded = seedCatalog(System.currentTimeMillis(), missing)
        notifyChanged()
        seeded
    }

    private suspend fun ensureDefaultProgramLocked(): Long {
        programDao.activeOnce()?.let { return it.id }
        val existing = programDao.allOnce()
        if (existing.isNotEmpty()) {
            programDao.setActive(existing.first().id)
            return existing.first().id
        }
        val inserted = programDao.upsert(
            TrainingProgramEntity(
                id = 1L,
                name = "Основная программа",
                isActive = true,
                createdAt = System.currentTimeMillis(),
            ),
        )
        return if (inserted > 0) inserted else 1L
    }

    suspend fun activeProgramId(): Long = ensureDefaultProgramLocked()

    suspend fun createProgram(name: String, switchTo: Boolean = true, copyFromProgramId: Long? = null): Long {
        val clean = name.trim().ifEmpty { "Новая программа" }.take(80)
        val newId = db.withTransaction {
            ensureDefaultProgramLocked()
            val id = programDao.upsert(
                TrainingProgramEntity(
                    name = clean,
                    isActive = false,
                    createdAt = System.currentTimeMillis(),
                ),
            )
            if (copyFromProgramId != null) {
                val sourceTemplates = templateDao.templatesForProgram(copyFromProgramId)
                sourceTemplates.forEach { tpl ->
                    val newTemplateId = templateDao.upsertTemplate(
                        tpl.copy(id = 0, programId = id),
                    )
                    templateDao.items(tpl.id).forEach { item ->
                        templateDao.upsertItem(item.copy(id = 0, templateId = newTemplateId))
                    }
                }
            }
            if (switchTo) {
                programDao.setActive(id)
            }
            id
        }
        notifyChanged()
        return newId
    }

    suspend fun switchProgram(programId: Long): Boolean {
        val target = programDao.byId(programId) ?: return false
        programDao.setActive(target.id)
        notifyChanged()
        return true
    }

    suspend fun renameProgram(programId: Long, name: String) {
        val clean = name.trim().take(80)
        if (clean.isEmpty()) return
        programDao.rename(programId, clean)
        notifyChanged()
    }

    /** Удаляет программу и её шаблоны; последнюю оставшуюся удалить нельзя. */
    suspend fun deleteProgram(programId: Long): Boolean {
        val deleted = db.withTransaction {
            val all = programDao.allOnce()
            if (all.size <= 1) return@withTransaction false
            val target = all.firstOrNull { it.id == programId } ?: return@withTransaction false
            templateDao.deleteTemplatesForProgram(programId)
            programDao.delete(programId)
            if (target.isActive) {
                all.firstOrNull { it.id != programId }?.let { programDao.setActive(it.id) }
            }
            true
        }
        if (deleted) notifyChanged()
        return deleted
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
            programDao.clear()
            exerciseDao.clearPainMarks()
            exerciseDao.clear()
            metricsDao.clearWeights()
            metricsDao.clearCardio()
            nutritionDao.clear()
            foodProductDao.clear()
            progressPhotoDao.clear()
            db.waterLogDao().clear()
            db.mealTemplateDao().clear()

            programDao.upsert(
                TrainingProgramEntity(
                    id = 1L,
                    name = "Основная программа",
                    isActive = true,
                    createdAt = System.currentTimeMillis(),
                ),
            )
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
        notifySessionActivity()
        result
    }

    /**
     * Раскладывает выбранную программу по дням недели.
     * Если пользователь выбрал больше дней — лишние остаются пустыми шаблонами.
     */
    suspend fun applyProgram(program: SeedProgram, trainingDays: List<Int>) {
        seedMutex.withLock {
            db.withTransaction {
                val programId = ensureDefaultProgramLocked()
                val existing = templateDao.templatesForProgram(programId)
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
                            programId = programId,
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
                            programId = programId,
                        ),
                    )
                }
            }
        }
        notifyChanged()
    }

    suspend fun createEmptyTemplates(trainingDays: List<Int>) {
        db.withTransaction {
            val programId = ensureDefaultProgramLocked()
            val ordered = trainingDays.distinct().sorted()
            ordered.forEachIndexed { index, day ->
                templateDao.upsertTemplate(
                    WorkoutTemplateEntity(
                        name = "Тренировка ${index + 1}",
                        dayOfWeek = day,
                        sortOrder = index,
                        programId = programId,
                    ),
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
        val target = if (template.id == 0L) {
            template.copy(programId = ensureDefaultProgramLocked())
        } else {
            template
        }
        val id = templateDao.upsertTemplate(target)
        notifyChanged()
        // @Upsert возвращает -1 при UPDATE: отдаём id самой сущности.
        return if (id > 0) id else target.id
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
            val programId = ensureDefaultProgramLocked()
            val templates = templateDao.templatesForProgram(programId)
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
                        programId = programId,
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
            val template = templateId?.let { templateDao.withExercises(it) }
            created = true
            val id = sessionDao.upsertSession(
                SessionEntity(
                    startedAt = startedAt,
                    templateId = template?.template?.id,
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
        if (created) {
            notifyChanged()
            notifySessionActivity()
        }
        return sessionId
    }

    /**
     * Запускает новую тренировку по составу прошлой сессии из истории.
     * Возвращает null, если уже идёт активная тренировка или исходная сессия не найдена.
     */
    suspend fun startSessionFromSession(
        sourceSessionId: Long,
        date: LocalDate = LocalDate.now(),
    ): Long? {
        val startedAt = date.atTime(java.time.LocalTime.now())
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val settingsState = settings.current
        val deloadActive = settingsState.deloadEnabled &&
            settingsState.deloadWeekStartEpochDay == Schedule.weekStart(date).toEpochDay()
        val createdId = db.withTransaction {
            if (sessionDao.activeOnce() != null) return@withTransaction null
            val source = sessionDao.withData(sourceSessionId) ?: return@withTransaction null
            val activeExercisesById = exerciseDao.allOnce()
                .filterNot { it.isArchived }
                .associateBy { it.id }
            val planned = source.orderedExercises
                .filterNot { it.isSkipped }
                .filter { it.exerciseId in activeExercisesById }
                .distinctBy { it.exerciseId }
            val toInsert = if (planned.isNotEmpty()) {
                planned.mapIndexed { index, item ->
                    SessionExerciseEntity(
                        sessionId = 0L,
                        exerciseId = item.exerciseId,
                        sortOrder = index,
                        plannedSets = if (deloadActive) Deload.reducedSets(item.plannedSets) else item.plannedSets,
                        repMin = item.repMin,
                        repMax = item.repMax,
                        note = item.note,
                        supersetGroup = item.supersetGroup,
                    )
                }
            } else {
                source.workingSets.map { it.exerciseId }.distinct()
                    .mapNotNull { exId -> activeExercisesById[exId] }
                    .mapIndexed { index, exercise ->
                        val setsCount = source.workingSets.count { it.exerciseId == exercise.id }.coerceAtLeast(1)
                        SessionExerciseEntity(
                            sessionId = 0L,
                            exerciseId = exercise.id,
                            sortOrder = index,
                            plannedSets = if (deloadActive) Deload.reducedSets(setsCount) else setsCount,
                            repMin = exercise.repMin,
                            repMax = exercise.repMax,
                        )
                    }
            }
            if (toInsert.isEmpty()) return@withTransaction null
            val validTemplateId = source.session.templateId?.takeIf { templateDao.withExercises(it) != null }
            val id = sessionDao.upsertSession(
                SessionEntity(
                    startedAt = startedAt,
                    templateId = validTemplateId,
                    title = source.session.title,
                    dayOfWeek = source.session.dayOfWeek,
                ),
            )
            toInsert.forEach { entry ->
                sessionDao.upsertSessionExercise(entry.copy(sessionId = id))
            }
            id
        }
        if (createdId != null) {
            notifyChanged()
            notifySessionActivity()
        }
        return createdId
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

    /** Меняет порядок упражнения в текущей тренировке (шаблон не затрагивается). */
    suspend fun moveSessionExercise(sessionExerciseId: Long, delta: Int): Boolean {
        if (delta == 0) return false
        val moved = db.withTransaction {
            val sessionId = sessionDao.sessionIdOfExercise(sessionExerciseId) ?: return@withTransaction false
            val items = sessionDao.withData(sessionId)?.sessionExercises
                ?.sortedBy { it.sortOrder }
                ?: return@withTransaction false
            val from = items.indexOfFirst { it.id == sessionExerciseId }
            val to = from + delta
            if (from !in items.indices || to !in items.indices) return@withTransaction false
            val reordered = items.toMutableList()
            val item = reordered.removeAt(from)
            reordered.add(to, item)
            reordered.forEachIndexed { index, entry ->
                sessionDao.setSessionExerciseOrder(entry.id, index)
            }
            true
        }
        if (moved) notifyChanged()
        return moved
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
        val replaced = db.withTransaction {
            val sessionId = sessionDao.sessionIdOfExercise(sessionExerciseId) ?: return@withTransaction false
            val exercises = sessionDao.withData(sessionId)?.sessionExercises ?: return@withTransaction false
            val current = exercises.firstOrNull { it.id == sessionExerciseId } ?: return@withTransaction false
            if (exercises.any { it.id != sessionExerciseId && it.exerciseId == newExerciseId }) {
                return@withTransaction false
            }
            val newExercise = exerciseDao.byId(newExerciseId) ?: return@withTransaction false
            sessionDao.upsertSessionExercise(
                current.copy(
                    exerciseId = newExerciseId,
                    repMin = newExercise.repMin,
                    repMax = newExercise.repMax,
                    note = "",
                    replacedFromExerciseId = current.replacedFromExerciseId ?: current.exerciseId,
                ),
            )
            true
        }
        if (replaced) notifyChanged()
        return replaced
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
        val id = db.withTransaction {
            val current = sessionDao.withData(sessionId) ?: return@withTransaction 0L
            if (current.session.finishedAt != null) return@withTransaction 0L
            val validSeId = sessionExerciseId?.takeIf { seId ->
                current.sessionExercises.any { it.id == seId }
            }
            sessionDao.upsertSet(
                SetLogEntity(
                    sessionId = sessionId,
                    sessionExerciseId = validSeId,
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
        }
        if (id > 0L) {
            notifyChanged()
            notifySessionActivity()
        }
        return id
    }

    suspend fun deleteSet(id: Long, deleteEmptyFinishedSession: Boolean = false) {
        val changed = db.withTransaction {
            val existing = sessionDao.setById(id) ?: return@withTransaction false
            sessionDao.deleteSet(id)
            if (deleteEmptyFinishedSession) {
                val updated = sessionDao.withData(existing.sessionId)
                if (updated != null && updated.session.finishedAt != null && updated.workingSets.isEmpty()) {
                    sessionDao.deleteSession(existing.sessionId)
                }
            }
            true
        }
        if (changed) {
            notifyChanged()
            notifySessionActivity()
        }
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

    /** Возвращает удалённый подход (отмена удаления) под новым id, если сессия ещё активна. */
    suspend fun restoreSet(set: SetLogEntity): Long {
        val id = db.withTransaction {
            val current = sessionDao.withData(set.sessionId) ?: return@withTransaction 0L
            if (current.session.finishedAt != null) return@withTransaction 0L
            val validSeId = set.sessionExerciseId?.takeIf { seId ->
                current.sessionExercises.any { it.id == seId }
            }
            sessionDao.upsertSet(set.copy(id = 0, sessionExerciseId = validSeId))
        }
        if (id > 0L) {
            notifyChanged()
            notifySessionActivity()
        }
        return id
    }

    /**
     * Завершает тренировку. Идемпотентна: если сессия уже завершена (`finishedAt != null`),
     * не перезаписывает её метаданные и возвращает false. Если рабочих подходов нет,
     * сессия удаляется и не попадает в историю, счётчики и серию.
     */
    suspend fun finishSession(
        sessionId: Long,
        note: String = "",
        feeling: String = "",
        finishedAt: Long = System.currentTimeMillis(),
    ): Boolean {
        val kept = db.withTransaction {
            val data = sessionDao.withData(sessionId) ?: return@withTransaction null
            if (data.session.finishedAt != null) return@withTransaction null
            if (data.workingSets.isEmpty()) {
                sessionDao.deleteSession(sessionId)
                return@withTransaction false
            }
            sessionDao.upsertSession(
                data.session.copy(
                    finishedAt = finishedAt.coerceAtLeast(data.session.startedAt),
                    note = note,
                    feeling = feeling,
                ),
            )
            true
        } ?: return false
        notifyChanged()
        notifySessionActivity()
        return kept
    }

    /** Отменяет активную тренировку, удаляя её упражнения и подходы. */
    suspend fun cancelSession(sessionId: Long) {
        sessionDao.deleteSession(sessionId)
        notifyChanged()
        notifySessionActivity()
    }

    suspend fun setSessionNote(sessionId: Long, note: String) {
        val session = sessionDao.withData(sessionId)?.session ?: return
        sessionDao.upsertSession(session.copy(note = note))
    }

    /** Обновляет заметку и самочувствие завершённой (или активной) тренировки. */
    suspend fun updateSessionMeta(sessionId: Long, note: String, feeling: String) {
        val session = sessionDao.withData(sessionId)?.session ?: return
        sessionDao.upsertSession(session.copy(note = note.trim(), feeling = feeling.trim()))
        notifyChanged()
    }

    suspend fun deleteSession(id: Long) {
        sessionDao.deleteSession(id)
        notifyChanged()
    }

    suspend fun sessionById(id: Long): SessionWithData? = sessionDao.withData(id)

    /**
     * Предыдущая завершённая тренировка того же шаблона. Для свободной тренировки
     * (без шаблона) ищет прошлую с тем же названием; если название шаблонное
     * «Тренировка», требует пересечение хотя бы по одному упражнению.
     */
    suspend fun previousSimilarSession(session: SessionEntity): SessionWithData? {
        val templateId = session.templateId
        if (templateId != null) {
            return sessionDao.previousFinishedByTemplate(
                templateId = templateId,
                excludeSessionId = session.id,
                beforeStartedAt = session.startedAt,
            )
        }
        val title = session.title.trim()
        if (title.isBlank()) return null
        val candidate = sessionDao.previousFinishedByTitle(
            title = title,
            excludeSessionId = session.id,
            beforeStartedAt = session.startedAt,
        ) ?: return null
        if (!title.equals("Тренировка", ignoreCase = true)) return candidate
        val currentExerciseIds = sessionDao.withData(session.id)
            ?.workingSets
            ?.mapTo(mutableSetOf()) { it.exerciseId }
            .orEmpty()
        if (currentExerciseIds.isEmpty()) return null
        val hasOverlap = candidate.workingSets.any { it.exerciseId in currentExerciseIds }
        return if (hasOverlap) candidate else null
    }

    /** Рабочие подходы прошлых завершённых тренировок только по выбранным упражнениям. */
    suspend fun historicalWorkingSetsForExercises(
        exerciseIds: List<Long>,
        excludeSessionId: Long,
        beforeStartedAt: Long = Long.MAX_VALUE,
    ): List<SetLogEntity> {
        if (exerciseIds.isEmpty()) return emptyList()
        return sessionDao.historicalWorkingSetsForExercises(exerciseIds, excludeSessionId, beforeStartedAt)
    }

    // ---------------------------------------------------------- питание

    fun nutritionEntries(epochDay: Long): Flow<List<NutritionEntryEntity>> =
        nutritionStore.entries(epochDay)

    fun nutritionRange(fromDay: Long, toDay: Long): Flow<List<NutritionEntryEntity>> =
        nutritionStore.range(fromDay, toDay)

    suspend fun nutritionEntriesOnce(epochDay: Long): List<NutritionEntryEntity> =
        nutritionStore.entriesOnce(epochDay)

    suspend fun addNutritionEntry(entry: NutritionEntryEntity): Long =
        nutritionStore.addEntry(entry)

    suspend fun updateNutritionEntry(entry: NutritionEntryEntity): Long =
        nutritionStore.updateEntry(entry)

    /** Копирует все записи питания (или один приём пищи) с одного дня на другой. */
    suspend fun copyNutritionDay(
        fromEpochDay: Long,
        toEpochDay: Long,
        mealFilter: String? = null,
    ): Int = nutritionStore.copyDay(fromEpochDay, toEpochDay, mealFilter)

    suspend fun deleteNutritionEntry(id: Long) = nutritionStore.deleteEntry(id)

    suspend fun clearNutrition() = nutritionStore.clear()

    // ---------------------------------------------------------- кэш продуктов

    suspend fun foodProductByBarcode(barcode: String): FoodProductEntity? =
        nutritionStore.productByBarcode(barcode)

    suspend fun deleteFoodProduct(id: Long) = nutritionStore.deleteProduct(id)

    suspend fun saveFoodProduct(product: FoodProductEntity): Long =
        nutritionStore.saveProduct(product)

    // ---------------------------------------------------------- вода и шаблоны блюд

    fun waterLogs(epochDay: Long): Flow<List<WaterLogEntity>> =
        nutritionStore.waterLogs(epochDay)

    suspend fun waterMlOnce(epochDay: Long): Int =
        nutritionStore.waterMlOnce(epochDay)

    suspend fun addWaterMl(epochDay: Long, deltaMl: Int) =
        nutritionStore.addWater(epochDay, deltaMl)

    suspend fun clearWaterDay(epochDay: Long) =
        nutritionStore.clearWaterDay(epochDay)

    suspend fun saveMealTemplate(
        id: Long,
        name: String,
        items: List<ru.gigagym.app.domain.MealTemplateItem>,
    ): Long = nutritionStore.saveMealTemplate(id, name, items)

    suspend fun deleteMealTemplate(id: Long) =
        nutritionStore.deleteMealTemplate(id)

    suspend fun logMealTemplate(
        template: MealTemplateEntity,
        epochDay: Long,
        multiplier: Double = 1.0,
    ): Int = nutritionStore.logMealTemplate(template, epochDay, multiplier)

    // ---------------------------------------------------------- фото прогресса

    suspend fun addProgressPhoto(
        epochDay: Long,
        photoPath: String,
        pose: String,
        note: String = "",
    ): Long {
        val id = progressPhotoDao.upsert(
            ProgressPhotoEntity(
                epochDay = epochDay,
                photoPath = photoPath,
                pose = pose,
                note = note.trim().take(200),
                createdAt = System.currentTimeMillis(),
            ),
        )
        notifyChanged()
        return id
    }

    suspend fun deleteProgressPhoto(id: Long): ProgressPhotoEntity? {
        val existing = progressPhotoDao.byId(id) ?: return null
        progressPhotoDao.delete(id)
        notifyChanged()
        return existing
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
