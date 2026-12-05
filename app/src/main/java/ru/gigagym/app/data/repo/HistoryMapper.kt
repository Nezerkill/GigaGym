package ru.gigagym.app.data.repo

import ru.gigagym.app.data.db.relation.SessionWithData
import ru.gigagym.app.domain.format
import ru.gigagym.app.domain.model.SessionResult
import ru.gigagym.app.domain.model.WorkSet
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

object HistoryMapper {

    fun toWorkSet(set: ru.gigagym.app.data.db.entity.SetLogEntity, timed: Boolean = false): WorkSet =
        WorkSet(
            weightKg = set.weightKg,
            reps = if (timed) 0 else set.reps,
            rir = set.rir,
            isWarmup = set.isWarmup,
            setNumber = set.setNumber,
            isTimed = timed,
            durationSeconds = if (timed && set.distanceMeters == null) {
                set.durationSeconds ?: set.reps
            } else {
                set.durationSeconds
            },
            distanceMeters = set.distanceMeters,
        )

    fun formatSet(set: WorkSet): String = when {
        set.distanceMeters != null -> "${set.distanceMeters.formatQuantity()} м"
        set.durationSeconds != null -> "${set.durationSeconds} с"
        else -> if (set.weightKg > 0.0) set.reps.toString() else "${set.reps} повт."
    }.let { quantity ->
        if (set.weightKg > 0.0) "${set.weightKg.formatKg()} кг × $quantity" else quantity
    }

    fun sessionDate(session: SessionWithData): LocalDate =
        Instant.ofEpochMilli(session.session.startedAt).atZone(ZoneId.systemDefault()).toLocalDate()

    fun toDomain(
        session: SessionWithData,
        timedExerciseIds: Set<Long> = emptySet(),
    ): SessionResult = SessionResult(
        sessionId = session.session.id,
        date = sessionDate(session),
        sets = session.sets.filter { it.isCompleted }.map {
            toWorkSet(it, it.exerciseId in timedExerciseIds)
        },
    )

    /** История по каждому упражнению, самые свежие тренировки первыми. */
    fun byExercise(
        sessions: List<SessionWithData>,
        timedExerciseIds: Set<Long> = emptySet(),
    ): Map<Long, List<SessionResult>> {
        val result = mutableMapOf<Long, MutableList<SessionResult>>()
        sessions.forEach { session ->
            val date = sessionDate(session)
            session.sets.filter { it.isCompleted }.groupBy { it.exerciseId }.forEach { (exerciseId, sets) ->
                result.getOrPut(exerciseId) { mutableListOf() } += SessionResult(
                    sessionId = session.session.id,
                    date = date,
                    sets = sets.map {
                        toWorkSet(it, exerciseId in timedExerciseIds)
                    },
                )
            }
        }
        return result.mapValues { (_, list) -> list.sortedByDescending { it.date } }
    }

    fun summary(sets: List<WorkSet>): String {
        val working = sets.filter { !it.isWarmup }
        if (working.isEmpty()) return "—"
        val meters = working.filter { it.distanceMeters != null }
        val seconds = working.filter { it.durationSeconds != null }
        if (meters.isNotEmpty() && seconds.isNotEmpty()) {
            return working.joinToString(", ") { set ->
                when {
                    set.distanceMeters != null -> "${set.distanceMeters.formatQuantity()} м"
                    set.durationSeconds != null -> "${set.durationSeconds} с"
                    else -> "${set.reps} повт."
                }
            }
        }
        if (meters.isNotEmpty()) {
            return meters.joinToString(", ") { it.distanceMeters!!.formatQuantity() } + " м"
        }
        if (seconds.isNotEmpty()) return seconds.joinToString(", ") { it.durationSeconds.toString() } + " с"
        val weight = working.maxOf { it.weightKg }
        val atWeight = working.filter { it.weightKg >= weight - 0.001 }
        val reps = atWeight.joinToString(", ") { it.reps.toString() }
        if (weight <= 0.0) return "$reps повт."
        return "${weight.formatKg()} кг × $reps"
    }
}

fun Double.formatKg(): String = this.format()

private fun Double.formatQuantity(): String = if (this % 1.0 == 0.0) toInt().toString() else formatKg()
