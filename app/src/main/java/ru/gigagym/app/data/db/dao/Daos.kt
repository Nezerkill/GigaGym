package ru.gigagym.app.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import ru.gigagym.app.data.db.entity.BodyWeightEntity
import ru.gigagym.app.data.db.entity.NutritionEntryEntity
import ru.gigagym.app.data.db.entity.FoodProductEntity
import ru.gigagym.app.data.db.entity.MealTemplateEntity
import ru.gigagym.app.data.db.entity.ProgressPhotoEntity
import ru.gigagym.app.data.db.entity.WaterLogEntity
import ru.gigagym.app.data.db.entity.TrainingProgramEntity
import ru.gigagym.app.data.db.entity.CardioLogEntity
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.PainMarkEntity
import ru.gigagym.app.data.db.entity.SessionEntity
import ru.gigagym.app.data.db.entity.SessionExerciseEntity
import ru.gigagym.app.data.db.entity.SetLogEntity
import ru.gigagym.app.data.db.entity.TemplateExerciseEntity
import ru.gigagym.app.data.db.entity.WorkoutTemplateEntity
import ru.gigagym.app.data.db.entity.GoalEntity
import ru.gigagym.app.data.db.entity.GoalCriterionEntity
import ru.gigagym.app.data.db.entity.BodyMeasurementEntity
import ru.gigagym.app.data.db.entity.GoalTestEntity
import ru.gigagym.app.data.db.entity.GoalStatusHistoryEntity
import ru.gigagym.app.data.db.relation.GoalWithCriteria
import ru.gigagym.app.data.db.relation.SessionWithData
import ru.gigagym.app.data.db.relation.TemplateWithExercises

@Dao
interface ExerciseDao {

    @Query("SELECT * FROM exercises ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<ExerciseEntity>>

    @Query("SELECT * FROM exercises ORDER BY name COLLATE NOCASE")
    suspend fun allOnce(): List<ExerciseEntity>

    @Query("SELECT * FROM exercises WHERE id = :id")
    fun observeById(id: Long): Flow<ExerciseEntity?>

    @Query("SELECT * FROM exercises WHERE id = :id")
    suspend fun byId(id: Long): ExerciseEntity?

    @Query("SELECT COUNT(*) FROM exercises")
    suspend fun count(): Int

    @Insert
    suspend fun insertAll(items: List<ExerciseEntity>): List<Long>

    @Upsert
    suspend fun upsert(exercise: ExerciseEntity): Long

    @Delete
    suspend fun delete(exercise: ExerciseEntity)

    @Query("UPDATE exercises SET isArchived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean)

    @Query("UPDATE exercises SET weightStepKg = :weightStepKg WHERE id = :id")
    suspend fun setWeightStep(id: Long, weightStepKg: Double)

    @Query("DELETE FROM exercises")
    suspend fun clear()

    @Query("UPDATE exercises SET machinePhotoPath = :path WHERE id = :id")
    suspend fun setMachinePhoto(id: Long, path: String?)

    @Query("UPDATE exercises SET techniquePhotoPath = :path WHERE id = :id")
    suspend fun setTechniquePhoto(id: Long, path: String?)

    @Query("SELECT * FROM pain_marks ORDER BY epochDay DESC, zone")
    fun observePainMarks(): Flow<List<PainMarkEntity>>

    @Query("SELECT * FROM pain_marks WHERE exerciseId = :exerciseId ORDER BY epochDay DESC, zone")
    fun observePainMarksFor(exerciseId: Long): Flow<List<PainMarkEntity>>

    @Query("SELECT * FROM pain_marks ORDER BY epochDay DESC, zone")
    suspend fun painMarksOnce(): List<PainMarkEntity>

    @Query("SELECT COUNT(*) FROM pain_marks WHERE exerciseId = :exerciseId AND epochDay = :epochDay AND zone = :zone")
    suspend fun countPainMark(exerciseId: Long, epochDay: Long, zone: String): Int

    @Upsert
    suspend fun upsertPainMark(mark: PainMarkEntity): Long

    @Query("DELETE FROM pain_marks WHERE exerciseId = :exerciseId AND epochDay = :epochDay AND zone = :zone")
    suspend fun deletePainMark(exerciseId: Long, epochDay: Long, zone: String)

    @Query("DELETE FROM pain_marks")
    suspend fun clearPainMarks()
}

@Dao
interface TemplateDao {

    @Transaction
    @Query(
        """
        SELECT * FROM workout_templates
        WHERE isArchived = 0
          AND (
            programId = (SELECT id FROM training_programs WHERE isActive = 1 LIMIT 1)
            OR NOT EXISTS (SELECT 1 FROM training_programs WHERE isActive = 1)
          )
        ORDER BY sortOrder, id
        """,
    )
    fun observeAll(): Flow<List<TemplateWithExercises>>

    /** Снимок всех шаблонов активной программы с упражнениями: виджет и разовые отчёты. */
    @Transaction
    @Query(
        """
        SELECT * FROM workout_templates
        WHERE isArchived = 0
          AND (
            programId = (SELECT id FROM training_programs WHERE isActive = 1 LIMIT 1)
            OR NOT EXISTS (SELECT 1 FROM training_programs WHERE isActive = 1)
          )
        ORDER BY sortOrder, id
        """,
    )
    suspend fun allWithExercisesOnce(): List<TemplateWithExercises>

    @Transaction
    @Query("SELECT * FROM workout_templates WHERE id = :id")
    suspend fun withExercises(id: Long): TemplateWithExercises?

    @Query(
        """
        SELECT * FROM workout_templates
        WHERE isArchived = 0
          AND (
            programId = (SELECT id FROM training_programs WHERE isActive = 1 LIMIT 1)
            OR NOT EXISTS (SELECT 1 FROM training_programs WHERE isActive = 1)
          )
        ORDER BY sortOrder, id
        """,
    )
    suspend fun templatesOnce(): List<WorkoutTemplateEntity>

    @Query("SELECT * FROM workout_templates WHERE programId = :programId AND isArchived = 0 ORDER BY sortOrder, id")
    suspend fun templatesForProgram(programId: Long): List<WorkoutTemplateEntity>

    @Query("DELETE FROM workout_templates WHERE programId = :programId")
    suspend fun deleteTemplatesForProgram(programId: Long)

    /** Все шаблоны, включая архивные: нужны для полного бэкапа. */
    @Query("SELECT * FROM workout_templates ORDER BY sortOrder, id")
    suspend fun allTemplatesOnce(): List<WorkoutTemplateEntity>

    @Query("SELECT * FROM template_exercises WHERE templateId = :templateId ORDER BY sortOrder")
    suspend fun items(templateId: Long): List<TemplateExerciseEntity>

    @Query("SELECT * FROM template_exercises ORDER BY templateId, sortOrder")
    suspend fun allItemsOnce(): List<TemplateExerciseEntity>

    @Query("SELECT * FROM template_exercises WHERE id = :id")
    suspend fun item(id: Long): TemplateExerciseEntity?

    @Upsert
    suspend fun upsertTemplate(template: WorkoutTemplateEntity): Long

    @Upsert
    suspend fun upsertItem(item: TemplateExerciseEntity): Long

    @Query("DELETE FROM workout_templates WHERE id = :id")
    suspend fun deleteTemplate(id: Long)

    @Query("DELETE FROM template_exercises WHERE id = :id")
    suspend fun deleteItem(id: Long)

    @Query("DELETE FROM template_exercises")
    suspend fun clearItems()

    @Query("DELETE FROM workout_templates")
    suspend fun clearTemplates()

    @Query("UPDATE template_exercises SET sortOrder = :order WHERE id = :id")
    suspend fun setItemOrder(id: Long, order: Int)

    @Query("UPDATE template_exercises SET exerciseId = :exerciseId, note = :note WHERE id = :id")
    suspend fun replaceExercise(id: Long, exerciseId: Long, note: String)

    @Query("UPDATE workout_templates SET dayOfWeek = :dayOfWeek WHERE id = :id")
    suspend fun setDay(id: Long, dayOfWeek: Int?)

    @Query("UPDATE workout_templates SET sortOrder = :order WHERE id = :id")
    suspend fun setTemplateOrder(id: Long, order: Int)
}

@Dao
interface SessionDao {

    @Transaction
    @Query("SELECT * FROM sessions ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<SessionWithData>>

    @Transaction
    @Query("SELECT * FROM sessions ORDER BY startedAt DESC")
    suspend fun allWithDataOnce(): List<SessionWithData>

    @Transaction
    @Query("SELECT * FROM sessions WHERE finishedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    fun observeActive(): Flow<SessionWithData?>

    @Transaction
    @Query("SELECT * FROM sessions WHERE finishedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    suspend fun activeOnce(): SessionWithData?

    @Transaction
    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun withData(id: Long): SessionWithData?

    @Query("SELECT * FROM sessions ORDER BY startedAt DESC")
    suspend fun allOnce(): List<SessionEntity>

    /** Только даты завершённых тренировок: для серии недель не нужны подходы. */
    @Query("SELECT startedAt FROM sessions WHERE finishedAt IS NOT NULL")
    suspend fun finishedStartTimesOnce(): List<Long>

    /** Тренировка за календарный день: виджету нужна одна, а не вся история. */
    @Transaction
    @Query("SELECT * FROM sessions WHERE startedAt >= :fromMillis AND startedAt < :toMillis ORDER BY startedAt DESC LIMIT 1")
    suspend fun betweenOnce(fromMillis: Long, toMillis: Long): SessionWithData?

    /** Предыдущая завершённая тренировка по тому же шаблону для сравнения на экране итога. */
    @Transaction
    @Query(
        """
        SELECT * FROM sessions
        WHERE templateId = :templateId
          AND id != :excludeSessionId
          AND finishedAt IS NOT NULL
          AND startedAt < :beforeStartedAt
        ORDER BY startedAt DESC
        LIMIT 1
        """,
    )
    suspend fun previousFinishedByTemplate(
        templateId: Long,
        excludeSessionId: Long,
        beforeStartedAt: Long,
    ): SessionWithData?

    /** Фолбэк поиска предыдущей тренировки по названию, если шаблон не привязан. */
    @Transaction
    @Query(
        """
        SELECT * FROM sessions
        WHERE title = :title
          AND id != :excludeSessionId
          AND finishedAt IS NOT NULL
          AND startedAt < :beforeStartedAt
        ORDER BY startedAt DESC
        LIMIT 1
        """,
    )
    suspend fun previousFinishedByTitle(
        title: String,
        excludeSessionId: Long,
        beforeStartedAt: Long,
    ): SessionWithData?

    /** Точечная выборка рабочих подходов прошлых завершённых тренировок по набору упражнений. */
    @Query(
        """
        SELECT l.* FROM set_logs l
        INNER JOIN sessions s ON s.id = l.sessionId
        WHERE l.exerciseId IN (:exerciseIds)
          AND l.isWarmup = 0
          AND l.isCompleted = 1
          AND s.finishedAt IS NOT NULL
          AND s.id != :excludeSessionId
          AND s.startedAt < :beforeStartedAt
        ORDER BY l.loggedAt ASC
        """,
    )
    suspend fun historicalWorkingSetsForExercises(
        exerciseIds: List<Long>,
        excludeSessionId: Long,
        beforeStartedAt: Long = Long.MAX_VALUE,
    ): List<SetLogEntity>

    @Upsert
    suspend fun upsertSession(session: SessionEntity): Long

    @Upsert
    suspend fun upsertSessionExercise(item: SessionExerciseEntity): Long

    @Query("SELECT sessionId FROM session_exercises WHERE id = :id")
    suspend fun sessionIdOfExercise(id: Long): Long?

    /** Пропуск упражнения только в этой тренировке; шаблон не затрагивается. */
    @Query("UPDATE session_exercises SET isSkipped = :skipped WHERE id = :id")
    suspend fun setSessionExerciseSkipped(id: Long, skipped: Boolean)

    @Query("UPDATE session_exercises SET note = :note WHERE id = :id")
    suspend fun setSessionExerciseNote(id: Long, note: String)

    @Query("UPDATE session_exercises SET sortOrder = :order WHERE id = :id")
    suspend fun setSessionExerciseOrder(id: Long, order: Int)

    @Query("DELETE FROM session_exercises WHERE id = :id")
    suspend fun deleteSessionExercise(id: Long)

    /** Убирает подходы удалённого упражнения, включая старые записи без sessionExerciseId. */
    @Query(
        """
        DELETE FROM set_logs
        WHERE sessionExerciseId = :id
           OR (
                sessionExerciseId IS NULL
                AND sessionId = (SELECT sessionId FROM session_exercises WHERE id = :id)
                AND exerciseId = (SELECT exerciseId FROM session_exercises WHERE id = :id)
           )
        """,
    )
    suspend fun deleteSetsForSessionExercise(id: Long)

    @Query("DELETE FROM sessions WHERE id = :id")
    suspend fun deleteSession(id: Long)

    @Upsert
    suspend fun upsertSet(set: SetLogEntity): Long

    @Query("SELECT * FROM set_logs WHERE id = :id")
    suspend fun setById(id: Long): SetLogEntity?

    @Query("DELETE FROM set_logs WHERE id = :id")
    suspend fun deleteSet(id: Long)

    @Query("SELECT * FROM session_exercises ORDER BY sessionId, sortOrder")
    suspend fun allSessionExercisesOnce(): List<SessionExerciseEntity>

    @Query("SELECT * FROM set_logs ORDER BY loggedAt DESC")
    suspend fun allSetsOnce(): List<SetLogEntity>

    @Query("DELETE FROM set_logs")
    suspend fun clearSets()

    @Query("DELETE FROM session_exercises")
    suspend fun clearSessionExercises()

    @Query("DELETE FROM sessions")
    suspend fun clearSessions()
}

@Dao
interface MetricsDao {

    @Query("SELECT * FROM body_weights ORDER BY epochDay")
    fun observeWeights(): Flow<List<BodyWeightEntity>>

    @Query("SELECT * FROM body_weights ORDER BY epochDay")
    suspend fun weightsOnce(): List<BodyWeightEntity>

    @Upsert
    suspend fun upsertWeight(weight: BodyWeightEntity): Long

    @Query("SELECT * FROM body_weights WHERE epochDay = :epochDay LIMIT 1")
    suspend fun weightByDay(epochDay: Long): BodyWeightEntity?

    @Query("DELETE FROM body_weights WHERE id = :id")
    suspend fun deleteWeight(id: Long)

    @Query("DELETE FROM body_weights")
    suspend fun clearWeights()

    @Query("DELETE FROM cardio_logs")
    suspend fun clearCardio()

    @Query("SELECT * FROM cardio_logs ORDER BY epochDay DESC")
    fun observeCardio(): Flow<List<CardioLogEntity>>

    @Query("SELECT * FROM cardio_logs ORDER BY epochDay DESC")
    suspend fun cardioOnce(): List<CardioLogEntity>

    @Upsert
    suspend fun upsertCardio(log: CardioLogEntity): Long

    @Query("DELETE FROM cardio_logs WHERE id = :id")
    suspend fun deleteCardio(id: Long)
}

@Dao
interface GoalDao {
    @Query("SELECT * FROM goals ORDER BY startEpochDay DESC, id DESC")
    fun observeGoals(): Flow<List<GoalEntity>>

    @Query("SELECT * FROM goals ORDER BY startEpochDay DESC, id DESC")
    suspend fun goalsOnce(): List<GoalEntity>

    @Transaction
    @Query("SELECT * FROM goals WHERE id = :id")
    fun observeGoalWithCriteria(id: Long): Flow<GoalWithCriteria?>

    @Transaction
    @Query("SELECT * FROM goals ORDER BY startEpochDay DESC, id DESC")
    fun observeGoalsWithCriteria(): Flow<List<GoalWithCriteria>>

    @Transaction
    @Query("SELECT * FROM goals WHERE id = :id")
    suspend fun goalWithCriteriaOnce(id: Long): GoalWithCriteria?

    @Upsert
    suspend fun upsertGoal(goal: GoalEntity): Long

    @Upsert
    suspend fun upsertCriterion(criterion: GoalCriterionEntity): Long

    @Query("DELETE FROM goal_criteria WHERE id = :id AND goalId = :goalId")
    suspend fun deleteCriterionForGoal(id: Long, goalId: Long)

    @Query("DELETE FROM goal_criteria WHERE id = :id")
    suspend fun deleteCriterion(id: Long)

    @Query("DELETE FROM goals WHERE id = :id")
    suspend fun deleteGoal(id: Long)

    @Upsert
    suspend fun upsertTest(test: GoalTestEntity): Long

    @Query("SELECT * FROM goal_tests WHERE criterionId = :criterionId ORDER BY epochDay DESC, id DESC")
    fun observeTestsForCriterion(criterionId: Long): Flow<List<GoalTestEntity>>

    @Query("SELECT * FROM goal_tests ORDER BY epochDay DESC, id DESC")
    fun observeAllTests(): Flow<List<GoalTestEntity>>

    @Query("UPDATE goals SET lastReviewedEpochDay = :epochDay WHERE id = :goalId")
    suspend fun updateReviewDate(goalId: Long, epochDay: Long): Int

    @Query("DELETE FROM goal_tests WHERE id = :id")
    suspend fun deleteTest(id: Long)

    @Insert
    suspend fun insertStatusHistory(history: GoalStatusHistoryEntity): Long

    @Query("SELECT * FROM goal_status_history WHERE goalId = :goalId ORDER BY epochDay, id")
    suspend fun statusHistory(goalId: Long): List<GoalStatusHistoryEntity>

    @Query("SELECT * FROM goal_criteria ORDER BY id")
    suspend fun criteriaOnce(): List<GoalCriterionEntity>

    @Query("SELECT * FROM goal_tests ORDER BY id")
    suspend fun testsOnce(): List<GoalTestEntity>

    @Query("SELECT * FROM goal_status_history ORDER BY id")
    suspend fun statusHistoryOnce(): List<GoalStatusHistoryEntity>

    @Query("DELETE FROM goal_tests")
    suspend fun clearTests()

    @Query("DELETE FROM goal_status_history")
    suspend fun clearStatusHistory()

    @Query("DELETE FROM goal_criteria")
    suspend fun clearCriteria()

    @Query("DELETE FROM goals")
    suspend fun clearGoals()
}

@Dao
interface BodyMeasurementDao {
    @Query("SELECT * FROM body_measurements ORDER BY epochDay DESC, type")
    fun observeAll(): Flow<List<BodyMeasurementEntity>>

    @Query("SELECT * FROM body_measurements WHERE epochDay = :epochDay AND type = :type LIMIT 1")
    suspend fun byDayAndType(epochDay: Long, type: String): BodyMeasurementEntity?

    @Upsert
    suspend fun upsert(measurement: BodyMeasurementEntity): Long

    @Query("DELETE FROM body_measurements WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM body_measurements ORDER BY epochDay DESC, type")
    suspend fun allOnce(): List<BodyMeasurementEntity>

    @Query("DELETE FROM body_measurements")
    suspend fun clear()
}

@Dao
interface NutritionDao {

    @Query("SELECT * FROM nutrition_entries WHERE epochDay = :epochDay ORDER BY id")
    fun observeDay(epochDay: Long): Flow<List<NutritionEntryEntity>>

    @Query("SELECT * FROM nutrition_entries ORDER BY epochDay DESC, id DESC")
    fun observeAll(): Flow<List<NutritionEntryEntity>>

    @Query("SELECT * FROM nutrition_entries WHERE epochDay >= :fromDay AND epochDay <= :toDay ORDER BY epochDay, id")
    fun observeRange(fromDay: Long, toDay: Long): Flow<List<NutritionEntryEntity>>

    @Query("SELECT * FROM nutrition_entries WHERE epochDay = :epochDay ORDER BY id")
    suspend fun dayOnce(epochDay: Long): List<NutritionEntryEntity>

    @Query("SELECT * FROM nutrition_entries ORDER BY epochDay, id")
    suspend fun allOnce(): List<NutritionEntryEntity>

    @Upsert
    suspend fun upsert(entry: NutritionEntryEntity): Long

    @Query("DELETE FROM nutrition_entries WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM nutrition_entries")
    suspend fun clear()
}

@Dao
interface TrainingProgramDao {

    @Query("SELECT * FROM training_programs ORDER BY id")
    fun observeAll(): Flow<List<TrainingProgramEntity>>

    @Query("SELECT * FROM training_programs ORDER BY id")
    suspend fun allOnce(): List<TrainingProgramEntity>

    @Query("SELECT * FROM training_programs WHERE isActive = 1 LIMIT 1")
    suspend fun activeOnce(): TrainingProgramEntity?

    @Query("SELECT * FROM training_programs WHERE id = :id")
    suspend fun byId(id: Long): TrainingProgramEntity?

    @Upsert
    suspend fun upsert(program: TrainingProgramEntity): Long

    @Query("UPDATE training_programs SET isActive = CASE WHEN id = :id THEN 1 ELSE 0 END")
    suspend fun setActive(id: Long)

    @Query("UPDATE training_programs SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM training_programs WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM training_programs")
    suspend fun clear()
}

@Dao
interface FoodProductDao {

    @Query("SELECT * FROM food_products ORDER BY updatedAt DESC, id DESC")
    fun observeAll(): Flow<List<FoodProductEntity>>

    @Query("SELECT * FROM food_products ORDER BY id")
    suspend fun allOnce(): List<FoodProductEntity>

    @Query("SELECT * FROM food_products WHERE barcode = :barcode LIMIT 1")
    suspend fun byBarcode(barcode: String): FoodProductEntity?

    @Upsert
    suspend fun upsert(product: FoodProductEntity): Long

    @Query("DELETE FROM food_products WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM food_products")
    suspend fun clear()
}

@Dao
interface ProgressPhotoDao {

    @Query("SELECT * FROM progress_photos ORDER BY epochDay DESC, createdAt DESC, id DESC")
    fun observeAll(): Flow<List<ProgressPhotoEntity>>

    @Query("SELECT * FROM progress_photos ORDER BY epochDay DESC, createdAt DESC, id DESC")
    suspend fun allOnce(): List<ProgressPhotoEntity>

    @Query("SELECT * FROM progress_photos WHERE id = :id")
    suspend fun byId(id: Long): ProgressPhotoEntity?

    @Upsert
    suspend fun upsert(photo: ProgressPhotoEntity): Long

    @Query("DELETE FROM progress_photos WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM progress_photos")
    suspend fun clear()
}

@Dao
interface WaterLogDao {

    @Query("SELECT * FROM water_logs WHERE epochDay = :epochDay ORDER BY createdAt DESC, id DESC")
    fun observeDay(epochDay: Long): Flow<List<WaterLogEntity>>

    @Query("SELECT * FROM water_logs WHERE epochDay = :epochDay ORDER BY createdAt DESC, id DESC")
    suspend fun dayOnce(epochDay: Long): List<WaterLogEntity>

    @Query("SELECT * FROM water_logs ORDER BY epochDay DESC, createdAt DESC, id DESC")
    suspend fun allOnce(): List<WaterLogEntity>

    @Upsert
    suspend fun upsert(log: WaterLogEntity): Long

    @Query("DELETE FROM water_logs WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM water_logs WHERE epochDay = :epochDay")
    suspend fun clearDay(epochDay: Long)

    @Query("DELETE FROM water_logs")
    suspend fun clear()
}

@Dao
interface MealTemplateDao {

    @Query("SELECT * FROM meal_templates ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<MealTemplateEntity>>

    @Query("SELECT * FROM meal_templates ORDER BY id")
    suspend fun allOnce(): List<MealTemplateEntity>

    @Upsert
    suspend fun upsert(template: MealTemplateEntity): Long

    @Query("DELETE FROM meal_templates WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM meal_templates")
    suspend fun clear()
}
