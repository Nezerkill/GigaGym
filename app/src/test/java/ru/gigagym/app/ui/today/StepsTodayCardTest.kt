package ru.gigagym.app.ui.today

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.gigagym.app.ui.theme.GigaGymTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StepsTodayCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `StepsToday корректно считает прогресс, проценты и выполнение цели`() {
        val disconnected = StepsToday(steps = null, target = 10_000)
        assertEquals(0f, disconnected.progress, 0.001f)
        assertEquals(0, disconnected.percent)
        assertFalse(disconnected.reachedGoal)

        val partial = StepsToday(steps = 6_420, target = 10_000)
        assertEquals(0.642f, partial.progress, 0.001f)
        assertEquals(64, partial.percent)
        assertFalse(partial.reachedGoal)

        val overGoal = StepsToday(steps = 12_500, target = 10_000)
        assertEquals(1f, overGoal.progress, 0.001f)
        assertEquals(125, overGoal.percent)
        assertTrue(overGoal.reachedGoal)
    }

    @Test
    fun `плашка шагов показывает число, цель и процент в кольце`() {
        var clicked = false
        composeRule.setContent {
            GigaGymTheme {
                StepsTodayCard(
                    stepsToday = StepsToday(steps = 7_500, target = 10_000),
                    onClick = { clicked = true },
                )
            }
        }

        composeRule.onNodeWithText("Шаги").assertIsDisplayed()
        composeRule.onNodeWithText("7\u00A0500").assertIsDisplayed()
        composeRule.onNodeWithText("из 10\u00A0000 шагов").assertIsDisplayed()
        composeRule.onNodeWithText("75%").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Шаги: 7500 из 10000, 75 процентов")
            .assertIsDisplayed()

        composeRule.onNodeWithText("Шаги").performClick()
        assertTrue(clicked)
    }

    @Test
    fun `при достижении цели показывается статус выполнения`() {
        composeRule.setContent {
            GigaGymTheme {
                StepsTodayCard(
                    stepsToday = StepsToday(steps = 10_500, target = 10_000),
                    onClick = {},
                )
            }
        }

        composeRule.onNodeWithText("10\u00A0500").assertIsDisplayed()
        composeRule.onNodeWithText("Цель 10\u00A0000 выполнена").assertIsDisplayed()
        composeRule.onNodeWithText("105%").assertIsDisplayed()
    }
}
