package ru.gigagym.app.ui.library

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import ru.gigagym.app.data.media.machinePhoto
import ru.gigagym.app.data.media.techniquePhoto
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.seed.ExerciseAliases
import ru.gigagym.app.domain.BodyweightSupport
import ru.gigagym.app.domain.Technique3dCatalog
import ru.gigagym.app.domain.format
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.EmptyState
import ru.gigagym.app.ui.components.ExercisePhoto
import ru.gigagym.app.ui.components.LineChart
import ru.gigagym.app.ui.components.LoadingScreen
import ru.gigagym.app.ui.components.QuietButton
import ru.gigagym.app.ui.components.ScreenTopBar
import ru.gigagym.app.ui.components.SectionTitle
import ru.gigagym.app.ui.util.ConfirmDialog
import ru.gigagym.app.ui.util.PhotoSourceDialog
import ru.gigagym.app.ui.util.WeightStepDialog
import ru.gigagym.app.util.Dates
import java.io.File
import java.time.LocalDate

@Composable
fun ExerciseDetailScreen(
    viewModel: ExerciseDetailViewModel,
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    onOpenHistory: (Long) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var photoDialogFor by remember { mutableStateOf<PhotoTarget?>(null) }
    var pendingCameraTarget by rememberSaveable { mutableStateOf<PhotoTarget?>(null) }
    var cameraFile by rememberSaveable { mutableStateOf<File?>(null) }
    var currentPhotoTarget by rememberSaveable { mutableStateOf<PhotoTarget?>(null) }
    var confirmArchive by remember { mutableStateOf(false) }
    var editWeightStep by remember { mutableStateOf(false) }
    var fullscreen3d by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val target = currentPhotoTarget
        if (uri != null && target != null) viewModel.setPhoto(uri, target)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val target = pendingCameraTarget
        val file = cameraFile
        if (success && target != null && file != null) {
            viewModel.saveCapturedPhoto(file, target)
        } else {
            file?.delete()
        }
        pendingCameraTarget = null
        cameraFile = null
    }
    fun launchCameraFor(target: PhotoTarget) {
        currentPhotoTarget = target
        pendingCameraTarget = target
        val file = cameraFileFor(context)
        cameraFile = file
        runCatching { camera.launch(cameraUri(context, file)) }
            .onFailure {
                file.delete()
                cameraFile = null
                pendingCameraTarget = null
                scope.launch { snackbarHostState.showSnackbar("Камера недоступна") }
            }
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val target = pendingCameraTarget
        if (granted && target != null) {
            launchCameraFor(target)
        } else {
            pendingCameraTarget = null
            scope.launch { snackbarHostState.showSnackbar("Нет доступа к камере") }
        }
    }

    val exercise = state.exercise

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = exercise?.name ?: "Упражнение",
                subtitle = exercise?.let { "${it.muscleGroup.label} · ${it.equipment.label}" },
                onBack = onBack,
            ) {
                if (exercise != null) {
                    IconButton(onClick = { onEdit(exercise.id) }) {
                        Icon(Icons.Filled.Edit, contentDescription = "Редактировать")
                    }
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
        if (exercise == null) {
            Box(Modifier.padding(padding)) {
                EmptyState(
                    title = "Упражнение не найдено",
                    text = "Возможно, оно было удалено.",
                    actionText = "Назад",
                    onAction = onBack,
                )
            }
            return@Scaffold
        }
        val usesMachine = exercise.equipment == Equipment.MACHINE || exercise.equipment == Equipment.CABLE
        val startTitle = if (usesMachine) "Тренажёр" else "Исходное"
        val finishTitle = if (usesMachine) "Техника" else "Рабочее"
        val spec3d = remember(exercise.name) { Technique3dCatalog.specFor(exercise.name) }
        var show3dTab by rememberSaveable(exercise.id) { mutableStateOf(spec3d != null) }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (spec3d != null) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = show3dTab,
                            onClick = { show3dTab = true },
                            label = { Text("3D-техника") },
                        )
                        FilterChip(
                            selected = !show3dTab,
                            onClick = { show3dTab = false },
                            label = { Text("Фото") },
                        )
                    }
                }
            }

            if (spec3d != null && show3dTab) {
                item {
                    AppCard {
                        if (fullscreen3d) {
                            Box(Modifier.fillMaxWidth().height(296.dp))
                        } else {
                            Technique3dPlayer(
                                spec = spec3d,
                                exerciseName = exercise.name,
                                isFullscreen = false,
                                onToggleFullscreen = { fullscreen3d = true },
                                onFallbackToPhotos = { show3dTab = false },
                            )
                        }
                    }
                }
            } else {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PhotoTile(
                            title = startTitle,
                            path = exercise.machinePhoto(),
                            equipment = exercise.equipment,
                            target = PhotoTarget.MACHINE,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                currentPhotoTarget = PhotoTarget.MACHINE
                                photoDialogFor = PhotoTarget.MACHINE
                            },
                        )
                        PhotoTile(
                            title = finishTitle,
                            path = exercise.techniquePhoto(),
                            equipment = exercise.equipment,
                            target = PhotoTarget.TECHNIQUE,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                currentPhotoTarget = PhotoTarget.TECHNIQUE
                                photoDialogFor = PhotoTarget.TECHNIQUE
                            },
                        )
                    }
                }
            }

            item {
                AppCard {
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("Подходы", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "${exercise.repMin}–${exercise.repMax} " + if (exercise.isTimed) "с" else "повт.",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        if (!(exercise.isTimed && exercise.equipment == Equipment.BODYWEIGHT)) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { editWeightStep = true }
                                    .padding(vertical = 2.dp),
                            ) {
                                Text("Шаг веса", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    "${exercise.weightStepKg.format()} кг",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Отдых", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${exercise.restSeconds} с", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    if (exercise.equipment == ru.gigagym.app.data.model.Equipment.BARBELL) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Гриф: ${(exercise.barWeightKg ?: 20.0).format()} кг",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (exercise.equipment != Equipment.BODYWEIGHT && BodyweightSupport.isSupported(exercise)) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Можно выполнять со своим весом (0 кг)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    val aliases = remember(exercise.name) { ExerciseAliases.aliasesOf(exercise.name) }
                    if (aliases.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Другие названия",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            aliases.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (exercise.isCustom) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Своё упражнение",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }

            item { SectionTitle("Как делать") }

            item {
                AppCard {
                    val steps = remember(exercise.instructions) {
                        exercise.instructions.split("\n").filter { it.isNotBlank() }
                    }
                    steps.forEachIndexed { index, step ->
                        Row(Modifier.padding(vertical = 4.dp)) {
                            Text(
                                "${index + 1}.",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.width(24.dp),
                            )
                            Text(step, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }

            if (state.history.isNotEmpty()) {
                item { SectionTitle("Последние результаты") }
                item {
                    AppCard {
                        Text(
                            "Прошлый раз: ${state.lastSummary ?: "—"}",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        state.record?.let { record ->
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Рекорд: ${record.bestWeightKg.format()} кг × ${record.bestWeightReps} · " +
                                    "расчётный максимум ${record.bestE1rmKg.format()} кг",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        val chronologicalHistory = remember(state.history) { state.history.reversed() }
                        val points = remember(chronologicalHistory) {
                            chronologicalHistory.map {
                                (it.workingSets.maxOfOrNull { set -> set.weightKg } ?: 0.0).toFloat()
                            }
                        }
                        val painEpochDays = remember(state.painMarks) {
                            state.painMarks.mapTo(mutableSetOf()) { it.epochDay }
                        }
                        val markers = remember(chronologicalHistory, painEpochDays) {
                            chronologicalHistory.map { it.date.toEpochDay() in painEpochDays }
                        }
                        LineChart(points = points, markers = markers, height = 120.dp)
                        state.painMarks.take(5).forEach { mark ->
                            Text(
                                "${mark.zone.label} · ${Dates.short(LocalDate.ofEpochDay(mark.epochDay))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        state.painWarning?.let { zone ->
                            Text(
                                "${zone.label}: отмечено 2 тренировки подряд — снизь вес на шаг или замени упражнение",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        QuietButton(
                            text = "История и график",
                            onClick = { onOpenHistory(exercise.id) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuietButton(
                        text = "Редактировать карточку",
                        onClick = { onEdit(exercise.id) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (exercise.isArchived) {
                        TextButton(
                            onClick = { viewModel.save(exercise.copy(isArchived = false)) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Вернуть в базу")
                        }
                    } else if (exercise.isCustom) {
                        TextButton(onClick = { confirmArchive = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Скрыть упражнение из базы", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Text(
                        "Встроенные фото — Free Exercise DB (public domain), их можно заменить своими. " +
                            "Текст упражнения — свой или из свободных материалов.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    photoDialogFor?.let { target ->
        PhotoSourceDialog(
            onDismiss = { photoDialogFor = null },
            onGallery = {
                currentPhotoTarget = target
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onCamera = {
                val hasPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED
                if (hasPermission) {
                    launchCameraFor(target)
                } else {
                    pendingCameraTarget = target
                    cameraPermission.launch(Manifest.permission.CAMERA)
                }
            },
            // Встроенное фото удалять нечего: «Удалить» показываем только для своего.
            onDelete = when (target) {
                PhotoTarget.MACHINE -> exercise?.machinePhotoPath
                PhotoTarget.TECHNIQUE -> exercise?.techniquePhotoPath
            }?.let { { viewModel.clearPhoto(target) } },
        )
    }

    if (confirmArchive) {
        ConfirmDialog(
            title = "Скрыть упражнение?",
            text = "Оно исчезнет из базы и из выбора, но останется в истории тренировок.",
            confirmText = "Скрыть",
            destructive = true,
            onConfirm = {
                confirmArchive = false
                viewModel.archive(onBack)
            },
            onDismiss = { confirmArchive = false },
        )
    }

    val currentExercise = exercise
    if (editWeightStep && currentExercise != null) {
        WeightStepDialog(
            initialKg = currentExercise.weightStepKg,
            exerciseName = currentExercise.name,
            onDismiss = { editWeightStep = false },
            onConfirm = { newStep ->
                editWeightStep = false
                viewModel.setWeightStep(newStep)
            },
        )
    }

    val currentSpec3d = currentExercise?.let { Technique3dCatalog.specFor(it.name) }
    if (fullscreen3d && currentExercise != null && currentSpec3d != null) {
        Technique3dFullscreenDialog(
            spec = currentSpec3d,
            exerciseName = currentExercise.name,
            onDismiss = { fullscreen3d = false },
        )
    }
}

@Composable
private fun PhotoTile(
    title: String,
    path: String?,
    equipment: Equipment,
    target: PhotoTarget,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(modifier = modifier) {
        ExercisePhoto(
            path = path,
            equipment = equipment,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            caption = title,
        )
        TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
            Text(if (path == null) "Добавить фото" else "Заменить", style = MaterialTheme.typography.bodySmall)
        }
        Text(
            title,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

fun cameraFileFor(context: Context): File {
    val dir = File(context.filesDir, "photos").apply { mkdirs() }
    return File(dir, "camera_${System.currentTimeMillis()}.jpg")
}

fun cameraUri(context: Context, file: File): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
