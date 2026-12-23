package ru.gigagym.app.data.repo

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.GoalCriterionEntity
import ru.gigagym.app.data.db.entity.GoalEntity
import ru.gigagym.app.data.db.entity.GoalStatusHistoryEntity
import ru.gigagym.app.data.db.entity.GoalTestEntity
import ru.gigagym.app.data.db.relation.GoalWithCriteria

/** Доменный стор целей, критериев, тестов и истории статусов. */
internal class GoalStore(
    private val db: AppDatabase,
    private val notifyChanged: () -> Unit,
) {
    private val goalDao = db.goalDao()

    val goals: Flow<List<GoalEntity>> = goalDao.observeGoals()
    val goalsWithCriteria: Flow<List<GoalWithCriteria>> = goalDao.observeGoalsWithCriteria()
    val goalTests: Flow<List<GoalTestEntity>> = goalDao.observeAllTests()

    fun goalWithCriteria(id: Long): Flow<GoalWithCriteria?> = goalDao.observeGoalWithCriteria(id)
    suspend fun goalWithCriteriaOnce(id: Long): GoalWithCriteria? = goalDao.goalWithCriteriaOnce(id)
    suspend fun goalsOnce(): List<GoalEntity> = goalDao.goalsOnce()

    suspend fun markReviewed(goalId: Long, epochDay: Long): Boolean {
        val updated = goalDao.updateReviewDate(goalId, epochDay) > 0
        if (updated) notifyChanged()
        return updated
    }

    suspend fun saveGoal(goal: GoalEntity): Long {
        val id = goalDao.upsertGoal(goal)
        notifyChanged()
        return if (id > 0) id else goal.id
    }

    suspend fun saveGoalWithCriteria(goal: GoalEntity, criteria: List<GoalCriterionEntity>): Long {
        val id = db.withTransaction {
            val previous = if (goal.id > 0) goalDao.goalWithCriteriaOnce(goal.id) else null
            val savedGoalId = goalDao.upsertGoal(goal).takeIf { goal.id <= 0 } ?: goal.id
            val ownedIds = previous?.criteria?.mapTo(mutableSetOf()) { it.id }.orEmpty()
            val retainedIds = criteria.mapNotNull { it.id.takeIf(ownedIds::contains) }.toSet()
            previous?.criteria.orEmpty()
                .filterNot { it.id in retainedIds }
                .forEach { goalDao.deleteCriterionForGoal(it.id, savedGoalId) }
            criteria.forEach { criterion ->
                val safeId = criterion.id.takeIf(ownedIds::contains) ?: 0L
                goalDao.upsertCriterion(criterion.copy(id = safeId, goalId = savedGoalId))
            }
            savedGoalId
        }
        notifyChanged()
        return id
    }

    suspend fun saveCriterion(criterion: GoalCriterionEntity): Long {
        val id = goalDao.upsertCriterion(criterion)
        notifyChanged()
        return if (id > 0) id else criterion.id
    }

    suspend fun deleteCriterion(id: Long) {
        goalDao.deleteCriterion(id)
        notifyChanged()
    }

    suspend fun deleteGoal(id: Long) {
        db.withTransaction { goalDao.deleteGoal(id) }
        notifyChanged()
    }

    suspend fun transitionStatus(goalId: Long, status: String, epochDay: Long): Boolean {
        val changed = db.withTransaction {
            val goal = goalDao.goalWithCriteriaOnce(goalId)?.goal ?: return@withTransaction false
            if (goal.status == status) return@withTransaction false
            goalDao.upsertGoal(
                goal.copy(
                    status = status,
                    achievedAtEpochDay = if (status == "ACHIEVED") epochDay else goal.achievedAtEpochDay,
                    lastReviewedEpochDay = if (status == "ACTIVE") epochDay else goal.lastReviewedEpochDay,
                ),
            )
            goalDao.insertStatusHistory(
                GoalStatusHistoryEntity(goalId = goalId, status = status, epochDay = epochDay),
            )
            true
        }
        if (changed) notifyChanged()
        return changed
    }

    suspend fun saveTest(test: GoalTestEntity): Long {
        val id = goalDao.upsertTest(test)
        notifyChanged()
        return if (id > 0) id else test.id
    }

    fun testsForCriterion(criterionId: Long): Flow<List<GoalTestEntity>> =
        goalDao.observeTestsForCriterion(criterionId)

    suspend fun deleteTest(id: Long) {
        goalDao.deleteTest(id)
        notifyChanged()
    }

    suspend fun recordStatus(history: GoalStatusHistoryEntity): Long {
        val id = goalDao.insertStatusHistory(history)
        notifyChanged()
        return id
    }

    suspend fun statusHistory(goalId: Long): List<GoalStatusHistoryEntity> =
        goalDao.statusHistory(goalId)
}
