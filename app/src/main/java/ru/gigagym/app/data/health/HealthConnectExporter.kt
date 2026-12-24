package ru.gigagym.app.data.health

import android.content.Context
import android.os.Build
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Mass
import kotlinx.coroutines.CancellationException
import ru.gigagym.app.data.repo.GymRepository
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Доступность Health Connect на устройстве. */
enum class HealthAvailability {
    /** Провайдер установлен и готов к работе. */
    AVAILABLE,
    /** Нужно обновить приложение Health Connect. */
    UPDATE_REQUIRED,
    /** Health Connect не установлен (Android 13 и ниже). */
    NOT_INSTALLED,
    /** Платформа не поддерживает Health Connect. */
    UNSUPPORTED,
}

data class HealthExportResult(val sessions: Int, val weights: Int)

/**
 * Свежие данные из Health Connect для оценки готовности. Все поля необязательны:
 * источник может отдавать не всё.
 */
data class HealthSnapshot(
    val sleepMinutes: Int? = null,
    val steps: Int? = null,
    val restingHeartRate: Int? = null,
    val weightKg: Double? = null,
) {
    /**
     * Грубая оценка готовности 0–100 по сну и пульсу покоя. Это подсказка, а не
     * медицинская оценка: без личной базовой линии пульса точность ограничена.
     */
    val readiness: Int?
        get() {
            if (sleepMinutes == null && restingHeartRate == null) return null
            var score = 70
            sleepMinutes?.let { minutes ->
                score += when {
                    minutes >= 420 -> 20
                    minutes >= 360 -> 10
                    minutes >= 300 -> 0
                    else -> -20
                }
            }
            restingHeartRate?.let { hr ->
                score += when {
                    hr <= 55 -> 10
                    hr <= 65 -> 5
                    hr <= 75 -> 0
                    else -> -10
                }
            }
            return score.coerceIn(0, 100)
        }
}

/**
 * Экспорт в Health Connect: завершённые тренировки и замеры веса; чтение
 * используется для импорта сна, шагов, пульса и веса.
 *
 * Для идемпотентности каждой записи задаётся стабильный clientRecordId,
 * поэтому повторный экспорт обновляет те же данные, а не создаёт дубли.
 */
class HealthConnectExporter(
    private val context: Context,
    private val repository: GymRepository,
) {

    val permissions: Set<String> = setOf(
        HealthPermission.getWritePermission(ExerciseSessionRecord::class),
        HealthPermission.getWritePermission(WeightRecord::class),
    )

    /** Разрешения на чтение: сон, шаги, пульс покоя и вес. */
    val readPermissions: Set<String> = setOf(
        HealthPermission.getReadPermission(SleepSessionRecord::class),
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(RestingHeartRateRecord::class),
        HealthPermission.getReadPermission(WeightRecord::class),
    )

    fun availability(): HealthAvailability = runCatching {
        when (HealthConnectClient.getSdkStatus(context)) {
            HealthConnectClient.SDK_AVAILABLE -> HealthAvailability.AVAILABLE
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED ->
                HealthAvailability.UPDATE_REQUIRED
            else -> if (Build.VERSION.SDK_INT >= 28) {
                HealthAvailability.NOT_INSTALLED
            } else {
                HealthAvailability.UNSUPPORTED
            }
        }
    }.getOrDefault(HealthAvailability.UNSUPPORTED)

    /** Какие из нужных прав уже выданы. */
    suspend fun grantedPermissions(): Set<String> {
        if (availability() != HealthAvailability.AVAILABLE) return emptySet()
        return client().permissionController.getGrantedPermissions()
    }

    /** Автовыгрузка после тренировки: тихо пропускает, если разрешения нет. */
    suspend fun exportIfGranted(): Boolean {
        val granted = try {
            grantedPermissions()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptySet()
        }
        if (!permissions.all { it in granted }) return false
        return try {
            export()
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    suspend fun export(): HealthExportResult {
        val client = client()
        val device = Device(
            type = Device.TYPE_PHONE,
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
        )
        val zone = ZoneId.systemDefault()

        val sessions = repository.sessionsOnce()
            .filter { it.finishedAt != null }
            .map { session ->
                val start = Instant.ofEpochMilli(session.startedAt)
                val rawEnd = Instant.ofEpochMilli(session.finishedAt!!)
                val end = if (rawEnd.isAfter(start)) rawEnd else start.plusSeconds(1)
                ExerciseSessionRecord(
                    startTime = start,
                    startZoneOffset = zone.rules.getOffset(start),
                    endTime = end,
                    endZoneOffset = zone.rules.getOffset(end),
                    metadata = Metadata.activelyRecorded(device, "gigagym-session-${session.id}"),
                    exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
                    title = session.title,
                    notes = session.note.ifBlank { null },
                )
            }

        val weights = repository.bodyWeightsOnce()
            .filter { it.kg.isFinite() && it.kg in 1.0..1000.0 }
            .map { entry ->
                val time = LocalDate.ofEpochDay(entry.epochDay)
                    .atTime(LocalTime.NOON)
                    .atZone(zone)
                    .toInstant()
                WeightRecord(
                    time = time,
                    zoneOffset = zone.rules.getOffset(time),
                    weight = Mass.kilograms(entry.kg),
                    metadata = Metadata.activelyRecorded(device, "gigagym-weight-${entry.id}"),
                )
            }

        val records: List<Record> = sessions + weights
        records.chunked(MAX_BATCH).forEach { client.insertRecords(it) }

        return HealthExportResult(sessions = sessions.size, weights = weights.size)
    }

    /** Какие из прав на чтение уже выданы. */
    suspend fun grantedReadPermissions(): Set<String> {
        if (availability() != HealthAvailability.AVAILABLE) return emptySet()
        return try {
            client().permissionController.getGrantedPermissions().intersect(readPermissions)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptySet()
        }
    }

    /**
     * Свежие сон, шаги, пульс покоя и вес из Health Connect. Читает только то,
     * на что есть разрешение; при отсутствии данных поле остаётся null.
     */
    suspend fun snapshot(): HealthSnapshot {
        val granted = grantedReadPermissions()
        if (granted.isEmpty()) return HealthSnapshot()
        val client = client()
        val now = Instant.now()
        val zone = ZoneId.systemDefault()

        val sleepMinutes = if (HealthPermission.getReadPermission(SleepSessionRecord::class) in granted) {
            val from = now.minus(2, ChronoUnit.DAYS)
            val sleepRecords = mutableListOf<SleepSessionRecord>()
            var pageToken: String? = null
            for (page in 0 until MAX_SLEEP_PAGES) {
                val response = client.readRecords(
                    ReadRecordsRequest(
                        recordType = SleepSessionRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(from, now),
                        pageToken = pageToken,
                    ),
                )
                sleepRecords += response.records
                pageToken = response.pageToken
                if (pageToken == null) break
            }
            sleepRecords
                .filter { it.endTime.isAfter(now.minus(1, ChronoUnit.DAYS)) }
                .map { TimeInterval(it.startTime, it.endTime) }
                .let(::totalNonOverlappingMinutes)
                .takeIf { it > 0 }
        } else {
            null
        }

        val steps = if (HealthPermission.getReadPermission(StepsRecord::class) in granted) {
            val startOfDay = LocalDate.now().atStartOfDay(zone).toInstant()
            // Агрегат HC сам схлопывает перекрывающиеся записи телефона и часов,
            // в отличие от суммы всех StepsRecord по источникам.
            val aggregate = client.aggregate(
                AggregateRequest(
                    metrics = setOf(StepsRecord.COUNT_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(startOfDay, now),
                ),
            )
            aggregate[StepsRecord.COUNT_TOTAL]?.toInt()
        } else {
            null
        }

        val restingHeartRate = if (HealthPermission.getReadPermission(RestingHeartRateRecord::class) in granted) {
            val from = now.minus(7, ChronoUnit.DAYS)
            client.readRecords(
                ReadRecordsRequest(
                    recordType = RestingHeartRateRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(from, now),
                    ascendingOrder = false,
                    pageSize = 1,
                ),
            ).records.firstOrNull()?.beatsPerMinute?.toInt()
        } else {
            null
        }

        val weightKg = if (HealthPermission.getReadPermission(WeightRecord::class) in granted) {
            val from = now.minus(30, ChronoUnit.DAYS)
            client.readRecords(
                ReadRecordsRequest(
                    recordType = WeightRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(from, now),
                    ascendingOrder = false,
                    pageSize = 1,
                ),
            ).records.firstOrNull()?.weight?.inKilograms
        } else {
            null
        }

        return HealthSnapshot(
            sleepMinutes = sleepMinutes,
            steps = steps,
            restingHeartRate = restingHeartRate,
            weightKg = weightKg,
        )
    }

    /** Подтягивает свежий вес из Health Connect в дневник веса. */
    suspend fun importLatestWeight(): Double? {
        val (kg, epochDay) = latestWeight() ?: return null
        repository.upsertBodyWeight(epochDay, kg)
        return kg
    }

    /**
     * Импортирует свежий вес, но возвращает значение только при реальном
     * изменении: повторный запуск с тем же весом не трогает дневник и не
     * повод для уведомления.
     */
    suspend fun importLatestWeightIfChanged(): Double? {
        val (kg, epochDay) = latestWeight() ?: return null
        val existing = repository.bodyWeightsOnce()
            .firstOrNull { it.epochDay == epochDay }?.kg
        if (existing == kg) return null
        repository.upsertBodyWeight(epochDay, kg)
        return kg
    }

    private suspend fun latestWeight(): Pair<Double, Long>? {
        if (HealthPermission.getReadPermission(WeightRecord::class) !in grantedReadPermissions()) return null
        val now = Instant.now()
        val record = client().readRecords(
            ReadRecordsRequest(
                recordType = WeightRecord::class,
                timeRangeFilter = TimeRangeFilter.between(now.minus(30, ChronoUnit.DAYS), now),
                ascendingOrder = false,
                pageSize = 1,
            ),
        ).records.firstOrNull() ?: return null
        val epochDay = record.time.atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
        return record.weight.inKilograms to epochDay
    }

    private fun client(): HealthConnectClient = HealthConnectClient.getOrCreate(context)

    private companion object {
        const val MAX_BATCH = 500
        const val MAX_SLEEP_PAGES = 10
    }
}

/** Полуинтервал времени [start, end) для дедупликации записей из разных источников. */
internal data class TimeInterval(val start: Instant, val end: Instant)

/**
 * Суммарные минуты без двойного счёта: пересекающиеся и вложенные интервалы
 * (например, телефон и часы записали один и тот же сон) сливаются в один
 * отрезок. Пустые и вывернутые интервалы игнорируются.
 */
internal fun totalNonOverlappingMinutes(intervals: List<TimeInterval>): Int {
    val sorted = intervals
        .filter { it.end.isAfter(it.start) }
        .sortedBy { it.start }
    if (sorted.isEmpty()) return 0
    var totalSeconds = 0L
    var currentStart = sorted.first().start
    var currentEnd = sorted.first().end
    for (interval in sorted.drop(1)) {
        if (!interval.start.isAfter(currentEnd)) {
            if (interval.end.isAfter(currentEnd)) currentEnd = interval.end
        } else {
            totalSeconds += Duration.between(currentStart, currentEnd).seconds
            currentStart = interval.start
            currentEnd = interval.end
        }
    }
    totalSeconds += Duration.between(currentStart, currentEnd).seconds
    return (totalSeconds / 60).toInt()
}
