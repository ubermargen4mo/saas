package com.hrips.browser

import androidx.core.net.toUri
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.view.PixelCopy
import android.view.View
import android.view.WindowManager
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.TranslationsController

object PageActions {

    fun share(context: Context, tab: Tab) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, tab.url)
            .putExtra(Intent.EXTRA_SUBJECT, tab.title)
        try {
            context.startActivity(Intent.createChooser(send, null))
        } catch (e: ActivityNotFoundException) {
            Notices.show("Нет приложения для отправки")
        }
    }

    class AppTarget(val url: String, val packageName: String, val label: String, val icon: Drawable?)

    private fun webIntent(url: String): Intent? {
        val uri = url.toUri()
        if ((!uri.scheme.equals("https", true) && !uri.scheme.equals("http", true)) || uri.host.isNullOrBlank()) return null
        return Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
    }

    @Suppress("DEPRECATION")
    fun appFor(context: Context, url: String, loadIcon: Boolean = true): AppTarget? = runCatching {
        val view = webIntent(url) ?: return@runCatching null
        val pm = context.packageManager
        // MATCH_ALL lets a manual click offer a matching handler even when the OS
        // would normally route an unverified web link back to the default browser.
        val flags = PackageManager.MATCH_ALL or PackageManager.MATCH_DEFAULT_ONLY or PackageManager.GET_RESOLVED_FILTER
        val all = if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(view, PackageManager.ResolveInfoFlags.of(flags.toLong()))
        } else {
            pm.queryIntentActivities(view, flags)
        }
        val apps = all.filter {
            val activity = it.activityInfo
            activity != null && activity.exported && activity.packageName != context.packageName &&
                it.filter?.authoritiesIterator()?.hasNext() == true
        }.distinctBy { it.activityInfo.packageName }
        // For multiple matches, only name the system's preferred app. Otherwise
        // leave the choice to Android instead of guessing which app to send the URL to.
        val app = apps.singleOrNull() ?: if (apps.size > 1) {
            val preferred = pm.resolveActivity(view, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            apps.firstOrNull { it.activityInfo.packageName == preferred }
        } else null
        if (app == null) return@runCatching null
        val pkg = app.activityInfo.packageName
        AppTarget(url, pkg, app.loadLabel(pm).toString(), if (loadIcon) runCatching { app.loadIcon(pm) }.getOrNull() else null)
    }.onFailure { AppLog.w("OpenInApp", "не удалось найти приложение сайта", it) }.getOrNull()

    fun openInApp(context: Context, url: String, app: AppTarget?) {
        val view = webIntent(url) ?: return
        val target = app?.takeIf { it.url == url }
        if (target != null && startLink(context, Intent(view).setPackage(target.packageName))) return
        if (!startLink(context, view.addFlags(Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER))) {
            Notices.show("Не найдено приложение для этой ссылки")
        }
    }

    private fun startLink(context: Context, view: Intent): Boolean = try {
        context.startActivity(view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    fun translate(tab: Tab, browser: Browser) {
        if (tab.translated || tab.translating) {
            restoreOriginal(tab)
            return
        }
        val from = tab.translateLang
        val to = (tab.translateTo ?: Locale.getDefault().language).ifBlank { "ru" }
        if (from == null) {
            googleFallback(tab, "Язык страницы не определён или не поддерживается встроенным переводом")
            return
        }
        if (from.equals(to, ignoreCase = true)) {
            Notices.show("Страница уже на вашем языке")
            return
        }
        AppLog.i("Translate") { "запрос перевода $from -> $to" }
        try {
            TranslationsController.RuntimeTranslation.checkPairDownloadSize(from, to).accept({ bytes ->
                val size = bytes ?: 0L
                if (size > 0L) browser.translatePrompt = TranslatePrompt(tab, from, to, size) else startTranslate(tab, from, to)
            }, { e ->
                AppLog.w("Translate", "не удалось проверить размер языковых моделей", e)
                googleFallback(tab, "Встроенный перевод недоступен")
            })
        } catch (e: Exception) {
            AppLog.w("Translate", "встроенный перевод недоступен", e)
            googleFallback(tab, "Встроенный перевод недоступен")
        }
    }

    fun startTranslate(tab: Tab, from: String, to: String) {
        val translation = tab.session.sessionTranslation
        if (translation == null) {
            googleFallback(tab, "Встроенный перевод недоступен")
            return
        }
        tab.translating = true
        Notices.show("Перевожу страницу…")
        val options = TranslationsController.SessionTranslation.TranslationOptions.Builder().downloadModel(true).build()
        translation.translate(from, to, options).accept({
            AppLog.i("Translate") { "перевод $from -> $to запущен" }
        }, { e ->
            tab.translating = false
            AppLog.w("Translate", "перевод $from -> $to не удался", e)
            Notices.show("Не удалось перевести страницу")
        })
    }

    fun restoreOriginal(tab: Tab) {
        val translation = tab.session.sessionTranslation ?: return
        translation.restoreOriginalPage().accept({
            tab.translated = false
            tab.translating = false
        }, { e ->
            AppLog.w("Translate", "не удалось вернуть оригинал", e)
            Notices.show("Не удалось вернуть оригинал")
        })
    }

    private fun googleFallback(tab: Tab, reason: String) {
        if (tab.isPrivate) {
            Notices.show("$reason. В приватной вкладке перевод через Google выключен")
            return
        }
        Notices.show("$reason. Открываю через Google Translate: адрес страницы будет отправлен в Google")
        val lang = Locale.getDefault().language.ifBlank { "ru" }
        tab.load("https://translate.google.com/translate?sl=auto&tl=$lang&u=" + Uri.encode(tab.url))
    }

    fun languageName(code: String): String =
        Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault()).ifBlank { code }

    fun isTranslated(tab: Tab): Boolean {
        val h = siteKey(tab.url) ?: return false
        return h == "translate.google.com" || h.endsWith(".translate.goog")
    }

    fun addToStartPage(store: Store, tab: Tab) {
        if (store.speedDial.any { it.url == tab.url }) {
            Notices.show("Уже есть на начальной странице")
            return
        }
        store.addDial(tab.url, tab.title.ifBlank { tab.siteHost() ?: tab.url })
        Notices.show("Добавлено на начальную страницу")
    }

    fun addToHomeScreen(context: Context, tab: Tab) {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            Notices.show("Лаунчер не поддерживает ярлыки")
            return
        }
        val host = tab.siteHost() ?: return
        val url = tab.url
        val manifest = tab.webManifest
        // Имя из манифеста веб-приложения обычно короче и аккуратнее заголовка страницы.
        val manifestName = manifest?.let { it.optString("short_name").ifBlank { it.optString("name") } }.orEmpty()
        val label = manifestName.ifBlank { tab.title.ifBlank { host } }.take(24)
        val private = tab.isPrivate
        AppExecutors.startThread("hrips-shortcut") {
            // Иконка из манифеста обычно 192-512 px, а фавикон часто меньше 48 px и тогда заменяется буквой.
            val icon = if (private) null else (manifest?.let { manifestIcon(it, url) } ?: runCatching {
                runBlocking { Favicons.load(context.applicationContext, host) }
            }.getOrNull()?.asAndroidBitmap()?.takeIf { it.width >= MIN_SHORTCUT_ICON_PX })
            MainThread.run { pinShortcut(context, url, label, host, icon) }
        }
    }

    /** Самая крупная растровая иконка из манифеста (SVG, `sizes="any"` и monochrome пропускаются). Вызывать не из главного потока. */
    private fun manifestIcon(manifest: org.json.JSONObject, pageUrl: String): Bitmap? = runCatching {
        val icons = manifest.optJSONArray("icons") ?: return@runCatching null
        var bestSrc: String? = null
        var bestSize = 0
        for (i in 0 until icons.length()) {
            val o = icons.optJSONObject(i) ?: continue
            val src = o.optString("src").takeIf { it.isNotBlank() && !it.endsWith(".svg", ignoreCase = true) } ?: continue
            if (o.optString("purpose").contains("monochrome")) continue
            val size = o.optString("sizes").split(' ').maxOfOrNull { it.substringBefore('x').toIntOrNull() ?: 0 } ?: 0
            if (size > bestSize) {
                bestSize = size
                bestSrc = src
            }
        }
        val src = bestSrc ?: return@runCatching null
        val data = Favicons.download(java.net.URL(java.net.URL(pageUrl), src).toString(), 1_000_000) ?: return@runCatching null
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth < MIN_SHORTCUT_ICON_PX) return@runCatching null
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, 256) }
        android.graphics.BitmapFactory.decodeByteArray(data, 0, data.size, opts)
    }.getOrNull()

    private const val MIN_SHORTCUT_ICON_PX = 48

    private fun pinShortcut(context: Context, url: String, label: String, host: String, favicon: Bitmap?) {
        val palette = intArrayOf(0xFF5B4BB5.toInt(), 0xFF00796B.toInt(), 0xFFC2410C.toInt(), 0xFF1D4ED8.toInt(), 0xFFA21CAF.toInt(), 0xFF4D7C0F.toInt())
        val bmp = createBitmap(216, 216, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        if (favicon != null) {
            c.drawColor(Color.WHITE)
            val src = if (favicon.config == Bitmap.Config.HARDWARE) favicon.copy(Bitmap.Config.ARGB_8888, false) else favicon
            val scaled = src.scale(120, 120, true)
            c.drawBitmap(scaled, 48f, 48f, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            c.drawColor(palette[Math.floorMod(host.hashCode(), palette.size)])
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 100f; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
            c.drawText(host.first().uppercase(), 108f, 108f - (p.descent() + p.ascent()) / 2, p)
        }
        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).setClass(context, MainActivity::class.java)
        val info = ShortcutInfoCompat.Builder(context, "site-" + url.hashCode())
            .setShortLabel(label)
            .setIcon(IconCompat.createWithAdaptiveBitmap(bmp))
            .setIntent(intent)
            .build()
        ShortcutManagerCompat.requestPinShortcut(context, info, null)
    }

    private fun safeName(s: String) = sanitizeFileName(s, fallback = "page", maxLength = 80)

    fun savePdf(tab: Tab, downloads: Downloads) {
        val baseName = safeName(tab.title.ifBlank { tab.siteHost() ?: "page" })
        val name = if (baseName.endsWith(".pdf", ignoreCase = true)) baseName else "${baseName.take(76)}.pdf"
        val fail = { downloads.toast("Не удалось сохранить PDF") }
        try {
            tab.saveAsPdf().accept({ stream ->
                if (stream == null) fail() else downloads.saveStream(name, "application/pdf", tab.isPrivate) { stream }
            }, { fail() })
        } catch (_: Exception) {
            fail()
        }
    }

    fun screenshot(activity: Activity?, view: View?, tab: Tab, downloads: Downloads) {
        if (activity == null || view == null || tab.home || view.width == 0 || view.height == 0 ||
            (view as? GeckoView)?.session !== tab.session
        ) {
            downloads.toast("Нечего снимать"); return
        }
        if ((activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0) {
            downloads.toast("Снимки в приватных вкладках выключены. Включить: Настройки, Конфиденциальность"); return
        }
        try {
            val loc = IntArray(2)
            view.getLocationInWindow(loc)
            val covered = ((view as? HripsGeckoView)?.coveredTop ?: 0).coerceIn(0, view.height - 1)
            val bmp = createBitmap(view.width, view.height - covered, Bitmap.Config.ARGB_8888)
            val rect = Rect(loc[0], loc[1] + covered, loc[0] + view.width, loc[1] + view.height)
            PixelCopy.request(activity.window, rect, bmp, { result ->
                if (result != PixelCopy.SUCCESS) {
                    downloads.toast("Не удалось сделать снимок"); return@request
                }
                val name = "panda-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".png"
                downloads.saveStream(name, "image/png", tab.isPrivate) {
                    val out = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                    ByteArrayInputStream(out.toByteArray())
                }
            }, MainThread.handler)
        } catch (_: Exception) {
            downloads.toast("Не удалось сделать снимок")
        }
    }
}
