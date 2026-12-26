package ru.gigagym.app.ui

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.FoodProductEntity
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.model.RirLevel
import ru.gigagym.app.data.nutrition.GeminiKeyStore
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings
import ru.gigagym.app.ui.nutrition.NutritionScreen
import ru.gigagym.app.ui.nutrition.NutritionViewModel
import ru.gigagym.app.ui.nutrition.SavedProductsDialog
import ru.gigagym.app.ui.today.BodySide
import ru.gigagym.app.ui.today.MuscleBodyDiagram
import ru.gigagym.app.ui.util.EditSetLogDialog
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@OptIn(ExperimentalCoroutinesApi::class)
class ComposeScreensSmokeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var db: AppDatabase? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        db?.close()
        db = null
        Dispatchers.resetMain()
    }

    @Test
    fun `muscle body diagram shows heatmap legend when heatmapSets provided`() {
        composeRule.setContent {
            MaterialTheme {
                MuscleBodyDiagram(
                    selected = null,
                    side = BodySide.FRONT,
                    onSelect = {},
                    heatmapSets = mapOf(
                        MuscleGroup.CHEST to 8,
                        MuscleGroup.LEGS to 14,
                    ),
                )
            }
        }

        composeRule.onNodeWithText("0").assertIsDisplayed()
        composeRule.onNodeWithText("1–5").assertIsDisplayed()
        composeRule.onNodeWithText("6–11").assertIsDisplayed()
        composeRule.onNodeWithText("12+ подх.").assertIsDisplayed()
    }

    @Test
    fun `edit set log dialog triggers confirm and delete callbacks`() {
        var confirmedWeight: Double? = null
        var confirmedReps: Int? = null
        var deleted = false

        composeRule.setContent {
            MaterialTheme {
                EditSetLogDialog(
                    initialWeightKg = 80.0,
                    initialReps = 8,
                    durationSeconds = null,
                    distanceMeters = null,
                    initialRir = RirLevel.CLOSE,
                    initialNote = "",
                    onDismiss = {},
                    onConfirm = { weight, reps, _, _, _ ->
                        confirmedWeight = weight
                        confirmedReps = reps
                    },
                    onDelete = { deleted = true },
                )
            }
        }

        composeRule.onNodeWithText("Исправить подход").assertIsDisplayed()
        composeRule.onNodeWithText("Сохранить").performClick()
        assertEquals(80.0, confirmedWeight!!, 0.001)
        assertEquals(8, confirmedReps)

        composeRule.onNodeWithText("Удалить подход").performScrollTo().performClick()
        assertTrue(deleted)
    }

    @Test
    fun `saved products dialog renders custom items and triggers selection`() {
        var pickedName: String? = null
        val products = listOf(
            FoodProductEntity(
                id = 1,
                barcode = "custom:1",
                name = "Протеин сывороточный",
                brand = "Optimum",
                kcalPer100g = 380,
                proteinPer100g = 78.0,
                fatPer100g = 4.0,
                carbsPer100g = 8.0,
                defaultGrams = 30.0,
            ),
        )

        composeRule.setContent {
            MaterialTheme {
                SavedProductsDialog(
                    products = products,
                    onDismiss = {},
                    onSelect = { pickedName = it.name },
                    onCreateNew = {},
                    onDelete = {},
                )
            }
        }

        composeRule.onNodeWithText("Мои продукты").assertIsDisplayed()
        composeRule.onNodeWithText("Протеин сывороточный", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Протеин сывороточный", substring = true).performClick()
        assertEquals("Протеин сывороточный", pickedName)
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-mdpi")
    fun `nutrition screen shows quick actions and expands gemini card on click`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        db = database
        val settings = AppSettings(context)
        val repository = GymRepository(database, settings)
        val viewModel = NutritionViewModel(
            repository = repository,
            settings = settings,
            keyStore = GeminiKeyStore(context),
            todayProvider = { LocalDate.of(2026, 12, 12) },
        )

        composeRule.setContent {
            MaterialTheme {
                NutritionScreen(
                    viewModel = viewModel,
                    onBack = null,
                    onOpenSettings = {},
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Штрихкод").assertIsDisplayed()
        composeRule.onNodeWithText("Вручную").assertIsDisplayed()
        composeRule.onNodeWithText("Мои продукты").assertIsDisplayed()
        composeRule.onNodeWithText("Оценка через Gemini").performClick()
        composeRule.onNodeWithText("Оценить").assertIsDisplayed()
    }

    @Test
    fun `weight step dialog lets user pick preset and confirms new step`() {
        var confirmed: Double? = null
        composeRule.setContent {
            MaterialTheme {
                ru.gigagym.app.ui.util.WeightStepDialog(
                    initialKg = 2.5,
                    exerciseName = "Жим лёжа",
                    onDismiss = {},
                    onConfirm = { confirmed = it },
                )
            }
        }

        composeRule.onNodeWithText("Шаг веса · Жим лёжа").assertIsDisplayed()
        composeRule.onNodeWithText("5 кг").performClick()
        composeRule.onNodeWithText("Сохранить").performClick()
        assertEquals(5.0, confirmed!!, 0.0001)
    }
}
