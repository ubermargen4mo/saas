package com.hrips.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicLongArray
import kotlin.math.roundToInt

/** Стандартные обои: светлые или тёмные по теме приложения. */
const val WALLPAPER_DEFAULT = 0
/** Фото, выбранное пользователем. */
const val WALLPAPER_CUSTOM = 1
/** Без обоев: фон темы. */
const val WALLPAPER_OFF = 2

/**
 * Готовая картинка для главной. [bright] — светлая ли она там, где лежат логотип и плитки: от этого зависят
 * цвет текста, вуаль и стекло нижней панели. [focus] — точка, которую нельзя срезать при обрезке под окно.
 */
@Stable
class WallpaperArt(val bitmap: ImageBitmap, val bright: Boolean, val focus: Alignment = Alignment.Center)

/** Что сохраняется, когда картинка покрывает окно: масштаб декодирования и прямоугольник обрезки в нём. */
internal data class CoverCrop(val targetW: Int, val targetH: Int, val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}

/**
 * Как ContentScale.Crop, но до декодирования: картинка уменьшается ровно до покрытия окна (никогда не
 * увеличивается — это делает GPU), и из неё вырезается кусок с пропорциями окна. [biasX]/[biasY] от -1 до 1,
 * как у BiasAlignment: -1 — левый/верхний край, 0 — центр.
 */
internal fun coverCrop(srcW: Int, srcH: Int, viewW: Int, viewH: Int, biasX: Float, biasY: Float): CoverCrop {
    if (srcW <= 0 || srcH <= 0) return CoverCrop(1, 1, 0, 0, 1, 1)
    val vw = viewW.coerceAtLeast(1)
    val vh = viewH.coerceAtLeast(1)
    val scale = maxOf(vw.toFloat() / srcW, vh.toFloat() / srcH).coerceAtMost(1f)
    val tw = (srcW * scale).roundToInt().coerceIn(1, srcW)
    val th = (srcH * scale).roundToInt().coerceIn(1, srcH)
    val aspect = vw.toFloat() / vh
    var cw = tw
    var ch = th
    if (tw.toFloat() / th > aspect) cw = (th * aspect).roundToInt().coerceIn(1, tw)
    else ch = (tw / aspect).roundToInt().coerceIn(1, th)
    val left = ((tw - cw) * (biasX.coerceIn(-1f, 1f) + 1f) / 2f).roundToInt().coerceIn(0, tw - cw)
    val top = ((th - ch) * (biasY.coerceIn(-1f, 1f) + 1f) / 2f).roundToInt().coerceIn(0, th - ch)
    return CoverCrop(tw, th, left, top, left + cw, top + ch)
}

class Wallpaper(private val context: Context) {
    private val prefs = context.getSharedPreferences("wallpaper", Context.MODE_PRIVATE)
    private val file get() = File(context.filesDir, "wallpaper.jpg")

    /** До 1.0.5 режима не было: есть сохранённое фото — оно, иначе стандартные обои. */
    var mode by mutableIntStateOf(
        prefs.getInt(KEY_MODE, -1).takeIf { it in WALLPAPER_DEFAULT..WALLPAPER_OFF }
            ?: if (file.exists()) WALLPAPER_CUSTOM else WALLPAPER_DEFAULT,
    )
        private set

    /** Фото пользователя. Хранится и при другом режиме, чтобы к нему можно было вернуться одним нажатием. */
    var custom by mutableStateOf<WallpaperArt?>(null)
        private set

    var pick: (() -> Unit)? = null

    private class Loaded(val key: Long, val art: WallpaperArt)
    private var dayArt by mutableStateOf<Loaded?>(null)
    private var nightArt by mutableStateOf<Loaded?>(null)
    /** Какой размер окна сейчас декодируется для светлой [0] и тёмной [1] картинки; 0 — ничего. */
    private val wanted = AtomicLongArray(2)

    private val main = MainThread.handler
    private val generation = AtomicLong(0L)
    private val fileLock = Any()

    init {
        val token = generation.get()
        AppExecutors.tryExecute {
            val bmp = synchronized(fileLock) { if (file.exists()) BitmapFactory.decodeFile(file.path) else null }
            if (bmp != null && generation.get() == token) {
                val art = WallpaperArt(bmp.asImageBitmap(), isBright(bmp))
                main.post { if (generation.get() == token) custom = art }
            }
        }
    }

    /**
     * Что показывает главная сейчас. Стандартная картинка декодируется под текущее окно и тему: на телефоне
     * в памяти только вертикальная полоса нужной ширины, после поворота — новая обрезка.
     */
    @Composable
    fun current(): WallpaperArt? {
        val dark = isAppDark()
        return when (mode) {
            WALLPAPER_OFF -> null
            WALLPAPER_CUSTOM -> custom
            else -> {
                val window = LocalWindowInfo.current.containerSize
                LaunchedEffect(dark, window) { ensureDefault(dark, window) }
                (if (dark) nightArt else dayArt)?.art
            }
        }
    }

    fun select(newMode: Int) {
        if (newMode !in WALLPAPER_DEFAULT..WALLPAPER_OFF) return
        mode = newMode
        prefs.edit().putInt(KEY_MODE, newMode).apply()
    }

    fun set(uri: Uri) {
        val token = generation.incrementAndGet()
        if (!AppExecutors.tryExecute {
            val bmp = try { decode(uri) } catch (e: Exception) { null }
            if (bmp == null) {
                main.post { if (generation.get() == token) Notices.show("Не удалось открыть изображение") }
            } else {
                synchronized(fileLock) {
                    runCatching {
                        val tmp = File(context.filesDir, "wallpaper.jpg.tmp")
                        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                        if (!tmp.renameTo(file)) tmp.delete()
                    }
                }
                val art = WallpaperArt(bmp.asImageBitmap(), isBright(bmp))
                main.post {
                    if (generation.get() == token) {
                        custom = art
                        select(WALLPAPER_CUSTOM)
                    }
                }
            }
        }) {
            Notices.show("Приложение занято. Повторите через пару секунд")
        }
    }

    /** Удаляет фото пользователя. Если оно было на главной, возвращаются стандартные обои. */
    fun removeCustom() {
        generation.incrementAndGet()
        custom = null
        if (mode == WALLPAPER_CUSTOM) select(WALLPAPER_DEFAULT)
        AppExecutors.tryExecute { synchronized(fileLock) { file.delete(); File(context.filesDir, "wallpaper.jpg.tmp").delete() } }
    }

    /** Совместимость со старым «Убрать фон»: теперь это режим без обоев, фото пользователя не удаляется. */
    fun clear() = select(WALLPAPER_OFF)

    /** Маленькая копия стандартной картинки целиком — для карточки в настройках. */
    suspend fun preview(dark: Boolean, width: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val source = ImageDecoder.createSource(context.resources, resource(dark))
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val w = width.coerceIn(64, info.size.width)
                decoder.setTargetSize(w, (info.size.height.toLong() * w / info.size.width).toInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }.asImageBitmap()
        }.getOrNull()
    }

    private fun ensureDefault(dark: Boolean, window: IntSize) {
        if (window.width <= 0 || window.height <= 0) return
        val slot = if (dark) 1 else 0
        val key = (window.width.toLong() shl 32) or window.height.toLong()
        val have = if (dark) nightArt else dayArt
        if (have?.key == key || wanted.get(slot) == key) return
        wanted.set(slot, key)
        // В памяти держится картинка только одной темы.
        wanted.set(1 - slot, 0L)
        if (dark) dayArt = null else nightArt = null
        val focus = if (dark) NIGHT_FOCUS else DAY_FOCUS
        val started = AppExecutors.tryExecute {
            val bmp = runCatching { decodeDefault(dark, window.width, window.height, focus) }
                .onFailure { AppLog.w("Wallpaper", "стандартные обои не открылись: ${it.message}") }
                .getOrNull()
            main.post {
                if (wanted.get(slot) != key) return@post
                if (bmp == null) {
                    wanted.set(slot, 0L)
                    return@post
                }
                val loaded = Loaded(key, WallpaperArt(bmp.asImageBitmap(), bright = !dark, focus = BiasAlignment(focus.x, focus.y)))
                if (dark) nightArt = loaded else dayArt = loaded
            }
        }
        if (!started) {
            wanted.set(slot, 0L)
            main.postDelayed({ ensureDefault(dark, window) }, 600L)
        }
    }

    private fun resource(dark: Boolean) = if (dark) R.drawable.wallpaper_night else R.drawable.wallpaper_day

    private fun decodeDefault(dark: Boolean, viewW: Int, viewH: Int, focus: Focus): Bitmap {
        val source = ImageDecoder.createSource(context.resources, resource(dark))
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val c = coverCrop(info.size.width, info.size.height, viewW, viewH, focus.x, focus.y)
            decoder.setTargetSize(c.targetW, c.targetH)
            decoder.setCrop(Rect(c.left, c.top, c.right, c.bottom))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    private fun decode(uri: Uri): Bitmap {
        val max = 2048
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            val longest = maxOf(w, h)
            if (longest > max) {
                val k = max.toFloat() / longest
                decoder.setTargetSize((w * k).toInt(), (h * k).toInt())
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    private class Focus(val x: Float, val y: Float)

    private companion object {
        const val KEY_MODE = "mode"
        // Обе картинки — одна сцена. На узком экране в кадре остаются ель слева от центра, чистое небо под
        // логотипом и тропа под панелью; на широком срезается немного неба, а не снег под панелью.
        val DAY_FOCUS = Focus(-0.12f, 0.25f)
        val NIGHT_FOCUS = Focus(-0.12f, 0.25f)

        /** Средняя яркость верхних 60 % (логотип и плитки), по уменьшенной копии 24×24. */
        fun isBright(bmp: Bitmap): Boolean {
            val small = Bitmap.createScaledBitmap(bmp, 24, 24, true)
            var sum = 0.0
            var n = 0
            for (y in 0 until 15) for (x in 0 until 24) {
                val c = small.getPixel(x, y)
                sum += (0.299 * ((c shr 16) and 0xFF) + 0.587 * ((c shr 8) and 0xFF) + 0.114 * (c and 0xFF)) / 255.0
                n++
            }
            if (small !== bmp) small.recycle()
            return sum / n > 0.62
        }
    }
}
