package ru.gigagym.app.ui.history

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.SetLogEntity
import ru.gigagym.app.data.db.relation.SessionWithData
import ru.gigagym.app.data.model.RirLevel
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.repo.HistoryMapper
import ru.gigagym.app.data.seed.ExerciseAliases
import ru.gigagym.app.domain.ExerciseRecord
import ru.gigagym.app.domain.Metrics
import ru.gigagym.app.domain.format
import ru.gigagym.app.domain.model.SessionResult
import ru.gigagym.app.domain.model.WorkSet
import ru.gigagym.app.util.Dates
import java.time.LocalDate
import java.time.YearMonth

/** Один подход в раскрытой тренировке: «80 кг × 8» и отметка запаса, если она есть. */
@Immutable
data class SetLineUi(
    val text: String,
    val rir: String?,
    val id: Long = 0L,
    val weightKg: Double = 0.0,
    val reps: Int = 0,
    val durationSeconds: Int? = null,
    val distanceMeters: Double? = null,
    val rirLevel: RirLevel? = null,
    val note: String = "",
    val isWarmup: Boolean = false,
)

/** Результат упражнения внутри завершённой тренировки. */
@Immutable
data class ExerciseResultUi(
    val exerciseId: Long,
    val name: String,
    val working: List<SetLineUi>,
    val warmups: List<SetLineUi>,
    val volumeKg: Double,
    val timed: Boolean = false,
) {
    val workingSets: Int get() = working.size
}

/** Завершённая тренировка для карточки в списке выбранного дня. */
@Immutable
data class SessionUi(
    val id: Long,
    val date: LocalDate,
    val title: String,
    val displayTime: String,
    val durationMinutes: Int,
    val volumeKg: Double,
    val workingSets: Int,
    val exercises: List<ExerciseResultUi>,
    val note: String,
    val feeling: String,
)

@Immutable
data class ExerciseFilterOption(val id: Long, val name: String)

/** Месяц в режиме списка: заголовок и его тренировки. */
@Immutable
data class MonthSessionsUi(
    val month: YearMonth,
    val title: String,
    val sessions: List<SessionUi>,
)

/** Режим истории, фильтр по упражнению и поисковый запрос переключаются вместе. */
@Immutable
data class HistoryListOptions(
    val listMode: Boolean = false,
    val exerciseId: Long? = null,
    val query: String = "",
)

/** Ячейка календаря: null — пустая клетка до/после дней месяца. */
@Immutable
data class HistoryDayCell(
    val date: LocalDate?,
    val hasSession: Boolean = false,
    val selected: Boolean = false,
    val today: Boolean = false,
)

/** Блок «История упражнения», если экран открыт из карточки упражнения. */
@Immutable
data class ExerciseFocusUi(
    val exerciseId: Long,
    val name: String,
    val lastSummary: String,
    val lastDate: LocalDate?,
    val record: ExerciseRecord?,
    /** Максимальный рабочий вес по тренировкам, старые → новые. */
    val points: List<Float>,
    /** Даты точек [points] в том же порядке. */
    val pointDates: List<LocalDate>,
    val sessionCount: Int,
)

@Immutable
data class HistoryUiState(
    val loading: Boolean = true,
    val month: YearMonth = YearMonth.now(),
    val selectedDate: LocalDate = LocalDate.now(),
    val weeks: List<List<HistoryDayCell>> = emptyList(),
    val selectedSessions: List<SessionUi> = emptyList(),
    val exerciseFocus: ExerciseFocusUi? = null,
    val monthSessionCount: Int = 0,
    val listMode: Boolean = false,
    val filterExerciseId: Long? = null,
    val query: String = "",
    val filterOptions: List<ExerciseFilterOption> = emptyList(),
    val months: List<MonthSessionsUi> = emptyList(),
    val hasActiveSession: Boolean = false,
) {
    val monthTitle: String get() = Dates.monthTitle(month.atDay(1))
}

class HistoryViewModel(
    private val repository: GymRepository,
    private val focusExerciseId: Long = -1L,
) : ViewModel() {

    private val month = MutableStateFlow(YearMonth.now())
    private val selectedDate = MutableStateFlow(LocalDate.now())
    private val listOptions = MutableStateFlow(HistoryListOptions())

    // Раскрытие карточки живёт в UI: пересчитывать всю историю из-за одного
    // тапа не нужно, а без этого combine заново строил календарь и все карточки.
    val state: StateFlow<HistoryUiState> = combine(
        repository.sessions,
        repository.exercises,
        month,
        selectedDate,
        listOptions,
    ) { sessions, exercises, currentMonth, selected, options ->
        build(sessions, exercises, currentMonth, selected, options)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryUiState())

    fun selectDate(date: LocalDate) {
        selectedDate.value = date
        val target = YearMonth.from(date)
        if (month.value != target) month.value = target
    }

    fun previousMonth() = shiftMonth(-1)

    fun nextMonth() = shiftMonth(1)

    fun setListMode(enabled: Boolean) {
        listOptions.value = listOptions.value.copy(listMode = enabled)
    }

    fun setExerciseFilter(exerciseId: Long?) {
        listOptions.value = listOptions.value.copy(exerciseId = exerciseId)
    }

    /** Поиск по названию упражнения или тренировки в режиме списка. */
    fun setQuery(query: String) {
        listOptions.value = listOptions.value.copy(query = query)
    }

    /** Сбрасывает фильтр и поиск, когда в списке ничего не нашлось. */
    fun clearFilters() {
        listOptions.value = listOptions.value.copy(exerciseId = null, query = "")
    }

    /** Удаляет завершённую тренировку со всеми подходами: ошибочную запись надо уметь убрать. */
    fun deleteSession(sessionId: Long) {
        viewModelScope.launch { repository.deleteSession(sessionId) }
    }

    /** Исправляет подход завершённой тренировки прямо из «Истории». */
    fun updateSet(
        setId: Long,
        weightKg: Double,
        reps: Int,
        distanceMeters: Double?,
        rir: RirLevel?,
        note: String,
    ) {
        viewModelScope.launch {
            repository.updateSet(setId, weightKg, reps, rir, note, distanceMeters)
        }
    }

    /** Удаляет ошибочный подход из завершённой тренировки; пустую тренировку также убирает. */
    fun deleteSet(setId: Long) {
        viewModelScope.launch { repository.deleteSet(setId, deleteEmptyFinishedSession = true) }
    }

    /** Обновляет заметку и самочувствие завершённой тренировки. */
    fun updateSessionMeta(sessionId: Long, note: String, feeling: String) {
        viewModelScope.launch { repository.updateSessionMeta(sessionId, note, feeling) }
    }

    /** Повторяет прошлую тренировку, создавая новую активную сессию с тем же составом. */
    fun repeatSession(sourceSessionId: Long, onResult: (started: Boolean) -> Unit) {
        viewModelScope.launch {
            val id = repository.startSessionFromSession(sourceSessionId)
            onResult(id != null)
        }
    }

    /**
     * При смене месяца стараемся сохранить выбранный день, иначе берём сегодня,
     * если он попал в новый месяц, иначе первое число.
     */
    private fun shiftMonth(delta: Long) {
        val target = month.value.plusMonths(delta)
        month.value = target
        val selected = selectedDate.value
        val today = LocalDate.now()
        selectedDate.value = when {
            YearMonth.from(selected) == target -> selected
            YearMonth.from(today) == target -> today
            else -> target.atDay(1)
        }
    }

    private fun build(
        sessions: List<SessionWithData>,
        exercises: List<ExerciseEntity>,
        currentMonth: YearMonth,
        selected: LocalDate,
        options: HistoryListOptions,
    ): HistoryUiState {
        // Активная тренировка (finishedAt == null) в историю и календарь не попадает.
        val dated = sessions
            .filter { it.session.finishedAt != null }
            .map { it to HistoryMapper.sessionDate(it) }
        val byDate = dated.groupBy({ it.second }, { it.first })
        val exerciseById = exercises.associateBy { it.id }
        val today = LocalDate.now()

        val selectedSessions = byDate[selected].orEmpty()
            .sortedBy { it.session.startedAt }
            .map { toSessionUi(it, exerciseById) }

        // Режим списка: все завершённые тренировки по месяцам, с необязательным
        // фильтром по упражнению и поиском по названию упражнения/тренировки.
        val query = options.query.trim()
        val filtered = dated
            .filter { (session, _) ->
                val byExercise = options.exerciseId == null ||
                    session.sets.any { it.exerciseId == options.exerciseId && it.isCompleted }
                val names = session.sets
                    .mapNotNull { exerciseById[it.exerciseId]?.name }
                    .distinct()
                val byQuery = query.isEmpty() ||
                    matchesSearch(query, session.session.title) ||
                    names.any { ExerciseAliases.matches(it, query) }
                byExercise && byQuery
            }
            .sortedByDescending { it.first.session.startedAt }
            .map { (session, date) -> toSessionUi(session, exerciseById, date) }
        val months = filtered
            .groupBy { YearMonth.from(it.date) }
            .entries
            .sortedByDescending { it.key }
            .map { (month, list) ->
                MonthSessionsUi(month, Dates.monthTitle(month.atDay(1)), list)
            }
        val usedExerciseIds = HashSet<Long>()
        dated.forEach { (session, _) ->
            session.sets.forEach { set ->
                if (set.isCompleted) usedExerciseIds.add(set.exerciseId)
            }
        }
        val filterOptions = exercises
            .filter { it.id in usedExerciseIds }
            .sortedBy { it.name }
            .map { ExerciseFilterOption(it.id, it.name) }

        return HistoryUiState(
            loading = false,
            month = currentMonth,
            selectedDate = selected,
            weeks = buildWeeks(currentMonth, byDate.keys, selected, today),
            selectedSessions = selectedSessions,
            exerciseFocus = if (focusExerciseId > 0) {
                buildFocus(focusExerciseId, dated, exerciseById)
            } else {
                null
            },
            monthSessionCount = dated.count { YearMonth.from(it.second) == currentMonth },
            listMode = options.listMode,
            filterExerciseId = options.exerciseId,
            query = options.query,
            filterOptions = filterOptions,
            months = months,
            hasActiveSession = sessions.any { it.session.finishedAt == null },
        )
    }

    /** Сетка Пн…Вс: недели по 7 ячеек, пустые клетки — null. */
    private fun buildWeeks(
        month: YearMonth,
        sessionDates: Set<LocalDate>,
        selected: LocalDate,
        today: LocalDate,
    ): List<List<HistoryDayCell>> {
        val leading = month.atDay(1).dayOfWeek.value - 1
        val days = month.lengthOfMonth()
        val total = leading + days
        val trailing = (7 - total % 7) % 7

        val cells = ArrayList<LocalDate?>(total + trailing)
        repeat(leading) { cells.add(null) }
        for (day in 1..days) cells.add(month.atDay(day))
        repeat(trailing) { cells.add(null) }

        return cells.chunked(7).map { week ->
            week.map { date ->
                HistoryDayCell(
                    date = date,
                    hasSession = date != null && date in sessionDates,
                    selected = date == selected,
                    today = date == today,
                )
            }
        }
    }

    private fun toSessionUi(
        session: SessionWithData,
        exerciseById: Map<Long, ExerciseEntity>,
        date: LocalDate = HistoryMapper.sessionDate(session),
    ): SessionUi {
        val orderedIds = session.orderedExercises.map { it.exerciseId }.distinct()
        val ids = orderedIds + session.sets.map { it.exerciseId }.distinct().filterNot { it in orderedIds }

        val exercises = ids.mapNotNull { exerciseId ->
            val sets = session.sets.filter { it.exerciseId == exerciseId }
            if (sets.isEmpty()) return@mapNotNull null

            val working = sets.filter { it.isCompleted && !it.isWarmup }.sortedBy { it.setNumber }
            val warmups = sets.filter { it.isCompleted && it.isWarmup }.sortedBy { it.setNumber }
            val timed = exerciseById[exerciseId]?.isTimed == true
            ExerciseResultUi(
                exerciseId = exerciseId,
                name = exerciseById[exerciseId]?.name ?: "Упражнение",
                working = working.map { setLine(it, timed) },
                warmups = warmups.map { setLine(it, timed) },
                volumeKg = if (timed) 0.0 else working
                    .filter { it.durationSeconds == null && it.distanceMeters == null }
                    .sumOf { it.weightKg * it.reps },
                timed = timed,
            )
        }

        return SessionUi(
            id = session.session.id,
            date = date,
            title = session.session.title,
            displayTime = Dates.clockFromMillis(session.session.startedAt),
            durationMinutes = Metrics.sessionDurationMinutes(
                session.session.startedAt,
                session.session.finishedAt,
            ),
            volumeKg = exercises.sumOf { it.volumeKg },
            workingSets = exercises.sumOf { it.working.size },
            exercises = exercises,
            note = session.session.note,
            feeling = session.session.feeling,
        )
    }

    private fun setLine(set: SetLogEntity, timed: Boolean): SetLineUi = SetLineUi(
        text = HistoryMapper.formatSet(HistoryMapper.toWorkSet(set, timed)),
        rir = set.rir?.shortLabel,
        id = set.id,
        weightKg = set.weightKg,
        reps = set.reps,
        durationSeconds = if (timed && set.distanceMeters == null) (set.durationSeconds ?: set.reps) else set.durationSeconds,
        distanceMeters = set.distanceMeters,
        rirLevel = set.rir,
        note = set.note,
        isWarmup = set.isWarmup,
    )

    private fun buildFocus(
        exerciseId: Long,
        dated: List<Pair<SessionWithData, LocalDate>>,
        exerciseById: Map<Long, ExerciseEntity>,
    ): ExerciseFocusUi {
        val history = dated
            .filter { (session, _) ->
                session.sets.any { it.exerciseId == exerciseId && it.isCompleted }
            }
            .map { (session, date) ->
                SessionResult(
                    sessionId = session.session.id,
                    date = date,
                    sets = session.sets
                        .filter { it.exerciseId == exerciseId && it.isCompleted }
                        .map {
                            HistoryMapper.toWorkSet(it, exerciseById[exerciseId]?.isTimed == true)
                        },
                )
            }
            .sortedByDescending { it.date }

        val pointPairs = history
            .sortedBy { it.date }
            .mapNotNull { result ->
                result.workingSets.maxOfOrNull { set -> set.weightKg }
                    ?.let { result.date to it.toFloat() }
            }
        val points = pointPairs.map { it.second }
        val pointDates = pointPairs.map { it.first }
        val latest = history.firstOrNull()

        return ExerciseFocusUi(
            exerciseId = exerciseId,
            name = exerciseById[exerciseId]?.name ?: "Упражнение",
            lastSummary = latest?.let {
                HistoryMapper.summary(it.sets)
            } ?: "—",
            lastDate = latest?.date,
            record = Metrics.exerciseRecord(
                exerciseId,
                history,
                exerciseById[exerciseId]?.isTimed == true,
            ),
            points = points,
            pointDates = pointDates,
            sessionCount = history.size,
        )
    }
}

/** Поиск без регистра хотя бы по одному полю; пустой запрос совпадает со всем. */
internal fun matchesSearch(query: String, vararg fields: String?): Boolean {
    val needle = query.trim()
    if (needle.isEmpty()) return true
    return fields.any { it?.contains(needle, ignoreCase = true) == true }
}
