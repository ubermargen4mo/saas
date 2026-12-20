# hrips 1.0.2 Preview — передача следующему агенту

Продолжай с **hrips-1.0.2-source.zip**, не со старого saas-main и не с 1.0.1. Это рабочая промежуточная версия. Автор попросил остановиться из-за лимитов. Сначала согласуй бюджет, не запускай дорогие повторные прогоны без необходимости. Общайся по-русски. Не публикуй проект или ключи.

**Запрос:** в Android-браузере сделать необязательное постоянное размытие реального сайта под нижним адресом и кнопками, с настройками, без скриншотов по таймеру. Меню в духе Safari iOS 26–27, иконки слева, отступы вместо разделителей. При удержании картинки — крупное качественное превью над действиями, включая обложки мини-плеера. Сохранить оптимизации и иконку уведомления 1.0.1.

## Что уже сделано
- Kotlin, Compose, GeckoView 162.0.20261204170453. Меню → Настройки → Внешний вид → Жидкое стекло (по умолчанию выкл.). 0–60 %, 0–32 dp, контур, кнопка вкладок справа. По умолчанию 45 %, 16 dp. `BarGlass.kt`, `GlassSettings.kt`, `BrowserScreen.kt`, `BrowserBar.kt`, `PrivateUi.kt`: только когда нужен эффект — TextureView и команды GraphicsLayer; один BlurEffect/RenderEffect на узкой полосе под тремя капсулами. Без PixelCopy и опроса, текст поверх. В обычном режиме SurfaceView. Не заменяй это на blur самих кнопок.
- `FloatingPanels.kt`, `ContextMenu.kt`, `PageOptions.kt`, `ToolsSheet.kt`: плавающие группы действий, системное размытие за диалогами с затемнением при недоступности. Проверь на 360 dp сокращение «Без рекламы» в плитке меню сайта.
- `app/src/main/assets/picture`, `PictureHints.kt`, `PictureSource.kt`, `PicturePreview.kt`, `BrowserEngine.kt`: активный srcset/picture, явные ссылки на оригинал и Media Session при совпадении URL обложки. Без выдумывания URL. Анонимный запрос в пределах источника картинки/страницы, без редиректов, до 8 МиБ/файл, 64 Мп, декодирование вне UI до 2048 px. В приватных вкладках не делать сетевое превью. Не растягивать миниатюры. Увеличение по нажатию, отдельное сохранение крупного варианта.

## Реальная проверка и приоритеты
1. 90 unit + 94 Robolectric UI (подмена Gecko) + 8 JS прошли, список `qa/glass/tests.tsv`. Lint: 0 ошибок, 4 предупреждения. Реальный GeckoView на Android 12 AOSP x86_64, 540×1080, 240 dpi, 2 ГБ, TCG/SwiftShader. Release проверен отдельно. На `/motion` менялись цвета под всеми тремя кнопками без касаний, размытие работало и при выключенном системном blur окон. Состояние AVD восстановлено. `qa/glass/evidence/` — снимки, `measure.py` — измерения. ARM64 собран, проверены подпись и выравнивание; на физическом телефоне не запускался. Не обещай FPS или автономность.
2. **Сначала проверь память.** В одном длительном прогоне Android завершил приложение с LOW_MEMORY. На повторе основной процесс имел PSS около 170 МиБ, а отдельный процесс Gecko с потоком WebExtensions — в одном замере около 690 МиБ PSS, пиковый RSS свыше 1 ГиБ. После открытия `/motion` следующий переход на `/album` надолго завис до отправки запроса на локальный сервер. Причина не установлена. На отдельном тестовом профиле сравни одинаковые холодные и тёплые старты с/без uBlock Origin 1.75.0, затем со стеклом и без него, по одному фактору. Смотри `adb shell dumpsys meminfo`, `dumpsys activity exit-info com.hrips.browser.preview`, `adb logcat -b crash`. Проверь загрузку списков фильтров и кэш расширений. Не отключай блокировку рекламы у пользователя ради теста. На реальном телефоне проверить расход, плавность и видео.
3. **Доведи QA фото.** Release: Media Session 58→1000, маленькая осталась 56×56, при битом большом файле возврат к 86×86. На debug 160→1280 подтверждено. На release до загрузки страницы получилось только 160. Повтори на загруженной странице (кнопка «Обновить», а не «Остановить»); проверь 1280, кнопку сохранения, просмотр без меню, зум, Назад. При необходимости проверь тайминг `PictureHints.take` (400 мс) и сетевого ожидания (6 с на вариант). Не выдавай debug за release. `qa/REPORT.md` относится к старой 1.0.1.

## Сборка и стенд
Из корня проекта, JDK 21, SDK 37.2, minSdk 31, target 36. Подробнее README. Команды ниже для текущей версии. Для следующей Preview возьми `-PbuildNumber=3` (code 103). При смене ABI сохрани APK до следующей сборки.

```sh
bash scripts/prepare-ublock.sh
./gradlew -Ppreview=true -PbuildNumber=2 -PhripsAbi=arm64-v8a assembleRelease
./gradlew -Ppreview=true -PbuildNumber=2 -PhripsAbi=x86_64 assembleRelease
./gradlew -Ppreview=true -PbuildNumber=2 -PhripsAbi=arm64-v8a testDebugUnitTest lintDebug
./gradlew -Ppreview=true -PbuildNumber=2 -PhripsAbi=x86_64 -Pscreenshots testDebugUnitTest --tests '*.screens.*'
node --test qa/glass/picture.test.cjs
python qa/glass/measure.py
adb reverse tcp:8767 tcp:8767
python qa/glass/demo.py  # Python + Pillow + DejaVu, localhost. Открыть http://127.0.0.1:8767/album и /motion
```

В том же Zo при наличии доступа: сохранённая машина `res_Psynx4deAEuKKjfE`, не создавай дубликат. После возобновления в каждом shell `. /work/glass/rc` (проект `/work/hrips`, логи `/work/glass`, снимки `/work/screens`, AVD hrips31). `grel1.apk` — x86_64, `memtrace.log`, `avdcheck.txt`, `r1results.json` (незавершён), `piccheck.py r1 -` после загрузки альбома. Не запускай `finish` до полного QA, проверь текст отчёта. За пределами Zo достаточно ZIP. Подписи в архиве нет: для обновления текущей Preview нужен тот же тестовый сертификат, на другой машине используй отдельный профиль/эмулятор. Не проси пользователя удалять его данные. Текущий APK com.hrips.browser.preview, версия 1.0.2-preview, code 102, SHA-256 `3c2a467e771ccda36d4c2852ab0518698716d018dbd756d22dfdb454bebc26c4`.

Источники: [Android RenderEffect](https://developer.android.com/reference/android/graphics/RenderEffect), [Window blurs](https://source.android.com/docs/core/display/window-blurs), [GeckoView](https://mozilla.github.io/geckoview/javadoc/mozilla-central/org/mozilla/geckoview/GeckoView.html), [Apple WWDC](https://developer.apple.com/videos/play/wwdc2025/356/), [MDN MediaMetadata](https://developer.mozilla.org/en-US/docs/Web/API/MediaMetadata/artwork), [про старт uBO](https://bugzilla.mozilla.org/show_bug.cgi?id=1428573).
