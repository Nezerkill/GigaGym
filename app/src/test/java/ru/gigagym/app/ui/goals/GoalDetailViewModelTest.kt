package ru.gigagym.app.ui.goals

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.GoalCriterionEntity
import ru.gigagym.app.data.db.entity.GoalEntity
import ru.gigagym.app.data.db.entity.SessionEntity
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.reminder.GoalReminderScheduler
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class GoalDetailViewModelTest {
    @Test
    fun deleteRemovesGoalWithItsCriteria() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val repository = GymRepository(db, AppSettings(context))
            val goalId = repository.saveGoalWithCriteria(
                GoalEntity(title = "Удалить", description = "", startEpochDay = 1),
                listOf(
                    GoalCriterionEntity(
                        goalId = 0,
                        type = "MANUAL_TEST",
                        metricKey = "count",
                        condition = "AT_LEAST",
                        unit = "COUNT",
                        targetValue = 5.0,
                    ),
                ),
            )
            val viewModel = GoalDetailViewModel(repository, goalId, GoalReminderScheduler(context, repository))
            val deleted = CountDownLatch(1)
            val observer = CoroutineScope(dispatcher).launch {
                repository.goals.collect { goals -> if (goals.isEmpty()) deleted.countDown() }
            }
            try {
                viewModel.delete()

                assertTrue("goal was not deleted", deleted.await(5, TimeUnit.SECONDS))
            } finally {
                observer.cancel()
            }
        } finally {
            Dispatchers.resetMain()
            db.close()
        }
    }

    @Test
    fun includePreStartHistoryShiftsStartDateAndActivatesProgress() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val repository = GymRepository(db, AppSettings(context))
            val today = LocalDate.now().toEpochDay()
            val workoutDay = today - 3
            val exerciseId = repository.upsertExercise(
                ExerciseEntity(
                    name = "Становая тяга",
                    muscleGroup = MuscleGroup.BACK,
                    equipment = Equipment.BARBELL,
                    weightStepKg = 2.5,
                    repMin = 1,
                    repMax = 10,
                    restSeconds = 120,
                    instructions = "",
                ),
            )
            val startedAt = LocalDate.ofEpochDay(workoutDay)
                .atTime(12, 0)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
            val sessionId = db.sessionDao().upsertSession(SessionEntity(startedAt = startedAt, title = "Спина"))
            repository.logSet(
                sessionId = sessionId,
                sessionExerciseId = null,
                exerciseId = exerciseId,
                setNumber = 1,
                weightKg = 50.0,
                reps = 5,
                rir = null,
            )
            repository.finishSession(sessionId)

            val goalId = repository.saveGoalWithCriteria(
                GoalEntity(title = "body carrying", description = "", startEpochDay = today),
                listOf(
                    GoalCriterionEntity(
                        goalId = 0,
                        type = "EXERCISE",
                        exerciseId = exerciseId,
                        metricKey = "REPS",
                        condition = "AT_LEAST",
                        targetWeightKg = 100.0,
                        targetQuantity = 5.0,
                        targetSets = 1,
                        targetValue = 5.0,
                        unit = "REPS",
                    ),
                ),
            )
            val viewModel = GoalDetailViewModel(repository, goalId, GoalReminderScheduler(context, repository))
            val preStartLoaded = CountDownLatch(1)
            val shiftedLoaded = CountDownLatch(1)
            var preStartState: GoalDetailUiState? = null
            var shiftedState: GoalDetailUiState? = null
            val observer = CoroutineScope(dispatcher).launch {
                viewModel.state.collect { state ->
                    if (!state.loading && state.earliestPreStartEpochDay == workoutDay && preStartState == null) {
                        preStartState = state
                        preStartLoaded.countDown()
                    }
                    if (!state.loading && state.goal?.startEpochDay == workoutDay && state.progress == 50) {
                        shiftedState = state
                        shiftedLoaded.countDown()
                    }
                }
            }
            try {
                assertTrue("pre-start baseline was not detected", preStartLoaded.await(5, TimeUnit.SECONDS))
                assertEquals(0, preStartState!!.progress)
                assertNotNull(preStartState!!.criteria.single().baselinePoint)
                assertEquals(50, preStartState!!.criteria.single().baselinePoint!!.percent)

                viewModel.includePreStartHistory()

                assertTrue("start date did not shift to include pre-start workout", shiftedLoaded.await(5, TimeUnit.SECONDS))
                assertEquals(50, shiftedState!!.progress)
                assertNull(shiftedState!!.earliestPreStartEpochDay)
                assertNull(shiftedState!!.criteria.single().baselinePoint)
            } finally {
                observer.cancel()
            }
        } finally {
            Dispatchers.resetMain()
            db.close()
        }
    }
}
