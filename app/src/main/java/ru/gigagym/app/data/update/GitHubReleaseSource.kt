package ru.gigagym.app.data.update

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val DEFAULT_API_URL = "https://api.github.com/repos/Nezerkill/GigaGym/releases/latest"

private const val GENERIC_ERROR = "Не удалось проверить обновления"
private const val RATE_LIMIT_ERROR = "GitHub временно ограничил проверку обновлений, попробуй позже"
private const val NO_APK_ERROR = "В релизе нет APK"
private const val APK_SUFFIX = ".apk"

private val json = Json { ignoreUnknownKeys = true }

/** Источник сведений о последнем релизе; `null` означает, что релизов нет. */
interface ReleaseSource {
    suspend fun latest(): ReleaseInfo?
}

/** Последний релиз GitHub; выбирает первый APK-файл из вложений. */
class GitHubReleaseSource(
    private val http: HttpTextTransport,
    private val apiUrl: String = DEFAULT_API_URL,
) : ReleaseSource {

    override suspend fun latest(): ReleaseInfo? {
        val body = try {
            http.getText(apiUrl, GITHUB_HEADERS)
        } catch (error: CancellationException) {
            throw error
        } catch (error: HttpStatusException) {
            if (error.code == 404) return null
            if (error.code == 403 || error.code == 429) throw UpdateException(RATE_LIMIT_ERROR)
            throw UpdateException(GENERIC_ERROR)
        } catch (error: UpdateException) {
            throw error
        } catch (error: Exception) {
            throw UpdateException(GENERIC_ERROR)
        }

        val release = try {
            json.decodeFromString<GitHubReleaseDto>(body)
        } catch (error: Exception) {
            throw UpdateException(GENERIC_ERROR)
        }

        val tag = release.tagName.trim()
        if (parseVersion(tag) == null) throw UpdateException(GENERIC_ERROR)
        val versionName = if (tag.startsWith("v", ignoreCase = true)) tag.substring(1) else tag
        val apk = release.assets.firstOrNull { it.name.endsWith(APK_SUFFIX, ignoreCase = true) }
            ?: throw UpdateException(NO_APK_ERROR)

        return ReleaseInfo(
            versionName = versionName,
            tag = tag,
            pageUrl = release.htmlUrl,
            apkUrl = apk.browserDownloadUrl,
            apkName = apk.name,
            apkSize = apk.size,
            apkDigest = apk.digest,
        )
    }

    private companion object {
        val GITHUB_HEADERS = mapOf(
            "Accept" to "application/vnd.github+json",
            "X-GitHub-Api-Version" to "2022-11-28",
            "User-Agent" to "GigaGym",
        )
    }
}

@Serializable
private data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String,
    @SerialName("html_url") val htmlUrl: String,
    val assets: List<GitHubAssetDto> = emptyList(),
)

@Serializable
private data class GitHubAssetDto(
    val name: String,
    @SerialName("browser_download_url") val browserDownloadUrl: String,
    val size: Long,
    val digest: String? = null,
)
