package ru.gigagym.app.data.update

private const val MAX_VERSION_PARTS = 3

/**
 * Разбирает версию вида "v1.1", "1.1.0" или "v2".
 * Возвращает компоненты версии или null, если тег некорректен:
 * предрелизные суффиксы, пустые части и переполнение Int не допускаются.
 */
fun parseVersion(raw: String): List<Int>? {
    val trimmed = raw.trim()
    val withoutPrefix = if (trimmed.startsWith("v") || trimmed.startsWith("V")) {
        trimmed.substring(1)
    } else {
        trimmed
    }
    val parts = withoutPrefix.split(".")
    if (parts.size !in 1..MAX_VERSION_PARTS) return null
    if (parts.any { it.isEmpty() || !it.all { char -> char in '0'..'9' } }) return null
    return parts.map { part -> part.toIntOrNull() ?: return null }
}

/**
 * Сравнивает версии по компонентам, дополняя недостающие нулями.
 * Возвращает 1, если [latest] новее, 0 — если равны, -1 — если старее,
 * или null, если хотя бы одна версия некорректна.
 */
fun compareVersions(latest: String, installed: String): Int? {
    val latestParts = parseVersion(latest) ?: return null
    val installedParts = parseVersion(installed) ?: return null
    val size = maxOf(latestParts.size, installedParts.size)
    for (index in 0 until size) {
        val comparison = latestParts.getOrElse(index) { 0 }
            .compareTo(installedParts.getOrElse(index) { 0 })
        if (comparison != 0) return comparison
    }
    return 0
}
