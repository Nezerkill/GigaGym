package ru.gigagym.app.ui.today

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.health.HealthSnapshot
import ru.gigagym.app.data.reminder.NotificationChannels
import ru.gigagym.app.data.reminder.RestFallback
import ru.gigagym.app.data.reminder.restFallback
import ru.gigagym.app.domain.Schedule
import ru.gigagym.app.domain.format
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.BigButton
import ru.gigagym.app.ui.components.EmptyState
import ru.gigagym.app.ui.components.LoadingScreen
import ru.gigagym.app.ui.components.QuietButton
import ru.gigagym.app.ui.components.ScreenTopBar
import ru.gigagym.app.ui.components.SectionTitle
import ru.gigagym.app.ui.util.FinishWorkoutDialog
import ru.gigagym.app.util.Dates
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural

@Composable
fun TodayScreen(
    viewModel: TodayViewModel,
    onOpenSchedule: () -> Unit,
    onOpenLibrary: () -> Unit,
    onStartWorkout: (Long?) -> Unit,
    onResumeWorkout: (Long) -> Unit,
    onFinishedSession: (Long?) -> Unit,
    onOpenExercise: (Long) -> Unit,
    onOpenNutrition: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val nutritionToday by viewModel.nutritionToday.collectAsStateWithLifecycle()
    val healthSnapshot by viewModel.healthSnapshot.collectAsStateWithLifecycle()
    val restAlerts by viewModel.restAlerts.collectAsStateWithLifecycle()
    val weightNotice by viewModel.weightNotice.collectAsStateWithLifecycle()
    var showFinish by remember { mutableStateOf(false) }
    var bodySide by remember { mutableStateOf(BodySide.FRONT) }
    var selectedGroup by remember { mutableStateOf<MuscleGroup?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // Уведомления отдыха приходят и при погашенном экране — без разрешения их не будет.
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            scope.launch {
                snackbarHostState.showSnackbar(
                    "Без разрешения на уведомления сигнал отдыха не сработает в фоне. " +
                        "Пока приложение открыто, конец отдыха продублируется вибрацией или звуком.",
                )
            }
        }
    }
    fun startWorkoutWithPermission(templateId: Long?) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        viewModel.startWorkout(templateId, onStartWorkout)
    }

    // Окончание отдыха: системное уведомление может не показаться (нет права
    // или уведомления отдыха выключены) — тогда сигналим внутри приложения.
    LaunchedEffect(restAlerts) {
        viewModel.restFinished.collect {
            val fallback = restFallback(
                notificationEnabled = restAlerts.notificationEnabled,
                canPostNotification = NotificationChannels.canPost(context),
                vibrationEnabled = restAlerts.vibrationEnabled,
            )
            when (fallback) {
                RestFallback.NONE -> Unit
                RestFallback.VIBRATE -> {
                    vibrateForRest(context)
                    snackbarHostState.showSnackbar("Отдых закончился")
                }
                RestFallback.TONE -> {
                    playRestTone(context)
                    snackbarHostState.showSnackbar("Отдых закончился")
                }
                RestFallback.SNACKBAR -> snackbarHostState.showSnackbar("Отдых закончился")
            }
        }
    }

    // Автоимпорт веса из Health Connect не должен проходить молча.
    LaunchedEffect(weightNotice) {
        val kg = weightNotice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar("Вес обновлён из Health Connect: ${kg.format()} кг")
        viewModel.consumeWeightNotice()
    }

    // Если приложение вернулось из фона на следующий день — обновляем дату.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshDate()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = "Сегодня",
                subtitle = Dates.full(state.date),
            ) {
                IconButton(onClick = onOpenSchedule) {
                    Icon(Icons.Filled.DateRange, contentDescription = "Расписание")
                }
                IconButton(onClick = onOpenLibrary) {
                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = "База упражнений")
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (state.loading) {
            LoadingScreen(Modifier.padding(padding))
            return@Scaffold
        }
        // Стабильные значения для лямбд строк списка: не захватываем весь state.
        val activeId = state.active?.id
        val templateId = state.templateId
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                DaySwitcher(
                    plans = state.plans,
                    selected = state.selectedDay,
                    onSelect = viewModel::selectDay,
                )
            }

            item {
                NutritionTodayCard(nutrition = nutritionToday, onClick = onOpenNutrition)
            }

            item {
                MuscleCard(
                    side = bodySide,
                    selected = selectedGroup,
                    muscleSets7d = state.muscleSetsLast7Days,
                    onSideChange = { newSide ->
                        bodySide = newSide
                        if (selectedGroup != null && selectedGroup !in MuscleBodyPaths.groups(newSide)) {
                            selectedGroup = null
                        }
                    },
                    onSelect = { selectedGroup = it },
                )
            }

            healthSnapshot?.let { snapshot ->
                item { ReadinessCard(snapshot) }
            }

            if (state.showDeloadBanner) {
                item {
                    AppCard(containerColor = MaterialTheme.colorScheme.tertiaryContainer) {
                        Text(
                            "Пора на разгрузку",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Прошло ${(state.deload?.weeksSinceLast ?: 6).plural(Plurals.weeks)}. Предлагаю неделю с весами " +
                                "70–80 % и на один подход меньше — суставы и нервная система скажут спасибо.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BigButton(
                                text = "Начать разгрузку",
                                onClick = viewModel::acceptDeload,
                                modifier = Modifier.weight(1f),
                            )
                            QuietButton(
                                text = "Позже",
                                onClick = viewModel::snoozeDeload,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        androidx.compose.material3.TextButton(onClick = viewModel::disableDeload) {
                            Text("Больше не предлагать")
                        }
                    }
                }
            }

            if (state.active != null) {
                item {
                    AppCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
                        Text(
                            "Тренировка идёт",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            "${state.active!!.title} · ${Dates.clockFromMillis(state.active!!.startedAt)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BigButton(
                                text = "Продолжить",
                                onClick = { onResumeWorkout(state.active!!.id) },
                                modifier = Modifier.weight(1f),
                            )
                            QuietButton(
                                text = "Завершить",
                                onClick = { showFinish = true },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            if (state.isTrainingDay) {
                item {
                    AppCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    state.templateName.orEmpty(),
                                    style = MaterialTheme.typography.headlineSmall,
                                )
                                Text(
                                    "${Dates.weekday(state.selectedDay)} · ${state.exercises.size.plural(Plurals.exercises)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    state.progressText,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "подходов",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        if (state.active == null) {
                            BigButton(
                                text = "Начать тренировку",
                                onClick = { startWorkoutWithPermission(state.templateId) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            }
                        } else {
                            QuietButton(
                                text = "Открыть текущую тренировку",
                                onClick = { onResumeWorkout(state.active!!.id) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                item { SectionTitle("Упражнения") }

                items(state.exercises, key = { it.itemId }) { item ->
                    TodayExerciseRow(item) {
                        if (activeId != null) {
                            onResumeWorkout(activeId)
                        } else {
                            startWorkoutWithPermission(templateId)
                        }
                    }
                }
            } else {
                item {
                    AppCard {
                        val isToday = state.selectedDay == state.date.dayOfWeek.value
                        Text(
                            if (isToday) "Сегодня отдых" else "${Dates.weekday(state.selectedDay)}: отдых",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Spacer(Modifier.height(6.dp))
                        val nearest = state.nearest
                        Text(
                            text = if (nearest != null) {
                                "Ближайшая тренировка — ${Dates.relativeDay(nearest.date, state.date)}: ${nearest.name}"
                            } else {
                                "В расписании пока нет тренировок."
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(16.dp))
                        BigButton(
                            text = "Тренироваться сегодня",
                            onClick = {
                                startWorkoutWithPermission(state.nearest?.templateId)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        QuietButton(
                            text = "Расписание",
                            onClick = onOpenSchedule,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            if (state.plans.isEmpty() && state.active == null) {
                item {
                    EmptyState(
                        title = "Расписание пустое",
                        text = "Добавь дни тренировок и упражнения — приложение подскажет, что делать сегодня.",
                        actionText = "Открыть расписание",
                        onAction = onOpenSchedule,
                    )
                }
            }
        }
    }

    selectedGroup?.let { group ->
        MuscleSheet(
            group = group,
            exercises = state.catalog.filter { it.muscleGroup == group },
            plans = state.plans,
            defaultDay = state.selectedDay,
            onDismiss = { selectedGroup = null },
            onOpen = { exercise -> onOpenExercise(exercise.id) },
            onAdd = { exercise, day ->
                viewModel.addExerciseToProgram(exercise.id, day) { result ->
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            if (result.alreadyPresent) {
                                "Уже есть в «${result.templateName}»"
                            } else {
                                "Добавлено в «${result.templateName}»"
                            },
                        )
                    }
                }
            },
        )
    }

    if (showFinish) {
        FinishWorkoutDialog(
            onDismiss = { showFinish = false },
            onConfirm = { note, feeling ->
                showFinish = false
                viewModel.finishActive(note, feeling) { id ->
                    if (id == null) {
                        scope.launch {
                            snackbarHostState.showSnackbar("Пустая тренировка удалена")
                        }
                    }
                    onFinishedSession(id)
                }
            },
        )
    }
}

@Composable
private fun MuscleCard(
    side: BodySide,
    selected: MuscleGroup?,
    muscleSets7d: Map<MuscleGroup, Int>,
    onSideChange: (BodySide) -> Unit,
    onSelect: (MuscleGroup) -> Unit,
) {
    var heatmapMode by remember { mutableStateOf(false) }
    AppCard {
        Text("Мышцы", style = MaterialTheme.typography.titleLarge)
        Text(
            if (heatmapMode) {
                "Рабочие подходы за последние 7 дней: чем насыщеннее цвет, тем выше нагрузка"
            } else {
                "Нажми на группу, чтобы увидеть упражнения"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = side == BodySide.FRONT,
                onClick = { onSideChange(BodySide.FRONT) },
                label = { Text("Спереди") },
            )
            FilterChip(
                selected = side == BodySide.BACK,
                onClick = { onSideChange(BodySide.BACK) },
                label = { Text("Сзади") },
            )
            FilterChip(
                selected = heatmapMode,
                onClick = { heatmapMode = !heatmapMode },
                label = { Text("Нагрузка 7 дн.") },
            )
        }
        MuscleBodyDiagram(
            selected = selected,
            side = side,
            onSelect = onSelect,
            heatmapSets = if (heatmapMode) muscleSets7d else null,
        )
        val caption = when {
            heatmapMode && selected != null -> {
                val sets = muscleSets7d[selected] ?: 0
                "${selected.label}: ${sets.plural(Plurals.sets)} за 7 дней"
            }
            heatmapMode -> {
                val total = muscleSets7d.values.sum()
                if (total > 0) "Всего за 7 дней: ${total.plural(Plurals.sets)}"
                else "За последние 7 дней завершённых тренировок не было"
            }
            selected != null -> "Выбрано: ${selected.label}"
            else -> "Нажми на мышцу или выбери группу ниже"
        }
        Text(
            text = caption,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected != null) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

@Composable
private fun TodayExerciseRow(item: TodayExerciseUi, onClick: () -> Unit) {
    AppCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    item.exercise.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${item.plannedSets.plural(Plurals.sets)} · ${item.repMin}–${item.repMax} " +
                        if (item.exercise.isTimed) "с" else "повт.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (item.lastSummary != null) {
                    Text(
                        "Прошлый раз: ${item.lastSummary}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val suggestion = item.suggestion
                if (suggestion != null && suggestion.reason.isNotBlank()) {
                    Text(
                        suggestion.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        suggestion.advice,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (item.doneSets >= item.plannedSets) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
            ) {
                Text(
                    "${item.doneSets}/${item.plannedSets}",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun DaySwitcher(
    plans: List<ru.gigagym.app.domain.PlanDay>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        (1..7).forEach { day ->
            val hasPlan = plans.any { it.dayOfWeek == day }
            val isSelected = day == selected
            Surface(
                onClick = { onSelect(day) },
                shape = RoundedCornerShape(12.dp),
                color = when {
                    isSelected -> MaterialTheme.colorScheme.primary
                    hasPlan -> MaterialTheme.colorScheme.primaryContainer
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                },
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            Schedule.dayShortName(day),
                            style = MaterialTheme.typography.labelLarge,
                            color = when {
                                isSelected -> MaterialTheme.colorScheme.onPrimary
                                hasPlan -> MaterialTheme.colorScheme.onPrimaryContainer
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        if (hasPlan) {
                            Box(
                                Modifier
                                    .size(4.dp)
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.onPrimary
                                        else MaterialTheme.colorScheme.primary,
                                        RoundedCornerShape(2.dp),
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}
/** Готовность по данным Health Connect: сон, шаги, пульс покоя и вес. */
@Composable
private fun ReadinessCard(snapshot: HealthSnapshot) {
    AppCard {
        Text(
            "Готовность ${snapshot.readiness ?: "—"}",
            style = MaterialTheme.typography.titleMedium,
        )
        val details = buildList {
            snapshot.sleepMinutes?.let { add("сон ${it / 60} ч ${it % 60} мин") }
            snapshot.steps?.let { add("шаги $it") }
            snapshot.restingHeartRate?.let { add("пульс покоя $it") }
            snapshot.weightKg?.let { add("вес ${it.format()} кг") }
        }.joinToString(" · ")
        if (details.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                details,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "Из Health Connect. Оценка грубая: помогает заметить недосып, а не ставит диагноз.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Вибрация конца отдыха, когда системное уведомление показать нельзя. */
private fun vibrateForRest(context: Context) {
    val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    } ?: return
    vibrator.vibrate(VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE))
}

/** Звуковой резерв, если вибрация выключена и уведомление не покажется. */
private fun playRestTone(context: Context) {
    runCatching {
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) ?: return
        RingtoneManager.getRingtone(context, uri)?.play()
    }
}

/** Краткий прогресс по калориям и белку за сегодня со ссылкой на дневник. */
@Composable
private fun NutritionTodayCard(nutrition: NutritionToday, onClick: () -> Unit) {
    AppCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Питание сегодня", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${nutrition.kcal} / ${nutrition.kcalTarget} ккал",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    "Белок ${nutrition.proteinG.format()} / ${nutrition.proteinTarget} г",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "Открыть",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
