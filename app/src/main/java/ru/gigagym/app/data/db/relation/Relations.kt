package ru.gigagym.app.data.db.relation

import androidx.room.Embedded
import androidx.room.Relation
import ru.gigagym.app.data.db.entity.SessionEntity
import ru.gigagym.app.data.db.entity.SessionExerciseEntity
import ru.gigagym.app.data.db.entity.SetLogEntity
import ru.gigagym.app.data.db.entity.GoalEntity
import ru.gigagym.app.data.db.entity.GoalCriterionEntity
import ru.gigagym.app.data.db.entity.TemplateExerciseEntity
import ru.gigagym.app.data.db.entity.WorkoutTemplateEntity

data class TemplateWithExercises(
    @Embedded val template: WorkoutTemplateEntity,
    @Relation(parentColumn = "id", entityColumn = "templateId")
    val items: List<TemplateExerciseEntity>,
) {
    val sortedItems: List<TemplateExerciseEntity> get() = items.sortedBy { it.sortOrder }
}

data class SessionWithData(
    @Embedded val session: SessionEntity,
    @Relation(parentColumn = "id", entityColumn = "sessionId")
    val sessionExercises: List<SessionExerciseEntity>,
    @Relation(parentColumn = "id", entityColumn = "sessionId")
    val sets: List<SetLogEntity>,
) {
    val orderedExercises: List<SessionExerciseEntity> get() = sessionExercises.sortedBy { it.sortOrder }
    val workingSets: List<SetLogEntity> get() = sets.filter { it.isCompleted && !it.isWarmup }
}

data class GoalWithCriteria(
    @Embedded val goal: GoalEntity,
    @Relation(parentColumn = "id", entityColumn = "goalId")
    val criteria: List<GoalCriterionEntity>,
)
