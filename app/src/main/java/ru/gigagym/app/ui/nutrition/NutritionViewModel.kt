package ru.gigagym.app.ui.nutrition

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ru.gigagym.app.data.db.entity.FoodProductEntity
import ru.gigagym.app.data.db.entity.MealTemplateEntity
import ru.gigagym.app.data.db.entity.NutritionEntryEntity
import ru.gigagym.app.data.nutrition.BarcodeLookupResult
import ru.gigagym.app.data.nutrition.GeminiKeyStore
import ru.gigagym.app.data.nutrition.GeminiNutritionClient
import ru.gigagym.app.data.nutrition.NutritionAnalysis
import ru.gigagym.app.data.nutrition.NutritionItem
import ru.gigagym.app.data.nutrition.OpenFoodFactsClient
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings
import ru.gigagym.app.domain.NutritionGoalMode
import ru.gigagym.app.domain.NutritionLogic
import ru.gigagym.app.domain.RecentFoodItem
import java.time.LocalDate
import java.util.UUID
import kotlin.math.roundToInt

@Immutable
data class NutritionUiState(
    val loading: Boolean = true,
    val date: LocalDate = LocalDate.now(),
    val isToday: Boolean = true,
    val entries: List<NutritionEntryEntity> = emptyList(),
    val kcal: Int = 0,
    val proteinG: Double = 0.0,
    val fatG: Double = 0.0,
    val carbsG: Double = 0.0,
    val kcalTarget: Int = 2200,
    val proteinTarget: Int = 120,
    val fatTarget: Int = 70,
    val carbsTarget: Int = 250,
    val recentFoods: List<RecentFoodItem> = emptyList(),
    val savedProducts: List<FoodProductEntity> = emptyList(),
    val mealTemplates: List<MealTemplateEntity> = emptyList(),
    val waterTrackerEnabled: Boolean = false,
    val waterMl: Int = 0,
    val waterTargetMl: Int = 2_500,
    val hasPreviousDayEntries: Boolean = false,
    val latestBodyWeightKg: Double? = null,
)

/** Состояние Gemini-оценки: ввод, загрузка, предпросмотр, ошибка. */
sealed interface NutritionAiState {
    data object Idle : NutritionAiState
    data object Analyzing : NutritionAiState
    data class Ready(val items: List<NutritionItem>, val meal: String) : NutritionAiState
    data class Error(val message: String) : NutritionAiState
}

/** Состояние поиска продукта по штрихкоду. */
sealed interface BarcodeUiState {
    data object Idle : BarcodeUiState
    data class Searching(val barcode: String) : BarcodeUiState
    data class Found(val product: FoodProductEntity, val fromCache: Boolean) : BarcodeUiState
    data class NotFound(val barcode: String) : BarcodeUiState
    data class Error(val message: String) : BarcodeUiState
}

class NutritionViewModel(
    private val repository: GymRepository,
    private val settings: AppSettings,
    private val keyStore: GeminiKeyStore,
    private val gemini: GeminiNutritionClient = GeminiNutritionClient(),
    private val openFoodFacts: OpenFoodFactsClient = OpenFoodFactsClient(),
    private val todayProvider: () -> LocalDate = { LocalDate.now() },
) : ViewModel() {

    private var lastToday: LocalDate = todayProvider()
    private val selectedDay = MutableStateFlow(lastToday)

    private val _ai = MutableStateFlow<NutritionAiState>(NutritionAiState.Idle)
    val ai: StateFlow<NutritionAiState> = _ai.asStateFlow()

    private val _barcode = MutableStateFlow<BarcodeUiState>(BarcodeUiState.Idle)
    val barcode: StateFlow<BarcodeUiState> = _barcode.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<NutritionUiState> = combine(
        selectedDay.flatMapLatest { day ->
            combine(
                repository.nutritionEntries(day.toEpochDay()),
                repository.waterLogs(day.toEpochDay()),
            ) { entries, water -> Triple(day, entries, water.sumOf { it.ml }.coerceAtLeast(0)) }
        },
        repository.allNutrition,
        combine(repository.foodProducts, repository.mealTemplates) { products, templates ->
            products to templates
        },
        repository.bodyWeights,
        settings.state,
    ) { (day, entries, waterMl), allEntries, (products, templates), weights, settingsState ->
        val prevDay = day.minusDays(1).toEpochDay()
        NutritionUiState(
            loading = false,
            date = day,
            isToday = day == todayProvider(),
            entries = entries,
            kcal = entries.sumOf { it.kcal },
            proteinG = entries.sumOf { it.proteinG },
            fatG = entries.sumOf { it.fatG },
            carbsG = entries.sumOf { it.carbsG },
            kcalTarget = settingsState.nutritionKcalTarget,
            proteinTarget = settingsState.nutritionProteinTarget,
            fatTarget = settingsState.nutritionFatTarget,
            carbsTarget = settingsState.nutritionCarbsTarget,
            recentFoods = NutritionLogic.extractRecentFoods(allEntries, limit = 10),
            savedProducts = products,
            mealTemplates = templates,
            waterTrackerEnabled = settingsState.waterTrackerEnabled,
            waterMl = waterMl,
            waterTargetMl = settingsState.waterTargetMl,
            hasPreviousDayEntries = allEntries.any { it.epochDay == prevDay },
            latestBodyWeightKg = weights.lastOrNull()?.kg,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NutritionUiState(date = lastToday))

    fun addWater(deltaMl: Int) {
        val day = selectedDay.value.toEpochDay()
        viewModelScope.launch { repository.addWaterMl(day, deltaMl) }
    }

    fun saveMealTemplate(id: Long, name: String, items: List<ru.gigagym.app.domain.MealTemplateItem>) {
        viewModelScope.launch { repository.saveMealTemplate(id, name, items) }
    }

    fun deleteMealTemplate(id: Long) {
        viewModelScope.launch { repository.deleteMealTemplate(id) }
    }

    fun logMealTemplate(template: MealTemplateEntity, multiplier: Double = 1.0) {
        val day = selectedDay.value.toEpochDay()
        viewModelScope.launch { repository.logMealTemplate(template, day, multiplier) }
    }

    /** При смене суток переводит экран на новый день, если был открыт «сегодня». */
    fun refreshDate() {
        val now = todayProvider()
        if (now == lastToday) return
        val wasToday = selectedDay.value == lastToday
        lastToday = now
        if (wasToday) selectedDay.value = now
    }

    fun previousDay() {
        selectedDay.value = selectedDay.value.minusDays(1)
    }

    fun nextDay() {
        val today = todayProvider()
        val candidate = selectedDay.value.plusDays(1)
        if (!candidate.isAfter(today)) selectedDay.value = candidate
    }

    fun analyze(description: String, meal: String, imageBase64: String? = null) {
        if (_ai.value is NutritionAiState.Analyzing) return
        _ai.value = NutritionAiState.Analyzing
        viewModelScope.launch {
            _ai.value = when (val result = gemini.analyze(description, keyStore.key, imageBase64)) {
                is NutritionAnalysis.Success -> NutritionAiState.Ready(result.items, meal)
                is NutritionAnalysis.Failure -> NutritionAiState.Error(result.message)
            }
        }
    }

    /** Добавляет оценённые блюда в дневник за выбранный приём пищи. */
    fun addAnalyzed() {
        val ready = _ai.value as? NutritionAiState.Ready ?: return
        _ai.value = NutritionAiState.Idle
        val epochDay = selectedDay.value.toEpochDay()
        viewModelScope.launch {
            ready.items.forEach { item ->
                repository.addNutritionEntry(
                    NutritionEntryEntity(
                        epochDay = epochDay,
                        meal = ready.meal,
                        name = item.name,
                        grams = item.grams,
                        kcal = item.kcal,
                        proteinG = item.proteinG,
                        fatG = item.fatG,
                        carbsG = item.carbsG,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    /** Ручное добавление записи: позволяет вести дневник без ключа Gemini. */
    fun addManual(
        meal: String,
        name: String,
        grams: Double,
        kcal: Int,
        proteinG: Double,
        fatG: Double,
        carbsG: Double,
        saveAsProduct: Boolean = false,
    ) {
        val cleanName = name.trim().take(120)
        if (cleanName.isBlank()) return
        val safeGrams = grams.coerceIn(0.0, 10_000.0)
        val safeKcal = kcal.coerceIn(0, 20_000)
        val safeProtein = proteinG.coerceIn(0.0, 2_000.0)
        val safeFat = fatG.coerceIn(0.0, 2_000.0)
        val safeCarbs = carbsG.coerceIn(0.0, 2_000.0)
        val epochDay = selectedDay.value.toEpochDay()
        viewModelScope.launch {
            repository.addNutritionEntry(
                NutritionEntryEntity(
                    epochDay = epochDay,
                    meal = meal,
                    name = cleanName,
                    grams = safeGrams,
                    kcal = safeKcal,
                    proteinG = safeProtein,
                    fatG = safeFat,
                    carbsG = safeCarbs,
                    createdAt = System.currentTimeMillis(),
                ),
            )
            if (saveAsProduct && safeGrams > 0.0) {
                val factor = 100.0 / safeGrams
                repository.saveFoodProduct(
                    FoodProductEntity(
                        barcode = "$CUSTOM_PRODUCT_PREFIX${UUID.randomUUID()}",
                        name = cleanName,
                        brand = "",
                        kcalPer100g = (safeKcal * factor).roundToInt().coerceIn(0, 2_000),
                        proteinPer100g = (safeProtein * factor).coerceIn(0.0, 100.0),
                        fatPer100g = (safeFat * factor).coerceIn(0.0, 100.0),
                        carbsPer100g = (safeCarbs * factor).coerceIn(0.0, 100.0),
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    /** Сохраняет свой продукт на 100 г и при желании сразу добавляет порцию в дневник. */
    fun saveCustomFoodProduct(
        name: String,
        brand: String,
        kcalPer100g: Int,
        proteinPer100g: Double,
        fatPer100g: Double,
        carbsPer100g: Double,
        portionGrams: Double? = null,
        meal: String = "BREAKFAST",
    ) {
        val cleanName = name.trim().take(120)
        if (cleanName.isBlank()) return
        val product = FoodProductEntity(
            barcode = "$CUSTOM_PRODUCT_PREFIX${UUID.randomUUID()}",
            name = cleanName,
            brand = brand.trim().take(80),
            kcalPer100g = kcalPer100g.coerceIn(0, 2_000),
            proteinPer100g = proteinPer100g.coerceIn(0.0, 100.0),
            fatPer100g = fatPer100g.coerceIn(0.0, 100.0),
            carbsPer100g = carbsPer100g.coerceIn(0.0, 100.0),
            updatedAt = System.currentTimeMillis(),
        )
        viewModelScope.launch {
            repository.saveFoodProduct(product)
            if (portionGrams != null && portionGrams > 0.0) {
                val scaled = NutritionLogic.scaleProductForGrams(product, portionGrams)
                val displayName = if (product.brand.isNotBlank()) "${product.name} (${product.brand})" else product.name
                repository.addNutritionEntry(
                    NutritionEntryEntity(
                        epochDay = selectedDay.value.toEpochDay(),
                        meal = meal,
                        name = displayName,
                        grams = scaled.grams,
                        kcal = scaled.kcal,
                        proteinG = scaled.proteinG,
                        fatG = scaled.fatG,
                        carbsG = scaled.carbsG,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    /** Добавляет сохранённый продукт (свой или отсканированный) с пересчётом КБЖУ по граммам. */
    fun addFromSavedProduct(product: FoodProductEntity, grams: Double, meal: String) {
        addFromBarcodeProduct(product, grams, meal)
    }

    /** Удаляет сохранённый продукт из справочника «Мои продукты». */
    fun deleteSavedProduct(id: Long) {
        viewModelScope.launch { repository.deleteFoodProduct(id) }
    }

    /** Обновляет существующую запись дневника питания. */
    fun updateEntry(
        entry: NutritionEntryEntity,
        meal: String,
        name: String,
        grams: Double,
        kcal: Int,
        proteinG: Double,
        fatG: Double,
        carbsG: Double,
    ) {
        val cleanName = name.trim().take(120)
        if (cleanName.isBlank()) return
        viewModelScope.launch {
            repository.updateNutritionEntry(
                entry.copy(
                    meal = meal,
                    name = cleanName,
                    grams = grams.coerceIn(0.0, 10_000.0),
                    kcal = kcal.coerceIn(0, 20_000),
                    proteinG = proteinG.coerceIn(0.0, 2_000.0),
                    fatG = fatG.coerceIn(0.0, 2_000.0),
                    carbsG = carbsG.coerceIn(0.0, 2_000.0),
                ),
            )
        }
    }

    /** Быстрое повторное добавление частого блюда за выбранный приём пищи. */
    fun quickAddRecent(item: RecentFoodItem, meal: String) {
        addManual(
            meal = meal,
            name = item.name,
            grams = item.grams,
            kcal = item.kcal,
            proteinG = item.proteinG,
            fatG = item.fatG,
            carbsG = item.carbsG,
        )
    }

    /** Копирует рацион предыдущего дня на текущий выбранный день. */
    fun copyPreviousDay(onDone: (Int) -> Unit = {}) {
        val target = selectedDay.value.toEpochDay()
        val source = target - 1L
        viewModelScope.launch {
            val count = repository.copyNutritionDay(fromEpochDay = source, toEpochDay = target)
            onDone(count)
        }
    }

    fun saveTargets(kcal: Int, proteinG: Int, fatG: Int, carbsG: Int) {
        settings.update {
            it.copy(
                nutritionKcalTarget = kcal.coerceIn(800, 10_000),
                nutritionProteinTarget = proteinG.coerceIn(20, 500),
                nutritionFatTarget = fatG.coerceIn(15, 300),
                nutritionCarbsTarget = carbsG.coerceIn(20, 1_000),
            )
        }
    }

    fun applyCalculatedTargets(bodyWeightKg: Double, mode: NutritionGoalMode) {
        val calculated = NutritionLogic.calculateTargets(bodyWeightKg, mode)
        saveTargets(
            kcal = calculated.kcal,
            proteinG = calculated.proteinG,
            fatG = calculated.fatG,
            carbsG = calculated.carbsG,
        )
    }

    private var barcodeJob: kotlinx.coroutines.Job? = null

    /** Ищет продукт по штрихкоду сначала в локальном кэше Room, затем в Open Food Facts. */
    fun lookupBarcode(rawBarcode: String) {
        barcodeJob?.cancel()
        val barcode = OpenFoodFactsClient.normalizeBarcode(rawBarcode)
        if (barcode == null) {
            _barcode.value = BarcodeUiState.Error("Штрихкод должен содержать от 6 до 18 цифр")
            return
        }
        _barcode.value = BarcodeUiState.Searching(barcode)
        barcodeJob = viewModelScope.launch {
            val cached = repository.foodProductByBarcode(barcode)
            if (cached != null) {
                _barcode.value = BarcodeUiState.Found(cached, fromCache = true)
                return@launch
            }
            when (val result = openFoodFacts.lookup(barcode)) {
                is BarcodeLookupResult.Found -> {
                    val savedId = repository.saveFoodProduct(result.product)
                    _barcode.value = BarcodeUiState.Found(
                        product = result.product.copy(id = savedId),
                        fromCache = false,
                    )
                }
                is BarcodeLookupResult.NotFound -> {
                    _barcode.value = BarcodeUiState.NotFound(barcode)
                }
                is BarcodeLookupResult.Failure -> {
                    _barcode.value = BarcodeUiState.Error(result.message)
                }
            }
        }
    }

    /** Добавляет найденный по штрихкоду продукт в дневник с пересчётом на выбранные граммы. */
    fun addFromBarcodeProduct(product: FoodProductEntity, grams: Double, meal: String) {
        val scaled = NutritionLogic.scaleProductForGrams(product, grams)
        val displayName = if (product.brand.isNotBlank()) "${product.name} (${product.brand})" else product.name
        addManual(
            meal = meal,
            name = displayName,
            grams = scaled.grams,
            kcal = scaled.kcal,
            proteinG = scaled.proteinG,
            fatG = scaled.fatG,
            carbsG = scaled.carbsG,
        )
        _barcode.value = BarcodeUiState.Idle
    }

    /** Сохраняет неизвестный штрихкод в локальный кэш (на 100 г) и сразу добавляет порцию. */
    fun saveCustomBarcodeProduct(
        barcode: String,
        name: String,
        kcalPer100g: Int,
        proteinPer100g: Double,
        fatPer100g: Double,
        carbsPer100g: Double,
        portionGrams: Double,
        meal: String,
    ) {
        val cleanName = name.trim().take(120)
        if (cleanName.isBlank()) return
        val product = FoodProductEntity(
            barcode = barcode.trim(),
            name = cleanName,
            kcalPer100g = kcalPer100g.coerceIn(0, 1_500),
            proteinPer100g = proteinPer100g.coerceIn(0.0, 100.0),
            fatPer100g = fatPer100g.coerceIn(0.0, 100.0),
            carbsPer100g = carbsPer100g.coerceIn(0.0, 100.0),
            defaultGrams = portionGrams.coerceIn(1.0, 5_000.0),
            updatedAt = System.currentTimeMillis(),
        )
        viewModelScope.launch {
            repository.saveFoodProduct(product)
            addFromBarcodeProduct(product, portionGrams, meal)
        }
    }

    fun clearBarcodeState() {
        barcodeJob?.cancel()
        barcodeJob = null
        _barcode.value = BarcodeUiState.Idle
    }

    fun cancelAnalyzed() {
        _ai.value = NutritionAiState.Idle
    }

    fun delete(id: Long) {
        viewModelScope.launch { repository.deleteNutritionEntry(id) }
    }

    companion object {
        const val CUSTOM_PRODUCT_PREFIX = "custom:"

        /** Приёмы пищи в порядке дня. */
        val meals: List<Pair<String, String>> = listOf(
            "BREAKFAST" to "Завтрак",
            "LUNCH" to "Обед",
            "DINNER" to "Ужин",
            "SNACK" to "Перекус",
        )

        fun mealName(code: String): String =
            meals.firstOrNull { it.first == code }?.second ?: "Перекус"
    }
}
