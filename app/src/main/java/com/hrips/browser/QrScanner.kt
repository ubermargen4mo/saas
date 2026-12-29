@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.hrips.browser

import androidx.core.net.toUri
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.Binarizer
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun QrScannerScreen(
    onOpen: (String) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var granted by remember { mutableStateOf(hasCameraPermission(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) permission.launch(Manifest.permission.CAMERA) }

    var result by remember { mutableStateOf<String?>(null) }
    var torch by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        if (granted && !failed) {
            CameraLayer(
                scanning = result == null,
                torch = torch,
                onFlash = { hasFlash = it },
                onFailed = { failed = true },
                onCode = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    result = it
                },
            )
            if (result == null) {
                ScannerFrame(Modifier.align(Alignment.Center))
            }
        } else {
            Column(
                Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    if (failed) "Не удалось запустить камеру" else "Для сканирования нужен доступ к камере",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                if (!failed) {
                    Button(onClick = { permission.launch(Manifest.permission.CAMERA) }) { Text("Разрешить") }
                    LensButton(onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }) { Text("Настройки приложения") }
                }
            }
        }

        ScannerTopBar(
            torch = torch.takeIf { hasFlash && result == null },
            onTorch = { torch = it },
            onClose = onClose,
            modifier = Modifier.align(Alignment.TopCenter),
        )

        result?.let { text ->
            ResultPanel(
                text = text,
                onOpen = onOpen,
                onAgain = { result = null },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

/** Рамка прицела с подсказкой под ней. */
@Composable
internal fun ScannerFrame(modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(250.dp).border(3.dp, Color.White.copy(alpha = 0.9f), HripsShapes.L))
        Spacer(Modifier.height(16.dp))
        Surface(shape = CircleShape, color = lensFill(cs), contentColor = cs.onSurface, border = lensEdge(cs)) {
            Text(
                "Наведите камеру на QR-код",
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** [torch] = null, когда фонарика нет или он сейчас не нужен. */
@Composable
internal fun ScannerTopBar(torch: Boolean?, onTorch: (Boolean) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LensButton(onClick = onClose, round = true) { Icon(HripsIcons.Close, "Закрыть", Modifier.size(24.dp)) }
        if (torch != null) {
            LensButton(onClick = { onTorch(!torch) }, active = torch) { Text(if (torch) "Фонарик выкл." else "Фонарик") }
        }
    }
}

/** Подложка поверх камеры: светлая в светлой теме, тёмная в тёмной. Картинка просвечивает, надпись читается на любом фоне. */
internal fun lensFill(cs: ColorScheme): Color =
    if (cs.surface.luminance() > 0.18f) cs.surface.copy(alpha = 0.74f) else cs.surfaceContainerHigh.copy(alpha = 0.72f)

/** Тонкая кромка, чтобы тёмная кнопка не терялась на тёмном кадре. */
private fun lensEdge(cs: ColorScheme) =
    BorderStroke(0.8.dp, Color.White.copy(alpha = if (cs.surface.luminance() > 0.18f) 0.55f else 0.22f))

/** Кнопка поверх камеры. [active]: включённый фонарик, цвет темы на той же полупрозрачной подложке. */
@Composable
private fun LensButton(
    onClick: () -> Unit,
    round: Boolean = false,
    active: Boolean = false,
    content: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (active) cs.primary.copy(alpha = 0.86f) else lensFill(cs),
        contentColor = if (active) cs.onPrimary else cs.onSurface,
        border = lensEdge(cs),
        modifier = (if (round) Modifier.size(48.dp) else Modifier.height(48.dp)).semantics { role = Role.Button },
    ) {
        Box(Modifier.padding(horizontal = if (round) 0.dp else 20.dp), contentAlignment = Alignment.Center) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge, content)
        }
    }
}

@Composable
private fun ResultPanel(text: String, onOpen: (String) -> Unit, onAgain: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val url = remember(text) { qrAsUrl(text) }
    val host = remember(url) { url?.let { runCatching { it.toUri().host }.getOrNull() } }

    Surface(
        modifier = modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp),
        shape = HripsShapes.L,
        color = cs.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (url != null) "Ссылка из QR-кода" else "Текст из QR-кода",
                style = MaterialTheme.typography.labelLarge,
                color = cs.onSurfaceVariant,
            )
            if (host != null) {
                Text(host, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Text(
                url ?: text,
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = { onOpen(url ?: searchUrl(text)) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (url != null) "Открыть" else "Искать") }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = {
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText("qr", text))
                        Notices.show("Текст из QR-кода скопирован")
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Копировать") }
                HripsTextButton(onClick = onAgain, modifier = Modifier.weight(1f)) { Text("Ещё раз") }
            }
        }
    }
}

@Composable
private fun CameraLayer(
    scanning: Boolean,
    torch: Boolean,
    onFlash: (Boolean) -> Unit,
    onFailed: () -> Unit,
    onCode: (String) -> Unit,
) {
    val context = LocalContext.current
    val owner = remember(context) { context.findLifecycleOwner() }
    val scanFlag = remember { AtomicBoolean(true) }
    SideEffect { scanFlag.set(scanning) }
    val latestOnCode by rememberUpdatedState(onCode)
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            keepScreenOn = true
        }
    }
    var camera by remember { mutableStateOf<Camera?>(null) }

    DisposableEffect(owner) {
        if (owner == null) {
            onFailed()
            return@DisposableEffect onDispose { }
        }
        val executor = Executors.newSingleThreadExecutor()
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        future.addListener({
            try {
                val p = future.get()
                provider = p
                val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                            )
                            .build(),
                    )
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(executor, QrAnalyzer { text ->
                    if (scanFlag.compareAndSet(true, false)) previewView.post { latestOnCode(text) }
                }.also { it.enabled = { scanFlag.get() } })
                p.unbindAll()
                val cam = p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                camera = cam
                onFlash(cam.cameraInfo.hasFlashUnit())
            } catch (e: Exception) {
                onFailed()
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            provider?.unbindAll()
            camera = null
            executor.shutdown()
        }
    }

    LaunchedEffect(camera, torch) { camera?.cameraControl?.enableTorch(torch) }

    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
}

private class QrAnalyzer(private val onFound: (String) -> Unit) : ImageAnalysis.Analyzer {
    var enabled: () -> Boolean = { true }
    private val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
            ),
        )
    }
    private var last = 0L

    override fun analyze(image: ImageProxy) {
        try {
            val now = SystemClock.elapsedRealtime()
            if (!enabled() || now - last < 80) return
            last = now
            val plane = image.planes[0]
            val buffer = plane.buffer
            val data = ByteArray(buffer.remaining())
            buffer.get(data)
            val source = PlanarYUVLuminanceSource(data, plane.rowStride, image.height, 0, 0, image.width, image.height, false)
            val text = decode(HybridBinarizer(source)) ?: decode(HybridBinarizer(source.invert()))
            if (text != null) onFound(text)
        } catch (e: Exception) {
        } finally {
            image.close()
        }
    }

    private fun decode(binarizer: Binarizer): String? = try {
        reader.decodeWithState(BinaryBitmap(binarizer)).text
    } catch (e: ReaderException) {
        null
    } finally {
        reader.reset()
    }
}

private val bareUrl = Regex("^[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+(:\\d+)?([/?#]\\S*)?$")

fun qrAsUrl(text: String): String? {
    val t = text.trim()
    if (t.isEmpty() || t.any { it.isWhitespace() }) return null
    return when {
        t.startsWith("http://", ignoreCase = true) || t.startsWith("https://", ignoreCase = true) ->
            t.takeIf { runCatching { it.toUri().host }.getOrNull().orEmpty().isNotEmpty() }
        bareUrl.matches(t) -> "https://$t"
        else -> null
    }
}

private fun searchUrl(text: String) = SearchEngines.current.template + Uri.encode(text.trim())

private fun hasCameraPermission(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

private tailrec fun Context.findLifecycleOwner(): LifecycleOwner? = when (this) {
    is LifecycleOwner -> this
    is ContextWrapper -> baseContext.findLifecycleOwner()
    else -> null
}
