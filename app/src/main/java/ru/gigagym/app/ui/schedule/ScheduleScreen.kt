package ru.gigagym.app.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.gigagym.app.data.db.entity.TemplateExerciseEntity
import ru.gigagym.app.data.db.entity.TrainingProgramEntity
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.db.entity.WorkoutTemplateEntity
import ru.gigagym.app.data.db.relation.TemplateWithExercises
import ru.gigagym.app.domain.Schedule
import ru.gigagym.app.domain.TrainingGoal
import ru.gigagym.app.domain.format
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.BigButton
import ru.gigagym.app.ui.components.EmptyState
import ru.gigagym.app.ui.components.QuietButton
import ru.gigagym.app.ui.components.ScreenTopBar
import ru.gigagym.app.ui.components.SectionTitle
import ru.gigagym.app.ui.components.TextAction
import ru.gigagym.app.ui.library.ExercisePickerSheet
import ru.gigagym.app.ui.util.ConfirmDialog
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural

@Composable
fun ScheduleScreen(
    viewModel: ScheduleViewModel,
    onBack: () -> Unit,
    onCreateExercise: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    var renameTarget by remember { mutableStateOf<WorkoutTemplateEntity?>(null) }
    var moveTarget by remember { mutableStateOf<WorkoutTemplateEntity?>(null) }
    var moveConflict by remember { mutableStateOf<MoveConflict?>(null) }
    var paramEdit by remember { mutableStateOf<ParamEdit?>(null) }
    var showGenerator by remember { mutableStateOf(false) }
    var deleteItemTarget by remember { mutableStateOf<ScheduleItemUi?>(null) }
    var deleteTemplateTarget by remember { mutableStateOf<WorkoutTemplateEntity?>(null) }
    var picker by remember { mutableStateOf<PickerState?>(null) }
    var showCreateProgram by remember { mutableStateOf(false) }
    var renameProgramTarget by remember { mutableStateOf<TrainingProgramEntity?>(null) }
    var deleteProgramTarget by remember { mutableStateOf<TrainingProgramEntity?>(null) }

    Scaffold(
        topBar = { ScreenTopBar(title = "Расписание", onBack = onBack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                ProgramSwitcherCard(
                    programs = state.programs,
                    activeProgram = state.activeProgram,
                    onSelect = viewModel::switchProgram,
                    onCreate = { showCreateProgram = true },
                    onRename = { state.activeProgram?.let { renameProgramTarget = it } },
                    onDelete = { state.activeProgram?.let { deleteProgramTarget = it } },
                )
            }

            item {
                WeekDayPicker(
                    selectedDay = state.selectedDay,
                    dayPlans = state.dayPlans,
                    onSelect = viewModel::selectDay,
                )
            }

            item {
                QuietButton(
                    text = "Сгенерировать программу",
                    onClick = { showGenerator = true },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (state.loading) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else {
                val template = state.selectedTemplate
                if (template == null) {
                    item {
                        NoTemplateCard(
                            dayName = state.dayAccusative,
                            firstTemplate = !state.hasAnyTemplate,
                            onCreate = viewModel::createTemplate,
                        )
                    }
                    if (state.unassignedTemplates.isNotEmpty()) {
                        item { SectionTitle("Свободные тренировки") }
                        items(state.unassignedTemplates, key = { "free-${it.template.id}" }) { free ->
                            UnassignedTemplateRow(free) {
                                viewModel.attachToSelectedDay(free.template.id)
                            }
                        }
                    }
                } else {
                    item {
                        TemplateCard(
                            template = template.template,
                            dayName = state.dayName,
                            itemCount = state.items.size,
                            onRename = { renameTarget = template.template },
                            onMove = { moveTarget = template.template },
                            onDetach = { viewModel.detachFromDay(template.template.id) },
                            onDelete = { deleteTemplateTarget = template.template },
                        )
                    }

                    item { SectionTitle("Упражнения") }

                    if (state.items.isEmpty()) {
                        item {
                            EmptyState(
                                title = "В тренировке пусто",
                                text = "Добавь упражнения из базы — они появятся в плане этого дня.",
                            )
                        }
                    } else {
                        itemsIndexed(state.items, key = { _, ui -> ui.item.id }) { index, ui ->
                            TemplateItemRow(
                                position = index,
                                total = state.items.size,
                                ui = ui,
                                onMoveUp = { viewModel.moveItem(template.template.id, index, index - 1) },
                                onMoveDown = { viewModel.moveItem(template.template.id, index, index + 1) },
                                onEdit = {
                                    paramEdit = ParamEdit(
                                        item = ui.item,
                                        exerciseName = ui.exercise.name,
                                        weightStepKg = ui.exercise.weightStepKg,
                                        showWeightStep = !(ui.exercise.isTimed && ui.exercise.equipment == Equipment.BODYWEIGHT),
                                    )
                                },
                                onReplace = {
                                    picker = PickerState.Replace(ui.item.id, ui.item.note)
                                },
                                onToggleSuperset = { viewModel.toggleSuperset(ui.item) },
                                onDelete = { deleteItemTarget = ui },
                            )
                        }
                    }

                    item {
                        BigButton(
                            text = "Добавить упражнение",
                            onClick = { picker = PickerState.Add(template.template.id) },
                            modifier = Modifier.fillMaxWidth(),
                            tonal = true,
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { template ->
        RenameTemplateDialog(
            initialName = template.name,
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                renameTarget = null
                viewModel.renameTemplate(template.id, name)
            },
        )
    }

    moveTarget?.let { template ->
        MoveDayDialog(
            currentDay = template.dayOfWeek,
            dayPlans = state.dayPlans,
            onDismiss = { moveTarget = null },
            onPick = { day ->
                moveTarget = null
                val occupant = state.dayPlans.getOrNull(day - 1)
                if (occupant != null) {
                    moveConflict = MoveConflict(
                        templateId = template.id,
                        templateName = template.name,
                        day = day,
                        occupantName = occupant.template.name,
                    )
                } else {
                    viewModel.moveToDay(template.id, day)
                }
            },
        )
    }

    moveConflict?.let { conflict ->
        ConfirmDialog(
            title = "День уже занят",
            text = "На этот день стоит «${conflict.occupantName}». Она останется без дня, " +
                "а «${conflict.templateName}» переедет сюда.",
            confirmText = "Перенести",
            onConfirm = {
                viewModel.moveToDay(conflict.templateId, conflict.day)
                moveConflict = null
            },
            onDismiss = { moveConflict = null },
        )
    }

    if (showGenerator) {
        PlanGeneratorDialog(
            onDismiss = { showGenerator = false },
            onConfirm = { equipment, goal ->
                showGenerator = false
                viewModel.generateProgram(equipment, goal)
            },
        )
    }

    paramEdit?.let { edit ->
        TemplateItemEditDialog(
            item = edit.item,
            exerciseName = edit.exerciseName,
            initialWeightStepKg = edit.weightStepKg,
            showWeightStep = edit.showWeightStep,
            onDismiss = { paramEdit = null },
            onConfirm = { sets, repMin, repMax, rest, note, startWeight, weightStep ->
                viewModel.updateItem(edit.item, sets, repMin, repMax, rest, note, startWeight, weightStep)
                paramEdit = null
            },
        )
    }

    deleteItemTarget?.let { ui ->
        ConfirmDialog(
            title = "Удалить упражнение?",
            text = "«${ui.exercise.name}» исчезнет из этой тренировки. Прошлые записи останутся.",
            confirmText = "Удалить",
            destructive = true,
            onConfirm = {
                viewModel.removeItem(ui.item.id)
                deleteItemTarget = null
            },
            onDismiss = { deleteItemTarget = null },
        )
    }

    deleteTemplateTarget?.let { template ->
        ConfirmDialog(
            title = "Удалить тренировку?",
            text = "«${template.name}» и её упражнения будут удалены. История тренировок останется.",
            confirmText = "Удалить",
            destructive = true,
            onConfirm = {
                viewModel.deleteTemplate(template.id)
                deleteTemplateTarget = null
            },
            onDismiss = { deleteTemplateTarget = null },
        )
    }

    if (showCreateProgram) {
        CreateProgramDialog(
            canCopyCurrent = state.activeProgram != null,
            onDismiss = { showCreateProgram = false },
            onConfirm = { name, copy ->
                showCreateProgram = false
                viewModel.createProgram(name, copy)
            },
        )
    }

    renameProgramTarget?.let { program ->
        RenameTemplateDialog(
            initialName = program.name,
            onDismiss = { renameProgramTarget = null },
            onConfirm = { newName ->
                renameProgramTarget = null
                viewModel.renameProgram(program.id, newName)
            },
        )
    }

    deleteProgramTarget?.let { program ->
        ConfirmDialog(
            title = "Удалить программу?",
            text = "«${program.name}» и все её шаблоны дней будут удалены. История тренировок останется.",
            confirmText = "Удалить",
            destructive = true,
            onConfirm = {
                viewModel.deleteProgram(program.id)
                deleteProgramTarget = null
            },
            onDismiss = { deleteProgramTarget = null },
        )
    }

    picker?.let { target ->
        ExercisePickerSheet(
            exercises = state.exercises,
            title = when (target) {
                is PickerState.Add -> "Добавить упражнение"
                is PickerState.Replace -> "Заменить упражнение"
            },
            onDismiss = { picker = null },
            onPick = { exercise ->
                when (target) {
                    is PickerState.Add -> viewModel.addExercise(target.templateId, exercise.id)
                    is PickerState.Replace -> viewModel.replaceExercise(
                        itemId = target.itemId,
                        exerciseId = exercise.id,
                        note = target.note,
                    )
                }
                picker = null
            },
            onCreateCustom = {
                picker = null
                onCreateExercise()
            },
        )
    }
}

@Composable
private fun WeekDayPicker(
    selectedDay: Int,
    dayPlans: List<TemplateWithExercises?>,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        (1..7).forEach { day ->
            val hasPlan = dayPlans.getOrNull(day - 1) != null
            val isSelected = day == selectedDay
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
                    .heightIn(min = 52.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = Schedule.dayShortName(day),
                            style = MaterialTheme.typography.labelLarge,
                            color = when {
                                isSelected -> MaterialTheme.colorScheme.onPrimary
                                hasPlan -> MaterialTheme.colorScheme.onPrimaryContainer
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        if (hasPlan) {
                            Box(
                                modifier = Modifier
                                    .size(4.dp)
                                    .background(
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        },
                                        shape = RoundedCornerShape(2.dp),
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NoTemplateCard(
    dayName: String,
    firstTemplate: Boolean,
    onCreate: () -> Unit,
) {
    AppCard {
        Text("Тренировка не задана", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (firstTemplate) {
                "Пока в расписании нет тренировок. Создай первую на $dayName и добавь упражнения."
            } else {
                "На $dayName нет плана. Создай тренировку и добавь упражнения."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        BigButton(
            text = "Создать тренировку",
            onClick = onCreate,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Filled.Add, contentDescription = null)
        }
    }
}

@Composable
private fun UnassignedTemplateRow(
    template: TemplateWithExercises,
    onAttach: () -> Unit,
) {
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = template.template.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${exerciseCountText(template.sortedItems.size)} · без дня",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextAction("Привязать", onAttach)
        }
    }
}

@Composable
private fun TemplateCard(
    template: WorkoutTemplateEntity,
    dayName: String,
    itemCount: Int,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDetach: () -> Unit,
    onDelete: () -> Unit,
) {
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = template.name,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$dayName · ${exerciseCountText(itemCount)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onRename, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = "Переименовать тренировку",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        QuietButton(
            text = "Перенести на другой день",
            onClick = onMove,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextAction("Отвязать от дня", onDetach)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDelete) {
                Text("Удалить", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun TemplateItemRow(
    position: Int,
    total: Int,
    ui: ScheduleItemUi,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEdit: () -> Unit,
    onReplace: () -> Unit,
    onToggleSuperset: () -> Unit,
    onDelete: () -> Unit,
) {
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${position + 1}",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(24.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = ui.exercise.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val repUnit = if (ui.exercise.isTimed) "с" else "повт."
                val stepSuffix = if (!(ui.exercise.isTimed && ui.exercise.equipment == Equipment.BODYWEIGHT)) {
                    " · шаг ${ui.exercise.weightStepKg.format()} кг"
                } else {
                    ""
                }
                Text(
                    text = "${ui.item.sets.plural(Plurals.sets)} · ${ui.item.repMin}–${ui.item.repMax} $repUnit$stepSuffix",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = ui.item.supersetGroup?.let {
                        "Суперсет ${('A' + (it - 1) % 26)} · разъединить"
                    } ?: "В суперсет",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier
                        .clickable(onClick = onToggleSuperset)
                        .padding(vertical = 4.dp),
                )
            }
            IconButton(
                onClick = onMoveUp,
                enabled = position > 0,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowUp,
                    contentDescription = "Выше",
                )
            }
            IconButton(
                onClick = onMoveDown,
                enabled = position < total - 1,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = "Ниже",
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextAction("Параметры", onEdit)
            TextAction("Заменить", onReplace)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = "Удалить упражнение",
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun RenameTemplateDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Название тренировки") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(60) },
                label = { Text("Название") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name) },
                enabled = name.isNotBlank(),
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
private fun MoveDayDialog(
    currentDay: Int?,
    dayPlans: List<TemplateWithExercises?>,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Перенести на другой день") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                (1..7).filter { it != currentDay }.forEach { day ->
                    val occupant = dayPlans.getOrNull(day - 1)
                    TextButton(
                        onClick = { onPick(day) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = Schedule.dayName(day).capitalized(),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = occupant?.template?.name ?: "свободно",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.End,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

private data class ParamEdit(
    val item: TemplateExerciseEntity,
    val exerciseName: String,
    val weightStepKg: Double,
    val showWeightStep: Boolean,
)

private data class MoveConflict(
    val templateId: Long,
    val templateName: String,
    val day: Int,
    val occupantName: String,
)

private sealed interface PickerState {
    data class Add(val templateId: Long) : PickerState
    data class Replace(val itemId: Long, val note: String) : PickerState
}

private fun String.capitalized(): String = replaceFirstChar { it.uppercaseChar() }

private fun exerciseCountText(count: Int): String =
    if (count == 0) "нет упражнений" else count.plural(Plurals.exercises)

/** Один диалог на все параметры упражнения в шаблоне: подходы, повторы, отдых, вес и заметка. */
@Composable
private fun TemplateItemEditDialog(
    item: TemplateExerciseEntity,
    exerciseName: String,
    initialWeightStepKg: Double,
    showWeightStep: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (
        sets: Int,
        repMin: Int,
        repMax: Int,
        rest: Int?,
        note: String,
        startWeight: Double?,
        weightStepKg: Double?,
    ) -> Unit,
) {
    var sets by remember(item.id) { mutableStateOf(item.sets.toString()) }
    var repMin by remember(item.id) { mutableStateOf(item.repMin.toString()) }
    var repMax by remember(item.id) { mutableStateOf(item.repMax.toString()) }
    var rest by remember(item.id) { mutableStateOf(item.restSeconds?.toString().orEmpty()) }
    var startWeight by remember(item.id) { mutableStateOf(item.startWeightKg?.format().orEmpty()) }
    var weightStep by remember(item.id) { mutableStateOf(initialWeightStepKg.format()) }
    var note by remember(item.id) { mutableStateOf(item.note) }

    val setsValue = sets.toIntOrNull()
    val repMinValue = repMin.toIntOrNull()
    val repMaxValue = repMax.toIntOrNull()
    val weightStepValue = weightStep.replace(',', '.').toDoubleOrNull()
    val stepValid = !showWeightStep || (weightStepValue != null && weightStepValue.isFinite() && weightStepValue in 0.25..50.0)
    val valid = setsValue != null && setsValue > 0 &&
        repMinValue != null && repMinValue > 0 &&
        repMaxValue != null && repMaxValue >= repMinValue &&
        stepValid

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Настройки · $exerciseName") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = sets,
                    onValueChange = { sets = it.filter(Char::isDigit).take(2) },
                    label = { Text("Подходы") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = repMin,
                        onValueChange = { repMin = it.filter(Char::isDigit).take(3) },
                        label = { Text("Повторы от") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = repMax,
                        onValueChange = { repMax = it.filter(Char::isDigit).take(3) },
                        label = { Text("до") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = rest,
                    onValueChange = { rest = it.filter(Char::isDigit).take(3) },
                    label = { Text("Отдых, с (пусто — по умолчанию)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startWeight,
                        onValueChange = {
                            startWeight = it.filter { c -> c.isDigit() || c == ',' || c == '.' }.take(6)
                        },
                        label = { Text("Старт, кг") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    if (showWeightStep) {
                        OutlinedTextField(
                            value = weightStep,
                            onValueChange = {
                                weightStep = it.filter { c -> c.isDigit() || c == ',' || c == '.' }.take(6)
                            },
                            label = { Text("Шаг, кг") },
                            isError = weightStep.isNotEmpty() && !stepValid,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(200) },
                    label = { Text("Заметка") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        setsValue!!,
                        repMinValue!!,
                        repMaxValue!!,
                        rest.toIntOrNull(),
                        note,
                        startWeight.replace(',', '.').toDoubleOrNull(),
                        if (showWeightStep) weightStepValue else null,
                    )
                },
                enabled = valid,
            ) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

/** Генератор: оборудование и цель, затем программа раскладывается по дням. */
@Composable
private fun PlanGeneratorDialog(
    onDismiss: () -> Unit,
    onConfirm: (Set<Equipment>, TrainingGoal) -> Unit,
) {
    var equipment by remember { mutableStateOf(Equipment.entries.toSet()) }
    var goal by remember { mutableStateOf(TrainingGoal.HYPERTROPHY) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Сгенерировать программу") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Оборудование", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Equipment.entries.forEach { option ->
                        FilterChip(
                            selected = option in equipment,
                            onClick = {
                                equipment = if (option in equipment) equipment - option else equipment + option
                            },
                            label = { Text(option.label) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Цель", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TrainingGoal.entries.forEach { option ->
                        FilterChip(
                            selected = goal == option,
                            onClick = { goal = option },
                            label = { Text(option.label) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Текущие шаблоны будут заменены. Если старая программа нужна, " +
                        "сначала сделай резервную копию.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = equipment.isNotEmpty(),
                onClick = { onConfirm(equipment, goal) },
            ) { Text("Сгенерировать") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
private fun ProgramSwitcherCard(
    programs: List<TrainingProgramEntity>,
    activeProgram: TrainingProgramEntity?,
    onSelect: (Long) -> Unit,
    onCreate: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Программа",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            if (activeProgram != null) {
                IconButton(onClick = onRename, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.Edit, contentDescription = "Переименовать программу", modifier = Modifier.size(18.dp))
                }
                if (programs.size > 1) {
                    IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.Delete, contentDescription = "Удалить программу", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            programs.forEach { program ->
                FilterChip(
                    selected = program.id == activeProgram?.id,
                    onClick = { onSelect(program.id) },
                    label = { Text(program.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            AssistChip(
                onClick = onCreate,
                label = { Text("+ Новая") },
            )
        }
    }
}

@Composable
private fun CreateProgramDialog(
    canCopyCurrent: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (name: String, copyCurrent: Boolean) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var copyCurrent by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новая программа") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(80) },
                    label = { Text("Название") },
                    placeholder = { Text("Например, Дом с гантелями") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (canCopyCurrent) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { copyCurrent = !copyCurrent },
                    ) {
                        Checkbox(checked = copyCurrent, onCheckedChange = { copyCurrent = it })
                        Text(
                            "Скопировать шаблоны из текущей программы",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name, copyCurrent) },
                enabled = name.isNotBlank(),
            ) { Text("Создать") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}
