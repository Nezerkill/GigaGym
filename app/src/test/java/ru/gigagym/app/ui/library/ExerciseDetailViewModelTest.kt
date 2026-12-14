package ru.gigagym.app.ui.library

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.media.PhotoStore
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@OptIn(ExperimentalCoroutinesApi::class)
class ExerciseDetailViewModelTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: GymRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = GymRepository(db, AppSettings(context))
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        db.close()
    }

    @Test
    fun `history and record include only sets of the requested exercise`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val squatId = repository.upsertExercise(
            ExerciseEntity(
                name = "Приседания",
                muscleGroup = MuscleGroup.LEGS,
                equipment = Equipment.BARBELL,
                weightStepKg = 2.5,
                repMin = 5,
                repMax = 8,
                restSeconds = 150,
                instructions = "",
            ),
        )
        val curlId = repository.upsertExercise(
            ExerciseEntity(
                name = "Сгибание рук на бицепс",
                muscleGroup = MuscleGroup.ARMS,
                equipment = Equipment.DUMBBELL,
                weightStepKg = 1.0,
                repMin = 8,
                repMax = 12,
                restSeconds = 90,
                instructions = "",
            ),
        )
        val sessionId = repository.startSession(templateId = null)
        repository.addExerciseToSession(sessionId, squatId)
        repository.addExerciseToSession(sessionId, curlId)
        val items = repository.sessionById(sessionId)!!.sessionExercises
        repository.logSet(sessionId, items.first { it.exerciseId == squatId }.id, squatId, 1, 140.0, 5, null)
        repository.logSet(sessionId, items.first { it.exerciseId == curlId }.id, curlId, 1, 14.0, 10, null)
        repository.finishSession(sessionId)

        val viewModel = ExerciseDetailViewModel(repository, PhotoStore(context), curlId)
        val state = viewModel.state.first { !it.loading }

        assertNotNull(state.record)
        assertEquals(14.0, state.record!!.bestWeightKg, 0.001)
        assertEquals(1, state.history.size)
        assertEquals(1, state.history.single().sets.size)
        assertEquals("14 кг × 10", state.lastSummary)
    }
}
