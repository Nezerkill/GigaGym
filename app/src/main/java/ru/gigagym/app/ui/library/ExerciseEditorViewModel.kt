package ru.gigagym.app.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.media.PhotoStore
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings
import ru.gigagym.app.domain.format
import java.io.File

/**
 * Состояние карточки упражнения.
 *
 * Числовые поля держим текстом: так пользователь может стереть значение
 * и ввести новое, а не получить «0» посреди ввода. В сущность числа
 * попадают только при сохранении.
 */
data class ExerciseEditorUiState(
    val exercise: ExerciseEntity? = null,
    val loading: Boolean = true,
    val saving: Boolean = false,
    val isNew: Boolean = false,
    val hasChanges: Boolean = false,
    val validationError: String? = null,
    val validationErrorId: Int = 0,
    val weightStepText: String = "",
    val repMinText: String = "",
    val repMaxText: String = "",
    val restText: String = "",
    val barWeightText: String = "",
)

/**
 * Создание и редактирование упражнения.
 *
 * Фото копируются в приватную папку сразу при выборе/съёмке, но в базу
 * попадают только по «Сохранить». Файлы, созданные в этой сессии, при отказе
 * удаляются, а исходные файлы упражнения не трогаем до успешного сохранения.
 */
class ExerciseEditorViewModel(
    private val repository: GymRepository,
    private val photos: PhotoStore,
    private val settings: AppSettings,
    private val exerciseId: Long,
) : ViewModel() {

    private val _state = MutableStateFlow(
        ExerciseEditorUiState(isNew = exerciseId == 0L),
    )
    val state: StateFlow<ExerciseEditorUiState> = _state.asStateFlow()

    /** Снимок на момент открытия: по нему считаем несохранённые изменения. */
    private var baseline: ExerciseEntity? = null

    private var originalMachinePhoto: String? = null
    private var originalTechniquePhoto: String? = null

    init {
        viewModelScope.launch {
            val loaded = if (exerciseId > 0) repository.exerciseById(exerciseId) else null
            val entity = (loaded ?: newDefault()).let {
                // У упражнений из каталога вес грифа не задан; в интерфейсе
                // и на карточке он и так считается равным 20 кг.
                if (it.equipment == Equipment.BARBELL && it.barWeightKg == null) {
                    it.copy(barWeightKg = 20.0)
                } else {
                    it
                }
            }
            baseline = entity
            originalMachinePhoto = entity.machinePhotoPath
            originalTechniquePhoto = entity.techniquePhotoPath
            _state.value = ExerciseEditorUiState(
                exercise = entity,
                loading = false,
                isNew = loaded == null,
                weightStepText = entity.weightStepKg.format(),
                repMinText = entity.repMin.toString(),
                repMaxText = entity.repMax.toString(),
                restText = entity.restSeconds.toString(),
                barWeightText = entity.barWeightKg?.format().orEmpty(),
            )
        }
    }

    // ------------------------------------------------------------ правки

    fun update(transform: (ExerciseEntity) -> ExerciseEntity) {
        val current = _state.value.exercise ?: return
        _state.update { it.copy(exercise = transform(current), validationError = null) }
        refreshDirty()
    }

    fun setEquipment(equipment: Equipment) {
        update { it.copy(equipment = equipment) }
        if (equipment == Equipment.BARBELL && _state.value.barWeightText.isBlank()) {
            _state.update { it.copy(barWeightText = "20") }
            refreshDirty()
        }
    }

    fun setWeightStepText(value: String) {
        _state.update { it.copy(weightStepText = decimalInput(value, 6), validationError = null) }
        refreshDirty()
    }

    fun setRepMinText(value: String) {
        _state.update { it.copy(repMinText = intInput(value, 4), validationError = null) }
        refreshDirty()
    }

    fun setRepMaxText(value: String) {
        _state.update { it.copy(repMaxText = intInput(value, 4), validationError = null) }
        refreshDirty()
    }

    fun setRestText(value: String) {
        _state.update { it.copy(restText = intInput(value, 4), validationError = null) }
        refreshDirty()
    }

    fun setBarWeightText(value: String) {
        _state.update { it.copy(barWeightText = decimalInput(value, 6), validationError = null) }
        refreshDirty()
    }

    // ------------------------------------------------------------- фото

    fun setPhoto(uri: Uri, target: PhotoTarget) {
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) { photos.saveFromUri(uri) } ?: return@launch
            applyPhoto(path, target)
        }
    }

    fun saveCapturedPhoto(file: File, target: PhotoTarget) {
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) { photos.saveFromFile(file) }
            withContext(Dispatchers.IO) { file.delete() }
            if (path != null) applyPhoto(path, target)
        }
    }

    fun clearPhoto(target: PhotoTarget) {
        val current = _state.value.exercise ?: return
        val old = current.photoPath(target) ?: return
        deleteIfSessionFile(old, target)
        _state.update { it.copy(exercise = current.withPhoto(target, null), validationError = null) }
        refreshDirty()
    }

    // --------------------------------------------------------- сохранение

    fun save(onSaved: (Long) -> Unit) {
        val s = _state.value
        if (s.saving) return
        val current = s.exercise ?: return

        val step = parseDecimal(s.weightStepText)
        val repMin = s.repMinText.toIntOrNull()
        val repMax = s.repMaxText.toIntOrNull()
        val rest = s.restText.toIntOrNull()
        val barWeight = if (current.equipment == Equipment.BARBELL) {
            if (s.barWeightText.isBlank()) 20.0 else parseDecimal(s.barWeightText)
        } else {
            current.barWeightKg
        }
        val name = current.name.trim()

        val error = when {
            name.isEmpty() -> "Введите название упражнения."
            step == null -> "Шаг веса: введите число."
            step < 0.25 || step > 50.0 -> "Шаг веса — от 0,25 до 50 кг."
            repMin == null || repMax == null -> "Повторы: введите целые числа."
            repMin !in 1..600 || repMax !in 1..600 -> "Повторы — от 1 до 600."
            repMin > repMax -> "Минимум повторов не может быть больше максимума."
            rest == null -> "Отдых: введите число секунд."
            rest < 10 || rest > 900 -> "Отдых — от 10 до 900 секунд."
            current.equipment == Equipment.BARBELL && barWeight == null -> "Вес грифа: введите число."
            else -> null
        }
        if (error != null) {
            _state.update {
                it.copy(validationError = error, validationErrorId = it.validationErrorId + 1)
            }
            return
        }

        val candidate = current.copy(
            name = name,
            weightStepKg = step!!,
            repMin = repMin!!,
            repMax = repMax!!,
            restSeconds = rest!!,
            barWeightKg = barWeight,
        )
        _state.update { it.copy(saving = true, validationError = null, exercise = candidate) }

        viewModelScope.launch {
            val savedId = runCatching { repository.upsertExercise(candidate) }.getOrNull()
            // @Upsert при UPDATE может вернуть -1: для существующего упражнения
            // валиден его собственный id.
            val id = savedId?.takeIf { it > 0 } ?: candidate.id.takeIf { it > 0 }
            if (id == null) {
                _state.update {
                    it.copy(
                        saving = false,
                        validationError = "Не удалось сохранить упражнение.",
                        validationErrorId = it.validationErrorId + 1,
                    )
                }
                return@launch
            }
            withContext(Dispatchers.IO) { deleteReplacedOriginals(candidate) }
            val saved = candidate.copy(id = id)
            baseline = saved
            originalMachinePhoto = saved.machinePhotoPath
            originalTechniquePhoto = saved.techniquePhotoPath
            _state.update { it.copy(exercise = saved, saving = false, hasChanges = false) }
            onSaved(id)
        }
    }

    private var discarded = false

    /** Пользователь уходит без сохранения: убираем только файлы этой сессии. */
    fun discard() {
        if (discarded) return
        val current = _state.value.exercise ?: return
        val toDelete = buildList {
            current.machinePhotoPath?.takeIf { it != originalMachinePhoto }?.let(::add)
            current.techniquePhotoPath?.takeIf { it != originalTechniquePhoto }?.let(::add)
        }
        discarded = true
        if (toDelete.isEmpty()) return
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            toDelete.forEach(photos::delete)
        }
    }

    override fun onCleared() {
        super.onCleared()
        discard()
    }

    // ----------------------------------------------------------- служебное

    private fun applyPhoto(path: String, target: PhotoTarget) {
        val current = _state.value.exercise ?: return
        val old = current.photoPath(target)
        if (old == path) return
        deleteIfSessionFile(old, target)
        _state.update { it.copy(exercise = current.withPhoto(target, path), validationError = null) }
        refreshDirty()
    }

    /** Старый файл упражнения удаляем только по «Сохранить», временный — сразу. */
    private fun deleteIfSessionFile(path: String?, target: PhotoTarget) {
        if (path == null) return
        val original = when (target) {
            PhotoTarget.MACHINE -> originalMachinePhoto
            PhotoTarget.TECHNIQUE -> originalTechniquePhoto
        }
        if (path != original) {
            viewModelScope.launch(Dispatchers.IO) { photos.delete(path) }
        }
    }

    private fun deleteReplacedOriginals(saved: ExerciseEntity) {
        if (originalMachinePhoto != null && originalMachinePhoto != saved.machinePhotoPath) {
            photos.delete(originalMachinePhoto)
        }
        if (originalTechniquePhoto != null && originalTechniquePhoto != saved.techniquePhotoPath) {
            photos.delete(originalTechniquePhoto)
        }
    }

    private fun refreshDirty() {
        val s = _state.value
        val base = baseline ?: return
        val current = s.exercise ?: return
        val dirty = current != base ||
            s.weightStepText != base.weightStepKg.format() ||
            s.repMinText != base.repMin.toString() ||
            s.repMaxText != base.repMax.toString() ||
            s.restText != base.restSeconds.toString() ||
            (current.equipment == Equipment.BARBELL &&
                s.barWeightText != (base.barWeightKg?.format().orEmpty()))
        if (dirty != s.hasChanges) _state.update { it.copy(hasChanges = dirty) }
    }

    private fun newDefault(): ExerciseEntity {
        val current = settings.current
        return ExerciseEntity(
            name = "",
            muscleGroup = MuscleGroup.LEGS,
            equipment = Equipment.BARBELL,
            weightStepKg = current.defaultStepKg,
            repMin = 8,
            repMax = 12,
            restSeconds = current.defaultRestSeconds,
            instructions = "",
            isCustom = true,
            isTimed = false,
            barWeightKg = 20.0,
            createdAt = System.currentTimeMillis(),
        )
    }

    private fun ExerciseEntity.photoPath(target: PhotoTarget): String? = when (target) {
        PhotoTarget.MACHINE -> machinePhotoPath
        PhotoTarget.TECHNIQUE -> techniquePhotoPath
    }

    private fun ExerciseEntity.withPhoto(target: PhotoTarget, path: String?): ExerciseEntity = when (target) {
        PhotoTarget.MACHINE -> copy(machinePhotoPath = path)
        PhotoTarget.TECHNIQUE -> copy(techniquePhotoPath = path)
    }

    private fun parseDecimal(text: String): Double? =
        text.trim().replace(',', '.').toDoubleOrNull()

    private fun decimalInput(value: String, max: Int): String =
        value.filter { it.isDigit() || it == ',' || it == '.' }.take(max)

    private fun intInput(value: String, max: Int): String =
        value.filter { it.isDigit() }.take(max)
}
