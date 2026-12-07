package ru.gigagym.app.domain.model

import ru.gigagym.app.data.model.Progression
import ru.gigagym.app.data.model.RirLevel
import java.time.LocalDate

/** Один записанный подход, уже без привязки к Room. */
data class WorkSet(
    val weightKg: Double,
    val reps: Int,
    val rir: RirLevel? = null,
    val isWarmup: Boolean = false,
    val setNumber: Int = 0,
    /** Отдельная длительность; для старых строк HistoryMapper переносит сюда reps. */
    val isTimed: Boolean = false,
    val durationSeconds: Int? = null,
    val distanceMeters: Double? = null,
)

/** Результат одной тренировки по одному упражнению. */
data class SessionResult(
    val sessionId: Long,
    val date: LocalDate,
    val sets: List<WorkSet>,
) {
    val workingSets: List<WorkSet> get() = sets.filter { !it.isWarmup }
    val topWeightKg: Double? get() = workingSets.maxOfOrNull { it.weightKg }
    val totalVolumeKg: Double get() = workingSets.filter { it.isRepSet() }.sumOf { it.weightKg * it.reps }
}

fun WorkSet.isRepSet(): Boolean =
    !isTimed && durationSeconds == null && distanceMeters == null

/** Параметры упражнения, нужные подсказке веса. */
data class ExercisePlan(
    val exerciseId: Long,
    val name: String,
    val repMin: Int,
    val repMax: Int,
    val stepKg: Double,
    val plannedSets: Int = 3,
    val isTimed: Boolean = false,
    val progression: Progression = Progression.DOUBLE,
)
