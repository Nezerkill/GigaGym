package ru.gigagym.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import ru.gigagym.app.data.db.dao.ExerciseDao
import ru.gigagym.app.data.db.dao.MetricsDao
import ru.gigagym.app.data.db.dao.SessionDao
import ru.gigagym.app.data.db.dao.TemplateDao
import ru.gigagym.app.data.db.dao.GoalDao
import ru.gigagym.app.data.db.dao.BodyMeasurementDao
import ru.gigagym.app.data.db.dao.FoodProductDao
import ru.gigagym.app.data.db.dao.MealTemplateDao
import ru.gigagym.app.data.db.dao.NutritionDao
import ru.gigagym.app.data.db.dao.ProgressPhotoDao
import ru.gigagym.app.data.db.dao.TrainingProgramDao
import ru.gigagym.app.data.db.dao.WaterLogDao
import ru.gigagym.app.data.db.entity.BodyWeightEntity
import ru.gigagym.app.data.db.entity.BodyMeasurementEntity
import ru.gigagym.app.data.db.entity.CardioLogEntity
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.FoodProductEntity
import ru.gigagym.app.data.db.entity.MealTemplateEntity
import ru.gigagym.app.data.db.entity.GoalEntity
import ru.gigagym.app.data.db.entity.GoalCriterionEntity
import ru.gigagym.app.data.db.entity.GoalStatusHistoryEntity
import ru.gigagym.app.data.db.entity.GoalTestEntity
import ru.gigagym.app.data.db.entity.PainMarkEntity
import ru.gigagym.app.data.db.entity.NutritionEntryEntity
import ru.gigagym.app.data.db.entity.ProgressPhotoEntity
import ru.gigagym.app.data.db.entity.WaterLogEntity
import ru.gigagym.app.data.db.entity.SessionEntity
import ru.gigagym.app.data.db.entity.SessionExerciseEntity
import ru.gigagym.app.data.db.entity.SetLogEntity
import ru.gigagym.app.data.db.entity.TemplateExerciseEntity
import ru.gigagym.app.data.db.entity.TrainingProgramEntity
import ru.gigagym.app.data.db.entity.WorkoutTemplateEntity

@Database(
    entities = [
        ExerciseEntity::class,
        WorkoutTemplateEntity::class,
        TrainingProgramEntity::class,
        TemplateExerciseEntity::class,
        SessionEntity::class,
        SessionExerciseEntity::class,
        SetLogEntity::class,
        PainMarkEntity::class,
        BodyWeightEntity::class,
        CardioLogEntity::class,
        GoalEntity::class,
        GoalCriterionEntity::class,
        BodyMeasurementEntity::class,
        GoalTestEntity::class,
        GoalStatusHistoryEntity::class,
        NutritionEntryEntity::class,
        FoodProductEntity::class,
        ProgressPhotoEntity::class,
        WaterLogEntity::class,
        MealTemplateEntity::class,
    ],
    version = 9,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun exerciseDao(): ExerciseDao
    abstract fun templateDao(): TemplateDao
    abstract fun trainingProgramDao(): TrainingProgramDao
    abstract fun sessionDao(): SessionDao
    abstract fun metricsDao(): MetricsDao
    abstract fun goalDao(): GoalDao
    abstract fun bodyMeasurementDao(): BodyMeasurementDao
    abstract fun nutritionDao(): NutritionDao
    abstract fun foodProductDao(): FoodProductDao
    abstract fun progressPhotoDao(): ProgressPhotoDao
    abstract fun waterLogDao(): WaterLogDao
    abstract fun mealTemplateDao(): MealTemplateDao

    companion object {
        const val NAME = "gigagym.db"
    }
}
