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
import ru.gigagym.app.data.db.entity.NutritionEntryEntity
import ru.gigagym.app.data.nutrition.GeminiKeyStore
import ru.gigagym.app.data.nutrition.GeminiNutritionClient
import ru.gigagym.app.data.nutrition.NutritionAnalysis
import ru.gigagym.app.data.nutrition.NutritionItem
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings
import java.time.LocalDate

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
)

/** Состояние Gemini-оценки: ввод, загрузка, предпросмотр, ошибка. */
sealed interface NutritionAiState {
    data object Idle : NutritionAiState
    data object Analyzing : NutritionAiState
    data class Ready(val items: List<NutritionItem>, val meal: String) : NutritionAiState
    data class Error(val message: String) : NutritionAiState
}

class NutritionViewModel(
    private val repository: GymRepository,
    settings: AppSettings,
    private val keyStore: GeminiKeyStore,
    private val gemini: GeminiNutritionClient = GeminiNutritionClient(),
    private val todayProvider: () -> LocalDate = { LocalDate.now() },
) : ViewModel() {

    private var lastToday: LocalDate = todayProvider()
    private val selectedDay = MutableStateFlow(lastToday)

    private val _ai = MutableStateFlow<NutritionAiState>(NutritionAiState.Idle)
    val ai: StateFlow<NutritionAiState> = _ai.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<NutritionUiState> = combine(
        selectedDay.flatMapLatest { day ->
            repository.nutritionEntries(day.toEpochDay()).map { entries -> day to entries }
        },
        settings.state,
    ) { (day, entries), settingsState ->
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
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NutritionUiState(date = lastToday))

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
    ) {
        val cleanName = name.trim().take(120)
        if (cleanName.isBlank()) return
        val epochDay = selectedDay.value.toEpochDay()
        viewModelScope.launch {
            repository.addNutritionEntry(
                NutritionEntryEntity(
                    epochDay = epochDay,
                    meal = meal,
                    name = cleanName,
                    grams = grams.coerceIn(0.0, 10_000.0),
                    kcal = kcal.coerceIn(0, 20_000),
                    proteinG = proteinG.coerceIn(0.0, 2_000.0),
                    fatG = fatG.coerceIn(0.0, 2_000.0),
                    carbsG = carbsG.coerceIn(0.0, 2_000.0),
                    createdAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    fun cancelAnalyzed() {
        _ai.value = NutritionAiState.Idle
    }

    fun delete(id: Long) {
        viewModelScope.launch { repository.deleteNutritionEntry(id) }
    }

    companion object {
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
