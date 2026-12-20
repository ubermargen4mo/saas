@file:Suppress("DEPRECATION")

package com.hrips.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import java.io.File
import org.mozilla.geckoview.GeckoSession.ContentDelegate.ContextElement

class ContextInfo(
    val linkUri: String?,
    val srcUri: String?,
    val type: Int,
    val title: String?,
    val altText: String?,
    val baseUri: String?,
    val tabId: String? = null,
    val document: String? = null,
)

/** A few big tiles for what is done most, a short list for the rest. */
private class ActSet(val quick: List<MenuEntry>, val more: List<MenuEntry>)

private const val UA = "Mozilla/5.0 (Linux; Android 14) hrips"

private fun isHttp(u: String) = u.startsWith("http://", ignoreCase = true) || u.startsWith("https://", ignoreCase = true)

/**
 * A hold on a link laid over a picture (image search, galleries) reaches Gecko as a link only. The page script
 * finds the picture under the finger; when it does, the menu opens as for a linked image.
 */
@Composable
fun ContextMenuSheet(info: ContextInfo, browser: Browser, onDismiss: () -> Unit) {
    val link = info.linkUri?.takeIf { it.isNotBlank() }
    val lookup = link != null && info.srcUri.isNullOrBlank() && info.type == ContextElement.TYPE_NONE && !browser.current.isPrivate
    val resolved by produceState<ContextInfo?>(if (lookup) null else info, info) {
        if (!lookup) return@produceState
        val tab = browser.current
        val hint = tab.sessionIfCreated?.let { PictureHints.underLink(it, tab.id, tab.url, link!!) }
        value = if (hint != null && hint.current.isNotBlank()) {
            ContextInfo(link, hint.current, ContextElement.TYPE_IMAGE, info.title, info.altText, info.baseUri, info.tabId, info.document)
        } else info
    }
    resolved?.let { ContextMenuContent(it, browser, onDismiss) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ContextMenuContent(info: ContextInfo, browser: Browser, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val link = info.linkUri?.takeIf { it.isNotBlank() }
    val media = info.srcUri?.takeIf { it.isNotBlank() && info.type != ContextElement.TYPE_NONE }
    if (link == null && media == null) return
    val isImage = info.type == ContextElement.TYPE_IMAGE
    val mediaHttp = media != null && isHttp(media)
    val priv = browser.current.isPrivate
    val (noun, nounOf) = when (info.type) {
        ContextElement.TYPE_IMAGE -> "изображение" to "изображения"
        ContextElement.TYPE_VIDEO -> "видео" to "видео"
        else -> "аудио" to "аудио"
    }

    fun copy(text: String, done: String = "Скопировано") {
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", text))
        Notices.show(done)
    }
    fun share(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        runCatching { ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    val window = LocalWindowInfo.current.containerSize
    val edge = maxOf(window.width, window.height)
    val preview by produceState<PicturePreview>(
        initialValue = if (isImage && !priv) PicturePreview.Loading else PicturePreview.Absent,
        key1 = info,
        key2 = edge,
    ) {
        if (isImage && media != null) PictureLoader.load(browser, info, edge) { value = it }
    }
    val ready = preview as? PicturePreview.Ready
    // Save, copy and share use the best version found; the address commands keep the held URL.
    val best = ready?.url?.takeIf { isHttp(it) } ?: media

    val linkSet = link?.let { l ->
        val js = l.startsWith("javascript:", ignoreCase = true)
        ActSet(
            quick = buildList {
                if (!js) add(MenuEntry(HripsIcons.Add, "Открыть") { browser.newTab(l, incognito = priv) })
                if (!js && !priv) add(MenuEntry(HripsIcons.Mask, "Приватно") { browser.newTab(l, incognito = true) })
                add(MenuEntry(HripsIcons.Link, "Копировать") { copy(l, "Адрес ссылки скопирован") })
                add(MenuEntry(HripsIcons.Share, "Поделиться") { share(l) })
            },
            more = buildList {
                if (isHttp(l)) add(MenuEntry(HripsIcons.Download, "Скачать по ссылке") { browser.saveUrl(l, info.baseUri, priv) })
            },
        )
    }
    val mediaSet = media?.let { m ->
        when {
            isImage && mediaHttp -> {
                val engine = ImageSearch.effectiveEngine(SearchEngines.current)
                val lens = if (engine.host == "www.google.com") "Lens" else "Найти"
                ActSet(
                    quick = listOf(
                        MenuEntry(HripsIcons.DownloadArrow, "Сохранить") { browser.saveUrl(best ?: m, info.baseUri, priv) },
                        MenuEntry(HripsIcons.Copy, "Копировать") { copyImage(ctx.applicationContext, browser, best ?: m, info.baseUri) },
                        MenuEntry(HripsIcons.Share, "Поделиться") { shareImage(ctx.applicationContext, browser, best ?: m, info.baseUri) },
                        MenuEntry(HripsIcons.Search, lens) { browser.newTab(ImageSearch.byUrl(SearchEngines.current, best ?: m), incognito = priv) },
                    ),
                    more = listOf(
                        MenuEntry(HripsIcons.Open, "Открыть в новой вкладке") { browser.newTab(best ?: m, incognito = priv) },
                        MenuEntry(HripsIcons.Link, "Копировать адрес изображения") { copy(best ?: m, "Адрес скопирован") },
                    ),
                )
            }
            mediaHttp -> ActSet(
                quick = listOf(
                    MenuEntry(HripsIcons.Add, "Открыть") { browser.newTab(m, incognito = priv) },
                    MenuEntry(HripsIcons.DownloadArrow, "Сохранить") { browser.saveUrl(m, info.baseUri, priv) },
                    MenuEntry(HripsIcons.Link, "Адрес") { copy(m, "Адрес скопирован") },
                    MenuEntry(HripsIcons.Share, "Поделиться") { share(m) },
                ),
                more = emptyList(),
            )
            else -> ActSet(
                quick = listOf(
                    MenuEntry(HripsIcons.Link, "Адрес") { copy(m, "Адрес скопирован") },
                    MenuEntry(HripsIcons.Share, "Поделиться") { share(m) },
                ),
                more = emptyList(),
            )
        }
    }

    val imageTitle = info.altText?.trim()?.takeIf(String::isNotEmpty) ?: info.title?.takeIf(String::isNotBlank)
        ?: if (mediaHttp) media.toUri().lastPathSegment else null
    val label = (if (isImage) imageTitle else info.title?.takeIf(String::isNotBlank) ?: link?.toUri()?.host ?: media?.toUri()?.lastPathSegment)
        ?.take(120)?.takeIf(String::isNotBlank) ?: if (isImage) "Изображение" else "Ссылка"
    val video = media?.takeIf { info.type == ContextElement.TYPE_VIDEO && mediaHttp && !priv }
    var previewFailed by remember(video) { mutableStateOf(false) }
    val both = mediaSet != null && linkSet != null
    var linkMode by remember(info) { mutableStateOf(false) }

    val actions: @Composable () -> Unit = {
        val scroll = rememberScrollState()
        val fill = panelFill(cs)
        val fade = remember(fill) { Brush.verticalGradient(listOf(fill.copy(alpha = 0f), fill)) }
        Column(
            Modifier.fillMaxWidth().drawWithContent {
                drawContent()
                if (scroll.canScrollForward) {
                    val shade = 22.dp.toPx()
                    translate(top = size.height - shade) { drawRect(fade, size = Size(size.width, shade)) }
                }
            }.verticalScroll(scroll).padding(12.dp),
        ) {
            if (video != null && !previewFailed) {
                VideoPreview(video, info.baseUri) { previewFailed = true }
                Spacer(Modifier.height(10.dp))
            }
            val showLink = linkSet != null && (mediaSet == null || linkMode)
            MenuHeader(
                icon = when {
                    showLink -> HripsIcons.Link
                    isImage -> HripsIcons.Image
                    info.type == ContextElement.TYPE_VIDEO -> HripsIcons.Video
                    else -> HripsIcons.Audio
                },
                title = if (showLink && both) (info.title?.takeIf(String::isNotBlank) ?: link?.toUri()?.host ?: "Ссылка") else label,
                detail = when {
                    showLink -> android.net.Uri.decode(link.orEmpty()).removePrefix("https://").removePrefix("http://").take(200)
                    ready != null -> ready.resolution + (ready.url.toUri().host?.let { "  ·  $it" } ?: "")
                    isImage && priv -> "Приватная вкладка · без сетевого превью"
                    preview is PicturePreview.Loading -> "Ищем лучшее качество…"
                    isImage -> "Превью недоступно"
                    else -> media.orEmpty().take(200)
                },
                badge = if (!showLink && ready != null && ready.url != media) "Оригинал" else null,
            )
            if (both) {
                Spacer(Modifier.height(10.dp))
                ModeSwitch(linkMode, if (isImage) "Изображение" else noun.replaceFirstChar { it.uppercase() }) { linkMode = it }
            }
            Spacer(Modifier.height(12.dp))
            AnimatedContent(
                targetState = showLink,
                transitionSpec = { fadeIn(tween(160, 60)) togetherWith fadeOut(tween(90)) using SizeTransform(clip = false) },
                label = "menuMode",
            ) { linkShown ->
                val shown = if (linkShown) linkSet!! else mediaSet!!
                Column {
                    QuickTiles(shown.quick, onDismiss)
                    if (shown.more.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        MenuIsland { shown.more.forEach { a -> ActionLine(a.icon, a.label) { a.onClick(); onDismiss() } } }
                    }
                }
            }
        }
    }
    if (isImage) {
        val viewerActions = if (mediaHttp && media != null) listOf(
            ViewerAction(HripsIcons.DownloadArrow, "Сохранить") { browser.saveUrl(best ?: media, info.baseUri, priv) },
            ViewerAction(HripsIcons.Share, "Поделиться") { shareImage(ctx.applicationContext, browser, best ?: media, info.baseUri) },
        ) else emptyList()
        PictureWindow(preview, label, onDismiss, viewerActions, actions)
    } else {
        FloatingWindow(onDismiss) {
            FloatingPlate(Modifier.widthIn(max = 380.dp).fillMaxWidth().panelEntrance(TransformOrigin.Center), content = actions)
        }
    }
}

/** Two connected segments: what the hold was on, the picture or the link around it. */
@Composable
private fun ModeSwitch(linkMode: Boolean, mediaLabel: String, onChange: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(40.dp).clip(CircleShape).background(menuTint(cs)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        listOf(false to (HripsIcons.Image to mediaLabel), true to (HripsIcons.Link to "Ссылка")).forEach { (mode, pair) ->
            val selected = mode == linkMode
            val bg by animateColorAsState(if (selected) cs.secondaryContainer else Color.Transparent, label = "segBg")
            val fg by animateColorAsState(if (selected) cs.onSecondaryContainer else cs.onSurfaceVariant, label = "segFg")
            Row(
                Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(bg)
                    .selectable(selected, role = Role.Tab) { onChange(mode) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(pair.first, null, Modifier.size(17.dp), tint = fg)
                Spacer(Modifier.width(6.dp))
                Text(pair.second, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

private class PreviewHolder {
    var player: MediaPlayer? = null
    var surface: Surface? = null
    fun release() {
        runCatching { player?.release() }
        runCatching { surface?.release() }
        player = null
        surface = null
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VideoPreview(url: String, referrer: String?, onFail: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var ready by remember(url) { mutableStateOf(false) }
    var paused by remember(url) { mutableStateOf(false) }
    var aspect by remember(url) { mutableFloatStateOf(16f / 9f) }
    val holder = remember(url) { PreviewHolder() }
    val fail by rememberUpdatedState(onFail)
    DisposableEffect(holder) { onDispose { holder.release() } }

    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 280.dp)
            .clip(HripsShapes.L)
            .background(Color.Black)
            .clickable {
                holder.player?.let { p ->
                    runCatching { if (p.isPlaying) { p.pause(); paused = true } else { p.start(); paused = false } }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            modifier = Modifier.aspectRatio(aspect),
            factory = { c ->
                TextureView(c).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                            if (holder.player != null) return
                            try {
                                val surface = Surface(st)
                                holder.surface = surface
                                val p = MediaPlayer()
                                holder.player = p
                                p.setSurface(surface)
                                p.setVolume(0f, 0f)
                                p.isLooping = true
                                val headers = hashMapOf("User-Agent" to UA)
                                if (!referrer.isNullOrBlank()) headers["Referer"] = referrer
                                p.setDataSource(c, url.toUri(), headers)
                                p.setOnVideoSizeChangedListener { _, vw, vh -> if (vw > 0 && vh > 0) aspect = vw.toFloat() / vh }
                                p.setOnPreparedListener { it.start(); ready = true }
                                p.setOnErrorListener { _, _, _ -> fail(); true }
                                p.prepareAsync()
                            } catch (e: Exception) {
                                fail()
                            }
                        }
                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            holder.release()
                            return true
                        }
                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                    }
                }
            },
        )
        if (!ready) LoadingIndicator(Modifier.size(32.dp), color = Color.White)
        if (paused) {
            Text(
                "Пауза",
                style = MaterialTheme.typography.labelLarge,
                color = cs.onPrimaryContainer,
                modifier = Modifier.background(cs.primaryContainer, CircleShape).padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

private fun boundsOf(data: ByteArray): BitmapFactory.Options? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, o)
    return o.takeIf { it.outWidth > 0 && it.outHeight > 0 && it.outWidth.toLong() * it.outHeight <= PictureSource.MAX_PIXELS }
}

private fun decodeSampled(data: ByteArray, bounds: BitmapFactory.Options, maxSide: Int): Bitmap? {
    val sample = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxSide)
    return BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

private fun copyImage(app: Context, browser: Browser, url: String, referrer: String?) =
    withImageFile(app, browser, url, referrer, "Не удалось скопировать изображение") { uri, _ ->
        app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newUri(app.contentResolver, "image", uri))
        Notices.show("Изображение скопировано")
    }

/** Shares the picture itself, not its address, so it lands in a chat or gallery as a photo. */
private fun shareImage(app: Context, browser: Browser, url: String, referrer: String?) =
    withImageFile(app, browser, url, referrer, "Не удалось поделиться изображением") { uri, mime ->
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching {
            app.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }.onFailure { Notices.show("Не удалось поделиться изображением") }
    }

private fun withImageFile(app: Context, browser: Browser, url: String, referrer: String?, failed: String, onFile: (android.net.Uri, String) -> Unit) {
    browser.fetch(url, referrer, browser.current.isPrivate) { resp ->
        val body = resp?.body
        if (resp == null || body == null || resp.statusCode !in 200..299) {
            runCatching { body?.close() }
            Notices.show(failed)
            return@fetch
        }
        val queued = AppExecutors.tryExecute {
            try {
                val data = body.use { it.readBounded(25_000_001).also { bytes -> require(bytes.size <= 25_000_000) } }
                val bounds = boundsOf(data) ?: error("image too large")
                val (ext, mime) = when (bounds.outMimeType) {
                    "image/jpeg" -> "jpg" to "image/jpeg"
                    "image/gif" -> "gif" to "image/gif"
                    else -> "png" to "image/png"
                }
                val dir = File(app.cacheDir, "copied").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                val file = File(dir, "image_${System.currentTimeMillis()}.$ext")
                if (bounds.outMimeType in setOf("image/jpeg", "image/png", "image/gif")) {
                    file.writeBytes(data)
                } else {
                    val bmp = decodeSampled(data, bounds, 4096) ?: error("not an image")
                    file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    bmp.recycle()
                }
                val uri = FileProvider.getUriForFile(app, app.packageName + ".files", file)
                MainThread.handler.post { onFile(uri, mime) }
            } catch (_: Exception) {
                Notices.show(failed)
            }
        }
        if (!queued) {
            runCatching { body.close() }
            Notices.show("Приложение занято. Повторите через пару секунд")
        }
    }
}
