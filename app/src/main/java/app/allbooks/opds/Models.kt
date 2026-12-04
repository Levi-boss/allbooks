package app.allbooks.opds

data class Feed(
    val title: String,
    val entries: List<Entry>,
    val nextUrl: String?,
    val searchUrl: String?,
    val icon: String? = null
)

data class Author(
    val name: String,
    val uri: String
)

data class Entry(
    val id: String,
    val title: String,
    val authors: List<Author>,
    val summary: String,
    val links: List<Link>,
    val categories: List<String> = emptyList(),
    val language: String = "",
    val updated: String = ""
) {
    val isBook: Boolean get() = links.any { it.isAcquisition }
    val thumbnail: Link? get() = links.firstOrNull { it.isThumbnail }
    val navigation: Link? get() = links.firstOrNull { it.isNavigation }

    /** Рік з дати оновлення запису (наприклад, 2024). */
    val year: String? get() =
        updated.take(4).takeIf { it.length == 4 && it.all { c -> c.isDigit() } }

    /** Посилання «Всі книги серії» (Flibusta/CoolLib: /opds/sequencebooks/…). */
    val seriesLink: Link? get() = links.firstOrNull {
        it.type.contains("atom") &&
            (it.href.contains("sequence") ||
                it.title.contains("серии", ignoreCase = true) ||
                it.title.contains("series", ignoreCase = true))
    }
    val seriesName: String? get() {
        val t = seriesLink?.title ?: return null
        val quoted = t.substringAfter('"', "").substringBefore('"', "")
        if (quoted.isNotBlank()) return quoted
        return t.substringAfter("серии", t).let { it.substringAfter("series", it) }
            .trim().trim('"', '«', '»').ifBlank { null }
    }
    /** Номер книги в серії, якщо є в описі («Серия: … #1»). */
    val seriesNumber: String? get() =
        Regex("Серия:[^\\n]*#(\\d+)").find(summary)?.groupValues?.getOrNull(1)
}

data class Link(
    val href: String,
    val rel: String,
    val type: String,
    val title: String
) {
    val isAcquisition: Boolean get() = rel.startsWith("http://opds-spec.org/acquisition")
    val isThumbnail: Boolean
        get() = rel == "http://opds-spec.org/image/thumbnail" || rel == "x-stanza-cover-image-thumbnail"
    val isNavigation: Boolean
        get() = !isAcquisition && !isThumbnail && type.contains("atom+xml")

    /** Нормалізований формат для імені файлу, плашок і ліміту: тип може мати
     *  параметри ("text/plain; charset=utf-8") і верхній регістр
     *  ("APPLICATION/FB2+XML"), а невідомий тип — сміття після "/".
     *  text/plain — це txt: інакше файл зберігався як ".plain" і читалка
     *  його не відкривала. application/octet-stream не несе формату сам,
     *  тому береться розширення з URL (#81): каталоги часто віддають
     *  книги як octet-stream і покладаються на суфікс в адресі. */
    val format: String
        get() {
            val t = type.substringBefore(';').trim().lowercase()
            return when {
                t.contains("fb2") || t.contains("fictionbook") -> "fb2"
                t.contains("epub") -> "epub"
                t == "application/x-cbr" || t == "application/cbr" ||
                    t == "application/vnd.comicbook-rar" -> "cbr"
                t.contains("cbz") || t.contains("comicbook") -> "cbz"
                t == "application/x-rar-compressed" || t == "application/vnd.rar" -> "rar"
                // FB2/EPUB/CBZ are ZIP-based book formats; other ZIPs stay archives.
                t == "application/zip" || t == "application/x-zip-compressed" ||
                    t.endsWith("+zip") -> "zip"
                t == "application/gzip" || t == "application/x-gzip" -> "gz"
                t == "application/x-bzip2" -> "bz2"
                t == "application/vnd.amazon.ebook" -> "azw"
                t.contains("mobi") -> "mobi"
                t.contains("pdf") -> "pdf"
                t.contains("djvu") -> "djvu"
                t == "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
                t.contains("msword") -> "doc"
                t.contains("rtf") -> "rtf"
                t.contains("text/plain") || t.contains("txt") -> "txt"
                t == "application/octet-stream" -> hrefFormat() ?: "octetstream"
                else -> t.substringAfter('/')
                    .filter { it in 'a'..'z' || it in '0'..'9' || it == '.' }
                    .ifEmpty { "bin" }
            }
        }

    /** Розширення з адреси посилання (#81). Береться тільки суфікс шляху
     *  (без запиту і фрагмента); ".fb2.zip" дає "fb2", а не "zip".
     *  Повертає null, коли в адресі розширення немає або воно сміття. */
    private fun hrefFormat(): String? {
        val path = href.substringBefore('?').substringBefore('#').lowercase()
        if (path.endsWith(".fb2.zip")) return "fb2"
        val ext = path.substringAfterLast('.', "")
        if (ext.isEmpty() || ext.contains('/')) return null
        val clean = ext.filter { it in 'a'..'z' || it in '0'..'9' }
        if (clean.isEmpty() || clean != ext || clean.length > 10) return null
        return clean
    }
}