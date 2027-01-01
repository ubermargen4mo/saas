package com.hrips.browser

enum class SettingsPage(val title: String) {
    SEARCH("Поиск"),
    HOME("Внешний вид"),
    DOWNLOADS("Загрузки и медиа"),
    PRIVACY("Конфиденциальность"),
    PASSWORDS("Пароли и автозаполнение"),
    SITES("Сайты и разрешения"),
    PERFORMANCE("Производительность"),
    ABOUT("О программе"),
}

internal const val TABLET_TABS = "Вкладки на планшете"

/** [title] совпадает с заголовком строки или раздела на странице: по нему она и находится, см. [jumpTarget]. */
internal class SettingEntry(val title: String, val keywords: String, val page: SettingsPage)

internal val settingsIndex = listOf(
    SettingEntry("Поисковая система", "google yandex яндекс duckduckgo bing поиск движок", SettingsPage.SEARCH),
    SettingEntry("Готовые поиски", "добавить поисковик youtube википедия rutube ozon wildberries маркет github brave startpage", SettingsPage.SEARCH),
    SettingEntry("Свой поиск", "добавить поисковик новый адрес сайт источник инструкция гайд как", SettingsPage.SEARCH),
    SettingEntry("Подсказки при вводе", "варианты запросов автодополнение", SettingsPage.SEARCH),
    SettingEntry("Очистить историю поиска", "запросы удалить", SettingsPage.SEARCH),
    SettingEntry("Оформление", "тема светлая тёмная темная ночная системная", SettingsPage.HOME),
    SettingEntry("Цвет", "тема палитра акцент material you", SettingsPage.HOME),
    SettingEntry("Свой цвет", "rgb hex палитра тема", SettingsPage.HOME),
    SettingEntry("Обои", "фон картинка фото главная страница", SettingsPage.HOME),
    SettingEntry("Ярлыки", "плитки значки главная телефон планшет", SettingsPage.HOME),
    SettingEntry("Ярлыков в ряд", "столбцы сетка плитки", SettingsPage.HOME),
    SettingEntry("Размер значков", "плитки ярлыки крупные мелкие", SettingsPage.HOME),
    SettingEntry(TABLET_TABS, "панель полоса сверху снизу слева скрыть показывать классические обычные вид", SettingsPage.HOME),
    SettingEntry("Жидкое стекло", "матовое размытие прозрачность преломление дисперсия нижняя панель капсула", SettingsPage.HOME),
    SettingEntry("Панель браузера", "нижняя верхняя шапка блик световой контур кнопка вкладок справа сворачивать прокрутка стекло", SettingsPage.HOME),
    SettingEntry("Иконка приложения", "значок лого icon светлая тёмная", SettingsPage.HOME),
    SettingEntry("Спрашивать перед загрузкой", "подтверждение скачивание", SettingsPage.DOWNLOADS),
    SettingEntry("Папка загрузок", "куда сохраняются файлы каталог", SettingsPage.DOWNLOADS),
    SettingEntry("Управление в уведомлении", "фоновое воспроизведение музыка шторка медиа", SettingsPage.DOWNLOADS),
    SettingEntry("Картинка в картинке", "pip видео окно медиа", SettingsPage.DOWNLOADS),
    SettingEntry("Блокировка рекламы", "ublock origin баннеры адблок", SettingsPage.PRIVACY),
    SettingEntry("Защита от трекеров", "слежка отслеживание", SettingsPage.PRIVACY),
    SettingEntry("Строгая защита", "строгий режим отпечатки fingerprint майнеры etp strict", SettingsPage.PRIVACY),
    SettingEntry("Просить не продавать данные", "gpc global privacy control сигнал", SettingsPage.PRIVACY),
    SettingEntry("Удалять метки отслеживания", "utm fbclid параметры адрес ссылка", SettingsPage.PRIVACY),
    SettingEntry("Безопасное соединение (HTTPS)", "https only http шифрование предупреждение", SettingsPage.PRIVACY),
    SettingEntry("Защищённый DNS (DoH)", "dns doh днс cloudflare quad9 adguard провайдер", SettingsPage.PRIVACY),
    SettingEntry("Скриншоты в приватных вкладках", "приватный режим инкогнито снимок экрана", SettingsPage.PRIVACY),
    SettingEntry("Картинки страниц в карточках вкладок", "превью og:image запросы", SettingsPage.PRIVACY),
    SettingEntry("Очистить данные", "история cookies куки кэш удалить", SettingsPage.PRIVACY),
    SettingEntry("Кнопка «Выйти» в меню", "выход удалять данные при выходе закрытие стирать вкладки", SettingsPage.PRIVACY),
    SettingEntry("Менеджер паролей", "bitwarden google 1password системный логины", SettingsPage.PASSWORDS),
    SettingEntry("Предлагать сохранять пароли", "логин вход", SettingsPage.PASSWORDS),
    SettingEntry("Автозаполнение", "подставлять логин пароль", SettingsPage.PASSWORDS),
    SettingEntry("Не сохранять для сайтов", "никогда исключения пароли", SettingsPage.PASSWORDS),
    SettingEntry("Подтверждать блокировкой экрана", "pin отпечаток биометрия защита пароли", SettingsPage.PASSWORDS),
    SettingEntry("Разрешения сайтов", "камера микрофон геолокация местоположение доступ сброс", SettingsPage.SITES),
    SettingEntry("Уведомления сайтов", "выключить разрешить оповещения", SettingsPage.SITES),
    SettingEntry("Push, когда браузер закрыт", "fcm google unifiedpush ntfy sunup пуш web push", SettingsPage.SITES),
    SettingEntry("Ссылки в приложениях", "открывать в приложении app link youtube telegram", SettingsPage.SITES),
    SettingEntry("Версия для ПК", "десктопный режим компьютер", SettingsPage.SITES),
    SettingEntry("Экономия памяти", "фоновые вкладки выгрузка suspend", SettingsPage.PERFORMANCE),
    SettingEntry("Держать страницу при сворачивании", "фон перезагрузка", SettingsPage.PERFORMANCE),
    SettingEntry("Работа в фоне без ограничений", "батарея автозапуск xiaomi samsung", SettingsPage.PERFORMANCE),
    SettingEntry("Браузер по умолчанию", "ссылки открывать всегда", SettingsPage.ABOUT),
    SettingEntry("Обновления", "версия новая скачать проверить", SettingsPage.ABOUT),
    SettingEntry("Диагностика", "журнал лог ошибки отправить", SettingsPage.ABOUT),
)

/** Каждое слово запроса должно найтись. Совпадения в названии идут первыми. */
internal fun findSettings(query: String): List<SettingEntry> {
    val words = query.lowercase().replace('ё', 'е').split(' ').filter { it.isNotBlank() }
    if (words.isEmpty()) return emptyList()
    return settingsIndex.mapNotNull { e ->
        val title = e.title.lowercase().replace('ё', 'е')
        val all = "$title ${e.keywords} ${e.page.title}".lowercase().replace('ё', 'е')
        if (words.all { it in all }) e to words.count { it in title } else null
    }.sortedByDescending { it.second }.map { it.first }
}
