package ru.gigagym.app.ui.onboarding

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.gigagym.app.R
import ru.gigagym.app.data.backup.BackupManager
import ru.gigagym.app.data.reminder.ReminderScheduler
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.seed.ProgramSeed
import ru.gigagym.app.data.settings.AppSettings
import ru.gigagym.app.domain.Schedule
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.BigButton
import ru.gigagym.app.ui.components.QuietButton
import ru.gigagym.app.ui.components.SectionTitle
import java.time.LocalDate

/**
 * Первый запуск: пользователь выбирает дни и решает, взять ли готовую
 * программу из ТЗ или собрать расписание самому.
 */
@Composable
fun OnboardingScreen(
    settings: AppSettings,
    repository: GymRepository,
    backup: BackupManager,
    reminders: ReminderScheduler,
    onDone: (openSchedule: Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var days by remember { mutableStateOf(setOf(2, 4, 6)) }
    var programId by remember { mutableStateOf(ProgramSeed.starter.id) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    // Новый телефон: сразу предлагаем восстановиться из резервной копии,
    // не доходя до настроек. Файл читается только после подтверждения.
    var pendingImport by remember { mutableStateOf<Uri?>(null) }
    val importBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> pendingImport = uri }

    fun restoreBackup(uri: Uri) {
        busy = true
        error = null
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val text = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()
                        ?.use { it.readText() }
                        ?: error("Не удалось прочитать файл")
                    backup.importJson(text)
                }
            }.onSuccess { result ->
                busy = false
                if (result.success) {
                    result.settings?.let(settings::applyImported)
                    repository.ensureCatalogSeeded()
                    reminders.reschedule()
                    settings.update { it.copy(onboardingDone = true) }
                    onDone(false)
                } else {
                    error = result.error ?: "Файл не подошёл"
                }
            }.onFailure {
                busy = false
                error = it.message ?: "Не удалось восстановить данные"
            }
        }
    }

    fun complete(starter: Boolean) {
        if (busy) return
        if (starter && days.isEmpty()) {
            error = "Выбери хотя бы один день тренировки"
            return
        }
        busy = true
        error = null
        scope.launch {
            runCatching {
                repository.ensureCatalogSeeded()
                if (starter) {
                    repository.applyProgram(ProgramSeed.byId(programId), days.toList().sorted())
                } else {
                    repository.createEmptyTemplates(days.toList().sorted())
                }
                settings.update {
                    it.copy(
                        onboardingDone = true,
                        programStartEpochDay = LocalDate.now().toEpochDay(),
                    )
                }
            }.onSuccess {
                busy = false
                onDone(!starter)
            }.onFailure {
                busy = false
                error = it.message ?: "Не получилось подготовить расписание"
            }
        }
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
        ) {
            Box(
                modifier = Modifier.size(72.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_dumbbell),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Text(
                "GigaGym",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Подход записывается за 2–3 касания. Программа на сегодня выбирается сама по дню недели.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(24.dp))
            SectionTitle("Когда тренируешься?")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                (1..7).forEach { day ->
                    val selected = day in days
                    Surface(
                        onClick = {
                            days = if (selected) days - day else days + day
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(vertical = 8.dp),
                        ) {
                            Text(
                                Schedule.dayShortName(day),
                                style = MaterialTheme.typography.labelLarge,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Выбрано: " + if (days.isEmpty()) "ничего" else
                    days.sorted().joinToString(", ") { Schedule.dayShortName(it) },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(24.dp))
            SectionTitle("Программа")
            ProgramSeed.all.forEach { program ->
                val selected = program.id == programId
                AppCard(
                    onClick = { programId = program.id },
                    containerColor = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                ) {
                    Text(
                        program.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        program.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
            BigButton(
                text = if (busy) "Готовлю…" else "Загрузить программу",
                onClick = { complete(true) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(12.dp))
            QuietButton(
                text = "Собрать расписание самому",
                onClick = { complete(false) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(8.dp))
            TextButton(
                onClick = {
                    importBackup.launch(
                        arrayOf("application/json", "text/plain", "application/octet-stream"),
                    )
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Восстановить из резервной копии")
            }

            if (error != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    error.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(8.dp))
            TextButton(
                onClick = {
                    settings.update { it.copy(onboardingDone = true) }
                    onDone(false)
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Пропустить — настрою позже")
            }

            Spacer(Modifier.height(16.dp))
            Text(
                "Всё хранится только на телефоне. Интернет и аккаунт не нужны.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    pendingImport?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("Восстановить из бэкапа?") },
            text = {
                Text(
                    "Импорт заменит все данные на телефоне данными из файла: " +
                        "тренировки, историю, шаблоны, метрики, цели и настройки.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingImport = null
                        restoreBackup(uri)
                    },
                ) { Text("Импортировать") }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null }) { Text("Отмена") }
            },
        )
    }
}
