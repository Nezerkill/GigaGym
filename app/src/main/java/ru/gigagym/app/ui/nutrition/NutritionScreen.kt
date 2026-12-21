package ru.gigagym.app.ui.nutrition

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.gigagym.app.R
import ru.gigagym.app.data.db.entity.FoodProductEntity
import ru.gigagym.app.data.db.entity.NutritionEntryEntity
import ru.gigagym.app.domain.NutritionGoalMode
import ru.gigagym.app.domain.NutritionLogic
import ru.gigagym.app.domain.RecentFoodItem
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

/** Дневник питания: цели КБЖУ, быстрый повтор, штрихкод, ручной ввод и оценка Gemini. */
@Composable
fun NutritionScreen(
    viewModel: NutritionViewModel,
    onBack: (() -> Unit)?,
    onOpenSettings: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val ai by viewModel.ai.collectAsStateWithLifecycle()
    val barcodeState by viewModel.barcode.collectAsStateWithLifecycle()
    var description by rememberSaveable { mutableStateOf("") }
    var meal by rememberSaveable { mutableStateOf("BREAKFAST") }
    var showManualDialog by rememberSaveable { mutableStateOf(false) }
    var editingEntry by remember { mutableStateOf<NutritionEntryEntity?>(null) }
    var showTargetsDialog by rememberSaveable { mutableStateOf(false) }
    var showBarcodeScanner by rememberSaveable { mutableStateOf(false) }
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
            item(key = "totals") {
                NutritionTotalsCard(
                    state = state,
                    onEditTargets = { showTargetsDialog = true },
                )
            }

            item(key = "quick_actions") {
                NutritionQuickActionsCard(
                    recentFoods = state.recentFoods,
                    hasPreviousDayEntries = state.hasPreviousDayEntries,
                    meal = meal,
                    onBarcode = { showBarcodeScanner = true },
                    onManual = { showManualDialog = true },
                    onCopyYesterday = {
                        viewModel.copyPreviousDay { copied ->
                            scope.launch {
                                val text = if (copied > 0) {
                                    "Скопировано записей: $copied"
                                } else {
                                    "За прошлый день записей нет"
                                }
                                snackbarHostState.showSnackbar(text)
                            }
                        }
                    },
                    onQuickAdd = { item ->
                        viewModel.quickAddRecent(item, meal)
                        scope.launch { snackbarHostState.showSnackbar("Добавлено: ${item.name}") }
                    },
                )
            }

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
                    onOpenSettings = onOpenSettings,
                )
            }

            if (state.entries.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        title = "Пока пусто",
                        text = "Отсканируй штрихкод, добавь блюдо вручную или оцени через Gemini.",
                        iconRes = R.drawable.ic_nav_nutrition,
                    )
                }
            } else {
                items(state.entries, key = { it.id }) { entry ->
                    NutritionEntryRow(
                        entry = entry,
                        onEdit = { editingEntry = entry },
                        onDelete = { viewModel.delete(entry.id) },
                    )
                }
            }
        }
    }

    if (showManualDialog) {
        NutritionEntryDialog(
            title = "Добавить блюдо",
            confirmText = "Добавить",
            initialMeal = meal,
            editing = null,
            onDismiss = { showManualDialog = false },
            onConfirm = { chosenMeal, name, grams, kcal, protein, fat, carbs ->
                meal = chosenMeal
                showManualDialog = false
                viewModel.addManual(chosenMeal, name, grams, kcal, protein, fat, carbs)
            },
        )
    }

    editingEntry?.let { entry ->
        NutritionEntryDialog(
            title = "Изменить запись",
            confirmText = "Сохранить",
            initialMeal = entry.meal,
            editing = entry,
            onDismiss = { editingEntry = null },
            onConfirm = { chosenMeal, name, grams, kcal, protein, fat, carbs ->
                editingEntry = null
                viewModel.updateEntry(entry, chosenMeal, name, grams, kcal, protein, fat, carbs)
            },
        )
    }

    if (showTargetsDialog) {
        NutritionTargetsDialog(
            state = state,
            onDismiss = { showTargetsDialog = false },
            onSave = { kcal, protein, fat, carbs ->
                showTargetsDialog = false
                viewModel.saveTargets(kcal, protein, fat, carbs)
            },
            onAutoCalculate = { weightKg, mode ->
                showTargetsDialog = false
                viewModel.applyCalculatedTargets(weightKg, mode)
                scope.launch { snackbarHostState.showSnackbar("Норма КБЖУ обновлена") }
            },
        )
    }

    if (showBarcodeScanner) {
        BarcodeScannerDialog(
            onDismiss = { showBarcodeScanner = false },
            onBarcode = { code ->
                showBarcodeScanner = false
                viewModel.lookupBarcode(code)
            },
        )
    }

    when (val current = barcodeState) {
        BarcodeUiState.Idle -> Unit
        is BarcodeUiState.Searching -> AlertDialog(
            onDismissRequest = viewModel::clearBarcodeState,
            title = { Text("Поиск штрихкода") },
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                    Text("Ищу ${current.barcode}…")
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::clearBarcodeState) { Text("Отмена") }
            },
        )
        is BarcodeUiState.Found -> BarcodeProductDialog(
            product = current.product,
            fromCache = current.fromCache,
            initialMeal = meal,
            onDismiss = viewModel::clearBarcodeState,
            onConfirm = { chosenMeal, grams ->
                meal = chosenMeal
                viewModel.addFromBarcodeProduct(current.product, grams, chosenMeal)
            },
        )
        is BarcodeUiState.NotFound -> BarcodeNotFoundDialog(
            barcode = current.barcode,
            initialMeal = meal,
            onDismiss = viewModel::clearBarcodeState,
            onSaveAndAdd = { chosenMeal, name, kcal100, protein100, fat100, carbs100, grams ->
                meal = chosenMeal
                viewModel.saveCustomBarcodeProduct(
                    barcode = current.barcode,
                    name = name,
                    kcalPer100g = kcal100,
                    proteinPer100g = protein100,
                    fatPer100g = fat100,
                    carbsPer100g = carbs100,
                    portionGrams = grams,
                    meal = chosenMeal,
                )
            },
        )
        is BarcodeUiState.Error -> AlertDialog(
            onDismissRequest = viewModel::clearBarcodeState,
            title = { Text("Не удалось найти продукт") },
            text = { Text(current.message) },
            confirmButton = {
                TextButton(onClick = viewModel::clearBarcodeState) { Text("Понятно") }
            },
        )
    }
}

@Composable
private fun NutritionTotalsCard(
    state: NutritionUiState,
    onEditTargets: () -> Unit,
) {
    val kcalLeft = state.kcalTarget - state.kcal
    val kcalProgress = (state.kcal.toFloat() / state.kcalTarget.coerceAtLeast(1)).coerceIn(0f, 1f)
    AppCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (state.isToday) "Сегодня" else Dates.shortWithYear(state.date),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onEditTargets) {
                Text("Норма", color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        Text(
            "${state.kcal} / ${state.kcalTarget} ккал",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Text(
            if (kcalLeft >= 0) "Осталось $kcalLeft ккал" else "Превышение на ${-kcalLeft} ккал",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
        )
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { kcalProgress },
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.14f),
            gapSize = 0.dp,
            drawStopIndicator = {},
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MacroBar(
                label = "Белки",
                value = state.proteinG.roundToInt(),
                target = state.proteinTarget,
                modifier = Modifier.weight(1f),
            )
            MacroBar(
                label = "Жиры",
                value = state.fatG.roundToInt(),
                target = state.fatTarget,
                modifier = Modifier.weight(1f),
            )
            MacroBar(
                label = "Углеводы",
                value = state.carbsG.roundToInt(),
                target = state.carbsTarget,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun MacroBar(
    label: String,
    value: Int,
    target: Int,
    modifier: Modifier = Modifier,
) {
    val progress = (value.toFloat() / target.coerceAtLeast(1)).coerceIn(0f, 1f)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
        )
        Text(
            "$value / $target г",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        LinearProgressIndicator(
            progress = { progress },
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.14f),
            gapSize = 0.dp,
            drawStopIndicator = {},
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp)),
        )
    }
}

@Composable
private fun NutritionQuickActionsCard(
    recentFoods: List<RecentFoodItem>,
    hasPreviousDayEntries: Boolean,
    meal: String,
    onBarcode: () -> Unit,
    onManual: () -> Unit,
    onCopyYesterday: () -> Unit,
    onQuickAdd: (RecentFoodItem) -> Unit,
) {
    AppCard {
        Text("Добавить приём пищи", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = onBarcode,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_barcode),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("Штрихкод", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
                onClick = onManual,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("Вручную", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (hasPreviousDayEntries) {
            Spacer(Modifier.height(6.dp))
            AssistChip(onClick = onCopyYesterday, label = { Text("Повторить вчерашний день") })
        }
        if (recentFoods.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                "Частые блюда (в «${NutritionViewModel.mealName(meal).lowercase()}»):",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(recentFoods, key = { it.name }) { item ->
                    AssistChip(
                        onClick = { onQuickAdd(item) },
                        label = { Text("${item.name} · ${item.kcal} ккал") },
                    )
                }
            }
        }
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
    onOpenSettings: () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val showBody = expanded || description.isNotBlank() || photo != null || ai !is NutritionAiState.Idle
    AppCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !showBody },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Оценка через Gemini", style = MaterialTheme.typography.titleMedium)
                Text(
                    "По тексту или фото блюда (опционально)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = if (showBody) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = if (showBody) "Свернуть оценку через Gemini" else "Раскрыть оценку через Gemini",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(visible = showBody) {
            Column {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { onDescription(it.take(500)) },
                    placeholder = { Text("Например: тарелка борща, ломтик хлеба") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    itemVerticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TextButton(onClick = onPickPhoto) {
                        Text(
                            if (photo == null) "Добавить фото" else "Заменить фото",
                            maxLines = 1,
                            softWrap = false,
                        )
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
                        TextButton(onClick = onClearPhoto) {
                            Text("Убрать", maxLines = 1, softWrap = false)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    NutritionViewModel.meals.forEach { (code, label) ->
                        val selected = meal == code
                        Surface(
                            onClick = { onMeal(code) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 40.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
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
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NutritionEntryDialog(
    title: String,
    confirmText: String,
    initialMeal: String,
    editing: NutritionEntryEntity?,
    onDismiss: () -> Unit,
    onConfirm: (meal: String, name: String, grams: Double, kcal: Int, protein: Double, fat: Double, carbs: Double) -> Unit,
) {
    var meal by remember(editing) { mutableStateOf(initialMeal) }
    var name by remember(editing) { mutableStateOf(editing?.name.orEmpty()) }
    var grams by remember(editing) {
        mutableStateOf(editing?.grams?.takeIf { it > 0.0 }?.format().orEmpty())
    }
    var kcal by remember(editing) { mutableStateOf(editing?.kcal?.toString().orEmpty()) }
    var protein by remember(editing) {
        mutableStateOf(editing?.proteinG?.takeIf { it > 0.0 }?.format().orEmpty())
    }
    var fat by remember(editing) {
        mutableStateOf(editing?.fatG?.takeIf { it > 0.0 }?.format().orEmpty())
    }
    var carbs by remember(editing) {
        mutableStateOf(editing?.carbsG?.takeIf { it > 0.0 }?.format().orEmpty())
    }
    var autoScale by remember(editing) { mutableStateOf(editing != null && editing.grams > 0.0) }
    val kcalValue = kcal.toIntOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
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
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() || it == ',' || it == '.' }.take(6)
                            grams = filtered
                            if (autoScale && editing != null) {
                                val parsed = filtered.replace(',', '.').toDoubleOrNull()
                                if (parsed != null && parsed > 0.0) {
                                    NutritionLogic.scaleEntryForGrams(editing, parsed)?.let { scaled ->
                                        kcal = scaled.kcal.toString()
                                        protein = scaled.proteinG.format()
                                        fat = scaled.fatG.format()
                                        carbs = scaled.carbsG.format()
                                    }
                                }
                            }
                        },
                        label = { Text("Граммы") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (editing != null && editing.grams > 0.0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { autoScale = !autoScale },
                    ) {
                        Checkbox(checked = autoScale, onCheckedChange = { autoScale = it })
                        Text(
                            "Пересчитывать КБЖУ при смене граммов",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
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
            ) { Text(confirmText) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NutritionTargetsDialog(
    state: NutritionUiState,
    onDismiss: () -> Unit,
    onSave: (kcal: Int, protein: Int, fat: Int, carbs: Int) -> Unit,
    onAutoCalculate: (weightKg: Double, mode: NutritionGoalMode) -> Unit,
) {
    var kcal by remember { mutableStateOf(state.kcalTarget.toString()) }
    var protein by remember { mutableStateOf(state.proteinTarget.toString()) }
    var fat by remember { mutableStateOf(state.fatTarget.toString()) }
    var carbs by remember { mutableStateOf(state.carbsTarget.toString()) }
    var weightText by remember {
        mutableStateOf(state.latestBodyWeightKg?.format() ?: "75")
    }
    var mode by remember { mutableStateOf(NutritionGoalMode.MAINTAIN) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Дневная норма КБЖУ") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Авторасчёт по весу тела",
                    style = MaterialTheme.typography.titleSmall,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = weightText,
                        onValueChange = { v -> weightText = v.filter { it.isDigit() || it == ',' || it == '.' }.take(5) },
                        label = { Text("Вес, кг") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            val w = weightText.replace(',', '.').toDoubleOrNull() ?: return@TextButton
                            val t = NutritionLogic.calculateTargets(w, mode)
                            kcal = t.kcal.toString()
                            protein = t.proteinG.toString()
                            fat = t.fatG.toString()
                            carbs = t.carbsG.toString()
                        },
                        enabled = (weightText.replace(',', '.').toDoubleOrNull() ?: 0.0) in 35.0..250.0,
                    ) { Text("Рассчитать") }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    NutritionGoalMode.entries.forEach { item ->
                        FilterChip(
                            selected = mode == item,
                            onClick = { mode = item },
                            label = { Text(item.label) },
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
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
                        value = protein,
                        onValueChange = { protein = it.filter(Char::isDigit).take(4) },
                        label = { Text("Белки, г") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = fat,
                        onValueChange = { fat = it.filter(Char::isDigit).take(4) },
                        label = { Text("Жиры, г") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = carbs,
                        onValueChange = { carbs = it.filter(Char::isDigit).take(4) },
                        label = { Text("Углев., г") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        },
        confirmButton = {
            val k = kcal.toIntOrNull()
            val p = protein.toIntOrNull()
            val f = fat.toIntOrNull()
            val c = carbs.toIntOrNull()
            TextButton(
                onClick = {
                    if (k != null && p != null && f != null && c != null) {
                        onSave(k, p, f, c)
                    } else {
                        val w = weightText.replace(',', '.').toDoubleOrNull() ?: 75.0
                        onAutoCalculate(w, mode)
                    }
                },
                enabled = k != null && p != null && f != null && c != null,
            ) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BarcodeProductDialog(
    product: FoodProductEntity,
    fromCache: Boolean,
    initialMeal: String,
    onDismiss: () -> Unit,
    onConfirm: (meal: String, grams: Double) -> Unit,
) {
    var meal by remember { mutableStateOf(initialMeal) }
    var gramsText by remember { mutableStateOf(product.defaultGrams.format()) }
    val grams = gramsText.replace(',', '.').toDoubleOrNull()
    val scaled = grams?.takeIf { it > 0.0 }?.let { NutritionLogic.scaleProductForGrams(product, it) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(product.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val subtitle = buildString {
                    if (product.brand.isNotBlank()) append("${product.brand} · ")
                    append("на 100 г: ${product.kcalPer100g} ккал")
                    if (fromCache) append(" · из кэша")
                }
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
                    value = gramsText,
                    onValueChange = { v -> gramsText = v.filter { it.isDigit() || it == ',' || it == '.' }.take(6) },
                    label = { Text("Порция, г") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (scaled != null) {
                    Text(
                        "Итого: ${scaled.kcal} ккал · Б ${scaled.proteinG.format()} · " +
                            "Ж ${scaled.fatG.format()} · У ${scaled.carbsG.format()}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(meal, grams ?: 100.0) },
                enabled = grams != null && grams > 0.0,
            ) { Text("Добавить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BarcodeNotFoundDialog(
    barcode: String,
    initialMeal: String,
    onDismiss: () -> Unit,
    onSaveAndAdd: (
        meal: String,
        name: String,
        kcal100: Int,
        protein100: Double,
        fat100: Double,
        carbs100: Double,
        grams: Double,
    ) -> Unit,
) {
    var meal by remember { mutableStateOf(initialMeal) }
    var name by remember { mutableStateOf("") }
    var kcal100 by remember { mutableStateOf("") }
    var protein100 by remember { mutableStateOf("") }
    var fat100 by remember { mutableStateOf("") }
    var carbs100 by remember { mutableStateOf("") }
    var grams by remember { mutableStateOf("100") }
    val kcalVal = kcal100.toIntOrNull()
    val gramsVal = grams.replace(',', '.').toDoubleOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Продукт не найден") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Код $barcode не найден в Open Food Facts. Можно сохранить его на 100 г в локальную базу.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
                        value = kcal100,
                        onValueChange = { kcal100 = it.filter(Char::isDigit).take(4) },
                        label = { Text("Ккал / 100г") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = grams,
                        onValueChange = { v -> grams = v.filter { it.isDigit() || it == ',' || it == '.' }.take(6) },
                        label = { Text("Порция, г") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = protein100,
                        onValueChange = { v -> protein100 = v.filter { it.isDigit() || it == ',' || it == '.' }.take(5) },
                        label = { Text("Б / 100г") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = fat100,
                        onValueChange = { v -> fat100 = v.filter { it.isDigit() || it == ',' || it == '.' }.take(5) },
                        label = { Text("Ж / 100г") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = carbs100,
                        onValueChange = { v -> carbs100 = v.filter { it.isDigit() || it == ',' || it == '.' }.take(5) },
                        label = { Text("У / 100г") },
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
                    onSaveAndAdd(
                        meal,
                        name,
                        kcalVal ?: 0,
                        protein100.replace(',', '.').toDoubleOrNull() ?: 0.0,
                        fat100.replace(',', '.').toDoubleOrNull() ?: 0.0,
                        carbs100.replace(',', '.').toDoubleOrNull() ?: 0.0,
                        gramsVal ?: 100.0,
                    )
                },
                enabled = name.isNotBlank() && kcalVal != null && gramsVal != null && gramsVal > 0.0,
            ) { Text("Сохранить и добавить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
private fun NutritionEntryRow(
    entry: NutritionEntryEntity,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    AppCard(onClick = onEdit) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val gramsSuffix = if (entry.grams > 0.0) " · ${entry.grams.roundToInt()} г" else ""
                Text(
                    "${NutritionViewModel.mealName(entry.meal)} · ${entry.name}$gramsSuffix",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    "${entry.kcal} ккал · Б ${entry.proteinG.format()} · " +
                        "Ж ${entry.fatG.format()} · У ${entry.carbsG.format()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onEdit, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Filled.Edit,
                    contentDescription = "Изменить запись",
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "Удалить запись",
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
