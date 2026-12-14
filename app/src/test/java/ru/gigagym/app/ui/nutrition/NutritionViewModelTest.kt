package ru.gigagym.app.ui.nutrition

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
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.nutrition.GeminiKeyStore
import ru.gigagym.app.data.nutrition.GeminiNutritionClient
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@OptIn(ExperimentalCoroutinesApi::class)
class NutritionViewModelTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: GymRepository
    private lateinit var settings: AppSettings
    private lateinit var keyStore: GeminiKeyStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settings = AppSettings(context)
        repository = GymRepository(db, settings)
        keyStore = GeminiKeyStore(context)
        keyStore.clear()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        db.close()
    }

    @Test
    fun `manual entry works without gemini key and updates daily totals`() = runBlocking {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val day = LocalDate.of(2026, 12, 10)
        val viewModel = NutritionViewModel(
            repository = repository,
            settings = settings,
            keyStore = keyStore,
            todayProvider = { day },
        )

        viewModel.addManual(
            meal = "BREAKFAST",
            name = "Овсянка",
            grams = 250.0,
            kcal = 220,
            proteinG = 8.0,
            fatG = 4.0,
            carbsG = 38.0,
        )

        val state = withTimeout(5_000) {
            viewModel.state.first { !it.loading && it.entries.isNotEmpty() }
        }
        assertEquals(220, state.kcal)
        assertEquals(8.0, state.proteinG, 0.001)
        assertEquals("Овсянка", state.entries.single().name)
    }

    @Test
    fun `analyze and addAnalyzed store items and refreshDate follows midnight`() = runBlocking {
        Dispatchers.setMain(Dispatchers.Unconfined)
        var currentDay = LocalDate.of(2026, 12, 10)
        keyStore.set("  test-key  ")
        assertTrue(keyStore.hasKey)
        assertEquals("test-key", keyStore.key)

        val gemini = GeminiNutritionClient(
            send = { _, _, _ ->
                buildJsonObject {
                    putJsonArray("candidates") {
                        addJsonObject {
                            putJsonObject("content") {
                                putJsonArray("parts") {
                                    addJsonObject {
                                        put(
                                            "text",
                                            """[{"name":"Курица","grams":200,"kcal":330,"protein":50,"fat":7,"carbs":0}]""",
                                        )
                                    }
                                }
                            }
                        }
                    }
                }.toString()
            },
        )
        val viewModel = NutritionViewModel(
            repository = repository,
            settings = settings,
            keyStore = keyStore,
            gemini = gemini,
            todayProvider = { currentDay },
        )

        viewModel.analyze("курица", "LUNCH")
        withTimeout(5_000) {
            viewModel.ai.first { it is NutritionAiState.Ready }
        }

        viewModel.addAnalyzed()
        val addedState = withTimeout(5_000) {
            viewModel.state.first { !it.loading && it.kcal == 330 }
        }
        assertEquals(NutritionAiState.Idle, viewModel.ai.value)
        assertEquals(1, addedState.entries.size)
        assertEquals(1, repository.nutritionEntriesOnce(currentDay.toEpochDay()).size)

        // После полуночи экран автоматически переходит на новый день.
        currentDay = currentDay.plusDays(1)
        viewModel.refreshDate()

        val nextDayState = withTimeout(5_000) {
            viewModel.state.first { !it.loading && it.date == currentDay }
        }
        assertTrue(nextDayState.isToday)
        assertTrue(nextDayState.entries.isEmpty())

        // Переключение на вчерашний день возвращает сохранённую запись.
        viewModel.previousDay()
        val prevState = withTimeout(5_000) {
            viewModel.state.first { !it.loading && it.date == currentDay.minusDays(1) }
        }
        assertFalse(prevState.isToday)
        assertEquals(330, prevState.kcal)
    }
}
