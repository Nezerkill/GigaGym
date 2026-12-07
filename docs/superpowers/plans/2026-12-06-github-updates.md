# GitHub Updates Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** GigaGym проверяет последний релиз GitHub, показывает доступную версию в настройках и по подтверждению пользователя скачивает, проверяет и передаёт APK системному установщику.

**Architecture:** Новый пакет `data/update/` с чистой проверкой версий, GitHub-источником поверх `HttpURLConnection`, кэшем в отдельных SharedPreferences и app-scoped `UpdateManager` (StateFlow). Настройки подписываются на состояние, показывают реальную `BuildConfig.VERSION_NAME` и вызывают действия менеджера; установка идёт только через системный установщик после проверки package/versionCode/digest/подписи.

**Tech Stack:** Kotlin, Coroutines/StateFlow, kotlinx.serialization, `HttpURLConnection`, `PackageManager`, FileProvider, Compose Material 3, JUnit4/Robolectric/coroutines-test.

**Spec:** `docs/superpowers/specs/2026-12-06-github-updates-design.md`

## Global Constraints

- minSdk 26, targetSdk 36, Java 17.
- Никаких новых HTTP/DI-библиотек: только `HttpURLConnection` и ручной DI.
- Только HTTPS; API — `https://api.github.com/repos/Nezerkill/GigaGym/releases/latest`.
- UI и сообщения — на русском.
- Автопроверка не чаще одного раза в 24 часа; ручная кнопка обходит троттлинг.
- Никаких уведомлений, WorkManager, фонового опроса, телеметрии.
- Установка только после явного действия пользователя и только через системный установщик.
- APK обязан совпадать по package name, versionCode и подписи; digest проверяется, если GitHub его вернул.
- Тег релиза — `vX.Y.Z`; `versionName` совпадает с тегом без `v`, `versionCode` строго возрастает.
- Не менять JSON-бэкап и его `SCHEMA_VERSION`; кэш обновлений хранить отдельно от `AppSettings`.
- Проверки: `./gradlew --no-daemon --no-parallel -Pksp.incremental=false testDebugUnitTest assembleDebug lintDebug :app:assembleRelease`.
- Каждая задача завершается отдельным локальным коммитом (для review-пакетов и трассируемости); публикация релиза — только в финальной задаче по явному запросу пользователя.

## Review Focus

1. Битой JSON/неожиданной схеме GitHub и релизу без APK — понятная ошибка, без падения и без предложения установки.
2. APK с чужим package/versionCode/подписью или неверным digest — блокируется, файл удаляется.
3. Офлайн или лимит GitHub при автопроверке — приложение молчит, кэшированное `Available` сохраняется, приложение работает.
4. Смерть процесса во время проверки/загрузки — нет повреждённого состояния; следующая проверка восстанавливает `Available`, `.part`-файлы удаляются.
5. Уход из настроек во время загрузки и повторные нажатия — одна операция, прогресс виден при возврате, отмена работает.

---

## File Structure

Create:
- `app/src/main/java/ru/gigagym/app/data/update/UpdateVersion.kt`
- `app/src/main/java/ru/gigagym/app/data/update/ReleaseInfo.kt`
- `app/src/main/java/ru/gigagym/app/data/update/UpdateException.kt`
- `app/src/main/java/ru/gigagym/app/data/update/HttpTransport.kt`
- `app/src/main/java/ru/gigagym/app/data/update/GitHubReleaseSource.kt`
- `app/src/main/java/ru/gigagym/app/data/update/UpdateStore.kt`
- `app/src/main/java/ru/gigagym/app/data/update/UpdateState.kt`
- `app/src/main/java/ru/gigagym/app/data/update/UpdateManager.kt`
- `app/src/main/java/ru/gigagym/app/data/update/ApkDownloader.kt`
- `app/src/main/java/ru/gigagym/app/data/update/ApkVerifier.kt`
- `app/src/main/java/ru/gigagym/app/data/update/ApkInstaller.kt`
- `app/src/test/java/ru/gigagym/app/data/update/UpdateVersionTest.kt`
- `app/src/test/java/ru/gigagym/app/data/update/GitHubReleaseSourceTest.kt`
- `app/src/test/java/ru/gigagym/app/data/update/UpdateStoreTest.kt`
- `app/src/test/java/ru/gigagym/app/data/update/UpdateManagerTest.kt`
- `app/src/test/java/ru/gigagym/app/data/update/ApkVerifierTest.kt`
- `app/src/test/java/ru/gigagym/app/ui/settings/SettingsViewModelTest.kt`
- `Agents/RELEASING.md`

Modify:
- `app/src/main/java/ru/gigagym/app/GigaGymApp.kt`
- `app/src/main/java/ru/gigagym/app/ui/settings/SettingsViewModel.kt`
- `app/src/main/java/ru/gigagym/app/ui/settings/SettingsScreen.kt`
- `app/src/main/java/ru/gigagym/app/ui/navigation/GigaGymNav.kt`
- `app/src/main/AndroidManifest.xml`
- `README.md`, `Agents/ARCHITECTURE.md`, `CHANGELOG.md`
- `app/build.gradle.kts` (только финальная версия)

---

### Task 1: Version parsing and release model

**Files:**
- Create: `app/src/main/java/ru/gigagym/app/data/update/UpdateVersion.kt`
- Create: `app/src/main/java/ru/gigagym/app/data/update/ReleaseInfo.kt`
- Test: `app/src/test/java/ru/gigagym/app/data/update/UpdateVersionTest.kt`

**Interfaces:**
- Produces:
  - `fun parseVersion(raw: String): List<Int>?`
  - `fun compareVersions(latest: String, installed: String): Int?` — `1` if latest newer, `0` equal, `-1` older, `null` if either invalid.
  - `@Serializable data class ReleaseInfo(val versionName: String, val tag: String, val pageUrl: String, val apkUrl: String, val apkName: String, val apkSize: Long, val apkDigest: String? = null)`

- [ ] **Step 1: Write the failing version tests**

```kotlin
class UpdateVersionTest {
    @Test fun `parses v-prefixed and short versions`() {
        assertEquals(listOf(1, 1), parseVersion("v1.1"))
        assertEquals(listOf(1, 1, 0), parseVersion("1.1.0"))
        assertEquals(listOf(2), parseVersion("v2"))
    }

    @Test fun `rejects prerelease suffixes and malformed tags`() {
        assertNull(parseVersion("v1.1-beta"))
        assertNull(parseVersion(""))
        assertNull(parseVersion("v1..2"))
        assertNull(parseVersion("v1.2.3.4"))
    }

    @Test fun `compares padded components`() {
        assertEquals(1, compareVersions("v1.1", "1.0"))
        assertEquals(0, compareVersions("1.1.0", "v1.1"))
        assertEquals(-1, compareVersions("1.0", "v1.0.1"))
        assertNull(compareVersions("v1.1-beta", "1.0"))
    }
}
```

- [ ] **Step 2: Run it and confirm RED**

Run: `./gradlew --no-daemon --no-parallel -Pksp.incremental=false testDebugUnitTest --tests 'ru.gigagym.app.data.update.UpdateVersionTest' --console=plain`

Expected: compilation failure, `parseVersion`/`compareVersions` unresolved.

- [ ] **Step 3: Implement parsing and the release model**

Trim, drop one leading `v`/`V`, split on `.`, require 1–3 non-empty all-digit parts, reject overflow, pad the shorter list with `0` when comparing. `ReleaseInfo` uses `@Serializable` and `apkDigest` default `null`.

- [ ] **Step 4: Run it and confirm GREEN**

Same focused command. Expected: BUILD SUCCESSFUL, 3 tests, 0 failures.

---

### Task 2: HTTP transport and GitHub release source

**Files:**
- Create: `app/src/main/java/ru/gigagym/app/data/update/UpdateException.kt`
- Create: `app/src/main/java/ru/gigagym/app/data/update/HttpTransport.kt`
- Create: `app/src/main/java/ru/gigagym/app/data/update/GitHubReleaseSource.kt`
- Test: `app/src/test/java/ru/gigagym/app/data/update/GitHubReleaseSourceTest.kt`

**Interfaces:**
- Produces:
  - `class UpdateException(message: String) : IOException(message)` — `message` is already user-facing Russian copy.
  - `interface HttpTextTransport { suspend fun getText(url: String, headers: Map<String, String> = emptyMap(), maxBytes: Long = 2L * 1024 * 1024): String }`
  - `interface HttpDownloadTransport { suspend fun download(url: String, destination: File, maxBytes: Long = 200L * 1024 * 1024, onProgress: (Long, Long?) -> Unit) }` — объявлен здесь, реализуется в Task 5.
  - `class HttpStatusException(val code: Int) : IOException("HTTP $code")`
  - `interface ReleaseSource { suspend fun latest(): ReleaseInfo? }` — `null` means “no releases”.
  - `class GitHubReleaseSource(http: HttpTextTransport, apiUrl: String = DEFAULT_API_URL) : ReleaseSource`
  - `class UrlConnectionHttpTransport : HttpTextTransport`
  - `const val DEFAULT_API_URL = "https://api.github.com/repos/Nezerkill/GigaGym/releases/latest"`

- [ ] **Step 1: Write the failing source tests**

Use a `FakeTransport : HttpTextTransport` returning a JSON fixture with two assets (`notes.txt`, `GigaGym-1.1.0.apk` with `browser_download_url`, `size`, `digest: "sha256:abc"`).

```kotlin
@Test fun `reads latest release and chooses the apk asset`() = runTest {
    val release = GitHubReleaseSource(FakeTransport(FIXTURE)).latest()
    assertEquals("v1.1.0", release!!.tag)
    assertEquals("1.1.0", release.versionName)
    assertEquals("GigaGym-1.1.0.apk", release.apkName)
    assertEquals(12345L, release.apkSize)
    assertEquals("sha256:abc", release.apkDigest)
}

@Test fun `no releases returns null`() = runTest {
    assertNull(GitHubReleaseSource(FakeTransport(status = 404)).latest())
}

@Test fun `release without apk fails with Russian message`() = runTest {
    val error = runCatching {
        GitHubReleaseSource(FakeTransport(FIXTURE_WITHOUT_APK)).latest()
    }.exceptionOrNull()
    assertEquals("В релизе нет APK", error!!.message)
}

@Test fun `rate limit maps to a clear message`() = runTest {
    val error = runCatching {
        GitHubReleaseSource(FakeTransport(status = 403)).latest()
    }.exceptionOrNull()
    assertEquals("GitHub временно ограничил проверку обновлений, попробуй позже", error!!.message)
}
```

Also cover invalid JSON → `UpdateException("Не удалось проверить обновления")`.

- [ ] **Step 2: Run it and confirm RED**

Run focused `GitHubReleaseSourceTest`. Expected: unresolved classes.

- [ ] **Step 3: Implement the source and real transport**

Private DTOs with `@Serializable` and `Json { ignoreUnknownKeys = true }`. Read `tag_name`, `html_url`, `assets`. Select the first asset whose name ends with `.apk` ignoring case. Map HTTP 404 to `null`, 403/429 to the rate-limit `UpdateException`, other non-2xx/malformed JSON to the generic message. `UrlConnectionHttpTransport` sets timeouts 10/20 s, `Accept`, `X-GitHub-Api-Version: 2022-11-28`, `User-Agent: GigaGym`, enforces `maxBytes`, and throws `HttpStatusException` for non-2xx.

- [ ] **Step 4: Run it and confirm GREEN**

Expected: BUILD SUCCESSFUL, all source tests pass.

---

### Task 3: Update cache store

**Files:**
- Create: `app/src/main/java/ru/gigagym/app/data/update/UpdateStore.kt`
- Modify: `app/proguard-rules.pro`
- Test: `app/src/test/java/ru/gigagym/app/data/update/UpdateStoreTest.kt`

**Interfaces:**
- Produces:
  - `interface UpdateStore { fun lastCheckMillis(): Long; fun saveLastCheck(millis: Long); fun cachedRelease(): ReleaseInfo?; fun saveRelease(release: ReleaseInfo); fun clearRelease() }`
  - `class SharedPreferencesUpdateStore(context: Context) : UpdateStore`

- [ ] **Step 1: Write failing Robolectric tests**

```kotlin
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class UpdateStoreTest {
    @Test fun `defaults to zero and no release`() { ... assertEquals(0L, store.lastCheckMillis()); assertNull(store.cachedRelease()) }
    @Test fun `round trips release and check time`() { ... assertEquals(release, store.cachedRelease()); assertEquals(123L, store.lastCheckMillis()) }
    @Test fun `corrupt cached json is ignored`() { ... prefs.edit().putString("cached_release", "{oops").commit(); assertNull(store.cachedRelease()) }
    @Test fun `clear removes only the cached release`() { ... store.clearRelease(); assertNull(...); assertEquals(123L, store.lastCheckMillis()) }
}
```

- [ ] **Step 2: Run focused test, confirm RED.**

- [ ] **Step 3: Implement `SharedPreferencesUpdateStore` and R8 keeps**

Preferences name `gigagym_update`, keys `last_check_millis` and `cached_release`; JSON `ignoreUnknownKeys = true`, `encodeDefaults = true`; decode failures return `null`. In `proguard-rules.pro` add `data.update` serializer keeps mirroring the existing `data.backup` block:

```proguard
-keep,includedescriptorclasses class ru.gigagym.app.data.update.**$$serializer { *; }
-keepclassmembers class ru.gigagym.app.data.update.** {
    *** Companion;
}
-keepclasseswithmembers class ru.gigagym.app.data.update.** {
    kotlinx.serialization.KSerializer serializer(...);
}
```

- [ ] **Step 4: Run focused test, confirm GREEN.**

---

### Task 4: Update manager state machine

**Files:**
- Create: `app/src/main/java/ru/gigagym/app/data/update/UpdateState.kt`
- Create: `app/src/main/java/ru/gigagym/app/data/update/ApkDownloader.kt` (interface only)
- Create: `app/src/main/java/ru/gigagym/app/data/update/ApkVerifier.kt` (interface only)
- Create: `app/src/main/java/ru/gigagym/app/data/update/ApkInstaller.kt` (interface + `InstallLaunch` only)
- Create: `app/src/main/java/ru/gigagym/app/data/update/UpdateManager.kt`
- Test: `app/src/test/java/ru/gigagym/app/data/update/UpdateManagerTest.kt`

**Interfaces:**
- Produces:
  - `sealed interface UpdateState` with `Idle`, `Checking`, `UpToDate(checkedAtMillis: Long)`, `Available(release: ReleaseInfo)`, `Downloading(release: ReleaseInfo, bytes: Long, totalBytes: Long?)`, `ReadyToInstall(release: ReleaseInfo, file: File)`, `Error(message: String, retry: RetryAction)`.
  - `enum class RetryAction { CHECK, DOWNLOAD }`
  - `sealed interface InstallLaunch { data object Started; data object PermissionRequired; data class Failed(val message: String) }` (реализация `ApkInstaller` — Task 6; интерфейс объявить здесь, чтобы менеджер компилировался).
  - `interface ApkDownloader { suspend fun download(release: ReleaseInfo, destination: File, onProgress: (bytes: Long, totalBytes: Long?) -> Unit) }`
  - `interface ApkVerifier { fun verify(file: File, release: ReleaseInfo): ApkVerification }`
  - `sealed interface ApkVerification { data object Valid : ApkVerification; data class Invalid(val message: String) : ApkVerification }`
  - `interface ApkInstaller { fun install(file: File): InstallLaunch; fun openReleasePage(url: String): Boolean }`
  - `interface UpdateController { val state: StateFlow<UpdateState>; fun checkNow(); fun downloadUpdate(); fun cancelDownload(); fun retry(); fun installNow(): InstallLaunch; fun openReleasePage(): Boolean }`
  - `class UpdateManager(scope: CoroutineScope, source: ReleaseSource, store: UpdateStore, downloader: ApkDownloader, verifier: ApkVerifier, installer: ApkInstaller, installedVersionName: String, updateDir: File, now: () -> Long = System::currentTimeMillis, checkIntervalMillis: Long = 86_400_000L) : UpdateController`
  - `suspend fun checkInBackground()` — public method on `UpdateManager` only (not in `UpdateController`); `AppContainer` calls it in Task 7.

- [ ] **Step 1: Write the failing manager tests**

Use `runTest`, `backgroundScope`, fake `ReleaseSource`/`UpdateStore`/`ApkDownloader`/`ApkVerifier`/`ApkInstaller`, and `advanceUntilIdle()`.

Cover at least:

```kotlin
@Test fun `auto check is skipped within 24 hours`() { /* lastCheck = now - 23h; assert source.calls == 0 */ }
@Test fun `auto check runs after 24 hours and caches newer release`() { /* state Available, store.savedRelease != null, lastCheck == now */ }
@Test fun `manual check bypasses throttle`() { /* lastCheck = now; checkNow(); source.calls == 1 */ }
@Test fun `equal or older release becomes UpToDate and clears cache`() { /* installed 1.0, latest v1.0 -> UpToDate */ }
@Test fun `auto failure keeps cached Available and stays silent`() { /* seeded cached v1.1; source throws; state Available */ }
@Test fun `manual failure shows retryable error`() { /* state Error(retry = CHECK) */ }
@Test fun `download reports progress and reaches ReadyToInstall`() { ... }
@Test fun `invalid apk blocks install and deletes the file`() { ... assertEquals(RetryAction.DOWNLOAD, error.retry) }
@Test fun `cancel download returns to Available and removes partial file`() { ... }
@Test fun `repeated checks do not start a second request`() { ... }
@Test fun `install and release-page actions delegate to installer`() { ... }
```

For the download fake, create the destination file, emit `onProgress(50, 100)`, then `onProgress(100, 100)`; assert the final state and that at least one `Downloading` state was collected. For cancel, use a fake that suspends until cancelled (`awaitCancellation()`), call `cancelDownload()`, then assert `Available`.

- [ ] **Step 2: Run focused test, confirm RED.**

- [ ] **Step 3: Implement `UpdateManager`**

- Initial state: cached release newer than installed → `Available`; else `lastCheck > 0` → `UpToDate(lastCheck)`; else `Idle`.
- `checkNow()` → `startOperation { doCheck(manual = true) }`; `checkInBackground()` returns early when `now - store.lastCheckMillis() < checkIntervalMillis`, else `doCheck(manual = false)`.
- Save `lastCheck` before the request. On `null`/not-newer → clear release, `UpToDate`. On newer → save release, `Available`.
- On failure: `UpdateException` keeps its Russian message; `UnknownHostException`/`ConnectException`/`SocketTimeoutException`/other `IOException` maps to «Нет подключения к интернету». Manual → `Error(userMessage, CHECK)`; auto → restore from cache and stay silent.
- `downloadUpdate()` only from `Available`; clean `updateDir`, then download to `File(updateDir, "GigaGym-${release.versionName}.apk")`, verify, and emit `ReadyToInstall` or `Error(..., DOWNLOAD)`; delete the file on failure/cancel.
- One active operation at a time; `retry()` uses the last `Error.retry`.
- `installNow()` returns `installer.install(file)` when `ReadyToInstall`, else `Failed("Сначала скачай обновление")`; `openReleasePage()` uses the current/available release.

- [ ] **Step 4: Run focused test, confirm GREEN.**

---

### Task 5: Real downloader

**Files:**
- Modify: `app/src/main/java/ru/gigagym/app/data/update/ApkDownloader.kt`
- Modify: `app/src/main/java/ru/gigagym/app/data/update/HttpTransport.kt`
- Test: `app/src/test/java/ru/gigagym/app/data/update/ApkDownloaderTest.kt`

**Interfaces:**
- Produces: `class HttpApkDownloader(private val transport: HttpDownloadTransport) : ApkDownloader`
- Makes `UrlConnectionHttpTransport` implement `HttpDownloadTransport` with `suspend fun download(url: String, destination: File, maxBytes: Long = 200L * 1024 * 1024, onProgress: (Long, Long?) -> Unit): Unit`

- [ ] **Step 1: Write failing tests** for URL policy and progress with a fake transport implementation of `download`; plus `UrlConnectionHttpTransport` host validation through a small pure helper `isAllowedGitHubUrl(url: String): Boolean` (allowed: `github.com`, `objects.githubusercontent.com`, `release-assets.githubusercontent.com`, `codeload.github.com`, HTTPS only).
- [ ] **Step 2: Run focused test, confirm RED.**
- [ ] **Step 3: Implement** streaming download to a `.part` file, 8 KiB buffer, progress at most once per 1% or 100 ms, enforce max size, delete the temp file on any failure. Keep only HTTPS and allowed hosts after redirects.
- [ ] **Step 4: Run focused test, confirm GREEN.**

---

### Task 6: APK verification and system installer

**Files:**
- Modify: `app/src/main/java/ru/gigagym/app/data/update/ApkVerifier.kt`
- Modify: `app/src/main/java/ru/gigagym/app/data/update/ApkInstaller.kt`
- Test: `app/src/test/java/ru/gigagym/app/data/update/ApkVerifierTest.kt`

**Interfaces:**
- Produces:
  - `class AndroidApkVerifier(private val context: Context) : ApkVerifier`
  - `class AndroidApkInstaller(private val context: Context) : ApkInstaller`
  - `internal fun sha256Hex(file: File): String`
  - `internal fun isDigestMatch(expected: String?, actual: String): Boolean` — accepts `sha256:<hex>` and bare hex, case-insensitive.

- [ ] **Step 1: Write failing tests** for `sha256Hex` on a temp file with known content and for digest matching (`sha256:ABC` equals `abc`, `null` skips, wrong digest fails). Add a Robolectric test that `AndroidApkInstaller.openReleasePage("https://evil.example/x")` returns `false` and does not start an activity.
- [ ] **Step 2: Run focused test, confirm RED.**
- [ ] **Step 3: Implement verification and installation**

Verifier: read archive `PackageInfo` with `GET_SIGNING_CERTIFICATES` on API 28+ and `GET_SIGNATURES` on 26–27; require package name match, archive `versionCode` greater than installed, digest match when present, and equal certificate SHA-256 sets. Return Russian `Invalid` messages.

Installer: reject non-HTTPS/non-GitHub release pages; if `!packageManager.canRequestPackageInstalls()`, start `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` with `package:` URI and return `PermissionRequired`; otherwise FileProvider URI + `ACTION_VIEW` with MIME `application/vnd.android.package-archive`, `FLAG_GRANT_READ_URI_PERMISSION`, `FLAG_ACTIVITY_NEW_TASK`; catch `ActivityNotFoundException` → `Failed`.

- [ ] **Step 4: Run focused test, confirm GREEN.**

---

### Task 7: Container and manifest wiring

**Files:**
- Modify: `app/src/main/java/ru/gigagym/app/GigaGymApp.kt`
- Modify: `app/src/main/AndroidManifest.xml`

**Interfaces:**
- Consumes: `UpdateManager`, `SharedPreferencesUpdateStore`, `GitHubReleaseSource`, `UrlConnectionHttpTransport`, `HttpApkDownloader`, `AndroidApkVerifier`, `AndroidApkInstaller`.
- Produces: `AppContainer.updates: UpdateManager`.

- [ ] **Step 1: Wire the container**

Add `INTERNET` and `REQUEST_INSTALL_PACKAGES` to the manifest. In `AppContainer`:

```kotlin
val updateStore = SharedPreferencesUpdateStore(context)
val apkInstaller = AndroidApkInstaller(context)
val updates = UpdateManager(
    scope = scope,
    source = GitHubReleaseSource(UrlConnectionHttpTransport()),
    store = updateStore,
    downloader = HttpApkDownloader(UrlConnectionHttpTransport()),
    verifier = AndroidApkVerifier(context),
    installer = apkInstaller,
    installedVersionName = BuildConfig.VERSION_NAME,
    updateDir = File(context.cacheDir, "updates"),
)
```

In `init`, after the seeding launch: `scope.launch { updates.checkInBackground() }`.

- [ ] **Step 2: Compile**

Run: `./gradlew --no-daemon --no-parallel -Pksp.incremental=false :app:compileDebugKotlin --console=plain`

Expected: BUILD SUCCESSFUL.

---

### Task 8: Settings UI and ViewModel

**Files:**
- Modify: `app/src/main/java/ru/gigagym/app/ui/settings/SettingsViewModel.kt`
- Modify: `app/src/main/java/ru/gigagym/app/ui/settings/SettingsScreen.kt`
- Modify: `app/src/main/java/ru/gigagym/app/ui/navigation/GigaGymNav.kt`
- Test: `app/src/test/java/ru/gigagym/app/ui/settings/SettingsViewModelTest.kt`

**Interfaces:**
- Consumes: `UpdateController`, `UpdateState`, `RetryAction`, `InstallLaunch`.
- Produces:
  - `SettingsViewModel(..., updates: UpdateController)`
  - `val update: StateFlow<UpdateState> = updates.state`
  - `fun checkUpdates()`, `fun downloadUpdate()`, `fun cancelUpdateDownload()`, `fun retryUpdate()`, `fun installUpdate()`, `fun openReleasePage()`.

- [ ] **Step 1: Write failing ViewModel tests**

`SettingsViewModelTest` is Robolectric (`@RunWith(RobolectricTestRunner::class)`, `@Config(sdk = [28])`) because the VM depends on Android-backed `AppSettings`/`ReminderScheduler`. Build the real heavy dependencies with an in-memory Room database and `ApplicationProvider.getApplicationContext<Context>()`, set `Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))` and reset in `finally`. Use a `FakeUpdateController` with `MutableStateFlow<UpdateState>` and recorded calls.

```kotlin
@Test fun `exposes update state and forwards actions`() { /* check/download/cancel/retry flags */ }
@Test fun `permission required and failed installs become messages`() { /* collect messages, assert copy */ }
@Test fun `release page action is forwarded`() { ... }
```

- [ ] **Step 2: Run focused test, confirm RED.**
- [ ] **Step 3: Implement ViewModel and navigation**

Add `updates = container.updates` in `GigaGymNav`. In the VM, `installUpdate()` maps `PermissionRequired` to the message «Разреши установку из этого источника и нажми ещё раз», `Failed.message` to itself, and `Started` to no message.

- [ ] **Step 4: Update the “О приложении” card**

Replace the hardcoded title with `"GigaGym ${BuildConfig.VERSION_NAME}"`. Render by state:

- `Idle` → «Проверка обновлений ещё не выполнялась», `QuietButton("Проверить обновления")`.
- `Checking` → «Проверяем обновления…» + small `CircularProgressIndicator`.
- `UpToDate` → «Установлена последняя версия».
- `Available` → «Доступна версия X» + `QuietButton("Скачать обновление")` + `TextAction("Открыть релиз")`.
- `Downloading` → `LinearProgressIndicator` (indeterminate if `totalBytes == null`), percentage text, `QuietButton("Отмена")`.
- `ReadyToInstall` → «Версия X скачана» + `BigButton("Установить")`.
- `Error` → message + `QuietButton("Повторить")`.

Add one short line: «Приложение обращается к GitHub только для проверки обновлений и скачивания APK.»

- [ ] **Step 5: Run focused test and compile**

Run: `./gradlew --no-daemon --no-parallel -Pksp.incremental=false testDebugUnitTest --tests 'ru.gigagym.app.ui.settings.SettingsViewModelTest' :app:compileDebugKotlin --console=plain`

Expected: BUILD SUCCESSFUL.

---

### Task 9: Documentation

**Files:**
- Create: `Agents/RELEASING.md`
- Modify: `README.md`, `Agents/ARCHITECTURE.md`, `CHANGELOG.md`

- [ ] **Step 1: Update privacy and feature copy**

README: replace absolute “без интернета” with “данные не уходят в сеть; единственный сетевой запрос — проверка обновлений на GitHub и скачивание APK по нажатию”. Add the update feature to «Прочее».

- [ ] **Step 2: Document architecture**

`Agents/ARCHITECTURE.md`: package `data/update`, `UpdateManager` state machine, 24h throttle, separate `gigagym_update` prefs, APK checks, installer permission, `AppContainer` wiring, new permissions.

- [ ] **Step 3: Write release instructions**

`Agents/RELEASING.md`: bump `versionName`/`versionCode`; tag `vX.Y.Z`; build release; same signing key requirement; sign/verify; upload `GigaGym-X.Y.Z.apk` to a non-draft/non-prerelease GitHub release; verify `digest`; note that `/releases/latest` drives the in-app check.

- [ ] **Step 4: Changelog**

Add «Автообновление из GitHub Releases» and the verification command/totals under `[Unreleased]`.

---

### Task 10: Full verification and test release

**Files:**
- Modify: `app/build.gradle.kts` (`versionCode = 2`, `versionName = "1.1.0"`)

- [ ] **Step 1: Bump the version**

Set `versionCode = 2`, `versionName = "1.1.0"`.

- [ ] **Step 2: Run the full acceptance command**

Run: `./gradlew --no-daemon --no-parallel -Pksp.incremental=false testDebugUnitTest assembleDebug lintDebug :app:assembleRelease --console=plain`

Expected: BUILD SUCCESSFUL; all tests pass; lint 0 errors; debug/release APKs produced.

- [ ] **Step 3: Verify the release artifact**

Run `apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk` and `sha256sum` on it. Confirm package `ru.gigagym.app`, versionName `1.1.0`, versionCode `2`.

- [ ] **Step 4: Commit and publish the test release**

The user explicitly asked for a test release. Implementation commits already exist; publish them and the APK:

```bash
git add -A
git commit -m "chore: release 1.1.0" || true
git tag v1.1.0
git push origin main
git push origin v1.1.0

cp app/build/outputs/apk/release/app-release.apk GigaGym-1.1.0.apk
gh release create v1.1.0 GigaGym-1.1.0.apk \
  --repo Nezerkill/GigaGym \
  --title "GigaGym 1.1.0" \
  --notes "Тестовый релиз с проверкой обновлений из GitHub."
```

If the tag/commit push is rejected or `gh` is not authenticated, stop and report the exact command and error instead of forcing anything.

- [ ] **Step 5: Confirm the release**

Run `gh release view v1.1.0 --repo Nezerkill/GigaGym` and confirm the APK asset is present and the release is not draft/prerelease. Record the result and the remaining device-only checks in the final report.

---

## Self-review

- Spec coverage: hybrid check (Task 4), real version (Task 8), GitHub API (Task 2), cache across restarts (Tasks 3–4), download/progress/cancel (Tasks 4–5), package/signature/digest checks (Task 6), installer permission (Task 6), manifest permissions (Task 7), privacy/docs (Task 9), release process (Tasks 9–10).
- All types shared across tasks are defined once in the Interfaces blocks; Task 8 consumes the Task 4 `UpdateController`/`UpdateState` names.
- The five Review Focus risks each have tests: broken JSON/no APK (Task 2), wrong APK (Task 6), offline auto (Task 4), process death/cache restore (Tasks 3–4), repeated actions/cancel (Task 4).
