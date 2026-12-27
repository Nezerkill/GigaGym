package ru.gigagym.app.ui.library

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ru.gigagym.app.domain.Technique3dCatalog
import ru.gigagym.app.domain.Technique3dSpec
import ru.gigagym.app.domain.TechniqueMistake
import java.io.ByteArrayInputStream
import java.util.Locale

private const val ASSET_PREFIX = "file:///android_asset/technique3d/"
private const val VIEWER_URL = "${ASSET_PREFIX}viewer.html"

private enum class CameraPreset(val jsName: String, val label: String) {
    QUARTER("quarter", "3/4"),
    SIDE("side", "Сбоку"),
    FRONT("front", "Спереди"),
    BACK("back", "Сзади"),
}

private val SPEED_OPTIONS = listOf(0.5f, 1.0f, 1.5f)

/**
 * WebView с запретом перехвата касаний родителем (LazyColumn), чтобы вращение
 * 3D-манекена пальцем и щипковый зум работали плавно в любом направлении.
 */
private class OrbitWebView(context: Context) : WebView(context) {
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (w > 0 && h > 0 && (w != ow || h != oh)) {
            post {
                evaluateJavascript("window.Giga3D && window.Giga3D.resize && window.Giga3D.resize();", null)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN ->
                parent?.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                parent?.requestDisallowInterceptTouchEvent(false)
        }
        return super.onTouchEvent(event)
    }
}

private class TechniqueBridge(
    private val onReadyCallback: () -> Unit,
    private val onPhaseCallback: (Int, String, String, Float) -> Unit,
    private val onErrorCallback: (String) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onReady() {
        mainHandler.post(onReadyCallback)
    }

    @JavascriptInterface
    fun onPhaseChanged(index: Int, title: String, cue: String, progress: Double) {
        mainHandler.post {
            onPhaseCallback(index, title, cue, progress.toFloat().coerceIn(0f, 1f))
        }
    }

    @JavascriptInterface
    fun onError(message: String) {
        mainHandler.post { onErrorCallback(message) }
    }
}

private fun Color.toHex(): String = String.format(Locale.US, "#%06X", toArgb() and 0xFFFFFF)

private fun buildThemeJson(
    isDark: Boolean,
    bg: Color,
    floor: Color,
    grid: Color,
    primary: Color,
    secondary: Color,
): String {
    // Сбалансированный скульптурный серый — рельеф мышц и подсветка читаются контрастно.
    val bodyHex = if (isDark) "#889194" else "#737D7B"
    val jointHex = if (isDark) "#7C8588" else "#66706E"
    return "{" +
        "\"isDark\":$isDark," +
        "\"bg\":\"${bg.toHex()}\"," +
        "\"floor\":\"${floor.toHex()}\"," +
        "\"grid\":\"${grid.toHex()}\"," +
        "\"body\":\"$bodyHex\"," +
        "\"joint\":\"$jointHex\"," +
        "\"accentPrimary\":\"${primary.toHex()}\"," +
        "\"accentSecondary\":\"${secondary.toHex()}\"" +
        "}"
}

/**
 * Интерактивный офлайн 3D-плеер техники упражнения:
 * вращение 360°, зум щипком, кнопки || / 1× / М поверх сцены, рабочие мышцы,
 * переключение «Правильная техника» ↔ «Частые ошибки» с живой 3D-демонстрацией.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Technique3dPlayer(
    spec: Technique3dSpec,
    exerciseName: String,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onFallbackToPhotos: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val isDark = colorScheme.surface.luminance() < 0.5f
    val stageBg = if (isDark) Color(0xFF141516) else colorScheme.surfaceContainerHigh
    val stageFloor = if (isDark) Color(0xFF111213) else colorScheme.surfaceContainerHighest
    val stageGrid = if (isDark) Color(0xFF262B2A) else colorScheme.outlineVariant
    val musclePrimaryColor = Color(0xFFD94B2B)
    val muscleSecondaryColor = Color(0xFFCF8438)
    val themeJson = remember(isDark, stageBg, stageFloor, stageGrid) {
        buildThemeJson(
            isDark = isDark,
            bg = stageBg,
            floor = stageFloor,
            grid = stageGrid,
            primary = musclePrimaryColor,
            secondary = muscleSecondaryColor,
        )
    }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var ready by remember(spec.slug) { mutableStateOf(false) }
    var errorMessage by remember(spec.slug) { mutableStateOf<String?>(null) }
    var playing by remember(spec.slug) { mutableStateOf(true) }
    var speed by remember(spec.slug) { mutableFloatStateOf(1.0f) }
    var showMuscles by remember(spec.slug) { mutableStateOf(true) }
    var cameraPreset by remember(spec.slug) { mutableStateOf(CameraPreset.QUARTER) }
    var selectedVariantId by remember(spec.slug) { mutableStateOf(spec.variants.firstOrNull()?.id) }
    var selectedMistakeId by remember(spec.slug) { mutableStateOf<String?>(null) }
    var progress by remember(spec.slug) { mutableFloatStateOf(0f) }
    var scrubbing by remember { mutableStateOf(false) }
    var phaseTitle by remember(spec.slug) { mutableStateOf("") }
    var phaseCue by remember(spec.slug) { mutableStateOf("") }

    fun evalJs(script: String) {
        webViewRef?.evaluateJavascript(script, null)
    }

    fun selectMistake(id: String?) {
        selectedMistakeId = id
        val jsArg = if (id == null) "null" else "'$id'"
        evalJs("window.Giga3D && window.Giga3D.setMistake($jsArg);")
    }

    LaunchedEffect(ready, spec.slug, themeJson) {
        if (ready) {
            evalJs("window.Giga3D && window.Giga3D.setTheme($themeJson);")
            val variantArg = selectedVariantId?.let { "'$it'" } ?: "null"
            evalJs("window.Giga3D && window.Giga3D.loadExercise('${spec.slug}', $variantArg);")
            evalJs("window.Giga3D && window.Giga3D.setShowMuscles($showMuscles);")
            evalJs("window.Giga3D && window.Giga3D.setSpeed($speed);")
            evalJs("window.Giga3D && window.Giga3D.setPlaying($playing);")
            val jsArg = selectedMistakeId?.let { "'$it'" } ?: "null"
            evalJs("window.Giga3D && window.Giga3D.setMistake($jsArg);")
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.let { wv ->
                wv.removeJavascriptInterface("AndroidBridge")
                wv.loadUrl("about:blank")
                wv.stopLoading()
                wv.destroy()
            }
            webViewRef = null
        }
    }

    val isMistakeMode = selectedMistakeId != null
    val stageBorder = if (isMistakeMode) {
        BorderStroke(1.5.dp, colorScheme.error.copy(alpha = 0.85f))
    } else {
        BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.45f))
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // -------------------------------------------------------- 3D-сцена + правый стек кнопок
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (isFullscreen) Modifier.height(340.dp) else Modifier.height(280.dp))
                .clip(RoundedCornerShape(16.dp))
                .border(stageBorder, RoundedCornerShape(16.dp))
                .background(stageBg),
        ) {
            if (errorMessage != null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "3D-просмотр недоступен на этом устройстве",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Можно посмотреть встроенные фото и пошаговую технику.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                    if (onFallbackToPhotos != null) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = onFallbackToPhotos) {
                            Text("Открыть фото")
                        }
                    }
                }
            } else {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        OrbitWebView(ctx).apply {
                            // Явные MATCH_PARENT обязательны внутри Compose AndroidView, иначе WebView
                            // с html/body height:100% схлопывается в 0px по высоте (WRAP_CONTENT).
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            // Непрозрачный фон и дефолтный LAYER_TYPE_NONE: принудительный LAYER_TYPE_HARDWARE
                            // + TRANSPARENT ломает композитинг WebGL-поверхности Chromium внутри Compose.
                            setBackgroundColor(stageBg.toArgb())
                            isVerticalScrollBarEnabled = false
                            isHorizontalScrollBarEnabled = false
                            overScrollMode = View.OVER_SCROLL_NEVER
                            @SuppressLint("SetJavaScriptEnabled")
                            settings.javaScriptEnabled = true
                            settings.allowFileAccess = true
                            settings.allowContentAccess = false
                            settings.domStorageEnabled = true
                            settings.useWideViewPort = false
                            settings.loadWithOverviewMode = false
                            settings.cacheMode = WebSettings.LOAD_NO_CACHE
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            settings.mediaPlaybackRequiresUserGesture = false

                            webChromeClient = object : WebChromeClient() {
                                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean = true
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): Boolean {
                                    val url = request?.url?.toString().orEmpty()
                                    return !url.startsWith(ASSET_PREFIX)
                                }

                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): WebResourceResponse? {
                                    val url = request?.url?.toString().orEmpty()
                                    if (!url.startsWith(ASSET_PREFIX)) {
                                        return WebResourceResponse(
                                            "text/plain",
                                            "utf-8",
                                            ByteArrayInputStream(ByteArray(0)),
                                        )
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }
                            }

                            addJavascriptInterface(
                                TechniqueBridge(
                                    onReadyCallback = { ready = true },
                                    onPhaseCallback = { _, title, cue, prog ->
                                        phaseTitle = title
                                        phaseCue = cue
                                        if (!scrubbing) progress = prog
                                    },
                                    onErrorCallback = { msg -> errorMessage = msg },
                                ),
                                "AndroidBridge",
                            )
                            webViewRef = this
                            onResume()
                            loadUrl(VIEWER_URL)
                        }
                    },
                    update = { wv ->
                        wv.setBackgroundColor(stageBg.toArgb())
                    },
                )

                if (!ready) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(stageBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                    }
                }

                // Статус сверху слева: «360°» или красный бейдж ошибки
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isMistakeMode) {
                        colorScheme.error.copy(alpha = 0.88f)
                    } else {
                        Color(0xB8222625)
                    },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp),
                ) {
                    Text(
                        text = if (isMistakeMode) "Частая ошибка" else "360°",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = if (isMistakeMode) colorScheme.onError else Color(0xFFDDE4E0),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }

                // Вертикальный столбик круглых кнопок справа (как на референсе: ||, 1×, М, весь экран)
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    StageRoundButton(
                        active = !playing,
                        onClick = {
                            playing = !playing
                            evalJs("window.Giga3D && window.Giga3D.setPlaying($playing);")
                        },
                    ) {
                        if (playing) {
                            PauseGlyph(color = Color(0xFFE6ECE9), modifier = Modifier.size(15.dp))
                        } else {
                            Icon(
                                Icons.Filled.PlayArrow,
                                contentDescription = "Воспроизвести",
                                tint = colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    StageRoundButton(
                        active = speed != 1.0f,
                        onClick = {
                            val nextIdx = (SPEED_OPTIONS.indexOf(speed) + 1) % SPEED_OPTIONS.size
                            speed = SPEED_OPTIONS[nextIdx]
                            evalJs("window.Giga3D && window.Giga3D.setSpeed($speed);")
                        },
                    ) {
                        Text(
                            text = if (speed == 1.0f) "1×" else "${speed}×".replace('.', ','),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (speed != 1.0f) colorScheme.primary else Color(0xFFE6ECE9),
                        )
                    }

                    StageRoundButton(
                        active = showMuscles,
                        onClick = {
                            showMuscles = !showMuscles
                            evalJs("window.Giga3D && window.Giga3D.setShowMuscles($showMuscles);")
                        },
                    ) {
                        Text(
                            text = "М",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (showMuscles) musclePrimaryColor else Color(0xFF9DA7A2),
                        )
                    }

                    StageRoundButton(
                        active = false,
                        onClick = onToggleFullscreen,
                    ) {
                        if (isFullscreen) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Закрыть полный экран",
                                tint = Color(0xFFE6ECE9),
                                modifier = Modifier.size(16.dp),
                            )
                        } else {
                            ExpandGlyph(color = Color(0xFFE6ECE9), modifier = Modifier.size(14.dp))
                        }
                    }
                }

                // Подсказка текущей фазы внизу сцены
                if (phaseTitle.isNotBlank() && !isMistakeMode) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xBA1A1E1D),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp),
                    ) {
                        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Text(
                                text = phaseTitle,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFF0F5F2),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (phaseCue.isNotBlank()) {
                                Text(
                                    text = phaseCue,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFB7C2BC),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (errorMessage == null) {
            // Ползунок ручной перемотки + ракурсы
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Slider(
                    value = progress,
                    onValueChange = { v ->
                        scrubbing = true
                        if (playing) {
                            playing = false
                            evalJs("window.Giga3D && window.Giga3D.setPlaying(false);")
                        }
                        progress = v
                        evalJs("window.Giga3D && window.Giga3D.setProgress($v);")
                    },
                    onValueChangeFinished = { scrubbing = false },
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CameraPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = cameraPreset == preset,
                        onClick = {
                            cameraPreset = preset
                            evalJs("window.Giga3D && window.Giga3D.setCameraPreset('${preset.jsName}');")
                        },
                        label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }

            if (spec.variants.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    spec.variants.forEach { variant ->
                        FilterChip(
                            selected = selectedVariantId == variant.id,
                            onClick = {
                                selectedVariantId = variant.id
                                evalJs("window.Giga3D && window.Giga3D.setVariant('${variant.id}');")
                            },
                            label = { Text(variant.label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
            }

            // -------------------------------------------------------- РАБОЧИЕ МЫШЦЫ
            if (spec.primaryMuscles.isNotEmpty() || spec.secondaryMuscles.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "РАБОЧИЕ МЫШЦЫ",
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp),
                    color = colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    spec.primaryMuscles.forEach { key ->
                        MusclePill(
                            label = Technique3dCatalog.muscleLabel(key),
                            dotColor = musclePrimaryColor,
                            primary = true,
                        )
                    }
                    spec.secondaryMuscles.forEach { key ->
                        MusclePill(
                            label = Technique3dCatalog.muscleLabel(key),
                            dotColor = muscleSecondaryColor,
                            primary = false,
                        )
                    }
                }
            }

            // -------------------------------------------------------- ПРАВИЛЬНАЯ ТЕХНИКА / ЧАСТЫЕ ОШИБКИ
            if (spec.mistakes.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                val correctSelected = selectedMistakeId == null
                Surface(
                    onClick = { selectMistake(null) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (correctSelected) {
                        colorScheme.primaryContainer.copy(alpha = 0.36f)
                    } else {
                        colorScheme.surfaceContainerHigh
                    },
                    border = BorderStroke(
                        width = if (correctSelected) 1.2.dp else 1.dp,
                        color = if (correctSelected) {
                            colorScheme.primary
                        } else {
                            colorScheme.outlineVariant.copy(alpha = 0.6f)
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .border(1.5.dp, colorScheme.primary, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Правильная техника",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (correctSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = colorScheme.onSurface,
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = "ЧАСТЫЕ ОШИБКИ",
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp),
                    color = colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    spec.mistakes.forEach { mistake ->
                        MistakeRow(
                            mistake = mistake,
                            selected = selectedMistakeId == mistake.id,
                            onClick = {
                                selectMistake(if (selectedMistakeId == mistake.id) null else mistake.id)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StageRoundButton(
    active: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color(0xCC242827),
        border = BorderStroke(
            width = 1.dp,
            color = if (active) colorScheme.primary.copy(alpha = 0.85f) else Color(0x44FFFFFF),
        ),
        modifier = Modifier.size(36.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}

@Composable
private fun MusclePill(label: String, dotColor: Color, primary: Boolean) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(if (primary) 8.dp else 7.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (primary) colorScheme.onSurface else colorScheme.onSurfaceVariant,
                fontWeight = if (primary) FontWeight.Medium else FontWeight.Normal,
            )
        }
    }
}

@Composable
private fun MistakeRow(
    mistake: TechniqueMistake,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            colorScheme.errorContainer.copy(alpha = 0.34f)
        } else {
            colorScheme.surfaceContainerHigh
        },
        border = BorderStroke(
            width = if (selected) 1.2.dp else 1.dp,
            color = if (selected) {
                colorScheme.error
            } else {
                colorScheme.outlineVariant.copy(alpha = 0.55f)
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .border(1.5.dp, colorScheme.error.copy(alpha = 0.9f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = null,
                        tint = colorScheme.error,
                        modifier = Modifier.size(13.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = mistake.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = colorScheme.onSurface,
                )
            }
            AnimatedVisibility(visible = selected && mistake.cue.isNotBlank()) {
                Text(
                    text = "Как правильно: ${mistake.cue}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 32.dp, top = 6.dp),
                )
            }
        }
    }
}

@Composable
fun Technique3dFullscreenDialog(
    spec: Technique3dSpec,
    exerciseName: String,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = exerciseName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Закрыть")
                    }
                }
                Spacer(Modifier.height(4.dp))
                Technique3dPlayer(
                    spec = spec,
                    exerciseName = exerciseName,
                    isFullscreen = true,
                    onToggleFullscreen = onDismiss,
                )
            }
        }
    }
}

@Composable
private fun PauseGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val barW = size.width * 0.24f
        val barH = size.height * 0.78f
        val top = (size.height - barH) / 2f
        val left1 = size.width * 0.20f
        val left2 = size.width * 0.56f
        drawLine(
            color = color,
            start = Offset(left1 + barW / 2f, top),
            end = Offset(left1 + barW / 2f, top + barH),
            strokeWidth = barW,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = Offset(left2 + barW / 2f, top),
            end = Offset(left2 + barW / 2f, top + barH),
            strokeWidth = barW,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun ExpandGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val s = size.minDimension
        val sw = s * 0.14f
        val arm = s * 0.34f
        drawLine(color, Offset(s - arm, sw), Offset(s - sw, sw), sw, StrokeCap.Round)
        drawLine(color, Offset(s - sw, sw), Offset(s - sw, arm), sw, StrokeCap.Round)
        drawLine(color, Offset(sw, s - arm), Offset(sw, s - sw), sw, StrokeCap.Round)
        drawLine(color, Offset(sw, s - sw), Offset(arm, s - sw), sw, StrokeCap.Round)
    }
}
