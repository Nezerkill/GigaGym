package ru.gigagym.app.ui.nutrition

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.gigagym.app.data.db.entity.NutritionEntryEntity
import ru.gigagym.app.domain.format
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.BigButton
import ru.gigagym.app.ui.components.EmptyState
import ru.gigagym.app.ui.components.LoadingScreen
import ru.gigagym.app.ui.components.ScreenTopBar
import ru.gigagym.app.ui.components.TextAction
import ru.gigagym.app.util.Dates
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/** Фото еды: уменьшенная картинка для превью и base64 для Gemini. */
private data class FoodPhoto(val bitmap: Bitmap, val base64: String)

private const val MAX_FOOD_PHOTO_SIDE = 1024

/** Читает фото в два прохода (с inSampleSize), ужимает до 1024 px и кодирует в JPEG base64. */
private fun readFoodPhoto(context: Context, uri: Uri): FoodPhoto? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, bounds)
    }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sample = 1
    val largest = maxOf(bounds.outWidth, bounds.outHeight)
    while (largest / (sample * 2) >= MAX_FOOD_PHOTO_SIDE) {
        sample *= 2
    }
    val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sample }
    val decoded = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, decodeOptions)
    } ?: return null

    val maxSide = MAX_FOOD_PHOTO_SIDE.toFloat()
    val scaleFactor = minOf(1f, maxSide / maxOf(decoded.width, decoded.height).toFloat())
    val bitmap = if (scaleFactor < 1f) {
        val scaled = decoded.scale(
            width = (decoded.width * scaleFactor).toInt().coerceAtLeast(1),
            height = (decoded.height * scaleFactor).toInt().coerceAtLeast(1),
        )
        if (scaled !== decoded) decoded.recycle()
        scaled
    } else {
        decoded
    }
    val out = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out)
    FoodPhoto(bitmap, Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
}.getOrNull()

/** Дневник питания: ручной ввод и оценка еды через Gemini по ключу пользователя. */
@Composable
fun NutritionScreen(
    viewModel: NutritionViewModel,
    onBack: (() -> Unit)?,
    onOpenSettings: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val ai by viewModel.ai.collectAsStateWithLifecycle()
    var description by rememberSaveable { mutableStateOf("") }
    var meal by rememberSaveable { mutableStateOf("BREAKFAST") }
    var showManualDialog by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var photo by remember { mutableStateOf<FoodPhoto?>(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshDate()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val pickPhoto = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val loaded = withContext(Dispatchers.IO) { readFoodPhoto(context, uri) }
                if (loaded != null) {
                    photo = loaded
                } else {
                    snackbarHostState.showSnackbar("Не удалось прочитать выбранное фото")
                }
            }
        }
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = "Питание",
                subtitle = Dates.full(state.date),
                onBack = onBack,
                actions = {
                    IconButton(onClick = viewModel::previousDay) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = "Предыдущий день",
                        )
                    }
                    IconButton(onClick = viewModel::nextDay, enabled = !state.isToday) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Следующий день",
                        )
                    }
                    IconButton(onClick = { showManualDialog = true }) {
                        Icon(Icons.Filled.Add, contentDescription = "Добавить запись вручную")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (state.loading) {
            LoadingScreen(Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "totals") { NutritionTotalsCard(state) }

            item(key = "ai") {
                NutritionAiCard(
                    description = description,
                    meal = meal,
                    ai = ai,
                    photo = photo?.bitmap,
                    onDescription = { description = it },
                    onMeal = { meal = it },
                    onPickPhoto = {
                        pickPhoto.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    onClearPhoto = { photo = null },
                    onAnalyze = { viewModel.analyze(description, meal, photo?.base64) },
                    onAdd = {
                        viewModel.addAnalyzed()
                        description = ""
                        photo = null
                    },
                    onCancel = viewModel::cancelAnalyzed,
                    onManual = { showManualDialog = true },
                    onOpenSettings = onOpenSettings,
                )
            }

            if (state.entries.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        title = "Пока пусто",
                        text = "Опиши приём пищи, приложи фото для оценки Gemini или добавь блюдо вручную.",
                    )
                }
            } else {
                items(state.entries, key = { it.id }) { entry ->
                    NutritionEntryRow(entry = entry, onDelete = { viewModel.delete(entry.id) })
                }
            }
        }
    }

    if (showManualDialog) {
        ManualNutritionDialog(
            initialMeal = meal,
            onDismiss = { showManualDialog = false },
            onConfirm = { chosenMeal, name, grams, kcal, protein, fat, carbs ->
                meal = chosenMeal
                showManualDialog = false
                viewModel.addManual(chosenMeal, name, grams, kcal, protein, fat, carbs)
            },
        )
    }
}

@Composable
private fun NutritionTotalsCard(state: NutritionUiState) {
    AppCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
        Text(
            if (state.isToday) "Сегодня" else Dates.shortWithYear(state.date),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "${state.kcal} / ${state.kcalTarget} ккал",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Text(
            "Б ${state.proteinG.roundToInt()} / ${state.proteinTarget} г · " +
                "Ж ${state.fatG.roundToInt()} г · У ${state.carbsG.roundToInt()} г",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NutritionAiCard(
    description: String,
    meal: String,
    ai: NutritionAiState,
    photo: Bitmap?,
    onDescription: (String) -> Unit,
    onMeal: (String) -> Unit,
    onPickPhoto: () -> Unit,
    onClearPhoto: () -> Unit,
    onAnalyze: () -> Unit,
    onAdd: () -> Unit,
    onCancel: () -> Unit,
    onManual: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    AppCard {
        Text("Опиши, что съел", style = MaterialTheme.typography.titleMedium)
        Text(
            "Можно текстом, фото или фото с уточнением: «тарелка борща, ломтик хлеба». " +
                "Ключ Gemini задаётся в настройках, либо можно ввести блюдо вручную.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = description,
            onValueChange = { onDescription(it.take(500)) },
            placeholder = { Text("Что было в этот приём пищи?") },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextButton(onClick = onPickPhoto) {
                Text(if (photo == null) "Добавить фото" else "Заменить фото")
            }
            if (photo != null) {
                Image(
                    bitmap = photo.asImageBitmap(),
                    contentDescription = "Фото еды",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
                TextButton(onClick = onClearPhoto) { Text("Убрать") }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onManual) { Text("Вручную") }
        }
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            NutritionViewModel.meals.forEach { (code, label) ->
                FilterChip(
                    selected = meal == code,
                    onClick = { onMeal(code) },
                    label = { Text(label) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        when (val current = ai) {
            NutritionAiState.Idle -> Unit
            NutritionAiState.Analyzing -> Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(Modifier.size(18.dp))
                Text("Gemini оценивает…", style = MaterialTheme.typography.bodyMedium)
            }
            is NutritionAiState.Error -> {
                Text(
                    current.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                TextAction("Открыть настройки", onClick = onOpenSettings)
            }
            is NutritionAiState.Ready -> {
                val total = current.items.sumOf { it.kcal }
                Text(
                    "Оценка · $total ккал",
                    style = MaterialTheme.typography.titleSmall,
                )
                current.items.forEach { item ->
                    Text(
                        "${item.name} · ${item.grams.roundToInt()} г · ${item.kcal} ккал",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Б ${item.proteinG.format()} · Ж ${item.fatG.format()} · У ${item.carbsG.format()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onCancel) { Text("Отмена") }
                    BigButton(
                        text = "Добавить",
                        onClick = onAdd,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        BigButton(
            text = "Оценить",
            onClick = onAnalyze,
            enabled = (description.isNotBlank() || photo != null) &&
                ai !is NutritionAiState.Analyzing,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManualNutritionDialog(
    initialMeal: String,
    onDismiss: () -> Unit,
    onConfirm: (meal: String, name: String, grams: Double, kcal: Int, protein: Double, fat: Double, carbs: Double) -> Unit,
) {
    var meal by remember { mutableStateOf(initialMeal) }
    var name by remember { mutableStateOf("") }
    var grams by remember { mutableStateOf("") }
    var kcal by remember { mutableStateOf("") }
    var protein by remember { mutableStateOf("") }
    var fat by remember { mutableStateOf("") }
    var carbs by remember { mutableStateOf("") }
    val kcalValue = kcal.toIntOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Добавить блюдо") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    NutritionViewModel.meals.forEach { (code, label) ->
                        FilterChip(
                            selected = meal == code,
                            onClick = { meal = code },
                            label = { Text(label) },
                        )
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(120) },
                    label = { Text("Название") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = kcal,
                        onValueChange = { kcal = it.filter(Char::isDigit).take(5) },
                        label = { Text("Ккал") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = grams,
                        onValueChange = { v -> grams = v.filter { it.isDigit() || it == ',' || it == '.' }.take(6) },
                        label = { Text("Граммы") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = protein,
                        onValueChange = { v -> protein = v.filter { it.isDigit() || it == ',' || it == '.' }.take(5) },
                        label = { Text("Б, г") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = fat,
                        onValueChange = { v -> fat = v.filter { it.isDigit() || it == ',' || it == '.' }.take(5) },
                        label = { Text("Ж, г") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = carbs,
                        onValueChange = { v -> carbs = v.filter { it.isDigit() || it == ',' || it == '.' }.take(5) },
                        label = { Text("У, г") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        meal,
                        name,
                        grams.replace(',', '.').toDoubleOrNull() ?: 0.0,
                        kcalValue ?: 0,
                        protein.replace(',', '.').toDoubleOrNull() ?: 0.0,
                        fat.replace(',', '.').toDoubleOrNull() ?: 0.0,
                        carbs.replace(',', '.').toDoubleOrNull() ?: 0.0,
                    )
                },
                enabled = name.isNotBlank() && kcalValue != null,
            ) { Text("Добавить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
private fun NutritionEntryRow(entry: NutritionEntryEntity, onDelete: () -> Unit) {
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${NutritionViewModel.mealName(entry.meal)} · ${entry.name}",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    "${entry.kcal} ккал · Б ${entry.proteinG.format()} · " +
                        "Ж ${entry.fatG.format()} · У ${entry.carbsG.format()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(44.dp)) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "Удалить запись",
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
