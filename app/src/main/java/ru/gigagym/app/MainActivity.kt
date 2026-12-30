package ru.gigagym.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import ru.gigagym.app.ui.navigation.GigaGymNav
import ru.gigagym.app.ui.theme.GigaGymTheme

class MainActivity : ComponentActivity() {

    private val openWorkout = mutableStateOf(false)
    private val openNutrition = mutableStateOf(false)
    private val openStartTemplateId = mutableStateOf<Long?>(null)
    private val openGoalId = mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // После смерти процесса система заново отдаёт исходный Intent, поэтому
        // extra виджета/ярлыка применяем только при первом создании.
        // При пересоздании (смена шрифта, локали, восстановление задачи) они
        // уже были обработаны и не должны открывать экран снова. Читаем и
        // удаляем их всегда, чтобы они не остались в Intent.
        val open = takeOpenWorkout(intent)
        val openNutr = takeOpenNutrition(intent)
        val startTemplateId = takeStartTemplate(intent)
        val goalId = takeGoalId(intent)
        if (savedInstanceState == null) {
            openWorkout.value = open
            openNutrition.value = openNutr
            openStartTemplateId.value = startTemplateId
            openGoalId.value = goalId
        }
        val container = (application as GigaGymApp).container
        // Подписываемся только на параметры темы: иначе любое изменение настроек
        // (напоминания, разгрузка) рекомпозировало всё дерево приложения.
        // Операторы flow строим вне композиции — иначе они пересоздаются на каждой рекомпозиции.
        val themePrefsFlow = container.settings.state
            .map { it.themeMode to it.dynamicColor }
            .distinctUntilChanged()
        setContent {
            val themePrefs by themePrefsFlow
                .collectAsStateWithLifecycle(
                    initialValue = container.settings.current.themeMode to
                        container.settings.current.dynamicColor,
                )
            GigaGymTheme(mode = themePrefs.first, dynamicColor = themePrefs.second) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    GigaGymNav(
                        container = container,
                        openWorkout = openWorkout.value,
                        openNutrition = openNutrition.value,
                        openStartTemplateId = openStartTemplateId.value,
                        openGoalId = openGoalId.value,
                        onStartTemplateConsumed = { openStartTemplateId.value = null },
                        onOpenGoalConsumed = { openGoalId.value = null },
                        onOpenWorkoutConsumed = { openWorkout.value = false },
                        onOpenNutritionConsumed = { openNutrition.value = false },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val container = (application as GigaGymApp).container
        // Пока приложение было в фоне, процесс могли заморозить. Пересчитываем
        // отдых от монотонных часов сразу, не дожидаясь первого тика, и проверяем
        // не просрочилась ли забытая активная тренировка.
        container.restTimer.refresh()
        container.autoFinish.syncScheduleAsync()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (takeOpenWorkout(intent)) openWorkout.value = true
        if (takeOpenNutrition(intent)) openNutrition.value = true
        takeStartTemplate(intent)?.let { openStartTemplateId.value = it }
        takeGoalId(intent)?.let { openGoalId.value = it }
    }

    /**
     * Открыть тренировку: по extra виджета или по ярлыку «Начать тренировку».
     * Extra и action снимаются после чтения, чтобы повторная доставка того же
     * Intent не открывала экран снова.
     */
    private fun takeOpenWorkout(intent: Intent?): Boolean {
        if (intent == null) return false
        val byAction = intent.action == ACTION_START_WORKOUT
        if (byAction) intent.action = null
        val byExtra = intent.getBooleanExtra(EXTRA_OPEN_WORKOUT, false)
        intent.removeExtra(EXTRA_OPEN_WORKOUT)
        return byAction || byExtra
    }

    private fun takeOpenNutrition(intent: Intent?): Boolean {
        if (intent == null) return false
        val byExtra = intent.getBooleanExtra(EXTRA_OPEN_NUTRITION, false)
        intent.removeExtra(EXTRA_OPEN_NUTRITION)
        return byExtra
    }

    private fun takeStartTemplate(intent: Intent?): Long? {
        val token = intent?.getStringExtra(EXTRA_WIDGET_TOKEN)
        val id = intent?.getLongExtra(EXTRA_START_TEMPLATE_ID, -1L)?.takeIf { it > 0 }
        if (intent != null) {
            intent.removeExtra(EXTRA_START_TEMPLATE_ID)
            intent.removeExtra(EXTRA_WIDGET_TOKEN)
        }
        val expected = widgetToken(this)
        return id?.takeIf { token == expected }
    }

    private fun takeGoalId(intent: Intent?): Long? {
        val id = intent?.getLongExtra(EXTRA_OPEN_GOAL_ID, -1L)?.takeIf { it > 0 }
        if (intent != null) intent.removeExtra(EXTRA_OPEN_GOAL_ID)
        return id
    }

    companion object {
        /** Действие ярлыка «Начать тренировку». */
        const val ACTION_START_WORKOUT = "ru.gigagym.app.action.START_WORKOUT"

        /** Виджет просит открыть текущую тренировку сразу. */
        const val EXTRA_OPEN_WORKOUT = "open_workout"

        /** Виджет просит открыть вкладку «Питание». */
        const val EXTRA_OPEN_NUTRITION = "open_nutrition"

        /** Виджет просит начать тренировку с этим шаблоном. */
        const val EXTRA_START_TEMPLATE_ID = "start_template_id"
        const val EXTRA_WIDGET_TOKEN = "widget_token"
        const val EXTRA_OPEN_GOAL_ID = "open_goal_id"

        /** Приватный токен виджета: защищает exported MainActivity от старта тренировок чужими приложениями. */
        fun widgetToken(context: android.content.Context): String {
            val prefs = context.applicationContext.getSharedPreferences("gigagym_internal_tokens", android.content.Context.MODE_PRIVATE)
            return prefs.getString("widget_token", null) ?: java.util.UUID.randomUUID().toString().also {
                prefs.edit().putString("widget_token", it).apply()
            }
        }
    }
}
