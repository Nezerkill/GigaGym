package ru.gigagym.app.data.reminder

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.net.toUri

/**
 * Разрешение на точные будильники. На Android 12+ его можно выключить, а на
 * Android 14+ для новых установок оно выключено по умолчанию; без него
 * AlarmManager ставит неточный будильник, и сигнал отдыха при погашенном
 * экране может опоздать.
 */
object ExactAlarms {

    fun isGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return manager.canScheduleExactAlarms()
    }

    /** Настройки системы для запроса разрешения; null на старых версиях. */
    fun requestIntent(context: Context): Intent? =
        if (Build.VERSION.SDK_INT >= 31) {
            Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                "package:${context.packageName}".toUri(),
            )
        } else {
            null
        }
}
