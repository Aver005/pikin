package ru.kiviuly.pikin.send

private const val LONGEST = 48

/** Имя файла для текста: заголовок, а без него первая непустая строка. */
fun noteTitle(subject: String?, text: String): String {
    val line = subject?.trim()?.ifEmpty { null } ?: text.lineSequence().map(String::trim).first(String::isNotEmpty)
    // Косая черта в ссылке не должна выглядеть папкой, а «https:» в имени ни к чему.
    val clean = line.removePrefix("https://").removePrefix("http://").replace(Regex("[\\\\/:*?\"<>|\\s]+"), " ").trim()
    if (clean.length <= LONGEST) return clean.ifEmpty { "Заметка" }
    return clean.take(LONGEST).substringBeforeLast(' ', clean.take(LONGEST)) + "…"
}
