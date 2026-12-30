package ru.gigagym.app.ui.health

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.gigagym.app.GigaGymApp
import ru.gigagym.app.ui.theme.GigaGymTheme

/**
 * Пояснение для Health Connect (Android 14+ показывает его по системной ссылке
 * «Подробнее»).
 */
class PermissionsRationaleActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as GigaGymApp).container
        setContent {
            val settings by container.settings.state.collectAsStateWithLifecycle()
            GigaGymTheme(mode = settings.themeMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            "Health Connect",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            "GigaGym записывает в Health Connect завершённые тренировки и замеры веса, " +
                                "а с твоего разрешения читает шаги за сегодня и вес тела для отображения " +
                                "дневной цели шагов и синхронизации веса. Данные Health Connect остаются на устройстве " +
                                "и не отправляются в сеть.",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Button(
                            onClick = { finish() },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Понятно")
                        }
                    }
                }
            }
        }
    }
}
