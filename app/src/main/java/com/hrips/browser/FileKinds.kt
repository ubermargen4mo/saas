package com.hrips.browser

import androidx.compose.ui.graphics.vector.ImageVector

/** Вид файла в загрузках. Порядок решает, какой фильтр раньше, когда файлов поровну. */
enum class FileKind(val label: String) {
    IMAGE("Изображения"), VIDEO("Видео"), AUDIO("Аудио"), SUBTITLES("Субтитры"),
    PDF("PDF"), DOC("Документы"), SHEET("Таблицы"), SLIDES("Презентации"), BOOK("Книги"),
    APK("Приложения"), PROGRAM("Программы для ПК"), EXTENSION("Расширения"),
    ARCHIVE("Архивы"), DISK("Образы дисков"), TORRENT("Торренты"),
    CODE("Код и данные"), FONT("Шрифты"), DESIGN("Макеты"), MODEL("3D-модели"),
    OTHER("Другое"),
}

private fun kinds(vararg groups: Pair<FileKind, String>): Map<String, FileKind> =
    groups.flatMap { (kind, names) -> names.split(' ').map { it to kind } }.toMap()

/** Расширение точнее типа от сервера: epub и docx часто приходят как zip, а всё подряд как octet-stream. */
private val byExtension = kinds(
    FileKind.APK to "apk apks apkm xapk aab",
    FileKind.EXTENSION to "xpi crx",
    FileKind.PDF to "pdf",
    FileKind.DOC to "doc docx docm dot dotx odt rtf txt md log pages tex wps",
    FileKind.SHEET to "xls xlsx xlsm xlsb xlt xltx ods csv tsv numbers",
    FileKind.SLIDES to "ppt pptx pptm pps ppsx pot potx odp key",
    FileKind.BOOK to "epub fb2 mobi azw azw3 kfx djvu djv cbz cbr cb7 lit",
    FileKind.SUBTITLES to "srt vtt ass ssa sub ttml lrc",
    FileKind.FONT to "ttf otf ttc woff woff2 eot",
    FileKind.TORRENT to "torrent",
    FileKind.DISK to "iso img vhd vhdx vmdk vdi qcow2 wim nrg mdf",
    FileKind.PROGRAM to "exe msi msix appx dmg pkg deb rpm appimage flatpak flatpakref snap jar bat cmd ps1",
    FileKind.DESIGN to "psd psb ai indd fig sketch xd xcf kra cdr afdesign afphoto eps dwg dxf",
    FileKind.MODEL to "stl obj fbx gltf glb 3mf blend step stp ply usdz 3ds dae",
    FileKind.ARCHIVE to "zip rar 7z tar gz tgz bz2 tbz2 xz txz zst lz4 lzma cab",
    FileKind.CODE to "html htm mhtml css js mjs jsx tsx json jsonl xml yml yaml toml ini conf sql db sqlite " +
        "py ipynb java kt kts c h cpp hpp cs go rs rb php swift lua sh patch diff",
    FileKind.IMAGE to "jpg jpeg jfif png gif webp avif heic heif bmp tif tiff svg ico jxl raw dng cr2 cr3 nef arw",
    FileKind.VIDEO to "mp4 m4v mkv webm mov avi wmv flv mpg mpeg 3gp ogv m2ts mts vob",
    FileKind.AUDIO to "mp3 m4a m4b aac flac wav ogg oga opus wma aiff aif ape alac amr mid midi",
)

private val byMime = kinds(
    FileKind.APK to "application/vnd.android.package-archive",
    FileKind.EXTENSION to "application/x-xpinstall application/x-chrome-extension",
    FileKind.PDF to "application/pdf",
    FileKind.DOC to "application/msword application/rtf application/vnd.oasis.opendocument.text " +
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    FileKind.SHEET to "text/csv text/tab-separated-values application/vnd.ms-excel application/vnd.oasis.opendocument.spreadsheet " +
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    FileKind.SLIDES to "application/vnd.ms-powerpoint application/vnd.oasis.opendocument.presentation " +
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    FileKind.BOOK to "application/epub+zip application/x-fictionbook+xml application/x-mobipocket-ebook image/vnd.djvu",
    FileKind.SUBTITLES to "text/vtt application/x-subrip application/ttml+xml",
    FileKind.FONT to "application/vnd.ms-fontobject application/x-font-ttf application/x-font-otf",
    FileKind.TORRENT to "application/x-bittorrent",
    FileKind.DISK to "application/x-iso9660-image",
    FileKind.PROGRAM to "application/x-msdownload application/x-msi application/x-apple-diskimage application/vnd.debian.binary-package " +
        "application/x-rpm application/java-archive application/vnd.microsoft.portable-executable",
    FileKind.DESIGN to "image/vnd.adobe.photoshop application/postscript application/illustrator image/vnd.dwg image/vnd.dxf",
    FileKind.ARCHIVE to "application/zip application/gzip application/x-gzip application/x-tar application/x-bzip2 application/x-xz application/zstd " +
        "application/vnd.rar",
    FileKind.CODE to "text/html text/css text/javascript text/xml application/json application/xml application/javascript application/xhtml+xml " +
        "application/sql application/x-sh",
)

fun fileKind(name: String, mime: String): FileKind {
    val type = mime.substringBefore(';').trim().lowercase()
    val ext = name.substringAfterLast('.', "").lowercase()
    return byExtension[ext] ?: byMime[type] ?: when {
        type.startsWith("image/") -> FileKind.IMAGE
        type.startsWith("video/") -> FileKind.VIDEO
        type.startsWith("audio/") -> FileKind.AUDIO
        type.startsWith("font/") -> FileKind.FONT
        type.startsWith("model/") -> FileKind.MODEL
        // .ts это и TypeScript, и видео MPEG-TS: видео уже поймано по типу.
        ext == "ts" -> FileKind.CODE
        type.startsWith("text/") -> FileKind.DOC
        "compressed" in type -> FileKind.ARCHIVE
        else -> FileKind.OTHER
    }
}

fun fileKind(d: DownloadItem) = fileKind(d.name, d.mime)

/** Фильтры: виды, которых в списке больше, стоят первыми, при равенстве порядок как в [FileKind]. */
internal fun kindsByCount(kinds: List<FileKind>): List<FileKind> {
    val count = kinds.groupingBy { it }.eachCount()
    return FileKind.entries.filter { it in count }.sortedByDescending(count::getValue)
}

fun kindIcon(kind: FileKind): ImageVector = when (kind) {
    FileKind.IMAGE -> HripsIcons.Image
    FileKind.VIDEO -> HripsIcons.Video
    FileKind.AUDIO -> HripsIcons.Audio
    FileKind.SUBTITLES -> HripsIcons.Subtitles
    FileKind.PDF -> HripsIcons.FilePdf
    FileKind.DOC -> HripsIcons.FileDoc
    FileKind.SHEET -> HripsIcons.Table
    FileKind.SLIDES -> HripsIcons.Slides
    FileKind.BOOK -> HripsIcons.Book
    FileKind.APK -> HripsIcons.Android
    FileKind.PROGRAM -> HripsIcons.AppWindow
    FileKind.EXTENSION -> HripsIcons.Puzzle
    FileKind.ARCHIVE -> HripsIcons.Archive
    FileKind.DISK -> HripsIcons.Disc
    FileKind.TORRENT -> HripsIcons.Magnet
    FileKind.CODE -> HripsIcons.Code
    FileKind.FONT -> HripsIcons.Font
    FileKind.DESIGN -> HripsIcons.Design
    FileKind.MODEL -> HripsIcons.Model
    FileKind.OTHER -> HripsIcons.File
}
