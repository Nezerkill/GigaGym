package ru.gigagym.app.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.media.previewPhoto
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.seed.ExerciseAliases
import ru.gigagym.app.domain.BodyweightSupport
import ru.gigagym.app.domain.format
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.EmptyState
import ru.gigagym.app.ui.components.ExercisePhoto
import ru.gigagym.app.ui.components.LoadingScreen
import ru.gigagym.app.ui.components.ScreenTopBar
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onBack: () -> Unit,
    onOpenExercise: (Long) -> Unit,
    onCreateExercise: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = if (state.showArchived) "Скрытые упражнения" else "База упражнений",
                subtitle = if (state.showArchived) {
                    "Верни нужные в базу"
                } else {
                    state.exercises.size.plural(Plurals.exercises)
                },
                onBack = onBack,
            ) {
                IconButton(onClick = onCreateExercise) {
                    Icon(Icons.Filled.Add, contentDescription = "Своё упражнение")
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::setQuery,
                placeholder = { Text("Поиск упражнения") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.muscle == null,
                    onClick = { state.muscle?.let { viewModel.toggleMuscle(it) } },
                    label = { Text("Все группы") },
                )
                MuscleGroup.entries.forEach { group ->
                    FilterChip(
                        selected = state.muscle == group,
                        onClick = { viewModel.toggleMuscle(group) },
                        label = { Text(group.label) },
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.equipment == null,
                    onClick = { state.equipment?.let { viewModel.toggleEquipment(it) } },
                    label = { Text("Любое оборудование") },
                )
                Equipment.entries.forEach { eq ->
                    FilterChip(
                        selected = state.equipment == eq,
                        onClick = { viewModel.toggleEquipment(eq) },
                        label = { Text(eq.label) },
                    )
                }
                FilterChip(
                    selected = state.showArchived,
                    onClick = viewModel::toggleArchived,
                    label = {
                        Text(
                            if (state.hiddenCount > 0) "Скрытые (${state.hiddenCount})" else "Скрытые",
                        )
                    },
                )
            }

            if (state.loading) {
                LoadingScreen(Modifier.weight(1f))
            } else if (state.exercises.isEmpty()) {
                EmptyState(
                    title = if (state.showArchived) "Скрытых нет" else "Ничего не нашлось",
                    text = if (state.showArchived) {
                        "Скрытые упражнения появятся здесь — их можно вернуть в базу."
                    } else {
                        "Измени фильтр или добавь своё упражнение."
                    },
                    actionText = if (state.showArchived) null else "Добавить своё",
                    onAction = if (state.showArchived) null else onCreateExercise,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.exercises, key = { it.id }) { exercise ->
                        ExerciseCard(
                            exercise = exercise,
                            query = state.query,
                            onClick = { onOpenExercise(exercise.id) },
                            onRestore = if (exercise.isArchived) {
                                { viewModel.restore(exercise.id) }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExerciseCard(
    exercise: ExerciseEntity,
    query: String = "",
    onClick: () -> Unit,
    onRestore: (() -> Unit)? = null,
) {
    AppCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExercisePhoto(
                path = exercise.previewPhoto(),
                equipment = exercise.equipment,
                modifier = Modifier
                    .size(56.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(14.dp)),
                maxPhotoDimensionPx = 192,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        exercise.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (exercise.isCustom) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier.padding(start = 6.dp),
                        ) {
                            Text(
                                "своё",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                val aliasSubtitle = remember(exercise.name, query) {
                    ExerciseAliases.subtitle(exercise.name, query)
                }
                val aliasMatched = remember(exercise.name, query) {
                    ExerciseAliases.matchedAlias(exercise.name, query) != null
                }
                if (aliasSubtitle != null) {
                    Text(
                        "Также: $aliasSubtitle",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (aliasMatched) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val canBodyweight = exercise.equipment != Equipment.BODYWEIGHT &&
                    BodyweightSupport.isSupported(exercise)
                Text(
                    buildString {
                        append("${exercise.muscleGroup.label} · ${exercise.equipment.label}")
                        if (canBodyweight) append(" · свой вес")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    buildString {
                        append("${exercise.repMin}–${exercise.repMax} ")
                        append(if (exercise.isTimed) "с" else "повт.")
                        if (!exercise.isTimed) append(" · шаг ${exercise.weightStepKg.format()} кг")
                        append(" · отдых ${exercise.restSeconds} с")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (exercise.isArchived && onRestore != null) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Скрыто из базы и выбора",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onRestore) {
                    Text("Вернуть в базу")
                }
            }
        }
    }
}