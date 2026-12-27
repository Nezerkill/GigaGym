# Правила R8 для GigaGym.
# Room, Compose, Navigation и Health Connect поставляют собственные consumer-правила.
# Здесь только то, что R8 не может вывести сам.

# kotlinx.serialization: сериализаторы генерируются плагином, но имена полей
# бэкапа, обновлений и настроек читаются рефлексией при десериализации JSON.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class ru.gigagym.app.data.backup.**$$serializer { *; }
-keepclassmembers class ru.gigagym.app.data.backup.** {
    *** Companion;
}
-keepclasseswithmembers class ru.gigagym.app.data.backup.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class ru.gigagym.app.data.update.**$$serializer { *; }
-keepclassmembers class ru.gigagym.app.data.update.** {
    *** Companion;
}
-keepclasseswithmembers class ru.gigagym.app.data.update.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class ru.gigagym.app.data.settings.**$$serializer { *; }
-keepclassmembers class ru.gigagym.app.data.settings.** {
    *** Companion;
}
-keepclasseswithmembers class ru.gigagym.app.data.settings.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class ru.gigagym.app.data.model.ThemeMode$$serializer { *; }
-keepclassmembers class ru.gigagym.app.data.model.ThemeMode {
    *** Companion;
}
-keepclasseswithmembers class ru.gigagym.app.data.model.ThemeMode {
    kotlinx.serialization.KSerializer serializer(...);
}

# Виджет, приёмники и WorkManager-воркеры создаются системой по имени класса.
-keep class ru.gigagym.app.ui.widget.GigaGymWidgetProvider { *; }
-keep class ru.gigagym.app.data.reminder.**Receiver { *; }
-keep class ru.gigagym.app.ui.health.PermissionsRationaleActivity { *; }
-keep class ru.gigagym.app.data.backup.AutoBackupWorker { *; }

# JS-мост 3D-просмотрщика техники в WebView.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
