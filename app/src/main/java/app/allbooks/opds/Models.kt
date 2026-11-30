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

    val format: String
        get() = when {
            type.contains("fb2") -> "fb2"
            type.contains("epub") -> "epub"
            type.contains("mobi") -> "mobi"
            type.contains("pdf") -> "pdf"
            type.contains("djvu") -> "djvu"
            else -> type.substringAfter('/', type)
        }
}