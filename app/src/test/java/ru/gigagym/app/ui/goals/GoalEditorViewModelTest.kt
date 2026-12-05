package ru.gigagym.app.ui.goals

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class GoalEditorViewModelTest {
    @Test
    fun missingPositiveGoalIdCannotBeSavedAsANewGoalAndProvidesRecoveryState() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val repository = GymRepository(db, AppSettings(context))
            val viewModel = GoalEditorViewModel(repository, goalId = 9_999L)
            val loaded = CountDownLatch(1)
            val loadObserver = CoroutineScope(dispatcher).launch {
                viewModel.state.collect { if (!it.loading) loaded.countDown() }
            }
            assertTrue("view model did not finish loading", loaded.await(5, TimeUnit.SECONDS))
            loadObserver.cancel()

            assertTrue(viewModel.state.value.missingGoal)
            assertTrue(viewModel.state.value.missingGoalMessage?.isNotBlank() == true)
            assertFalse(viewModel.state.value.saved)

            viewModel.updateDraft {
                it.copy(
                    title = "Не создавать",
                    criteria = listOf(
                        GoalCriterionDraft(
                            type = "MANUAL_TEST",
                            metricKey = "count",
                            unit = "COUNT",
                            targetValue = "5",
                        ),
                    ),
                )
            }
            viewModel.save()
            val settled = CountDownLatch(1)
            val saveObserver = CoroutineScope(dispatcher).launch {
                viewModel.state.collect { if (!it.loading && !it.saving) settled.countDown() }
            }
            assertTrue("save did not settle", settled.await(5, TimeUnit.SECONDS))
            saveObserver.cancel()

            assertFalse(viewModel.state.value.saved)
            assertTrue(
                "expected missing-goal error, state=${viewModel.state.value}",
                viewModel.state.value.saveError?.contains("не найдена", ignoreCase = true) == true,
            )
            assertTrue(repository.goals.first().isEmpty())
        } finally {
            Dispatchers.resetMain()
            db.close()
        }
    }
}
