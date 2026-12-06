# Правила R8 для GigaGym.
# Room, Compose, Navigation и Health Connect поставляют собственные consumer-правила.
# Здесь только то, что R8 не может вывести сам.

# kotlinx.serialization: сериализаторы генерируются плагином, но имена полей
# бэкапа читаются рефлексией при десериализации JSON.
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

# Виджет и приёмники создаются системой по имени класса из manifest.
-keep class ru.gigagym.app.ui.widget.** { *; }
-keep class ru.gigagym.app.data.reminder.**Receiver { *; }
-keep class ru.gigagym.app.ui.health.PermissionsRationaleActivity { *; }

# Kotlin-корутины: отладочная информация не нужна, но ServiceLoader-правила
# уже приходят из библиотеки.
-dontwarn kotlinx.coroutines.**
