package ru.gigagym.app.ui.workout

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.SessionEntity
import ru.gigagym.app.data.db.entity.SetLogEntity
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings
import ru.gigagym.app.ui.theme.GigaGymTheme
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorkoutSummaryScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: AppDatabase
    private lateinit var repository: GymRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = GymRepository(db, AppSettings(context))
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun summaryScreenDisplaysMuscleMapPrsAndInteractiveShareStudio() {
        val sessionId = runBlocking {
            val benchId = repository.upsertExercise(
                ExerciseEntity(
                    name = "Жим лёжа",
                    muscleGroup = MuscleGroup.CHEST,
                    equipment = Equipment.BARBELL,
                    weightStepKg = 2.5,
                    repMin = 6,
                    repMax = 10,
                    restSeconds = 120,
                    instructions = "",
                ),
            )
            val prevStart = LocalDate.of(2026, 12, 20).atTime(18, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val prevId = db.sessionDao().upsertSession(
                SessionEntity(startedAt = prevStart, finishedAt = prevStart + 40 * 60_000L, title = "Грудь"),
            )
            db.sessionDao().upsertSet(
                SetLogEntity(sessionId = prevId, exerciseId = benchId, setNumber = 1, weightKg = 80.0, reps = 6, isCompleted = true, loggedAt = prevStart + 1000),
            )

            val start = LocalDate.of(2026, 12, 28).atTime(19, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val id = db.sessionDao().upsertSession(
                SessionEntity(
                    startedAt = start,
                    finishedAt = start + 45 * 60_000L,
                    title = "Грудь",
                    feeling = "Отлично",
                ),
            )
            db.sessionDao().upsertSet(
                SetLogEntity(sessionId = id, exerciseId = benchId, setNumber = 1, weightKg = 90.0, reps = 6, isCompleted = true, loggedAt = start + 1000),
            )
            id
        }

        val viewModel = WorkoutSummaryViewModel(repository, sessionId)
        composeRule.setContent {
            GigaGymTheme {
                WorkoutSummaryScreen(
                    viewModel = viewModel,
                    onDone = {},
                    onOpenHistory = {},
                    fromHistory = false,
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching { composeRule.onNodeWithText("Поделиться карточкой").assertIsDisplayed(); true }.getOrDefault(false)
        }
        composeRule.onNodeWithText("Самочувствие: Отлично").assertIsDisplayed()
        composeRule.onNodeWithText("Личный рекорд").assertIsDisplayed()
        composeRule.onNodeWithText("Поделиться карточкой").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching { composeRule.onNodeWithText("Карточка тренировки").assertIsDisplayed(); true }.getOrDefault(false)
        }
        composeRule.onNodeWithText("Сторис 9:16").performScrollTo().performClick()
        composeRule.onNodeWithText("Стикер").performScrollTo().performClick()
        composeRule.onNodeWithText("Прозрачный PNG удобно накладывать поверх фото или видео в Stories и Telegram.")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("В галерею").assertIsDisplayed()
        composeRule.onNodeWithText("Текстом").assertIsDisplayed()
    }

    @Test
    fun summaryFromHistoryShowsBackNavigationAndNotFoundFallback() {
        var backClicked = false
        val viewModel = WorkoutSummaryViewModel(repository, sessionId = 999_999L)
        composeRule.setContent {
            GigaGymTheme {
                WorkoutSummaryScreen(
                    viewModel = viewModel,
                    onDone = { backClicked = true },
                    onOpenHistory = {},
                    fromHistory = true,
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching { composeRule.onNodeWithText("Тренировка не найдена").assertIsDisplayed(); true }.getOrDefault(false)
        }
        composeRule.onNodeWithContentDescription("Назад").performClick()
        assertTrue(backClicked)
    }
}
