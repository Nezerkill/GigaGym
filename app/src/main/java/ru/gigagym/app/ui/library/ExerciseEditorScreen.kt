package ru.gigagym.app.ui.library

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.model.Progression
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.BigButton
import ru.gigagym.app.ui.components.ExercisePhoto
import ru.gigagym.app.ui.components.LoadingScreen
import ru.gigagym.app.ui.components.QuietButton
import ru.gigagym.app.ui.components.ScreenTopBar
import ru.gigagym.app.ui.components.SectionTitle
import ru.gigagym.app.ui.util.ConfirmDialog
import ru.gigagym.app.ui.util.PhotoSourceDialog
import java.io.File

/**
 * Карточка упражнения: создание своего или правка существующего.
 * Вызывается навигацией; [onSaved] получает id сохранённой записи.
 */
@Composable
fun ExerciseEditorScreen(
    viewModel: ExerciseEditorViewModel,
    onBack: () -> Unit,
    onSaved: (Long) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val scope = rememberCoroutineScope()
    var showExitDialog by remember { mutableStateOf(false) }
    var photoDialogFor by remember { mutableStateOf<PhotoTarget?>(null) }
    var pickerTargetName by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCameraTargetName by rememberSaveable { mutableStateOf<String?>(null) }
    var cameraFilePath by rememberSaveable { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val target = pickerTargetName?.let { runCatching { PhotoTarget.valueOf(it) }.getOrNull() }
        pickerTargetName = null
        if (uri != null && target != null) viewModel.setPhoto(uri, target)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val target = pendingCameraTargetName?.let { runCatching { PhotoTarget.valueOf(it) }.getOrNull() }
        val file = cameraFilePath?.let(::File)
        pendingCameraTargetName = null
        cameraFilePath = null
        if (success && target != null && file != null) {
            viewModel.saveCapturedPhoto(file, target)
        } else if (file != null) {
            scope.launch(Dispatchers.IO) { runCatching { file.delete() } }
        }
    }
    fun launchCameraFor(target: PhotoTarget) {
        pendingCameraTargetName = target.name
        val file = cameraFileFor(context)
        cameraFilePath = file.absolutePath
        runCatching { camera.launch(cameraUri(context, file)) }
            .onFailure {
                scope.launch(Dispatchers.IO) { runCatching { file.delete() } }
                cameraFilePath = null
                pendingCameraTargetName = null
                scope.launch { snackbarHostState.showSnackbar("Камера недоступна") }
            }
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val target = pendingCameraTargetName?.let { runCatching { PhotoTarget.valueOf(it) }.getOrNull() }
        if (granted && target != null) {
            launchCameraFor(target)
        } else {
            pendingCameraTargetName = null
            scope.launch { snackbarHostState.showSnackbar("Нет доступа к камере") }
        }
    }

    fun requestBack() {
        if (state.hasChanges) showExitDialog = true else onBack()
    }

    BackHandler { requestBack() }

    LaunchedEffect(state.validationErrorId) {
        val message = state.validationError
        if (state.validationErrorId > 0 && message != null) {
            snackbarHostState.showSnackbar(message)
        }
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = if (state.isNew) "Новое упражнение" else "Редактирование",
                onBack = { requestBack() },
            ) {
                TextButton(
                    onClick = { viewModel.save(onSaved) },
                    enabled = !state.saving,
                ) {
                    Text("Сохранить")
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val exercise = state.exercise
        if (exercise == null) {
            LoadingScreen(Modifier.padding(padding))
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    EditorPhotoTile(
                        title = "Тренажёр",
                        path = exercise.machinePhotoPath,
                        equipment = exercise.equipment,
                        onPick = { photoDialogFor = PhotoTarget.MACHINE },
                        onDelete = if (exercise.machinePhotoPath != null) {
                            { viewModel.clearPhoto(PhotoTarget.MACHINE) }
                        } else null,
                        modifier = Modifier.weight(1f),
                    )
                    EditorPhotoTile(
                        title = "Техника",
                        path = exercise.techniquePhotoPath,
                        equipment = exercise.equipment,
                        onPick = { photoDialogFor = PhotoTarget.TECHNIQUE },
                        onDelete = if (exercise.techniquePhotoPath != null) {
                            { viewModel.clearPhoto(PhotoTarget.TECHNIQUE) }
                        } else null,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            item {
                Text(
                    "Без своего фото показывается встроенная картинка упражнения.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            item {
                AppCard {
                    OutlinedTextField(
                        value = exercise.name,
                        onValueChange = { text -> viewModel.update { it.copy(name = text.take(120)) } },
                        label = { Text("Название") },
                        placeholder = { Text("Например, Жим лёжа") },
                        singleLine = true,
                        isError = state.validationError != null && exercise.name.isBlank(),
                        supportingText = { Text("${exercise.name.length}/120") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    ChipRow(
                        title = "Группа мышц",
                        options = MuscleGroup.entries,
                        selected = exercise.muscleGroup,
                        label = { it.label },
                        onSelect = { group -> viewModel.update { it.copy(muscleGroup = group) } },
                    )
                    Spacer(Modifier.height(12.dp))
                    ChipRow(
                        title = "Оборудование",
                        options = Equipment.entries,
                        selected = exercise.equipment,
                        label = { it.label },
                        onSelect = { equipment -> viewModel.setEquipment(equipment) },
                    )
                }
            }

            item {
                AppCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = state.weightStepText,
                            onValueChange = viewModel::setWeightStepText,
                            label = { Text("Шаг веса, кг") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = state.restText,
                            onValueChange = viewModel::setRestText,
                            label = { Text("Отдых, с") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = state.repMinText,
                            onValueChange = viewModel::setRepMinText,
                            label = { Text(if (exercise.isTimed) "Секунд от" else "Повторов от") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = state.repMaxText,
                            onValueChange = viewModel::setRepMaxText,
                            label = { Text(if (exercise.isTimed) "Секунд до" else "Повторов до") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (exercise.equipment == Equipment.BARBELL) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = state.barWeightText,
                            onValueChange = viewModel::setBarWeightText,
                            label = { Text("Вес грифа, кг") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Упражнение на время", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Повторы считаются секундами",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = exercise.isTimed,
                            onCheckedChange = { timed ->
                                viewModel.update {
                                    it.copy(
                                        isTimed = timed,
                                        distanceCapable = if (timed) it.distanceCapable else false,
                                    )
                                }
                            },
                        )
                    }
                    if (exercise.isTimed) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Поддерживает запись расстояния", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "В тренировке можно выбрать секунды или метры",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = exercise.distanceCapable,
                                onCheckedChange = { capable ->
                                    viewModel.update { it.copy(distanceCapable = capable) }
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Прогрессия веса", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        exercise.progression.hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Progression.entries.forEach { option ->
                            FilterChip(
                                selected = exercise.progression == option,
                                onClick = { viewModel.update { it.copy(progression = option) } },
                                label = { Text(option.label) },
                            )
                        }
                    }
                }
            }

            item { SectionTitle("Как делать") }

            item {
                OutlinedTextField(
                    value = exercise.instructions,
                    onValueChange = { text ->
                        viewModel.update { it.copy(instructions = text.take(4000)) }
                    },
                    label = { Text("Каждый шаг с новой строки") },
                    minLines = 5,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            state.validationError?.let { error ->
                item {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }

            item {
                BigButton(
                    text = if (state.saving) "Сохраняем…" else "Сохранить",
                    onClick = { viewModel.save(onSaved) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.saving,
                    icon = { Icon(Icons.Filled.Check, contentDescription = null) },
                )
            }

            item {
                QuietButton(
                    text = "Отмена",
                    onClick = { requestBack() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    photoDialogFor?.let { target ->
        val hasPhoto = when (target) {
            PhotoTarget.MACHINE -> state.exercise?.machinePhotoPath != null
            PhotoTarget.TECHNIQUE -> state.exercise?.techniquePhotoPath != null
        }
        PhotoSourceDialog(
            onDismiss = { photoDialogFor = null },
            onGallery = {
                pickerTargetName = target.name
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
                    pendingCameraTargetName = target.name
                    cameraPermission.launch(Manifest.permission.CAMERA)
                }
            },
            onDelete = if (hasPhoto) ({ viewModel.clearPhoto(target) }) else null,
        )
    }

    if (showExitDialog) {
        ConfirmDialog(
            title = "Выйти без сохранения?",
            text = "Введённые данные и новые фото не сохранятся.",
            confirmText = "Выйти",
            destructive = true,
            onConfirm = {
                showExitDialog = false
                viewModel.discard()
                onBack()
            },
            onDismiss = { showExitDialog = false },
        )
    }
}

@Composable
private fun EditorPhotoTile(
    title: String,
    path: String?,
    equipment: Equipment,
    onPick: () -> Unit,
    onDelete: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
        )
        ExercisePhoto(
            path = path,
            equipment = equipment,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            caption = title,
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = onPick, modifier = Modifier.weight(1f)) {
                Text(
                    text = if (path == null) "Добавить" else "Заменить",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                )
            }
            if (onDelete != null) {
                TextButton(onClick = onDelete, modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Удалить",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun <T> ChipRow(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = {
                    Text(
                        text = label(option),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                    )
                },
            )
        }
    }
}
