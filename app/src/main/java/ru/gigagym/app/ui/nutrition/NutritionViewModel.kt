package ru.gigagym.app.ui.nutrition

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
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
) : ViewModel() {

    private val day: LocalDate = LocalDate.now()

    private val _ai = MutableStateFlow<NutritionAiState>(NutritionAiState.Idle)
    val ai: StateFlow<NutritionAiState> = _ai.asStateFlow()

    val state: StateFlow<NutritionUiState> = combine(
        repository.nutritionEntries(day.toEpochDay()),
        settings.state,
    ) { entries, settingsState ->
        NutritionUiState(
            loading = false,
            entries = entries,
            kcal = entries.sumOf { it.kcal },
            proteinG = entries.sumOf { it.proteinG },
            fatG = entries.sumOf { it.fatG },
            carbsG = entries.sumOf { it.carbsG },
            kcalTarget = settingsState.nutritionKcalTarget,
            proteinTarget = settingsState.nutritionProteinTarget,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NutritionUiState())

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
        viewModelScope.launch {
            ready.items.forEach { item ->
                repository.addNutritionEntry(
                    NutritionEntryEntity(
                        epochDay = day.toEpochDay(),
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
