package ru.gigagym.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.SessionEntity
import ru.gigagym.app.data.db.entity.SessionExerciseEntity
import ru.gigagym.app.data.db.entity.SetLogEntity
import ru.gigagym.app.data.db.relation.SessionWithData
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.model.RirLevel
import ru.gigagym.app.data.nutrition.GeminiKeyStore
import ru.gigagym.app.data.reminder.lastRepeatableSet
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings
import ru.gigagym.app.domain.SuggestionKind
import ru.gigagym.app.domain.WeightSuggestion
import ru.gigagym.app.ui.nutrition.NutritionViewModel
import ru.gigagym.app.ui.workout.SummaryLoadState
import ru.gigagym.app.ui.workout.WorkSetUi
import ru.gigagym.app.ui.workout.WorkoutItemUi
import ru.gigagym.app.ui.workout.WorkoutSummaryViewModel
import ru.gigagym.app.ui.workout.nextSupersetPartner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@OptIn(ExperimentalCoroutinesApi::class)
class IdeationFeaturesTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var settings: AppSettings
    private lateinit var repository: GymRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settings = AppSettings(context)
        repository = GymRepository(db, settings)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        db.close()
    }

    private suspend fun seedExercise(name: String, group: MuscleGroup = MuscleGroup.CHEST): Long =
        repository.upsertExercise(
            ExerciseEntity(
                name = name,
                muscleGroup = group,
                equipment = Equipment.BARBELL,
                weightStepKg = 2.5,
                repMin = 8,
                repMax = 12,
                restSeconds = 90,
                instructions = "",
            ),
        )

    @Test
    fun `edit completed workout updates meta and sets and repeatSession copies non-skipped exercises`() = runBlocking {
        val benchId = seedExercise("Жим лёжа")
        val rowId = seedExercise("Тяга штанги", MuscleGroup.BACK)

        val firstId = repository.startSession(templateId = null, date = LocalDate.of(2026, 12, 1))
        repository.addExerciseToSession(firstId, benchId)
        repository.addExerciseToSession(firstId, rowId)
        val items = repository.sessionById(firstId)!!.orderedExercises
        repository.setSessionExerciseSkipped(items[1].id, true)
        val setId = repository.logSet(firstId, items[0].id, benchId, 1, 60.0, 10, RirLevel.WITH_RESERVE)
        assertTrue(repository.finishSession(firstId, note = "Старая заметка", feeling = "Нормально"))

        repository.updateSessionMeta(firstId, note = "Новая заметка", feeling = "Бодро")
        assertTrue(repository.updateSet(setId, 65.0, 12, RirLevel.CLOSE, "Отлично"))

        val updated = repository.sessionById(firstId)!!
        assertEquals("Новая заметка", updated.session.note)
        assertEquals("Бодро", updated.session.feeling)
        assertEquals(65.0, updated.workingSets.single().weightKg, 0.001)
        assertEquals(12, updated.workingSets.single().reps)

        val repeatedId = repository.startSessionFromSession(firstId, date = LocalDate.of(2026, 12, 5))
        assertNotNull(repeatedId)
        val repeated = repository.sessionById(repeatedId!!)!!
        assertEquals(1, repeated.orderedExercises.size)
        assertEquals(benchId, repeated.orderedExercises.single().exerciseId)

        // Повторный запуск заблокирован, пока идёт активная сессия.
        val blocked = repository.startSessionFromSession(firstId, date = LocalDate.of(2026, 12, 6))
        assertNull(blocked)
    }

    @Test
    fun `summary compares volume with previous similar session and detects new PR`() = runBlocking {
        val benchId = seedExercise("Жим лёжа")

        val s1 = repository.startSession(templateId = null, date = LocalDate.of(2026, 12, 1))
        repository.addExerciseToSession(s1, benchId)
        val se1 = repository.sessionById(s1)!!.orderedExercises.single().id
        repository.logSet(s1, se1, benchId, 1, 60.0, 10, null) // 600 кг
        repository.finishSession(s1)

        val s2 = repository.startSession(templateId = null, date = LocalDate.of(2026, 12, 4))
        repository.addExerciseToSession(s2, benchId)
        val se2 = repository.sessionById(s2)!!.orderedExercises.single().id
        repository.logSet(s2, se2, benchId, 1, 70.0, 10, null) // 700 кг -> +100 кг, новый PR
        repository.finishSession(s2)

        val current = repository.sessionById(s2)!!
        val previous = repository.previousSimilarSession(current.session)
        assertNotNull(previous)
        assertEquals(s1, previous!!.session.id)

        val loadState = WorkoutSummaryViewModel.buildSummary(repository, s2)
        assertTrue(loadState is SummaryLoadState.Ready)
        val summary = (loadState as SummaryLoadState.Ready).data

        assertNotNull(summary.comparison)
        assertEquals(100.0, summary.comparison!!.deltaVolumeKg, 0.001)
        assertEquals(600.0, summary.comparison!!.previousVolumeKg, 0.001)
        assertEquals(100.0, summary.exercises.single().volumeDeltaKg!!, 0.001)
        assertTrue(summary.records >= 1)
    }

    @Test
    fun `nextSupersetPartner alternates within group and returns null when round is balanced`() {
        fun makeItem(id: Long, group: Int?, setsDone: Int) = WorkoutItemUi(
            sessionExerciseId = id,
            exercise = ExerciseEntity(
                id = id,
                name = "Упр $id",
                muscleGroup = MuscleGroup.ARMS,
                equipment = Equipment.DUMBBELL,
                weightStepKg = 2.0,
                repMin = 10,
                repMax = 12,
                restSeconds = 60,
                instructions = "",
            ),
            plannedSets = 3,
            repMin = 10,
            repMax = 12,
            note = "",
            sets = (1..setsDone).map { n ->
                WorkSetUi(
                    id = id * 10 + n,
                    setNumber = n,
                    weightKg = 10.0,
                    reps = 10,
                    rir = null,
                    isWarmup = false,
                )
            },
            suggestion = WeightSuggestion(null, SuggestionKind.FIRST_TIME, "", "", 10..12),
            lastSummary = null,
            restSeconds = 60,
            replacedFromName = null,
            startWeightKg = null,
            supersetGroup = group,
        )

        val a = makeItem(1, group = 1, setsDone = 0)
        val b = makeItem(2, group = 1, setsDone = 0)
        // Записываем 1-й подход A -> партнёр B (0 < 1) должен стать следующим.
        val partnerAfterA = nextSupersetPartner(listOf(a, b), a)
        assertEquals(2L, partnerAfterA?.sessionExerciseId)

        // Теперь у A уже 1 подход, записываем 1-й подход B -> раунд выровнен (1 и 1), нужен обычный отдых.
        val aDone1 = makeItem(1, group = 1, setsDone = 1)
        val partnerAfterB = nextSupersetPartner(listOf(aDone1, b), b)
        assertNull(partnerAfterB)

        // Обычное упражнение без суперсета -> null.
        val solo = makeItem(3, group = null, setsDone = 0)
        assertNull(nextSupersetPartner(listOf(solo), solo))
    }

    @Test
    fun `custom food product is saved and scales macros on quick add`() = runBlocking {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val day = LocalDate.of(2026, 12, 12)
        val vm = NutritionViewModel(
            repository = repository,
            settings = settings,
            keyStore = GeminiKeyStore(context),
            todayProvider = { day },
        )

        vm.saveCustomFoodProduct(
            name = "Творог 5%",
            brand = "Фермерский",
            kcalPer100g = 120,
            proteinPer100g = 18.0,
            fatPer100g = 5.0,
            carbsPer100g = 3.0,
            portionGrams = 200.0,
            meal = "BREAKFAST",
        )

        val state = withTimeout(5_000) {
            vm.state.first { !it.loading && it.savedProducts.isNotEmpty() && it.entries.isNotEmpty() }
        }
        val product = state.savedProducts.single()
        assertTrue(product.barcode.startsWith(NutritionViewModel.CUSTOM_PRODUCT_PREFIX))
        assertEquals(240, state.kcal)
        assertEquals(36.0, state.proteinG, 0.01)

        vm.deleteSavedProduct(product.id)
        val afterDelete = withTimeout(5_000) {
            vm.state.first { it.savedProducts.isEmpty() }
        }
        assertTrue(afterDelete.savedProducts.isEmpty())
    }

    @Test
    fun `lastRepeatableSet selects latest non-warmup set and ignores skipped exercises`() {
        val session = SessionEntity(id = 1, startedAt = 1_000L, title = "Тест")
        val seActive = SessionExerciseEntity(id = 10, sessionId = 1, exerciseId = 100, sortOrder = 0, plannedSets = 3, repMin = 8, repMax = 12)
        val seSkipped = SessionExerciseEntity(id = 11, sessionId = 1, exerciseId = 101, sortOrder = 1, plannedSets = 3, repMin = 8, repMax = 12, isSkipped = true)

        val empty = SessionWithData(session, listOf(seActive), emptyList())
        assertNull(lastRepeatableSet(empty))

        val sets = listOf(
            SetLogEntity(id = 1, sessionId = 1, sessionExerciseId = 10, exerciseId = 100, setNumber = 1, weightKg = 40.0, reps = 10, isWarmup = true, loggedAt = 5_000L),
            SetLogEntity(id = 2, sessionId = 1, sessionExerciseId = 10, exerciseId = 100, setNumber = 1, weightKg = 80.0, reps = 8, isWarmup = false, loggedAt = 2_000L),
            SetLogEntity(id = 3, sessionId = 1, sessionExerciseId = 11, exerciseId = 101, setNumber = 1, weightKg = 90.0, reps = 6, isWarmup = false, loggedAt = 6_000L),
        )
        val withSets = SessionWithData(session, listOf(seActive, seSkipped), sets)
        val picked = lastRepeatableSet(withSets)
        assertNotNull(picked)
        assertEquals(2L, picked!!.id)
    }
}
