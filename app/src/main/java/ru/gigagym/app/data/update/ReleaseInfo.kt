package ru.gigagym.app.data.update

import kotlinx.serialization.Serializable

/**
 * Метаданные GitHub-релиза с APK во вложениях.
 * [apkDigest] — дайджест из GitHub API (например, "sha256:..."), может отсутствовать.
 */
@Serializable
data class ReleaseInfo(
    val versionName: String,
    val tag: String,
    val pageUrl: String,
    val apkUrl: String,
    val apkName: String,
    val apkSize: Long,
    val apkDigest: String? = null,
)
