package ru.gigagym.app.data.health

import android.content.Context
import android.os.Build
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Mass
import ru.gigagym.app.data.repo.GymRepository
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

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
 * Экспорт в Health Connect: только завершённые тренировки и замеры веса.
 *
 * Импорт и чтение не используются. Для идемпотентности каждой записи задаётся
 * стабильный clientRecordId, поэтому повторный экспорт обновляет те же данные,
 * а не создаёт дубли.
 */
class HealthConnectExporter(
    private val context: Context,
    private val repository: GymRepository,
) {

    val permissions: Set<String> = setOf(
        HealthPermission.getWritePermission(ExerciseSessionRecord::class),
        HealthPermission.getWritePermission(WeightRecord::class),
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
        val granted = runCatching { grantedPermissions() }.getOrDefault(emptySet())
        if (!permissions.all { it in granted }) return false
        return runCatching { export() }.isSuccess
    }

    suspend fun export(): HealthExportResult {
        val client = client()
        val device = Device(
            type = Device.TYPE_PHONE,
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
        )
        val zone = ZoneId.systemDefault()

        val sessions = repository.sessionsWithDataOnce()
            .filter { it.session.finishedAt != null }
            .map { data ->
                val start = Instant.ofEpochMilli(data.session.startedAt)
                val end = Instant.ofEpochMilli(data.session.finishedAt!!)
                ExerciseSessionRecord(
                    startTime = start,
                    startZoneOffset = zone.rules.getOffset(start),
                    endTime = end,
                    endZoneOffset = zone.rules.getOffset(end),
                    metadata = Metadata.activelyRecorded(device, "gigagym-session-${data.session.id}"),
                    exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
                    title = data.session.title,
                    notes = data.session.note.ifBlank { null },
                )
            }

        val weights = repository.bodyWeightsOnce().map { entry ->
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

    private fun client(): HealthConnectClient = HealthConnectClient.getOrCreate(context)

    private companion object {
        const val MAX_BATCH = 500
    }
}
