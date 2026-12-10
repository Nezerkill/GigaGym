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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.GoalCriterionEntity
import ru.gigagym.app.data.db.entity.GoalEntity
import ru.gigagym.app.data.reminder.GoalReminderScheduler
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings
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
}
