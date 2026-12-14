package app.allbooks

import android.content.Context
import app.allbooks.net.Net
import app.allbooks.net.NetSettings
import java.io.File
import java.nio.charset.Charset
import okhttp3.Request

/**
 * SamLib («Журнал Самиздат», samlib.ru) — HTML-адаптер, не OPDS.
 * Експеримент у гілці experiment/samlib; ТЗ і дослідження — docs/samlib/.
 *
 * Сайт у windows-1251. Текст твору — між маркерами Section Begins/Ends,
 * абзаци починаються з <br>&emsp;. Списки творів: жанри/автор — блоки
 * <DL>, новинки/рейтинги — табличні рядки.
 */
data class SamlibWork(
    val title: String,
    val author: String,
    val workUrl: String,
    val authorUrl: String,
    val info: String = "",
    val annotation: String = ""
)

object Samlib {
    const val BASE = "https://samlib.ru"

    // Жанри з головної сторінки (N у /janr/index_janr_N-1.shtml).
    val GENRES: List<Pair<Int, String>> = listOf(
        1 to "Фантастика", 24 to "Фэнтези", 2 to "Детектив",
        25 to "Приключения", 12 to "Любовный роман", 22 to "Киберпанк",
        35 to "Фанфик", 5 to "Проза", 4 to "Поэзия", 30 to "Хоррор",
        17 to "Мистика", 8 to "Юмор", 16 to "Сказки", 29 to "Детская",
        26 to "История", 19 to "Мемуары", 13 to "Религия",
        14 to "Эзотерика", 15 to "Философия", 11 to "Публицистика",
        28 to "Политика", 9 to "Критика", 23 to "Литобзор",
        6 to "Драматургия", 27 to "Байки", 10 to "Переводы",
        36 to "AI-Generated"
    )

    fun genreUrl(n: Int, page: Int = 1) = "$BASE/janr/index_janr_$n-$page.shtml"
    const val NEW_URL = "$BASE/long.shtml"
    const val TOP_URL = "$BASE/rating/top40/"
    const val SEARCH_URL = "$BASE/cgi-bin/seek"

    private val CP1251: Charset = Charset.forName("windows-1251")
    private const val MAX_PAGE_BYTES = 8 * 1024 * 1024

    /** Завантажує сторінку SamLib наявним клієнтом (проксі/DoH без змін). */
    fun fetchHtml(
        settings: NetSettings,
        url: String,
        charset: Charset = CP1251
    ): String {
        require(isSamlibUrl(url)) { "not samlib: $url" }
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "BookMriya/2.0 (Android)")
            .build()
        Net.buildClient(settings).newCall(req).execute().use { resp ->
            if (!isSamlibUrl(resp.request.url.toString())) {
                throw java.io.IOException("redirect off samlib")
            }
            if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code}")
            val input = resp.body?.byteStream()
                ?: throw java.io.IOException("empty body")
            val buf = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                buf.write(chunk, 0, n)
                if (buf.size() > MAX_PAGE_BYTES) break
            }
            val bytes = buf.toByteArray()
            if (bytes.size > MAX_PAGE_BYTES) {
                throw java.io.IOException("page too large")
            }
            AppLog.d("GET $url -> ${resp.code}")
            return String(bytes, charset)
        }
    }

    fun isSamlibUrl(url: String): Boolean = try {
        val u = java.net.URL(url)
        (u.protocol == "https" || u.protocol == "http") &&
            (u.host == "samlib.ru" || u.host.endsWith(".samlib.ru"))
    } catch (e: Exception) {
        false
    }

    private fun abs(href: String, baseUrl: String): String = try {
        java.net.URL(java.net.URL(baseUrl), href).toString()
    } catch (e: Exception) {
        href
    }

    private fun clean(html: String): String = html
        .replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ")
        .replace("&quot;", "\"")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace(Regex("\\s+"), " ")
        .trim()

    /**
     * Списки <DL>: жанри (автор + твір) і сторінка автора (лише твір,
     * автор відомий з контексту — передається параметрами).
     */
    fun parseDlWorks(
        html: String,
        baseUrl: String,
        fallbackAuthor: String = "",
        fallbackAuthorUrl: String = ""
    ): List<SamlibWork> {
        val out = mutableListOf<SamlibWork>()
        val seen = mutableSetOf<String>()
        for (block in html.split(Regex("(?i)<DL>")).drop(1)) {
            val end = block.indexOf("</DL>", ignoreCase = true)
            val b = if (end >= 0) block.substring(0, end) else block
            // Твір: посилання на .shtml з <b>назвою</b>
            val work = Regex(
                """(?is)<a\s+href="?([^"\s>]+\.shtml)"?[^>]*>\s*<b>(.*?)</b>"""
            ).find(b) ?: continue
            val workHref = work.groupValues[1]
            if (workHref.contains("index") || workHref.contains("about") ||
                workHref.contains("stat")
            ) continue
            val workUrl = abs(workHref, baseUrl)
            if (!seen.add(workUrl)) continue
            // Автор: посилання /<літера>/<автор>[/] перед твором
            val authorMatch = Regex(
                """(?is)<a\s+href="?(/[a-z]/[a-z0-9_\-]+)/?"?[^>]*>(.*?)</a>"""
            ).find(b.substring(0, work.range.first))
            val author = authorMatch?.let { clean(it.groupValues[2]) }
                ?: fallbackAuthor
            val authorUrl = authorMatch?.let { abs(it.groupValues[1] + "/", baseUrl) }
                ?: fallbackAuthorUrl
            val info = Regex("""(?is)<small>(.*?)</small>""").find(b)
                ?.let { clean(it.groupValues[1].replace(Regex("(?is)<a.*?</a>"), "")) }
                ?: ""
            val annotation = Regex("""(?is)<DD>(.*)""").find(b)
                ?.let { clean(it.groupValues[1]) } ?: ""
            out += SamlibWork(
                title = clean(work.groupValues[2]),
                author = author,
                workUrl = workUrl,
                authorUrl = authorUrl,
                info = info,
                annotation = annotation
            )
        }
        return out
    }

    /** Табличні списки: новинки (/long.shtml) і рейтинги (/rating/top40/). */
    fun parseTableWorks(html: String, baseUrl: String): List<SamlibWork> {
        val out = mutableListOf<SamlibWork>()
        val seen = mutableSetOf<String>()
        val rowRe = Regex(
            """(?is)<a\s+href="?(/[a-z]/[a-z0-9_\-]+/[a-z0-9_\-]+\.shtml)"?[^>]*>(.*?)</a>""" +
                """(.*?)<a\s+href="?(/[a-z]/[a-z0-9_\-]+/(?:indexdate|indexvote)\.shtml)"?[^>]*>(.*?)</a>(.*?)</tr>"""
        )
        for (m in rowRe.findAll(html)) {
            val workUrl = abs(m.groupValues[1], baseUrl)
            if (workUrl.contains("/about.shtml")) continue
            if (!seen.add(workUrl)) continue
            val small = Regex("""(?is)<small>(.*?)</small>""")
                .find(m.groupValues[3])?.let { clean(it.groupValues[1]) } ?: ""
            // Хвостові комірки рядка: час у новинках, оцінка/голоси в Top40
            val tail = Regex("""(?is)<td[^>]*>(.*?)</td>""")
                .findAll(m.groupValues[6])
                .map { clean(it.groupValues[1]) }
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            val info = listOf(small, tail)
                .filter { it.isNotBlank() }.joinToString(" · ")
            out += SamlibWork(
                title = clean(m.groupValues[2]).trim('"'),
                author = clean(m.groupValues[5]),
                workUrl = workUrl,
                authorUrl = abs(
                    m.groupValues[4].substringBeforeLast('/') + "/", baseUrl
                ),
                info = info
            )
        }
        return out
    }


    /**
     * URL пошуку SamLib: cgi-bin/seek, як у SITracker — самого
     * FIND замало, потрібні PLACE=index&JANR=0&TYPE=0&PAGE=1
     * (перевірено живим запитом 14.12.2026: без них «не найдена
     * информация» навіть для відомого автора). Запит і відповідь — windows-1251, як і статичні сторінки
     * (перевірено живим запитом 14.12.2026: «литрпг» і «Панкеева»
     * дають результати саме у windows-1251; KOI8-R дає порожню
     * сторінку і кракозябри при декодуванні відповіді).
     */
    fun searchUrl(query: String): String =
        "$BASE/cgi-bin/seek?DIR=&FIND=" +
            java.net.URLEncoder.encode(query.trim(), "windows-1251") +
            "&PLACE=index&JANR=0&TYPE=0&PAGE=1"

    /** Пошук одним викликом: запит і відповідь — windows-1251. */
    fun fetchSearchResults(
        settings: NetSettings,
        query: String
    ): List<SamlibWork> {
        val url = searchUrl(query)
        val html = fetchHtml(settings, url)
        return parseSearchResults(html, url)
    }

    /**
     * Результати пошуку: спершу звичайні блоки <DL> (як жанри),
     * якщо їх нема — загальний скан посилань на твори
     * /<літера>/<автор>/<твір>.shtml з автором перед твором.
     */
    fun parseSearchResults(html: String, baseUrl: String): List<SamlibWork> {
        val dl = parseDlWorks(html, baseUrl)
        if (dl.isNotEmpty()) return dl
        val out = mutableListOf<SamlibWork>()
        val seen = mutableSetOf<String>()
        val workRe = Regex(
            """(?is)<a\s+href="?(/[a-zа-яё]/[a-z0-9_\-]+/[a-z0-9_\-]+\.shtml)"?[^>]*>(.*?)</a>"""
        )
        val authorRe = Regex(
            """(?is)<a\s+href="?(/[a-zа-яё]/[a-z0-9_\-]+)/?"?[^>]*>(.*?)</a>"""
        )
        var lastAuthor = ""
        var lastAuthorUrl = ""
        var pos = 0
        while (pos < html.length) {
            val w = workRe.find(html, pos) ?: break
            val a = authorRe.find(html, pos)
            if (a != null && a.range.first < w.range.first) {
                lastAuthor = clean(a.groupValues[2])
                lastAuthorUrl = abs(a.groupValues[1] + "/", baseUrl)
                pos = a.range.last + 1
                continue
            }
            val workUrl = abs(w.groupValues[1], baseUrl)
            pos = w.range.last + 1
            if (workUrl.contains("/about.shtml") ||
                workUrl.contains("index") || !seen.add(workUrl)
            ) continue
            val authorUrl = abs(
                w.groupValues[1].substringBeforeLast('/') + "/", baseUrl
            )
            val tail = html.substring(
                w.range.last + 1,
                minOf(html.length, w.range.last + 401)
            )
            // Рядок результату: «• 134k», далі курсивом форма/жанр
            val tailText = clean(tail)
            val size = Regex("""•\s*(\d+k)""").find(tailText)
                ?.groupValues?.get(1)
            val genre = Regex("""Жанр:\s*([^\[•]+)""").find(tailText)
                ?.groupValues?.get(1)?.trim()
            val info = listOfNotNull(size, genre)
                .filter { it.isNotBlank() }.joinToString(" · ")
                .ifBlank {
                    Regex("""(?is)<small>(.*?)</small>""").find(tail)
                        ?.let { clean(it.groupValues[1]) } ?: ""
                }
            out += SamlibWork(
                title = clean(w.groupValues[2]).trim('"'),
                author = if (authorUrl == lastAuthorUrl) lastAuthor else "",
                workUrl = workUrl,
                authorUrl = authorUrl,
                info = info
            )
        }
        return out
    }

    /** Автор зі сторінки автора: <title>Самиздат/Ім'я. ...</title> */
    fun parseAuthorName(html: String): String {
        val title = Regex("""(?is)<title>(.*?)</title>""").find(html)
            ?.groupValues?.get(1) ?: return ""
        return clean(title)
            .removePrefix("Самиздат/")
            .substringBefore(". ")
            .trim()
    }

    /**
     * Текст твору: між Section Begins/Ends; абзаци — рядки після <br>,
     * &emsp; на початку прибирається. Повертає звичайний текст (UTF-8
     * файл для читалки), заголовок і автора — першими рядками.
     */
    fun parseWorkText(html: String, title: String, author: String): String? {
        val a = html.indexOf("<!--Section Begins-->")
        val b = html.indexOf("<!--Section Ends-->")
        var body = if (a >= 0 && b > a) {
            html.substring(a, b)
        } else {
            // Частина творів без Section-маркерів: текст після
            // коментаря «Собственно произведение» до підвалу сторінки
            val start = html.indexOf("Собственно произведение")
            if (start < 0) return null
            var rest = html.substring(start)
            val endMarks = listOf(
                "</noindex>", "Как попасть в этoт список",
                "<div align=center>"
            )
            val end = endMarks.map { rest.indexOf(it) }
                .filter { it > 0 }.minOrNull()
            if (end != null) rest = rest.substring(0, end)
            rest
        }
        body = body.replace(Regex("(?is)<script.*?</script>"), "")
        body = body.replace(Regex("(?i)<br\\s*/?>"), "\n")
        body = body.replace(Regex("(?is)</?(div|center|font|span)[^>]*>"), "")
        body = body.replace(Regex("(?i)</?i>"), "")
        body = body.replace(Regex("(?i)</?b>"), "")
        body = body.replace(Regex("<[^>]+>"), "")
        body = body
            .replace("&emsp;", "")
            .replace("&nbsp;", " ")
            .replace("&quot;", "\"")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace("&hellip;", "…")
        val lines = body.lines().map { it.trim() }
        val text = lines.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
        if (text.length < 100) return null
        return buildString {
            if (author.isNotBlank()) append(author).append("\n\n")
            if (title.isNotBlank()) append(title).append("\n\n")
            append(text)
        }
    }

    /**
     * API areader (його використовує SamLib Reader): структуровані дані
     * замість парсингу HTML. q=razdel — твори автора рядками
     * path|автор|назва|жанр|розмірКБ|дата|рейтинг|голоси|анотація|ts|.
     */
    fun authorPath(authorUrl: String): String =
        authorUrl.removePrefix("$BASE/").trim('/')

    fun parseRazdel(text: String): List<SamlibWork> =
        text.lineSequence().mapNotNull { line ->
            val f = line.split('|')
            if (f.size < 9 || f[0].isBlank()) return@mapNotNull null
            val path = f[0].trim()
            SamlibWork(
                title = f[2].trim(),
                author = f[1].trim(),
                authorUrl = "$BASE/" + path.substringBeforeLast('/') + "/",
                workUrl = "$BASE/$path.shtml",
                info = listOf(
                    f[4].trim().takeIf { it.isNotBlank() }?.plus("k"),
                    f[3].trim().takeIf { it.isNotBlank() },
                    f[5].trim().takeIf { it.isNotBlank() },
                    f[6].trim().takeIf { it.isNotBlank() }
                        ?.let { "Оценка: $it" }
                ).filterNotNull().joinToString(" · "),
                annotation = f[8].trim()
            )
        }.toList()

    /**
     * Твори автора зі звичайної сторінки автора (парсинг <DL>).
     * cgi-bin/areader не використовуємо: /cgi-bin заборонений
     * у robots.txt SamLib.
     */
    fun fetchAuthorWorks(settings: NetSettings, authorUrl: String):
        List<SamlibWork> {
        val html = fetchHtml(settings, authorUrl)
        return parseDlWorks(
            html, authorUrl,
            fallbackAuthor = parseAuthorName(html),
            fallbackAuthorUrl = authorUrl
        )
    }

    /** Файл твору в кеші застосунку: стабільне ім'я за URL. */
    fun workFile(context: Context, work: SamlibWork): File {
        val dir = File(context.filesDir, "samlib").apply { mkdirs() }
        val name = work.workUrl
            .removePrefix("$BASE/")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .removeSuffix(".shtml") + ".txt"
        return File(dir, name)
    }

    /**
     * Завантажує твір і зберігає TXT для наявної читалки.
     * Повертає файл; кидає IOException при збої/відсутності тексту.
     */
    fun downloadWork(
        context: Context,
        settings: NetSettings,
        work: SamlibWork
    ): File {
        val file = workFile(context, work)
        // Звичайна сторінка твору, текст між Section Begins/Ends;
        // cgi-bin/areader не використовуємо (robots.txt)
        val text = parseWorkText(
            fetchHtml(settings, work.workUrl), work.title, work.author
        ) ?: throw java.io.IOException("no text section")
        file.writeText(text, Charsets.UTF_8)
        AppLog.d("SamLib work saved: ${file.name} (${file.length()} bytes)")
        return file
    }
}

/** Автор у бібліотеці SamLib: відомі твори і позначені як нові. */
data class SamlibAuthor(
    val name: String,
    val url: String,
    val known: Set<String> = emptySet(),
    val fresh: Set<String> = emptySet()
)

/**
 * Бібліотека авторів SamLib у SharedPreferences.
 * Формат рядка: name\turl\tknown1,known2\tfresh1,fresh2
 */
object SamlibAuthors {
    private const val PREFS = "samlib_authors"
    private const val KEY = "authors"

    fun encode(list: List<SamlibAuthor>): String = list.joinToString("\n") {
        listOf(
            it.name.replace("\t", " ").replace("\n", " "),
            it.url,
            it.known.joinToString(","),
            it.fresh.joinToString(",")
        ).joinToString("\t")
    }

    fun decode(text: String): List<SamlibAuthor> =
        text.lineSequence().filter { it.isNotBlank() }.mapNotNull { line ->
            val f = line.split("\t")
            if (f.size < 2 || f[1].isBlank()) return@mapNotNull null
            SamlibAuthor(
                name = f[0],
                url = f[1],
                known = f.getOrNull(2)?.split(',')
                    ?.filter { it.isNotBlank() }?.toSet() ?: emptySet(),
                fresh = f.getOrNull(3)?.split(',')
                    ?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
            )
        }.toList()

    fun load(context: Context): List<SamlibAuthor> =
        decode(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY, "") ?: ""
        )

    fun save(context: Context, list: List<SamlibAuthor>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, encode(list)).apply()
    }
}
