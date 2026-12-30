package ru.gigagym.app.ui.progress

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.gigagym.app.data.db.entity.BodyWeightEntity
import ru.gigagym.app.data.db.entity.BodyMeasurementEntity
import ru.gigagym.app.data.db.entity.CardioLogEntity
import ru.gigagym.app.data.db.entity.NutritionEntryEntity
import ru.gigagym.app.data.db.entity.ProgressPhotoEntity
import ru.gigagym.app.data.health.HealthConnectExporter
import ru.gigagym.app.data.media.PhotoStore
import ru.gigagym.app.data.model.BodyMeasurementType
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.model.ProgressPhotoPose
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.repo.HistoryMapper
import ru.gigagym.app.data.settings.AppSettings
import ru.gigagym.app.domain.DailyNutritionSummary
import ru.gigagym.app.domain.DigestPeriod
import ru.gigagym.app.domain.LifterSex
import ru.gigagym.app.domain.Metrics
import ru.gigagym.app.domain.MuscleBalanceAnalyzer
import ru.gigagym.app.domain.MuscleBalanceReport
import ru.gigagym.app.domain.MuscleGroupVolume
import ru.gigagym.app.domain.NutritionLogic
import ru.gigagym.app.domain.PeriodDigest
import ru.gigagym.app.domain.PeriodDigestCalculator
import ru.gigagym.app.domain.StrengthStandards
import ru.gigagym.app.domain.StrengthStandardsSummary
import ru.gigagym.app.domain.TrainingLoad
import ru.gigagym.app.domain.WeeklyVolume
import ru.gigagym.app.domain.YearActivityHeatmap
import ru.gigagym.app.domain.YearHeatmapData
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural
import java.time.LocalDate

/** Одна строка личного рекорда: упражнение и лучший результат за всё время. */
@Immutable
data class RecordUi(
    val exerciseId: Long,
    val name: String,
    val bestWeightKg: Double,
    val reps: Int,
    val e1rmKg: Double,
    val date: LocalDate?,
)

@Immutable
data class ProgressUiState(
    val loading: Boolean = true,
    val records: List<RecordUi> = emptyList(),
    val weeklyVolume: List<WeeklyVolume> = emptyList(),
    val streakWeeks: Int = 0,
    val currentWeightKg: Double? = null,
    val weightChange30d: Double? = null,
    /** Окно изменения веса в днях: 30 или фактический промежуток от первого замера. */
    val weightChangeDays: Int? = null,
    /** Записи веса по возрастанию даты, как отдаёт Room. */
    val weights: List<BodyWeightEntity> = emptyList(),
    /** Записи кардио, свежие сверху. */
    val cardio: List<CardioLogEntity> = emptyList(),
    /** Замеры тела, свежие сверху; Room остаётся единственным источником данных. */
    val measurements: List<BodyMeasurementEntity> = emptyList(),
    val totalSessions: Int = 0,
    /** Суммарный тоннаж всех завершённых тренировок за всё время. */
    val totalVolumeKg: Double = 0.0,
    /** Объём текущей недели по группам мышц. */
    val muscleVolume: List<MuscleGroupVolume> = emptyList(),
    /** Острая/хроническая нагрузка и ACWR за 4 недели. */
    val trainingLoad: TrainingLoad? = null,
    /** Питание по дням за последние 30 дней для графика КБЖУ. */
    val nutritionHistory: List<DailyNutritionSummary> = emptyList(),
    /** Фото прогресса тела (свежие сверху). */
    val progressPhotos: List<ProgressPhotoEntity> = emptyList(),
    /** Силовые стандарты и индекс DOTS / Wilks. */
    val strengthStandards: StrengthStandardsSummary? = null,
    val lifterSex: LifterSex = LifterSex.MALE,
    /** Годовая тепловая карта тренировок. */
    val yearHeatmap: YearHeatmapData = YearHeatmapData(emptyList(), 0, 0, 0, 0.0, 0),
    val heatmapMuscle: MuscleGroup? = null,
    /** Баланс мышц за выбранное окно (7 или 28 дней). */
    val muscleBalance: MuscleBalanceReport = MuscleBalanceReport(28, emptyList(), ""),
    val balanceWindowDays: Int = 28,
    /** Отчёт за неделю или месяц. */
    val digestPeriod: DigestPeriod = DigestPeriod.WEEK,
    val periodDigest: PeriodDigest? = null,
)

private data class ProgressExtras(
    val measurements: List<BodyMeasurementEntity>,
    val nutrition: List<NutritionEntryEntity>,
    val photos: List<ProgressPhotoEntity>,
)

private data class AnalyticsFilters(
    val sex: LifterSex,
    val heatmapMuscle: MuscleGroup?,
    val balanceWindowDays: Int,
    val digestPeriod: DigestPeriod,
    val todaySteps: Int?,
)

class ProgressViewModel(
    private val repository: GymRepository,
    private val photos: PhotoStore? = null,
    private val settings: AppSettings? = null,
    private val health: HealthConnectExporter? = null,
) : ViewModel() {

    private val lifterSex = MutableStateFlow(LifterSex.MALE)
    private val heatmapMuscle = MutableStateFlow<MuscleGroup?>(null)
    private val balanceWindowDays = MutableStateFlow(28)
    private val digestPeriod = MutableStateFlow(DigestPeriod.WEEK)
    private val todaySteps = MutableStateFlow<Int?>(null)

    init {
        if (health != null) {
            viewModelScope.launch(Dispatchers.IO) {
                todaySteps.value = runCatching { health.snapshot().steps }.getOrNull()
            }
        }
    }

    fun setLifterSex(sex: LifterSex) { lifterSex.value = sex }
    fun setHeatmapMuscle(group: MuscleGroup?) { heatmapMuscle.value = group }
    fun setBalanceWindowDays(days: Int) { balanceWindowDays.value = days }
    fun setDigestPeriod(period: DigestPeriod) { digestPeriod.value = period }

    val state: StateFlow<ProgressUiState> = combine(
        combine(
            repository.sessions,
            repository.exercises,
            repository.bodyWeights,
            repository.cardio,
        ) { sessions, exercises, weights, cardio ->
            QuadBase(sessions, exercises, weights, cardio)
        },
        combine(
            repository.measurements,
            repository.allNutrition,
            repository.progressPhotos,
        ) { measurements, nutrition, progressPhotos ->
            ProgressExtras(measurements, nutrition, progressPhotos)
        },
        combine(
            lifterSex,
            heatmapMuscle,
            balanceWindowDays,
            digestPeriod,
            todaySteps,
        ) { sex, muscle, window, period, steps ->
            AnalyticsFilters(sex, muscle, window, period, steps)
        },
    ) { base, extras, filters ->
        val sessions = base.sessions
        val exercises = base.exercises
        val weights = base.weights
        val cardio = base.cardio
        val measurements = extras.measurements
        val today = LocalDate.now()
        val finished = sessions.filter { it.session.finishedAt != null }
        val timedExerciseIds = exercises.filter { it.isTimed }.map { it.id }.toSet()
        val results = finished.map { HistoryMapper.toDomain(it, timedExerciseIds) }
        val exerciseById = exercises.associateBy { it.id }

        val byExercise = HistoryMapper.byExercise(finished, timedExerciseIds)

        val records = byExercise
            .mapNotNull { (exerciseId, history) ->
                val exercise = exerciseById[exerciseId]
                val record = Metrics.exerciseRecord(exerciseId, history, exercise?.isTimed == true)
                    ?: return@mapNotNull null
                RecordUi(
                    exerciseId = exerciseId,
                    name = exercise?.name ?: "Упражнение",
                    bestWeightKg = record.bestWeightKg,
                    reps = record.bestWeightReps,
                    e1rmKg = record.bestE1rmKg,
                    date = record.achievedOn,
                )
            }
            .sortedByDescending { it.e1rmKg }

        val latestWeight = weights.lastOrNull()
        val weightChange = weightChangeSummary(weights, today)

        ProgressUiState(
            loading = false,
            records = records,
            weeklyVolume = Metrics.weeklyVolume(results, 12, today),
            streakWeeks = Metrics.trainingStreakWeeks(results, today),
            currentWeightKg = latestWeight?.kg,
            weightChange30d = weightChange?.deltaKg,
            weightChangeDays = weightChange?.days,
            weights = weights,
            cardio = cardio,
            measurements = measurements,
            totalSessions = finished.size,
            totalVolumeKg = results.sumOf { it.totalVolumeKg },
            muscleVolume = Metrics.weeklyVolumeByMuscleGroup(
                history = byExercise,
                groupOf = { id -> exerciseById[id]?.muscleGroup },
                today = today,
            ),
            trainingLoad = Metrics.trainingLoad(results, today),
            nutritionHistory = NutritionLogic.dailyHistory(
                entries = extras.nutrition,
                todayEpochDay = today.toEpochDay(),
                days = 30,
            ),
            progressPhotos = extras.photos,
            strengthStandards = StrengthStandards.evaluate(
                sessions = finished,
                exercisesById = exerciseById,
                bodyWeightKg = latestWeight?.kg,
                sex = filters.sex,
            ),
            lifterSex = filters.sex,
            yearHeatmap = YearActivityHeatmap.build(
                sessions = finished,
                exercisesById = exerciseById,
                today = today,
                muscleFilter = filters.heatmapMuscle,
            ),
            heatmapMuscle = filters.heatmapMuscle,
            muscleBalance = MuscleBalanceAnalyzer.analyze(
                sessions = finished,
                exercisesById = exerciseById,
                today = today,
                windowDays = filters.balanceWindowDays,
            ),
            balanceWindowDays = filters.balanceWindowDays,
            digestPeriod = filters.digestPeriod,
            periodDigest = PeriodDigestCalculator.build(
                period = filters.digestPeriod,
                today = today,
                sessions = finished,
                exercisesById = exerciseById,
                nutritionEntries = extras.nutrition,
                todaySteps = filters.todaySteps,
                stepsTarget = settings?.current?.dailyStepsTarget ?: 10_000,
            ),
        )
    }
        // Рекорды и недельный объём пересчитываются по всей истории: с главного
        // потока это заметный подлаг при каждом изменении данных.
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ProgressUiState(),
        )

    /** Пишет вес на выбранную дату; повторная запись за день обновляет существующую. */
    fun saveBodyWeight(date: LocalDate, kg: Double, editing: BodyWeightEntity? = null) {
        if (kg <= 0.0) return
        viewModelScope.launch {
            // При смене даты старая запись за другой день больше не нужна.
            if (editing != null && editing.epochDay != date.toEpochDay()) {
                repository.deleteBodyWeight(editing.id)
            }
            repository.upsertBodyWeight(date.toEpochDay(), kg)
        }
    }

    fun deleteBodyWeight(id: Long) {
        viewModelScope.launch { repository.deleteBodyWeight(id) }
    }

    fun saveBodyMeasurement(
        type: String,
        date: LocalDate,
        centimeters: Double,
        editing: BodyMeasurementEntity? = null,
    ) {
        if (type !in MEASUREMENT_TYPES || !centimeters.isFinite() || centimeters <= 0.0) return
        viewModelScope.launch {
            repository.saveBodyMeasurement(
                BodyMeasurementEntity(
                    epochDay = date.toEpochDay(),
                    type = type,
                    centimeters = centimeters,
                ),
                replacingId = editing?.id,
            )
        }
    }

    fun deleteBodyMeasurement(id: Long) {
        viewModelScope.launch { repository.deleteBodyMeasurement(id) }
    }

    fun saveCardio(
        type: String,
        date: LocalDate,
        distanceKm: Double,
        durationSec: Int,
        pulse: Int?,
        note: String,
        editing: CardioLogEntity? = null,
    ) {
        if (distanceKm <= 0.0 || durationSec <= 0) return
        viewModelScope.launch {
            repository.upsertCardio(
                CardioLogEntity(
                    id = editing?.id ?: 0,
                    epochDay = date.toEpochDay(),
                    distanceKm = distanceKm,
                    durationSec = durationSec,
                    avgPulse = pulse,
                    note = note.trim(),
                    type = type,
                ),
            )
        }
    }

    fun deleteCardio(id: Long) {
        viewModelScope.launch { repository.deleteCardio(id) }
    }

    fun addProgressPhoto(
        uri: Uri,
        date: LocalDate,
        pose: ProgressPhotoPose,
        note: String,
        onResult: (Boolean) -> Unit = {},
    ) {
        val store = photos ?: run {
            onResult(false)
            return
        }
        viewModelScope.launch {
            val savedPath = withContext(Dispatchers.IO) { store.saveFromUri(uri) }
            if (savedPath != null) {
                repository.addProgressPhoto(
                    epochDay = date.toEpochDay(),
                    photoPath = savedPath,
                    pose = pose.name,
                    note = note,
                )
                onResult(true)
            } else {
                onResult(false)
            }
        }
    }

    fun deleteProgressPhoto(id: Long) {
        viewModelScope.launch {
            val removed = repository.deleteProgressPhoto(id)
            if (removed != null) {
                withContext(Dispatchers.IO) { photos?.delete(removed.photoPath) }
            }
        }
    }

    private companion object {
        val MEASUREMENT_TYPES = BodyMeasurementType.codes
    }

    private data class QuadBase(
        val sessions: List<ru.gigagym.app.data.db.relation.SessionWithData>,
        val exercises: List<ru.gigagym.app.data.db.entity.ExerciseEntity>,
        val weights: List<BodyWeightEntity>,
        val cardio: List<CardioLogEntity>,
    )
}

/** Изменение веса и честная длина окна: 30 дней или весь доступный период. */
internal data class WeightChangeSummary(val deltaKg: Double, val days: Int)

/**
 * Считает изменение от последнего замера к точке на границе 30 дней. Если истории
 * меньше 30 дней, базой становится самый первый замер, а окно — фактический промежуток.
 */
internal fun weightChangeSummary(
    weights: List<BodyWeightEntity>,
    today: LocalDate,
): WeightChangeSummary? {
    if (weights.isEmpty()) return null
    val ordered = weights.sortedBy { it.epochDay }
    val latest = ordered.last()
    val cutoff = today.minusDays(30).toEpochDay()
    val baselineAtCutoff = ordered.lastOrNull { it.epochDay <= cutoff }
    val baseline = baselineAtCutoff ?: ordered.first()
    if (baseline.id == latest.id) return null
    val days = if (baselineAtCutoff != null) 30 else (latest.epochDay - baseline.epochDay).toInt()
    return WeightChangeSummary(deltaKg = latest.kg - baseline.kg, days = days)
}

/** Подпись окна изменения веса: «за 12 дней», «за 30 дней», «за 1 день». */
internal fun weightChangeCaption(days: Int?): String? =
    days?.let { "за ${it.plural(Plurals.days)}" }
