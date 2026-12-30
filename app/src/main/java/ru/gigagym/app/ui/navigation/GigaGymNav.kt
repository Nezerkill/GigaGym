package ru.gigagym.app.ui.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import ru.gigagym.app.AppContainer
import ru.gigagym.app.R
import ru.gigagym.app.ui.appViewModelFactory
import ru.gigagym.app.ui.history.HistoryScreen
import ru.gigagym.app.ui.history.HistoryViewModel
import ru.gigagym.app.ui.goals.GoalEditorScreen
import ru.gigagym.app.ui.goals.GoalEditorViewModel
import ru.gigagym.app.ui.goals.GoalDetailScreen
import ru.gigagym.app.ui.goals.GoalDetailViewModel
import ru.gigagym.app.ui.goals.GoalsScreen
import ru.gigagym.app.ui.goals.GoalsViewModel
import ru.gigagym.app.ui.library.ExerciseDetailScreen
import ru.gigagym.app.ui.library.ExerciseDetailViewModel
import ru.gigagym.app.ui.library.ExerciseEditorScreen
import ru.gigagym.app.ui.library.ExerciseEditorViewModel
import ru.gigagym.app.ui.library.LibraryScreen
import ru.gigagym.app.ui.library.LibraryViewModel
import ru.gigagym.app.ui.nutrition.NutritionScreen
import ru.gigagym.app.ui.nutrition.NutritionViewModel
import ru.gigagym.app.ui.onboarding.OnboardingScreen
import ru.gigagym.app.ui.progress.ProgressScreen
import ru.gigagym.app.ui.progress.ProgressViewModel
import ru.gigagym.app.ui.schedule.ScheduleScreen
import ru.gigagym.app.ui.schedule.ScheduleViewModel
import ru.gigagym.app.ui.settings.SettingsScreen
import ru.gigagym.app.ui.settings.SettingsViewModel
import ru.gigagym.app.ui.today.TodayScreen
import ru.gigagym.app.ui.today.TodayViewModel
import ru.gigagym.app.ui.workout.WorkoutScreen
import ru.gigagym.app.ui.workout.WorkoutSummaryScreen
import ru.gigagym.app.ui.workout.WorkoutSummaryViewModel
import ru.gigagym.app.ui.workout.WorkoutViewModel
import java.time.LocalDate

object Routes {
    const val ONBOARDING = "onboarding"
    const val TODAY = "today"
    const val HISTORY = "history?exerciseId={exerciseId}"
    const val PROGRESS = "progress"
    const val NUTRITION = "nutrition"
    const val SETTINGS = "settings"
    const val WORKOUT = "workout"
    const val SUMMARY = "summary/{sessionId}?fromHistory={fromHistory}"
    const val SCHEDULE = "schedule"
    const val LIBRARY = "library"
    const val EXERCISE = "exercise/{exerciseId}"
    const val EXERCISE_EDIT = "exerciseEdit/{exerciseId}"
    const val GOALS = "goals"
    const val GOAL_EDIT = "goalEdit/{goalId}"
    const val GOAL = "goal/{goalId}"

    fun history(exerciseId: Long = -1L): String = "history?exerciseId=$exerciseId"
    fun summary(sessionId: Long, fromHistory: Boolean = false): String =
        "summary/$sessionId?fromHistory=$fromHistory"
    fun exercise(exerciseId: Long): String = "exercise/$exerciseId"
    fun exerciseEdit(exerciseId: Long): String = "exerciseEdit/$exerciseId"
    fun goalEdit(goalId: Long): String = "goalEdit/$goalId"
    fun goal(goalId: Long): String = "goal/$goalId"
}

private data class Tab(
    val pattern: String,
    val target: String,
    val label: String,
    val iconRes: Int? = null,
    val iconSelected: ImageVector? = null,
    val iconUnselected: ImageVector? = null,
)

private val tabs = listOf(
    Tab(Routes.TODAY, Routes.TODAY, "Сегодня", iconRes = R.drawable.ic_dumbbell),
    Tab(Routes.HISTORY, Routes.history(), "История", iconRes = R.drawable.ic_nav_history),
    Tab(Routes.NUTRITION, Routes.NUTRITION, "Питание", iconRes = R.drawable.ic_nav_nutrition),
    Tab(Routes.PROGRESS, Routes.PROGRESS, "Прогресс", iconRes = R.drawable.ic_nav_progress),
    Tab(
        Routes.SETTINGS,
        Routes.SETTINGS,
        "Настройки",
        iconSelected = Icons.Filled.Settings,
        iconUnselected = Icons.Outlined.Settings,
    ),
)

@Composable
fun GigaGymNav(
    container: AppContainer,
    openWorkout: Boolean = false,
    openNutrition: Boolean = false,
    openStartTemplateId: Long? = null,
    openGoalId: Long? = null,
    onStartTemplateConsumed: () -> Unit = {},
    onOpenGoalConsumed: () -> Unit = {},
    onOpenWorkoutConsumed: () -> Unit = {},
    onOpenNutritionConsumed: () -> Unit = {},
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val historyExerciseId = if (currentRoute == Routes.HISTORY) {
        backStackEntry?.arguments?.getLong("exerciseId") ?: -1L
    } else {
        -1L
    }
    val showTabs = tabs.any { it.pattern == currentRoute } && historyExerciseId < 0L
    val startDestination = remember {
        if (container.settings.current.onboardingDone) Routes.TODAY else Routes.ONBOARDING
    }

    fun navigateTab(target: String) {
        // Без saveState/restoreState: при popUpTo со saveState
        // стартовая вкладка маппится на вытолкнутый нетабовый стек
        // (summary/exercise), и restoreState возвращает на него
        // вместо вкладки. Целимся в Routes.TODAY, т.к. после онбординга
        // исходный startDestination (ONBOARDING) уже удалён из стека.
        navController.navigate(target) {
            popUpTo(Routes.TODAY) { inclusive = false }
            launchSingleTop = true
        }
    }

    LaunchedEffect(openWorkout) {
        if (openWorkout && container.settings.current.onboardingDone) {
            navController.navigate(Routes.WORKOUT) { launchSingleTop = true }
        }
        // Поглощаем запрос: иначе он остаётся true и срабатывает снова при
        // каждом пересоздании композиции.
        if (openWorkout) onOpenWorkoutConsumed()
    }

    LaunchedEffect(openNutrition) {
        if (openNutrition && container.settings.current.onboardingDone) {
            navigateTab(Routes.NUTRITION)
        }
        if (openNutrition) onOpenNutritionConsumed()
    }

    // Кнопка «Начать тренировку» в виджете: создаёт сессию, если активной нет,
    // и сразу открывает экран тренировки. После обработки extra поглощается —
    // при пересоздании композиции сессия повторно не создаётся.
    LaunchedEffect(openStartTemplateId) {
        val templateId = openStartTemplateId ?: return@LaunchedEffect
        if (templateId > 0 && container.settings.current.onboardingDone) {
            if (container.repository.activeSessionOnce() == null) {
                container.repository.startSession(templateId, LocalDate.now())
            }
            navController.navigate(Routes.WORKOUT) { launchSingleTop = true }
        }
        onStartTemplateConsumed()
    }

    LaunchedEffect(openGoalId) {
        val goalId = openGoalId ?: return@LaunchedEffect
        if (goalId > 0 && container.settings.current.onboardingDone) {
            navController.navigate(Routes.goal(goalId)) { launchSingleTop = true }
        }
        onOpenGoalConsumed()
    }

    fun backOrHome() {
        if (!navController.popBackStack()) {
            navController.navigate(Routes.TODAY) { launchSingleTop = true }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (showTabs) {
                Column {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    )
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        tonalElevation = 0.dp,
                    ) {
                        tabs.forEach { tab ->
                            val selected = currentRoute == tab.pattern
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTab(tab.target) },
                                icon = {
                                    when {
                                        tab.iconRes != null -> Icon(
                                            painter = painterResource(tab.iconRes),
                                            contentDescription = null,
                                        )
                                        selected && tab.iconSelected != null -> Icon(
                                            imageVector = tab.iconSelected,
                                            contentDescription = null,
                                        )
                                        tab.iconUnselected != null -> Icon(
                                            imageVector = tab.iconUnselected,
                                            contentDescription = null,
                                        )
                                    }
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding),
            // Дефолт navigation-compose — fade на 700 мс, и всё это время в
            // композиции живут оба экрана. Короткий переход заметно ускоряет
            // переключение вкладок и открытие карточек.
            enterTransition = { fadeIn(tween(150)) },
            exitTransition = { fadeOut(tween(100)) },
            popEnterTransition = { fadeIn(tween(150)) },
            popExitTransition = { fadeOut(tween(100)) },
        ) {
            composable(Routes.ONBOARDING) {
                OnboardingScreen(
                    settings = container.settings,
                    repository = container.repository,
                    backup = container.backup,
                    reminders = container.reminders,
                    onDone = { openSchedule ->
                        navController.navigate(Routes.TODAY) {
                            popUpTo(Routes.ONBOARDING) { inclusive = true }
                        }
                        if (openSchedule) {
                            navController.navigate(Routes.SCHEDULE)
                        }
                    },
                )
            }

            composable(Routes.TODAY) {
                val viewModel: TodayViewModel = viewModel(
                    factory = appViewModelFactory {
                        TodayViewModel(
                            repository = container.repository,
                            settings = container.settings,
                            health = container.health,
                            restTimer = container.restTimer,
                            workoutNotifier = container.workoutNotifier,
                            appScope = container.scope,
                        )
                    },
                )
                TodayScreen(
                    viewModel = viewModel,
                    onOpenSchedule = { navController.navigate(Routes.SCHEDULE) },
                    onOpenLibrary = { navController.navigate(Routes.LIBRARY) },
                    onStartWorkout = { _ ->
                        navController.navigate(Routes.WORKOUT) { launchSingleTop = true }
                    },
                    onResumeWorkout = { navController.navigate(Routes.WORKOUT) { launchSingleTop = true } },
                    onFinishedSession = { id ->
                        if (id != null) {
                            navController.navigate(Routes.summary(id)) { popUpTo(Routes.TODAY) }
                        }
                    },
                    onOpenExercise = { navController.navigate(Routes.exercise(it)) },
                    onOpenNutrition = { navigateTab(Routes.NUTRITION) },
                    onOpenSettings = { navigateTab(Routes.SETTINGS) },
                )
            }

            composable(Routes.WORKOUT) {
                val workoutPrefsFlow = remember(container.settings) {
                    container.settings.state
                        .map { it.keepScreenOn to it.plateWeightsKg }
                        .distinctUntilChanged()
                }
                val workoutPrefs by workoutPrefsFlow.collectAsStateWithLifecycle(
                    initialValue = container.settings.current.keepScreenOn to
                        container.settings.current.plateWeightsKg,
                )
                val (keepScreenOn, plateWeightsKg) = workoutPrefs
                val viewModel: WorkoutViewModel = viewModel(
                    factory = appViewModelFactory {
                        WorkoutViewModel(
                            repository = container.repository,
                            settings = container.settings,
                            restTimer = container.restTimer,
                            health = container.health,
                            workoutNotifier = container.workoutNotifier,
                            appScope = container.scope,
                        )
                    },
                )
                WorkoutScreen(
                    viewModel = viewModel,
                    keepScreenOn = keepScreenOn,
                    plateWeightsKg = plateWeightsKg,
                    onBack = { backOrHome() },
                    onOpenExercise = { navController.navigate(Routes.exercise(it)) },
                    onFinished = { id ->
                        navController.navigate(Routes.summary(id)) { popUpTo(Routes.TODAY) }
                    },
                    onDiscarded = { backOrHome() },
                )
            }

            composable(
                route = Routes.SUMMARY,
                arguments = listOf(
                    navArgument("sessionId") { type = NavType.LongType },
                    navArgument("fromHistory") {
                        type = NavType.BoolType
                        defaultValue = false
                    },
                ),
            ) { entry ->
                val sessionId = entry.arguments?.getLong("sessionId") ?: 0L
                val fromHistory = entry.arguments?.getBoolean("fromHistory") ?: false
                val viewModel: WorkoutSummaryViewModel = viewModel(
                    key = "summary-$sessionId",
                    factory = appViewModelFactory {
                        WorkoutSummaryViewModel(container.repository, sessionId)
                    },
                )
                WorkoutSummaryScreen(
                    viewModel = viewModel,
                    fromHistory = fromHistory,
                    onDone = {
                        if (fromHistory) {
                            backOrHome()
                        } else if (!navController.popBackStack(Routes.TODAY, inclusive = false)) {
                            navController.navigate(Routes.TODAY) { launchSingleTop = true }
                        }
                    },
                    onOpenHistory = { navigateTab(Routes.history()) },
                )
            }

            composable(
                route = Routes.HISTORY,
                arguments = listOf(
                    navArgument("exerciseId") {
                        type = NavType.LongType
                        defaultValue = -1L
                    },
                ),
            ) { entry ->
                val focusId = entry.arguments?.getLong("exerciseId") ?: -1L
                val viewModel: HistoryViewModel = viewModel(
                    key = "history-$focusId",
                    factory = appViewModelFactory {
                        HistoryViewModel(container.repository, focusId)
                    },
                )
                HistoryScreen(
                    viewModel = viewModel,
                    // С корневой вкладки возвращаться некуда; стрелка нужна только
                    // когда история открыта из карточки упражнения.
                    onBack = if (focusId >= 0) ({ backOrHome() }) else null,
                    onOpenExercise = { navController.navigate(Routes.exercise(it)) },
                    onOpenWorkout = { navController.navigate(Routes.WORKOUT) { launchSingleTop = true } },
                    onOpenSummary = { sessionId ->
                        navController.navigate(Routes.summary(sessionId, fromHistory = true))
                    },
                )
            }

            composable(Routes.NUTRITION) {
                val viewModel: NutritionViewModel = viewModel(
                    factory = appViewModelFactory {
                        NutritionViewModel(
                            repository = container.repository,
                            settings = container.settings,
                            keyStore = container.geminiKeys,
                        )
                    },
                )
                NutritionScreen(
                    viewModel = viewModel,
                    onBack = null,
                    onOpenSettings = { navigateTab(Routes.SETTINGS) },
                )
            }

            composable(Routes.PROGRESS) {
                val viewModel: ProgressViewModel = viewModel(
                    factory = appViewModelFactory {
                        ProgressViewModel(
                            repository = container.repository,
                            photos = container.photos,
                            settings = container.settings,
                            health = container.health,
                        )
                    },
                )
                ProgressScreen(
                    viewModel = viewModel,
                    onBack = null,
                    onOpenGoals = { navController.navigate(Routes.GOALS) },
                )
            }

            composable(Routes.GOALS) {
                val viewModel: GoalsViewModel = viewModel(
                    factory = appViewModelFactory { GoalsViewModel(container.repository, container.goalReminders) },
                )
                GoalsScreen(
                    viewModel = viewModel,
                    onBack = { backOrHome() },
                    onCreate = { navController.navigate(Routes.goalEdit(0L)) },
                    onOpen = { navController.navigate(Routes.goal(it)) },
                    onEdit = { navController.navigate(Routes.goalEdit(it)) },
                )
            }

            composable(
                route = Routes.GOAL,
                arguments = listOf(navArgument("goalId") { type = NavType.LongType }),
            ) { entry ->
                val goalId = entry.arguments?.getLong("goalId") ?: 0L
                val viewModel: GoalDetailViewModel = viewModel(
                    key = "goal-$goalId",
                    factory = appViewModelFactory {
                        GoalDetailViewModel(container.repository, goalId, container.goalReminders)
                    },
                )
                GoalDetailScreen(
                    viewModel = viewModel,
                    onBack = { backOrHome() },
                    onEdit = { navController.navigate(Routes.goalEdit(it)) },
                )
            }

            composable(
                route = Routes.GOAL_EDIT,
                arguments = listOf(navArgument("goalId") { type = NavType.LongType }),
            ) { entry ->
                val goalId = entry.arguments?.getLong("goalId") ?: 0L
                val viewModel: GoalEditorViewModel = viewModel(
                    factory = appViewModelFactory {
                        GoalEditorViewModel(container.repository, goalId, container.goalReminders)
                    },
                )
                GoalEditorScreen(
                    viewModel,
                    onBack = { backOrHome() },
                    onSaved = { navController.popBackStack() },
                    onMissingGoalRecovery = {
                        if (!navController.popBackStack(Routes.GOALS, inclusive = false)) {
                            navController.navigate(Routes.GOALS) { launchSingleTop = true }
                        }
                    },
                )
            }

            composable(Routes.SETTINGS) {
                val context = LocalContext.current
                val viewModel: SettingsViewModel = viewModel(
                    factory = appViewModelFactory {
                        SettingsViewModel(
                            repository = container.repository,
                            settings = container.settings,
                            reminders = container.reminders,
                            backup = container.backup,
                            health = container.health,
                            context = context.applicationContext,
                            updates = container.updates,
                            geminiKeys = container.geminiKeys,
                            goalReminders = container.goalReminders,
                            restTimer = container.restTimer,
                            workoutNotifier = container.workoutNotifier,
                            autoBackup = container.autoBackup,
                            autoFinish = container.autoFinish,
                        )
                    },
                )
                SettingsScreen(viewModel = viewModel, onBack = null)
            }

            composable(Routes.SCHEDULE) {
                val viewModel: ScheduleViewModel = viewModel(
                    factory = appViewModelFactory { ScheduleViewModel(container.repository) },
                )
                ScheduleScreen(
                    viewModel = viewModel,
                    onBack = { backOrHome() },
                    onCreateExercise = { navController.navigate(Routes.exerciseEdit(0L)) },
                )
            }

            composable(Routes.LIBRARY) {
                val viewModel: LibraryViewModel = viewModel(
                    factory = appViewModelFactory { LibraryViewModel(container.repository) },
                )
                LibraryScreen(
                    viewModel = viewModel,
                    onBack = { backOrHome() },
                    onOpenExercise = { navController.navigate(Routes.exercise(it)) },
                    onCreateExercise = { navController.navigate(Routes.exerciseEdit(0L)) },
                )
            }

            composable(
                route = Routes.EXERCISE,
                arguments = listOf(navArgument("exerciseId") { type = NavType.LongType }),
            ) { entry ->
                val exerciseId = entry.arguments?.getLong("exerciseId") ?: 0L
                val viewModel: ExerciseDetailViewModel = viewModel(
                    factory = appViewModelFactory {
                        ExerciseDetailViewModel(
                            repository = container.repository,
                            photos = container.photos,
                            exerciseId = exerciseId,
                        )
                    },
                )
                ExerciseDetailScreen(
                    viewModel = viewModel,
                    onBack = { backOrHome() },
                    onEdit = { navController.navigate(Routes.exerciseEdit(it)) },
                    onOpenHistory = { navController.navigate(Routes.history(it)) },
                )
            }

            composable(
                route = Routes.EXERCISE_EDIT,
                arguments = listOf(navArgument("exerciseId") { type = NavType.LongType }),
            ) { entry ->
                val exerciseId = entry.arguments?.getLong("exerciseId") ?: 0L
                val viewModel: ExerciseEditorViewModel = viewModel(
                    factory = appViewModelFactory {
                        ExerciseEditorViewModel(
                            repository = container.repository,
                            photos = container.photos,
                            settings = container.settings,
                            exerciseId = exerciseId,
                        )
                    },
                )
                ExerciseEditorScreen(
                    viewModel = viewModel,
                    onBack = { backOrHome() },
                    onSaved = { navController.popBackStack() },
                )
            }
        }
    }
}
