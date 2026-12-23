package ru.kiviuly.pikin.docs

import java.io.File

/** Файл или папка в проводнике. */
data class Doc(
    val path: String,
    val name: String,
    val isFolder: Boolean,
    val size: Long,
    val changedAt: Long,
) {
    /** Отрицательный, чтобы не спутать со снимком: у тех номера из медиатеки, всегда положительные. */
    val id: Long = path.fold(-0x340d631b7bdddcdbL) { hash, char -> (hash xor char.code.toLong()) * 0x100000001b3L } or Long.MIN_VALUE

    val type get() = FileType.of(name)
    val file get() = File(path)
}

/** Вид файла. Цвета и подписи те же, что на доске компа. */
enum class FileType(val label: String, val color: Long, private val extensions: String) {
    Image("IMG", 0xFF8FD3F0, "jpg jpeg png webp gif heic heif avif bmp dng"),
    Video("VID", 0xFF8FD3F0, "mp4 mov mkv webm 3gp avi"),
    Pdf("PDF", 0xFFF2594B, "pdf"),
    Word("DOC", 0xFF4B8DF8, "doc docx odt rtf pages"),
    Sheet("XLS", 0xFF35B36B, "xls xlsx csv ods"),
    Slides("PPT", 0xFFF28A3C, "ppt pptx odp key"),
    Text("TXT", 0xFFB9B4C2, "txt md log"),
    Book("BOOK", 0xFFE0B48A, "epub fb2 mobi djvu"),
    Archive("ZIP", 0xFFD9B64A, "zip rar 7z tar gz"),
    App("APK", 0xFF7ED957, "apk apks xapk"),
    Sound("MP3", 0xFFC58CF5, "mp3 wav flac ogg m4a opus aac"),
    Code("</>", 0xFF4FC6D9, "json xml html js ts py kt yml sh"),
    Other("", 0xFF8F8A99, "");

    val list = extensions.split(' ').filter(String::isNotEmpty)

    companion object {
        private val byExtension = entries.flatMap { type -> type.list.map { it to type } }.toMap()

        /** Что считать документом в «Недавних». Код и журналы туда сыплют сами приложения. */
        val documents = listOf(Pdf, Word, Sheet, Slides, Text, Book, Archive, App, Sound)

        fun of(name: String) = byExtension[name.substringAfterLast('.', "").lowercase()] ?: Other
    }
}
