package ru.gigagym.app.ui.nutrition

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.gigagym.app.data.db.entity.FoodProductEntity
import ru.gigagym.app.data.db.entity.NutritionEntryEntity
import ru.gigagym.app.domain.NutritionGoalMode
import ru.gigagym.app.domain.NutritionLogic
import ru.gigagym.app.domain.format

/** Фильтрует ввод числа с десятичной точкой/запятой: не более одного разделителя. */
private fun filterDecimal(raw: String, maxLen: Int): String {
    var hasSeparator = false
    val sb = StringBuilder(minOf(raw.length, maxLen))
    for (ch in raw) {
        if (sb.length >= maxLen) break
        when {
            ch.isDigit() -> sb.append(ch)
            (ch == '.' || ch == ',') && !hasSeparator -> {
                hasSeparator = true
                sb.append(ch)
            }
        }
    }
    return sb.toString()
}

private fun parseOptionalDecimal(text: String): Double? =
    if (text.isBlank()) 0.0 else text.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NutritionEntryDialog(
    title: String,
    confirmText: String,
    initialMeal: String,
    editing: NutritionEntryEntity?,
    onDismiss: () -> Unit,
    onConfirm: (
        meal: String,
        name: String,
        grams: Double,
        kcal: Int,
        protein: Double,
        fat: Double,
        carbs: Double,
        saveAsProduct: Boolean,
    ) -> Unit,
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
    var saveAsProduct by remember(editing) { mutableStateOf(false) }
    val kcalValue = kcal.toIntOrNull()
    val gramsOpt = parseOptionalDecimal(grams)
    val proteinOpt = parseOptionalDecimal(protein)
    val fatOpt = parseOptionalDecimal(fat)
    val carbsOpt = parseOptionalDecimal(carbs)
    val parsedGrams = gramsOpt ?: 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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
                            val filtered = filterDecimal(raw, 6)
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
                        onValueChange = { v -> protein = filterDecimal(v, 5) },
                        label = { Text("Белки, г") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = fat,
                        onValueChange = { v -> fat = filterDecimal(v, 5) },
                        label = { Text("Жиры, г") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = carbs,
                    onValueChange = { v -> carbs = filterDecimal(v, 5) },
                    label = { Text("Углеводы, г") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (editing == null && parsedGrams > 0.0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { saveAsProduct = !saveAsProduct },
                    ) {
                        Checkbox(checked = saveAsProduct, onCheckedChange = { saveAsProduct = it })
                        Text(
                            "Сохранить в «Мои продукты» (на 100 г)",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        meal,
                        name,
                        parsedGrams,
                        kcalValue ?: 0,
                        proteinOpt ?: 0.0,
                        fatOpt ?: 0.0,
                        carbsOpt ?: 0.0,
                        editing == null && saveAsProduct,
                    )
                },
                enabled = name.isNotBlank() && kcalValue != null &&
                    gramsOpt != null && proteinOpt != null && fatOpt != null && carbsOpt != null,
            ) { Text(confirmText) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
internal fun SavedProductsDialog(
    products: List<FoodProductEntity>,
    onDismiss: () -> Unit,
    onSelect: (FoodProductEntity) -> Unit,
    onCreateNew: () -> Unit,
    onDelete: (Long) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(products, query) {
        val needle = query.trim()
        if (needle.isEmpty()) {
            products
        } else {
            products.filter {
                it.name.contains(needle, ignoreCase = true) ||
                    it.brand.contains(needle, ignoreCase = true)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Мои продукты") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(80) },
                    label = { Text("Поиск продукта") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (filtered.isEmpty()) {
                    Text(
                        if (products.isEmpty()) {
                            "Здесь появятся твои продукты и отсканированные штрихкоды. Нажми «Новый продукт», чтобы добавить на 100 г."
                        } else {
                            "Ничего не найдено по запросу «$query»."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(filtered, key = { it.id }) { product ->
                            Surface(
                                onClick = { onSelect(product) },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = if (product.brand.isNotBlank()) {
                                                "${product.name} (${product.brand})"
                                            } else {
                                                product.name
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${product.kcalPer100g} ккал · Б ${product.proteinPer100g.format()} · " +
                                                "Ж ${product.fatPer100g.format()} · У ${product.carbsPer100g.format()} / 100 г",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDelete(product.id) },
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            contentDescription = "Удалить продукт",
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCreateNew) { Text("Новый продукт") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NewCustomProductDialog(
    initialMeal: String,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        brand: String,
        kcal100: Int,
        protein100: Double,
        fat100: Double,
        carbs100: Double,
        portionGrams: Double?,
        meal: String,
    ) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var brand by remember { mutableStateOf("") }
    var kcal100 by remember { mutableStateOf("") }
    var protein100 by remember { mutableStateOf("") }
    var fat100 by remember { mutableStateOf("") }
    var carbs100 by remember { mutableStateOf("") }
    var portionGrams by remember { mutableStateOf("100") }
    var addNow by remember { mutableStateOf(true) }
    var meal by remember { mutableStateOf(initialMeal) }
    val kcalVal = kcal100.toIntOrNull()
    val portionVal = portionGrams.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
    val proteinOpt = parseOptionalDecimal(protein100)
    val fatOpt = parseOptionalDecimal(fat100)
    val carbsOpt = parseOptionalDecimal(carbs100)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новый продукт (на 100 г)") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(120) },
                    label = { Text("Название") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = brand,
                    onValueChange = { brand = it.take(80) },
                    label = { Text("Бренд / пометка (необязательно)") },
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
                    if (addNow) {
                        OutlinedTextField(
                            value = portionGrams,
                            onValueChange = { v -> portionGrams = filterDecimal(v, 6) },
                            label = { Text("Порция, г") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = protein100,
                        onValueChange = { v -> protein100 = filterDecimal(v, 5) },
                        label = { Text("Белки / 100г") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = fat100,
                        onValueChange = { v -> fat100 = filterDecimal(v, 5) },
                        label = { Text("Жиры / 100г") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = carbs100,
                    onValueChange = { v -> carbs100 = filterDecimal(v, 5) },
                    label = { Text("Углеводы / 100г") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { addNow = !addNow },
                ) {
                    Checkbox(checked = addNow, onCheckedChange = { addNow = it })
                    Text("Сразу добавить порцию в дневник", style = MaterialTheme.typography.bodySmall)
                }
                if (addNow) {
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
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        name,
                        brand,
                        kcalVal ?: 0,
                        proteinOpt ?: 0.0,
                        fatOpt ?: 0.0,
                        carbsOpt ?: 0.0,
                        if (addNow) portionVal else null,
                        meal,
                    )
                },
                enabled = name.isNotBlank() && kcalVal != null &&
                    proteinOpt != null && fatOpt != null && carbsOpt != null &&
                    (!addNow || portionVal != null),
            ) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NutritionTargetsDialog(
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
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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
            val k = kcal.toIntOrNull()?.takeIf { it > 0 }
            val p = protein.toIntOrNull()?.takeIf { it > 0 }
            val f = fat.toIntOrNull()?.takeIf { it > 0 }
            val c = carbs.toIntOrNull()?.takeIf { it > 0 }
            TextButton(
                onClick = {
                    if (k != null && p != null && f != null && c != null) {
                        onSave(k, p, f, c)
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
internal fun BarcodeProductDialog(
    product: FoodProductEntity,
    fromCache: Boolean,
    initialMeal: String,
    onDismiss: () -> Unit,
    onConfirm: (meal: String, grams: Double) -> Unit,
) {
    var meal by remember(product.id, product.barcode) { mutableStateOf(initialMeal) }
    var gramsText by remember(product.id, product.barcode) { mutableStateOf(product.defaultGrams.format()) }
    val grams = gramsText.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
    val scaled = grams?.let { NutritionLogic.scaleProductForGrams(product, it) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                product.name,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val subtitle = buildString {
                    if (product.brand.isNotBlank()) append("${product.brand} · ")
                    append("на 100 г: ${product.kcalPer100g} ккал")
                    if (fromCache) append(" · из базы")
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
                    onValueChange = { v -> gramsText = filterDecimal(v, 6) },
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
internal fun BarcodeNotFoundDialog(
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
    var meal by remember(barcode) { mutableStateOf(initialMeal) }
    var name by remember(barcode) { mutableStateOf("") }
    var kcal100 by remember(barcode) { mutableStateOf("") }
    var protein100 by remember(barcode) { mutableStateOf("") }
    var fat100 by remember(barcode) { mutableStateOf("") }
    var carbs100 by remember(barcode) { mutableStateOf("") }
    var grams by remember(barcode) { mutableStateOf("100") }
    val kcalVal = kcal100.toIntOrNull()
    val gramsVal = grams.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
    val proteinOpt = parseOptionalDecimal(protein100)
    val fatOpt = parseOptionalDecimal(fat100)
    val carbsOpt = parseOptionalDecimal(carbs100)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Продукт не найден") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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
                        onValueChange = { v -> grams = filterDecimal(v, 6) },
                        label = { Text("Порция, г") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = protein100,
                        onValueChange = { v -> protein100 = filterDecimal(v, 5) },
                        label = { Text("Белки / 100г") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = fat100,
                        onValueChange = { v -> fat100 = filterDecimal(v, 5) },
                        label = { Text("Жиры / 100г") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = carbs100,
                    onValueChange = { v -> carbs100 = filterDecimal(v, 5) },
                    label = { Text("Углеводы / 100г") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSaveAndAdd(
                        meal,
                        name,
                        kcalVal ?: 0,
                        proteinOpt ?: 0.0,
                        fatOpt ?: 0.0,
                        carbsOpt ?: 0.0,
                        gramsVal ?: 100.0,
                    )
                },
                enabled = name.isNotBlank() && kcalVal != null && gramsVal != null &&
                    proteinOpt != null && fatOpt != null && carbsOpt != null,
            ) { Text("Сохранить и добавить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}
