package com.sambhavjain.filehub

import java.io.File
import java.text.DateFormat
import java.util.Date

enum class Kind { FOLDER, IMAGE, VIDEO, AUDIO, PDF, WORD, EXCEL, SHEET_OLD, PPT, TEXT, ARCHIVE, APK, OTHER }

private val IMG = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")
private val VID = setOf("mp4", "mkv", "webm", "3gp", "mov", "avi", "m4v", "ts")
private val AUD = setOf("mp3", "m4a", "aac", "wav", "ogg", "flac", "opus", "amr", "mid")
private val TXT = setOf("txt", "log", "md", "json", "xml", "html", "htm", "js", "kt", "java", "py", "ini", "cfg", "yml", "yaml", "css", "srt", "conf", "properties", "sh", "bat", "c", "cpp", "h", "rtf")
private val ARC = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz")

fun kindOf(ext: String): Kind = when (ext) {
    in IMG -> Kind.IMAGE
    in VID -> Kind.VIDEO
    in AUD -> Kind.AUDIO
    "pdf" -> Kind.PDF
    "docx", "doc" -> Kind.WORD
    "xlsx", "csv" -> Kind.EXCEL
    "xls" -> Kind.SHEET_OLD
    "ppt", "pptx" -> Kind.PPT
    in TXT -> Kind.TEXT
    in ARC -> Kind.ARCHIVE
    "apk" -> Kind.APK
    else -> Kind.OTHER
}

data class FileItem(
    val path: String, val name: String, val size: Long, val modified: Long,
    val isDir: Boolean, val childCount: Int = 0,
) {
    val file get() = File(path)
    val ext get() = name.substringAfterLast('.', "").lowercase()
    val kind get() = if (isDir) Kind.FOLDER else kindOf(ext)
}

fun formatSize(b: Long): String {
    if (b < 1024) return "$b B"
    val u = arrayOf("KB", "MB", "GB", "TB")
    var v = b / 1024.0
    var i = 0
    while (v >= 1024 && i < u.size - 1) { v /= 1024; i++ }
    return if (v >= 100) "%.0f %s".format(v, u[i]) else "%.1f %s".format(v, u[i])
}

fun formatDate(sec: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(sec * 1000))

fun mimeOf(name: String): String {
    val e = name.substringAfterLast('.', "").lowercase()
    return android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(e) ?: when (kindOf(e)) {
        Kind.TEXT -> "text/plain"; else -> "*/*"
    }
}

enum class Category(val title: String) {
    IMAGES("Images"), VIDEOS("Videos"), AUDIO("Audio"), DOCUMENTS("Documents"),
    DOWNLOADS("Downloads"), APPS("Apps"), ARCHIVES("Archives")
}
