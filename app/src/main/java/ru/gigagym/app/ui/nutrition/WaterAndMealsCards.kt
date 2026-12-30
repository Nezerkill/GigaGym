package ru.gigagym.app.ui.nutrition

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.gigagym.app.data.db.entity.FoodProductEntity
import ru.gigagym.app.data.db.entity.MealTemplateEntity
import ru.gigagym.app.domain.MealTemplateCodec
import ru.gigagym.app.domain.MealTemplateItem
import ru.gigagym.app.domain.NutritionLogic
import ru.gigagym.app.domain.format
import ru.gigagym.app.ui.components.AppCard
import kotlin.math.roundToInt

/**
 * Компактная карточка трекера воды с кольцом прогресса и быстрыми кнопками.
 * Показывается только когда в настройках включён «Трекер воды».
 */
@Composable
fun WaterTrackerCard(
    ml: Int,
    targetMl: Int,
    onAddMl: (Int) -> Unit,
) {
    val safeTarget = targetMl.coerceAtLeast(1)
    val progress = (ml.toFloat() / safeTarget).coerceIn(0f, 1f)
    val percent = ((ml.toFloat() / safeTarget) * 100f).roundToInt().coerceAtLeast(0)
    val reached = ml >= safeTarget
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 400),
        label = "waterProgress",
    )
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val ringColor = MaterialTheme.colorScheme.primary

    AppCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("Вода", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "$ml мл",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = if (reached) "Дневная цель $targetMl мл выполнена" else "из $targetMl мл",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (reached) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(56.dp),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokePx = 6.dp.toPx()
                    val inset = strokePx / 2f
                    val arcSize = Size(size.width - strokePx, size.height - strokePx)
                    drawArc(
                        color = trackColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                    )
                    if (animatedProgress > 0.001f) {
                        drawArc(
                            color = ringColor,
                            startAngle = -90f,
                            sweepAngle = 360f * animatedProgress,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round),
                        )
                    }
                }
                Text(
                    text = "$percent%",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (reached) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { onAddMl(-250) },
                enabled = ml > 0,
                modifier = Modifier
                    .weight(0.85f)
                    .heightIn(min = 44.dp),
            ) {
                Text("−250")
            }
            OutlinedButton(
                onClick = { onAddMl(250) },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp),
            ) {
                Text("+250 мл")
            }
            OutlinedButton(
                onClick = { onAddMl(500) },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp),
            ) {
                Text("+500 мл")
            }
        }
    }
}

// --------------------------------------------------------- #16 Мои блюда / рецепты

@Composable
internal fun MealTemplatesCard(
    templates: List<MealTemplateEntity>,
    onCreate: () -> Unit,
    onSelect: (MealTemplateEntity) -> Unit,
) {
    AppCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Мои блюда и рецепты", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (templates.isEmpty()) {
                        "Сохрани любимый приём пищи из нескольких продуктов и добавляй в 1 тап"
                    } else {
                        "Нажми на блюдо, чтобы добавить в дневник"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onCreate) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Создать")
            }
        }
        if (templates.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                templates.forEach { template ->
                    val items = remember(template.itemsJson) { MealTemplateCodec.decode(template.itemsJson) }
                    val totals = remember(items) { MealTemplateCodec.totals(items) }
                    Surface(
                        onClick = { onSelect(template) },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = template.name,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${totals.totalKcal} ккал · Б ${totals.totalProteinG.format()} г · ${items.size} поз.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LogMealTemplateDialog(
    template: MealTemplateEntity,
    onDismiss: () -> Unit,
    onAdd: (Double) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val items = remember(template.itemsJson) { MealTemplateCodec.decode(template.itemsJson) }
    var multiplier by remember { mutableDoubleStateOf(1.0) }
    val totals = remember(items, multiplier) { MealTemplateCodec.totals(items, multiplier) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(template.name) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Порция",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(0.5, 1.0, 1.5, 2.0).forEach { mult ->
                        FilterChip(
                            selected = kotlin.math.abs(multiplier - mult) < 0.01,
                            onClick = { multiplier = mult },
                            label = { Text("${mult.format()}×") },
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "${totals.totalKcal} ккал · ${totals.totalGrams.format()} г",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Б ${totals.totalProteinG.format()} г · Ж ${totals.totalFatG.format()} г · У ${totals.totalCarbsG.format()} г",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items.forEach { item ->
                    val scaled = item.scaled(multiplier)
                    Text(
                        text = "• ${scaled.name} (${scaled.grams.format()} г) — ${scaled.kcal} ккал",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onEdit) { Text("Изменить") }
                    TextButton(onClick = onDelete) {
                        Text("Удалить", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(multiplier) }) { Text("Добавить в дневник") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        },
    )
}

@Composable
internal fun MealTemplateEditorDialog(
    editing: MealTemplateEntity?,
    savedProducts: List<FoodProductEntity>,
    onDismiss: () -> Unit,
    onSave: (id: Long, name: String, items: List<MealTemplateItem>) -> Unit,
) {
    var title by remember(editing) { mutableStateOf(editing?.name.orEmpty()) }
    val items = remember(editing) {
        mutableStateListOf<MealTemplateItem>().apply {
            if (editing != null) addAll(MealTemplateCodec.decode(editing.itemsJson))
        }
    }
    var itemName by remember { mutableStateOf("") }
    var itemGrams by remember { mutableStateOf("100") }
    var itemKcal by remember { mutableStateOf("") }
    var itemProtein by remember { mutableStateOf("") }
    var itemFat by remember { mutableStateOf("") }
    var itemCarbs by remember { mutableStateOf("") }

    val totals = MealTemplateCodec.totals(items)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing == null) "Новое блюдо" else "Изменить блюдо") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(120) },
                    label = { Text("Название блюда") },
                    placeholder = { Text("Например, Протеиновая овсянка") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (items.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Итого: ${totals.totalKcal} ккал · Б ${totals.totalProteinG.format()} · Ж ${totals.totalFatG.format()} · У ${totals.totalCarbsG.format()} г",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                    items.forEachIndexed { idx, item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(item.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${item.grams.format()} г · ${item.kcal} ккал · Б ${item.proteinG.format()} г",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { items.removeAt(idx) }) {
                                Icon(Icons.Filled.Close, contentDescription = "Убрать ингредиент", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                if (savedProducts.isNotEmpty()) {
                    Text(
                        "Быстро из сохранённых продуктов (100 г):",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        savedProducts.take(12).forEach { prod ->
                            FilterChip(
                                selected = false,
                                onClick = {
                                    val grams = prod.defaultGrams.takeIf { it > 0.0 } ?: 100.0
                                    val scaled = NutritionLogic.scaleProductForGrams(prod, grams)
                                    items += MealTemplateItem(
                                        name = prod.name,
                                        grams = scaled.grams,
                                        kcal = scaled.kcal,
                                        proteinG = scaled.proteinG,
                                        fatG = scaled.fatG,
                                        carbsG = scaled.carbsG,
                                    )
                                },
                                label = { Text("+ ${prod.name}", maxLines = 1) },
                            )
                        }
                    }
                }

                Text(
                    "Добавить ингредиент вручную",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = itemName,
                    onValueChange = { itemName = it.take(80) },
                    label = { Text("Продукт") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = itemGrams,
                        onValueChange = { itemGrams = it.filter { c -> c.isDigit() || c == ',' || c == '.' }.take(6) },
                        label = { Text("Граммы") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = itemKcal,
                        onValueChange = { itemKcal = it.filter(Char::isDigit).take(5) },
                        label = { Text("Ккал") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = itemProtein,
                        onValueChange = { itemProtein = it.filter { c -> c.isDigit() || c == ',' || c == '.' }.take(5) },
                        label = { Text("Б, г") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = itemFat,
                        onValueChange = { itemFat = it.filter { c -> c.isDigit() || c == ',' || c == '.' }.take(5) },
                        label = { Text("Ж, г") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = itemCarbs,
                        onValueChange = { itemCarbs = it.filter { c -> c.isDigit() || c == ',' || c == '.' }.take(5) },
                        label = { Text("У, г") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedButton(
                    onClick = {
                        val name = itemName.trim()
                        if (name.isNotBlank()) {
                            items += MealTemplateItem(
                                name = name,
                                grams = itemGrams.replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 5_000.0) ?: 100.0,
                                kcal = itemKcal.toIntOrNull()?.coerceIn(0, 10_000) ?: 0,
                                proteinG = itemProtein.replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 500.0) ?: 0.0,
                                fatG = itemFat.replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 500.0) ?: 0.0,
                                carbsG = itemCarbs.replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 1_000.0) ?: 0.0,
                            )
                            itemName = ""
                            itemGrams = "100"
                            itemKcal = ""
                            itemProtein = ""
                            itemFat = ""
                            itemCarbs = ""
                        }
                    },
                    enabled = itemName.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Добавить ингредиент")
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(editing?.id ?: 0L, title.trim(), items.toList()) },
                enabled = title.isNotBlank() && items.isNotEmpty(),
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}
