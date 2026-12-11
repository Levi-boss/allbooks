package app.allbooks

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.util.Xml
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.allbooks.net.NetSettings
import app.allbooks.opds.Entry
import app.allbooks.opds.Link
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream

/**
 * Вбудована читалка: FB2, EPUB і TXT.
 * Два режими: прокрутка списком блоків і сторінки (розбивка вимірюванням
 * тексту під поточний шрифт і розмір екрана). Розмір шрифту +/-, закладки,
 * зміст, виноски, запам'ятовування останньої позиції по книзі. Просто
 * і надійно: парсинг через XmlPullParser, без сторонніх залежностей.
 */

/** Завантажена книга, яку можна читати всередині застосунку. */
data class ReaderBook(
    val displayName: String,
    val fileName: String,
    val file: File? = null,
    val safUri: Uri? = null,
    val dmId: Long? = null,
    val size: Long = 0L
) {
    companion object {
        fun fromMyBook(b: MyBook): ReaderBook =
            ReaderBook(b.displayName, b.fileName, b.file, b.safUri, b.dmId, b.size)
    }
}

/** Посилання на виноску всередині абзацу: зміщення маркера в тексті,
 *  id примітки, текст маркера (напр., "[1]"). */
data class NoteRef(val offset: Int, val id: String, val label: String)

/** Блок тексту книги: заголовок або абзац. */
sealed interface Block {
    data class Heading(val text: String, val level: Int) : Block
    data class Para(val text: String, val notes: List<NoteRef> = emptyList()) : Block
}

/** Розібрана книга: блоки тексту + виноски (id → текст примітки). */
data class ParsedBook(val blocks: List<Block>, val notes: Map<String, String> = emptyMap())

/** Шматок блока на сторінці: індекс блока + діапазон символів. */
data class PagePiece(val blockIndex: Int, val start: Int, val end: Int)

/** Сторінка читалки: шматки блоків, що вміщуються на один екран. */
data class Page(val pieces: List<PagePiece>)

/** Налаштування тексту читалки: розмір шрифту, міжрядковий інтервал
 *  (додаток до розміру, sp), вирівнювання по ширині, шрифт із засічками.
 *  Один об'єкт і для вимірювання сторінок, і для рендеру — щоб рахунок
 *  сторінок не розходився з виглядом тексту. */
internal data class ReaderText(
    val fontSize: Float,
    val lineSpacing: Float = 8f,
    val justify: Boolean = false,
    val serif: Boolean = false
) {
    val fontFamily: FontFamily
        get() = if (serif) FontFamily.Serif else FontFamily.Default
    val textAlign: TextAlign
        get() = if (justify) TextAlign.Justify else TextAlign.Start

    // Без font padding і з Trim.Both висота тексту на екрані дорівнює
    // кількості рядків × lineHeight — точно як рахує paginate за повним
    // абзацом. Інакше кожен шматок абзацу вищий за рахунок (font padding
    // першого й останнього рядка шматка), сторінка переповнюється, і
    // останній рядок ріжеться знизу.
    private val platformStyle = PlatformTextStyle(includeFontPadding = false)
    private val lineHeightStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.Both
    )

    fun paraStyle(): TextStyle = TextStyle(
        fontSize = fontSize.sp,
        lineHeight = (fontSize + lineSpacing).sp,
        fontFamily = fontFamily,
        textAlign = textAlign,
        platformStyle = platformStyle,
        lineHeightStyle = lineHeightStyle
    )

    fun headingStyle(): TextStyle = TextStyle(
        fontSize = (fontSize + 4f).sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = fontFamily,
        platformStyle = platformStyle,
        lineHeightStyle = lineHeightStyle
    )
}

/**
 * Розбити блоки книги на сторінки за виміряною висотою рядків.
 * Межі сторінок — тільки між рядками; заголовок не розривається.
 * Маркер виноски не розривається між сторінками: кінець шматка
 * тягнеться до кінця маркера (у межах рядка; маркер коротший за рядок).
 */
internal fun paginate(
    blocks: List<Block>,
    measurer: TextMeasurer,
    text: ReaderText,
    textWidthPx: Int,
    textHeightPx: Float,
    density: Density
): List<Page> {
    val paraStyle = text.paraStyle()
    val headingStyle = text.headingStyle()
    val headingTopPx = with(density) { 16.dp.toPx() }
    val headingBottomPx = with(density) { 8.dp.toPx() }
    val paraBottomPx = with(density) { 12.dp.toPx() }
    val constraints = Constraints(maxWidth = textWidthPx)
    val pages = mutableListOf<Page>()
    var cur = mutableListOf<PagePiece>()
    var curH = 0f
    fun flush() {
        if (cur.isNotEmpty()) {
            pages.add(Page(cur.toList()))
            cur.clear()
            curH = 0f
        }
    }
    // Кінець шматка не розриває маркер виноски (у межах рядка).
    fun extendForNotes(block: Block.Para, end: Int, lineEnd: Int): Int {
        var e = end
        for (ref in block.notes) {
            val noteEnd = ref.offset + ref.label.length
            if (ref.offset < e && noteEnd > e) e = minOf(noteEnd, lineEnd)
        }
        return e
    }
    for ((bi, block) in blocks.withIndex()) {
        when (block) {
            is Block.Heading -> {
                if (block.text.isBlank()) continue
                val h = measurer.measure(block.text, headingStyle, constraints = constraints)
                    .size.height + headingTopPx + headingBottomPx
                if (cur.isNotEmpty() && curH + h > textHeightPx) flush()
                cur.add(PagePiece(bi, 0, block.text.length))
                curH += h
            }
            is Block.Para -> {
                if (block.text.isBlank()) continue
                val layout = measurer.measure(block.text, paraStyle, constraints = constraints)
                val heights = (0 until layout.lineCount).map {
                    layout.getLineBottom(it) - layout.getLineTop(it)
                }
                val split = splitParagraph(
                    heights, paraBottomPx, textHeightPx, curH, cur.isNotEmpty()
                )
                var pieceStart = 0
                var pieceStartLine = 0
                for (line in split.breaks) {
                    if (line > pieceStartLine) {
                        val end = extendForNotes(
                            block, layout.getLineEnd(line - 1),
                            layout.getLineEnd(line - 1)
                        )
                        cur.add(PagePiece(bi, pieceStart, end))
                        pieceStart = maxOf(layout.getLineStart(line), end)
                        pieceStartLine = line
                    }
                    flush()
                }
                if (pieceStartLine < layout.lineCount && pieceStart < block.text.length) {
                    cur.add(PagePiece(bi, pieceStart, block.text.length))
                }
                curH = split.endHeight
            }
        }
    }
    flush()
    return pages
}

/** Розбивка абзацу на сторінки: breaks — номери рядків, перед якими
 *  починається нова сторінка (рядок == початку шматка — абзац просто
 *  переходить на нову сторінку); endHeight — висота останньої сторінки
 *  після абзацу. Розрив можливий і тоді, коли абзац почав порожню
 *  сторінку: інакше довгий абзац ставав однією сторінкою і низ тексту
 *  був недоступний (сторінка не прокручується). Рядок, вищий за сторінку,
 *  лишається на ній сам (без нескінченного циклу). */
internal data class ParaSplit(val breaks: List<Int>, val endHeight: Float)

internal fun splitParagraph(
    lineHeights: List<Float>,
    lastLinePad: Float,
    pageHeight: Float,
    startHeight: Float,
    pageHasContent: Boolean
): ParaSplit {
    val breaks = mutableListOf<Int>()
    var curH = startHeight
    var hasContent = pageHasContent
    var pieceStartLine = 0
    var line = 0
    while (line < lineHeights.size) {
        val lh = lineHeights[line]
        val pad = if (line == lineHeights.lastIndex) lastLinePad else 0f
        if (curH + lh + pad > pageHeight && (hasContent || line > pieceStartLine)) {
            breaks.add(line)
            pieceStartLine = line
            curH = 0f
            hasContent = false
        } else {
            curH += lh + pad
            line++
        }
    }
    return ParaSplit(breaks, curH)
}

/** Перша сторінка, де є символ (blockIndex, charOffset); інакше —
 *  перша сторінка з цим блоком, далі — з наступним блоком, інакше 0. */
internal fun pageContaining(pages: List<Page>, blockIndex: Int, charOffset: Int): Int {
    pages.forEachIndexed { pi, page ->
        if (page.pieces.any {
                it.blockIndex == blockIndex && charOffset in it.start until it.end
            }
        ) return pi
    }
    pages.forEachIndexed { pi, page ->
        if (page.pieces.any { it.blockIndex == blockIndex }) return pi
    }
    pages.forEachIndexed { pi, page ->
        if (page.pieces.any { it.blockIndex > blockIndex }) return pi
    }
    return 0
}

/** Читання потоку з лімітом (захист від zip-бомб): null, якщо більше ліміту. */
internal fun InputStream.readBounded(limit: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (true) {
        val n = read(buf)
        if (n < 0) break
        if (out.size() + n > limit) return null
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

object Reader {
    /** Парсер для формату файлу; null — формат не підтримується.
     *  Єдине джерело правди для [supports] і [load]: якщо розширення
     *  підтримується, воно мусить мати парсер (і навпаки). Старі файли
     *  ".plain" (до виправлення text/plain) читаються як txt. */
    internal fun parserFor(fileName: String): ((InputStream) -> ParsedBook)? {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".fb2.zip") -> ::parseFb2Zip
            lower.endsWith(".fb2") -> ::parseFb2
            lower.endsWith(".epub") -> ::parseEpub
            lower.endsWith(".txt") -> ::parseTxt
            lower.endsWith(".plain") -> ::parseTxt
            else -> null
        }
    }

    fun supports(fileName: String): Boolean = parserFor(fileName) != null

    /** Ім'я файлу, яке застосунок дає при завантаженні (те саме, що в Downloads.start). */
    fun expectedFileName(entry: Entry, link: Link): String =
        Downloads.fileNameFor(entry, link)

    /** Карта «ім'я файлу → завантажена книга» (диск, SAF, DownloadManager). */
    fun downloadedMap(
        context: Context,
        settings: NetSettings,
        s: AppStrings
    ): Map<String, MyBook> =
        try {
            MyBooks.list(context, settings, s).associateBy { it.fileName }
        } catch (e: Exception) {
            emptyMap()
        }

    /**
     * Завантажені файли саме цієї книги: ключ — expectedFileName (з автором).
     * Старі завантаження мали ім'я лише з назви («Вибране.fb2»): такий файл
     * зараховуємо, тільки якщо автор у його метаданих збігається з автором
     * книги — інакше книга B з тією ж назвою відкривала б книгу A.
     * Читає файли/SAF/DownloadManager: викликати не на головному потоці.
     */
    fun downloadedFor(
        context: Context,
        settings: NetSettings,
        s: AppStrings,
        entry: Entry
    ): Map<String, MyBook> {
        val all = downloadedMap(context, settings, s)
        if (all.isEmpty()) return emptyMap()
        val out = mutableMapOf<String, MyBook>()
        for (link in entry.links) {
            if (!link.isAcquisition) continue
            val key = expectedFileName(entry, link)
            val exact = all[key]
            if (exact != null) {
                out[key] = exact
                continue
            }
            val legacy = Downloads.legacyFileNameFor(entry, link)
            if (legacy == key) continue
            val old = all[legacy] ?: continue
            val meta = try {
                MyBooks.loadMeta(context, old)
            } catch (e: Exception) {
                null
            }
            if (authorsMatch(meta?.author, entry.authors.map { it.name })) out[key] = old
        }
        return out
    }

    /** Чи той самий автор: спільне слово з 3+ літер (регістр, порядок
     *  «Ім'я Прізвище» / «Прізвище, Ім'я» і по батькові не важать).
     *  Невідомий автор файлу — не збіг. */
    internal fun authorsMatch(fileAuthor: String?, entryAuthors: List<String>): Boolean {
        if (fileAuthor.isNullOrBlank()) return false
        fun words(x: String) = x.lowercase().split(Regex("[^\\p{L}]+"))
            .filter { it.length >= 3 }.toSet()
        val fw = words(fileAuthor)
        return entryAuthors.any { a -> words(a).any { it in fw } }
    }

    /** Знайти завантажений файл для книги з каталогу (для кнопки «Читати»). */
    fun findDownloaded(
        entry: Entry,
        downloaded: Map<String, MyBook>
    ): ReaderBook? {
        if (downloaded.isEmpty()) return null
        for (link in entry.links) {
            if (!link.isAcquisition) continue
            val b = downloaded[expectedFileName(entry, link)] ?: continue
            if (!supports(b.fileName)) continue
            return ReaderBook.fromMyBook(b)
        }
        return null
    }

    fun openStream(context: Context, book: ReaderBook): InputStream? {
        return try {
            when {
                book.file != null -> FileInputStream(book.file)
                book.safUri != null -> context.contentResolver.openInputStream(book.safUri)
                book.dmId != null -> {
                    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                    val uri = dm.getUriForDownloadedFile(book.dmId) ?: return null
                    if (uri.scheme == "file") {
                        FileInputStream(File(uri.path ?: return null))
                    } else {
                        context.contentResolver.openInputStream(uri)
                    }
                }
                else -> null
            }
        } catch (e: Exception) {
            AppLog.d("Reader open failed: ${book.fileName}: ${e.message}")
            null
        }
    }

    /** Розпарсити книгу у блоки тексту і виноски; null — не вдалося відкрити/розпізнати. */
    suspend fun load(context: Context, book: ReaderBook): ParsedBook? =
        withContext(Dispatchers.IO) {
            try {
                val stream = openStream(context, book) ?: return@withContext null
                stream.use {
                    val parsed = parserFor(book.fileName)?.invoke(it)
                    if (parsed == null || parsed.blocks.isEmpty()) null else parsed
                }
            } catch (e: OutOfMemoryError) {
                // Велика книга: показати «не вдалося прочитати» замість краху.
                AppLog.d("Reader load OOM: ${book.fileName}")
                null
            } catch (e: Exception) {
                AppLog.d("Reader load failed: ${book.fileName}: ${e.message}")
                null
            }
        }

    // --- Підготовка XML-тексту: кодування з декларації, без DOCTYPE,
    // HTML-сутності (nbsp, mdash тощо), які XML-парсер не розуміє. ---

    private val HTML_ENTITIES = listOf(
        "&nbsp;" to "\u00A0",
        "&mdash;" to "—", "&ndash;" to "–",
        "&laquo;" to "«", "&raquo;" to "»",
        "&hellip;" to "…", "&copy;" to "©",
        "&reg;" to "®", "&trade;" to "™",
        "&sect;" to "§", "&deg;" to "°",
        "&times;" to "×", "&minus;" to "−",
        "&lsquo;" to "‘", "&rsquo;" to "’",
        "&ldquo;" to "“", "&rdquo;" to "”",
        "&bull;" to "•"
    )

    /** Кодування XML: спершу BOM / UTF-16 без BOM (перші байти «<?»),
     *  потім encoding="…" з декларації, інакше UTF-8. У UTF-16 декларація
     *  в ASCII-байтах не читається (між літерами нулі), тож без цього
     *  такий файл декодувався як UTF-8 і не відкривався. */
    internal fun xmlCharset(bytes: ByteArray): Charset {
        fun b(i: Int) = if (i < bytes.size) bytes[i].toInt() and 0xFF else -1
        when {
            b(0) == 0xEF && b(1) == 0xBB && b(2) == 0xBF -> return Charsets.UTF_8
            b(0) == 0xFF && b(1) == 0xFE -> return Charsets.UTF_16LE
            b(0) == 0xFE && b(1) == 0xFF -> return Charsets.UTF_16BE
            b(0) == 0x3C && b(1) == 0x00 && b(2) == 0x3F && b(3) == 0x00 -> return Charsets.UTF_16LE
            b(0) == 0x00 && b(1) == 0x3C && b(2) == 0x00 && b(3) == 0x3F -> return Charsets.UTF_16BE
        }
        val head = String(bytes.take(200).toByteArray(), Charsets.US_ASCII)
        val enc = Regex("encoding=[\"']([^\"']+)[\"']").find(head)
            ?.groupValues?.getOrNull(1) ?: "UTF-8"
        val charset = try {
            Charset.forName(enc)
        } catch (e: Exception) {
            Charsets.UTF_8
        }
        // Декларація «UTF-16» без BOM і без нулів на початку — не вірити їй.
        return if (charset.name().startsWith("UTF-16")) Charsets.UTF_8 else charset
    }

    internal fun cleanXml(bytes: ByteArray): String {
        var text = String(bytes, xmlCharset(bytes)).removePrefix("\uFEFF")
        text = text.replace(
            Regex("<!DOCTYPE[^\\[]*\\[[^\\]]*\\]>", RegexOption.DOT_MATCHES_ALL), ""
        )
        text = text.replace(Regex("<!DOCTYPE[^>]*>"), "")
        for ((from, to) in HTML_ENTITIES) text = text.replace(from, to)
        return text
    }

    /** Звідки брати XML-парсер; unit-тести (без android.*) підставляють свій. */
    internal var parserFactory: () -> XmlPullParser = { Xml.newPullParser() }

    /** Ім'я тега без префікса простору імен: «opf:item» → «item». */
    private fun XmlPullParser.localName(): String = name.substringAfter(':').lowercase()

    /** Атрибут без префікса або з будь-яким префіксом («opf:href»). */
    private fun XmlPullParser.attr(local: String): String? {
        getAttributeValue(null, local)?.let { return it }
        for (i in 0 until attributeCount) {
            if (getAttributeName(i).substringAfter(':') == local) return getAttributeValue(i)
        }
        return null
    }

    private fun newParser(text: String): XmlPullParser {
        val parser = parserFactory()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)), "UTF-8")
        return parser
    }

    /** Збирає заголовки й абзаци з подій парсера. */
    private class BlockCollector {
        val blocks = mutableListOf<Block>()
        private var buf: StringBuilder? = null
        private var kind = 0 // 0 — нічого, 1 — заголовок, 2 — абзац
        private var level = 1
        // Посилання на виноски поточного абзацу + початок маркера (<a>).
        private val refs = mutableListOf<NoteRef>()
        private var pendingNote: Pair<String, Int>? = null

        fun startHeading(level: Int) {
            flush()
            kind = 1
            this.level = level
            buf = StringBuilder()
        }

        fun startPara() {
            flush()
            kind = 2
            buf = StringBuilder()
        }

        fun text(t: String) {
            buf?.append(t)
        }

        fun br() {
            if (kind == 2) buf?.append('\n')
        }

        /** Роздільник між абзацами всередині <title>: заголовок із кількох
         *  <p> не злипається в одне слово (flush() наприкінці все обрізає). */
        fun titleSep() {
            if (kind == 1) buf?.append(' ')
        }

        /** Початок посилання на виноску: запам'ятати id і позицію маркера. */
        fun startNote(id: String) {
            if (kind != 2) return
            pendingNote = id to (buf?.length ?: 0)
        }

        /** Кінець посилання: маркер — текст між <a> і </a>. */
        fun endNote() {
            val (id, start) = pendingNote ?: return
            pendingNote = null
            val b = buf ?: return
            if (kind != 2 || b.length <= start) return
            val label = b.substring(start, b.length)
            if (label.isNotBlank()) refs.add(NoteRef(start, id, label))
        }

        fun flush() {
            val b = buf
            val k = kind
            buf = null
            kind = 0
            pendingNote = null
            val collected = refs.toList()
            refs.clear()
            if (b == null) return
            val raw = b.toString()
            val text = raw.trim()
            if (text.isEmpty()) return
            // Зміщення маркерів — відносно обрізаного тексту.
            val leading = raw.length - raw.trimStart().length
            if (k == 1) blocks.add(Block.Heading(text, level))
            else blocks.add(
                Block.Para(
                    text,
                    collected.map { it.copy(offset = (it.offset - leading).coerceAtLeast(0)) }
                )
            )
        }
    }

    // --- FB2: основний текст — з першого <body> без name="notes";
    // виноски — з <body name="notes"> (секції з id), посилання на них —
    // з <a l:href="#..."> у тексті. Заголовки — з <title>,
    // абзаци — з <p> і <v> (вірші). ---

    internal fun parseFb2(stream: InputStream): ParsedBook {
        val bytes = stream.readBounded(48 * 1024 * 1024) ?: return ParsedBook(emptyList())
        val parser = newParser(cleanXml(bytes))
        val out = BlockCollector()
        val notes = mutableMapOf<String, String>()
        var event = parser.eventType
        var inMainBody = false
        var inNotesBody = false
        var mainDone = false
        var sectionDepth = 0
        // Всередині <title>/<subtitle>: <p> там — рядки заголовка,
        // а не абзаци (інакше «Глава 1» стає звичайним абзацом
        // і не потрапляє в зміст, а там лишаються самі «***»).
        var inHeading = false
        // Поточна примітка: id + її абзаци (заголовок секції — першим рядком).
        var noteId: String? = null
        var noteParas: MutableList<String>? = null
        var noteBuf: StringBuilder? = null
        var noteSectionDepth = 0

        fun finishNote() {
            val id = noteId
            val paras = noteParas
            noteId = null
            noteParas = null
            noteBuf = null
            if (id.isNullOrBlank() || paras.isNullOrEmpty()) return
            notes[id] = paras.joinToString("\n\n")
        }

        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name.lowercase()
                    if (name == "body") {
                        val bodyName = parser.getAttributeValue(null, "name") ?: ""
                        inNotesBody = bodyName == "notes"
                        inMainBody = !inNotesBody && !mainDone
                        sectionDepth = 0
                        inHeading = false
                        noteSectionDepth = 0
                    } else if (inMainBody) {
                        when (name) {
                            "section" -> sectionDepth++
                            "title" -> {
                                inHeading = true
                                out.startHeading(sectionDepth.coerceIn(1, 3))
                            }
                            "subtitle" -> {
                                inHeading = true
                                out.startHeading(2)
                            }
                            "p", "v" -> if (inHeading) out.titleSep() else out.startPara()
                            "a" -> {
                                val href = parser.getAttributeValue(null, "l:href")
                                    ?: parser.getAttributeValue(null, "xlink:href")
                                if (href != null && href.startsWith("#") && href.length > 1) {
                                    out.startNote(href.substring(1))
                                }
                            }
                        }
                    } else if (inNotesBody) {
                        when (name) {
                            "section" -> {
                                noteSectionDepth++
                                if (noteSectionDepth == 1) {
                                    noteId = parser.getAttributeValue(null, "id")
                                    noteParas = mutableListOf()
                                }
                            }
                            "title", "p" -> if (noteId != null) noteBuf = StringBuilder()
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inMainBody) out.text(parser.text)
                    else if (inNotesBody && noteBuf != null) noteBuf!!.append(parser.text)
                }
                XmlPullParser.END_TAG -> {
                    val name = parser.name.lowercase()
                    if (name == "body") {
                        if (inMainBody) {
                            out.flush()
                            mainDone = true
                        }
                        if (inNotesBody) finishNote()
                        inMainBody = false
                        inNotesBody = false
                    } else if (inMainBody) {
                        when (name) {
                            "section" -> sectionDepth = (sectionDepth - 1).coerceAtLeast(0)
                            "title", "subtitle" -> {
                                inHeading = false
                                out.flush()
                            }
                            "p", "v" -> if (!inHeading) out.flush()
                            "a" -> out.endNote()
                        }
                    } else if (inNotesBody) {
                        when (name) {
                            "section" -> {
                                if (noteSectionDepth == 1) finishNote()
                                noteSectionDepth = (noteSectionDepth - 1).coerceAtLeast(0)
                            }
                            "title", "p" -> {
                                val t = noteBuf?.toString()?.trim().orEmpty()
                                noteBuf = null
                                if (t.isNotEmpty()) noteParas?.add(t)
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }
        out.flush()
        return ParsedBook(out.blocks, notes)
    }

    private fun parseFb2Zip(stream: InputStream): ParsedBook {
        ZipInputStream(stream).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                if (!e.isDirectory && e.name.lowercase().endsWith(".fb2")) {
                    return parseFb2(zip)
                }
                zip.closeEntry()
                e = zip.nextEntry
            }
        }
        return ParsedBook(emptyList())
    }

    // --- EPUB: container.xml → OPF (manifest + spine) → глави XHTML. ---

    // Текстові записи архіву: тільки їх читаємо в пам'ять. Картинки,
    // шрифти, CSS і медіа пропускаємо — інакше EPUB на 30+ МБ з
    // картинками вантажить всю пам'ять.
    // Пропускаємо за відомими «нетекстовими» розширеннями, а не беремо
    // за текстовими: глава може бути без розширення (href="chapter"),
    // а маніфест ще не прочитано (ZIP читається одним проходом).
    private val EPUB_BINARY_EXTS = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "tif", "tiff",
        "ttf", "otf", "woff", "woff2", "eot", "css",
        "mp3", "mp4", "m4a", "m4v", "ogg", "wav", "aac", "webm", "js"
    )

    private fun hasTextExtension(name: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(".xml") || lower.endsWith(".opf") ||
            lower.endsWith(".ncx") || lower.endsWith(".xhtml") ||
            lower.endsWith(".html") || lower.endsWith(".htm")
    }

    internal fun isEpubTextEntry(name: String): Boolean {
        val file = name.substringAfterLast('/').lowercase()
        if (file == "mimetype") return false
        val ext = file.substringAfterLast('.', "")
        return ext !in EPUB_BINARY_EXTS
    }

    internal fun parseEpub(stream: InputStream): ParsedBook {
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(stream).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                if (!e.isDirectory && isEpubTextEntry(e.name)) {
                    val data = zip.readBounded(16 * 1024 * 1024)
                    when {
                        data != null -> entries[e.name] = data
                        // Завеликий запис без текстового розширення (шрифт,
                        // медіа з чужим розширенням) — пропустити, не валити книгу.
                        !hasTextExtension(e.name) -> {}
                        else -> return ParsedBook(emptyList())
                    }
                }
                zip.closeEntry()
                e = zip.nextEntry
            }
        }
        val container = entries["META-INF/container.xml"] ?: return ParsedBook(emptyList())
        val rootPath = rootfilePath(container) ?: return ParsedBook(emptyList())
        val opfDir = rootPath.substringBeforeLast('/', "")
        val opf = entries[rootPath] ?: return ParsedBook(emptyList())
        val (manifest, spine) = parseOpf(opf)
        val blocks = mutableListOf<Block>()
        for (id in spine) {
            val item = manifest[id] ?: continue
            val href = item.first
            val isXhtml = item.second == "application/xhtml+xml" ||
                href.endsWith(".xhtml", ignoreCase = true) ||
                href.endsWith(".htm", ignoreCase = true) ||
                href.endsWith(".html", ignoreCase = true)
            if (!isXhtml) continue
            val bytes = entries[resolvePath(opfDir, href)]
                ?: entries[resolvePath(opfDir, Uri.decode(href))]
                ?: continue
            blocks.addAll(parseXhtml(bytes))
        }
        return ParsedBook(blocks)
    }

    private fun rootfilePath(containerBytes: ByteArray): String? {
        val parser = newParser(cleanXml(containerBytes))
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.localName() == "rootfile") {
                return parser.attr("full-path")
            }
            event = parser.next()
        }
        return null
    }

    private fun parseOpf(opfBytes: ByteArray): Pair<Map<String, Pair<String, String>>, List<String>> {
        val manifest = mutableMapOf<String, Pair<String, String>>()
        val spine = mutableListOf<String>()
        val parser = newParser(cleanXml(opfBytes))
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                // Префікси (opf:item, opf:itemref) — частий варіант OPF.
                when (parser.localName()) {
                    "item" -> {
                        val id = parser.attr("id")
                        val href = parser.attr("href")
                        val type = parser.attr("media-type") ?: ""
                        if (id != null && href != null) manifest[id] = href to type
                    }
                    "itemref" -> {
                        parser.attr("idref")?.let { spine.add(it) }
                    }
                }
            }
            event = parser.next()
        }
        return manifest to spine
    }

    private fun resolvePath(base: String, href: String): String {
        val clean = href.substringBefore('#').substringBefore('?')
        val parts = mutableListOf<String>()
        if (!clean.startsWith("/") && base.isNotEmpty()) parts.addAll(base.split('/'))
        for (seg in clean.split('/')) {
            when (seg) {
                "", "." -> {}
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(seg)
            }
        }
        return parts.joinToString("/")
    }

    private fun headingLevel(name: String): Int? {
        if (name.length == 2 && name[0] == 'h' && name[1] in '1'..'6') {
            return name[1].digitToInt()
        }
        return null
    }

    private fun isXhtmlBlock(name: String): Boolean =
        headingLevel(name) != null || name == "p" || name == "div" ||
            name == "li" || name == "blockquote"

    internal fun parseXhtml(bytes: ByteArray): List<Block> {
        val parser = newParser(cleanXml(bytes))
        val out = BlockCollector()
        var event = parser.eventType
        var inHead = false
        var skipDepth = 0 // всередині <script> або <style>
        // Глибина відкритих блочних тегів: після </p> всередині <div>
        // текст div продовжується новим абзацом, а не губиться.
        var blockDepth = 0
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val name = parser.localName()
                    if (skipDepth == 0 && !inHead && isXhtmlBlock(name)) blockDepth++
                    when {
                        name == "head" -> inHead = true
                        name == "script" || name == "style" -> skipDepth++
                        skipDepth > 0 || inHead -> {}
                        name == "br" -> out.br()
                        headingLevel(name) != null -> out.startHeading(headingLevel(name)!!)
                        // Блочні теги без <p> всередині (div, li, blockquote)
                        // теж дають абзац, інакше книга виходить порожньою.
                        name == "p" || name == "div" || name == "li" ||
                            name == "blockquote" -> out.startPara()
                    }
                }
                XmlPullParser.TEXT -> if (skipDepth == 0 && !inHead) out.text(parser.text)
                XmlPullParser.END_TAG -> {
                    val name = parser.localName()
                    when {
                        name == "head" -> inHead = false
                        name == "script" || name == "style" ->
                            skipDepth = (skipDepth - 1).coerceAtLeast(0)
                        skipDepth > 0 || inHead -> {}
                        isXhtmlBlock(name) -> {
                            out.flush()
                            blockDepth = (blockDepth - 1).coerceAtLeast(0)
                            // Зовнішній блок ще відкритий: його решта тексту —
                            // окремий абзац («<div>До<p>…</p>Після</div>»).
                            if (blockDepth > 0) out.startPara()
                        }
                    }
                }
            }
            event = parser.next()
        }
        out.flush()
        return out.blocks
    }

    // --- TXT: абзаци розділені порожніми рядками; перенесені рядки зливаються. ---

    private fun parseTxt(stream: InputStream): ParsedBook {
        // Спершу суворий UTF-8; якщо не декодується — windows-1251
        // (часта для кирилиці), інакше текст нечитабельний.
        val bytes = stream.readBounded(48 * 1024 * 1024) ?: return ParsedBook(emptyList())
        val text = try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            String(bytes, Charset.forName("windows-1251"))
        }
        val blocks = mutableListOf<Block>()
        val cur = StringBuilder()
        fun flush() {
            val t = cur.toString().trim()
            cur.clear()
            if (t.isNotEmpty()) blocks.add(Block.Para(t))
        }
        for (line in text.lines()) {
            if (line.isBlank()) {
                flush()
            } else {
                if (cur.isNotEmpty()) cur.append(' ')
                cur.append(line.trim())
            }
        }
        flush()
        return ParsedBook(blocks)
    }
}

/** Розмір шрифту читалки і остання позиція по книзі (SharedPreferences). */
object ReaderStore {
    private const val PREFS = "reader"

    fun fontSize(c: Context): Float =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat("font_sp", 18f)

    fun saveFontSize(c: Context, size: Float) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat("font_sp", size).apply()
    }

    /** Міжрядковий інтервал читалки: додаток до розміру шрифту (sp). */
    fun lineSpacing(c: Context): Float =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat("line_spacing", 8f)

    fun saveLineSpacing(c: Context, v: Float) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat("line_spacing", v).apply()
    }

    /** Бокові поля тексту читалки (dp). */
    fun margin(c: Context): Int =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("margin_dp", 20)

    fun saveMargin(c: Context, v: Int) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("margin_dp", v).apply()
    }

    /** Вирівнювання тексту читалки по ширині. */
    fun justify(c: Context): Boolean =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("justify", false)

    fun saveJustify(c: Context, on: Boolean) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("justify", on).apply()
    }

    /** Шрифт із засічками у читалці. */
    fun serif(c: Context): Boolean =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("serif", false)

    fun saveSerif(c: Context, on: Boolean) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("serif", on).apply()
    }

    // Ключ позиції: ім'я файлу + розмір, якщо відомий. Дві різні книги
    // з однаковим іменем більше не ділять одну позицію. Розмір береться
    // з книги (SAF і DownloadManager файлу не мають), файл — запасний шлях.
    private fun posKey(book: ReaderBook): String {
        val size = book.size.takeIf { it > 0 }
            ?: book.file?.takeIf { it.exists() }?.length()?.takeIf { it > 0 }
        return "pos_" + book.fileName + (size?.let { "_$it" } ?: "")
    }

    fun position(c: Context, book: ReaderBook): Pair<Int, Int> {
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = posKey(book)
        var raw = prefs.getString(key, null)
        if (raw == null) {
            // Старий ключ без розміру (SAF/DM книги до цього виправлення).
            val oldKey = "pos_" + book.fileName
            raw = prefs.getString(oldKey, null)
            if (raw != null && oldKey != key) {
                prefs.edit().putString(key, raw).remove(oldKey).apply()
            }
        }
        if (raw == null) return 0 to 0
        val parts = raw.split(':')
        val index = parts.getOrNull(0)?.toIntOrNull() ?: 0
        val offset = parts.getOrNull(1)?.toIntOrNull() ?: 0
        return index.coerceAtLeast(0) to offset.coerceAtLeast(0)
    }

    fun savePosition(c: Context, book: ReaderBook, index: Int, offset: Int) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(posKey(book), "$index:$offset").apply()
    }

    /** Закладка читалки: індекс блока + короткий уривок його тексту. */
    data class Bookmark(val index: Int, val snippet: String)

    // Ключ закладок: ім'я файлу + розмір, якщо відомий, — як у позицій.
    // Дві різні книги з однаковим іменем більше не ділять закладки.
    private fun bmKey(book: ReaderBook): String {
        val size = book.size.takeIf { it > 0 }
            ?: book.file?.takeIf { it.exists() }?.length()?.takeIf { it > 0 }
        return "bm_" + book.fileName + (size?.let { "_$it" } ?: "")
    }

    private fun readMarks(c: Context, key: String): List<Bookmark> {
        val raw = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(key, null) ?: return emptyList()
        return raw.split('\u0001').mapNotNull { entry ->
            val parts = entry.split('\u001F')
            val index = parts.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null
            Bookmark(index, parts.getOrNull(1) ?: "")
        }.sortedBy { it.index }
    }

    // Закладки книги = записи "індекс\u001Fуривок", розділені \u0001.
    // Уривок — перші 60 символів, без службових знаків. Старі закладки
    // за ключем без розміру переносяться на новий ключ при першому читанні.
    fun bookmarks(c: Context, book: ReaderBook): List<Bookmark> {
        val key = bmKey(book)
        val marks = readMarks(c, key)
        if (marks.isNotEmpty()) return marks
        val oldKey = "bm_" + book.fileName
        if (oldKey == key) return emptyList()
        val old = readMarks(c, oldKey)
        if (old.isEmpty()) return emptyList()
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(key, serializeMarks(old)).remove(oldKey).apply()
        return old
    }

    /** Додати/прибрати закладку на блок; повертає true, якщо тепер є. */
    fun toggleBookmark(c: Context, book: ReaderBook, index: Int, snippet: String): Boolean {
        val clean = snippet.replace(Regex("[\u0001\u001F\n\r]+"), " ").trim().take(60)
        val cur = bookmarks(c, book).toMutableList()
        val exists = cur.any { it.index == index }
        if (exists) cur.removeAll { it.index == index }
        else cur.add(Bookmark(index, clean))
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(bmKey(book), serializeMarks(cur)).apply()
        return !exists
    }

    private fun serializeMarks(marks: List<Bookmark>): String =
        marks.sortedBy { it.index }
            .joinToString("\u0001") { "${it.index}\u001F${it.snippet}" }

    /** Усі позиції читання («pos_...» → «індекс:зсув», «page_...» → номер
     *  сторінки) — для резервної копії. */
    fun allPositions(c: Context): Map<String, String> {
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.all.mapNotNull { (k, v) ->
            when {
                k.startsWith("pos_") && v is String -> k to v
                k.startsWith("page_") && v is Int -> k to v.toString()
                else -> null
            }
        }.toMap()
    }

    /** Усі закладки читалки (ім'я файлу → список) — для резервної копії. */
    fun allBookmarks(c: Context): Map<String, List<Bookmark>> {
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.all.keys.mapNotNull { k ->
            if (!k.startsWith("bm_")) null
            else k.removePrefix("bm_") to readMarks(c, k)
        }.toMap()
    }

    /** Записати позиції, закладки і останню книгу з копії
     * (імпортовані перемагають). */
    fun importReader(
        c: Context,
        positions: Map<String, String>,
        bookmarks: Map<String, List<Bookmark>>,
        lastRead: Pair<String, String>?
    ) {
        val edit = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        positions.forEach { (k, v) ->
            if (k.startsWith("pos_")) edit.putString(k, v)
            else if (k.startsWith("page_")) {
                edit.putInt(k, v.toIntOrNull() ?: 0)
            }
        }
        bookmarks.forEach { (file, marks) ->
            edit.putString("bm_$file", serializeMarks(marks))
        }
        if (lastRead != null) {
            edit.putString("last_file", lastRead.first)
            edit.putString("last_name", lastRead.second)
        }
        edit.apply()
    }

    /** Остання відкрита книга (ім'я файлу + назва) — для «Продовжити читання». */
    fun lastRead(c: Context): Pair<String, String>? {
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val file = prefs.getString("last_file", null) ?: return null
        val name = prefs.getString("last_name", null) ?: return null
        return file to name
    }

    fun saveLastRead(c: Context, book: ReaderBook) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("last_file", book.fileName)
            .putString("last_name", book.displayName).apply()
    }

    fun clearLastRead(c: Context) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove("last_file").remove("last_name").apply()
    }

    /** Фон читалки: day, night, eink, paper, sepia. Одночасно тільки один.
     *  Старі прапорці night/eink читаються як міграція, якщо ключа theme ще нема. */
    fun theme(c: Context): String {
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString("theme", null)?.let { return it }
        return when {
            prefs.getBoolean("eink", false) -> "eink"
            prefs.getBoolean("night", false) -> "night"
            else -> "day"
        }
    }

    fun saveTheme(c: Context, theme: String) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("theme", theme).apply()
    }

    /** Нічний режим читалки: чорний фон, тьмяний текст. */
    fun night(c: Context): Boolean = theme(c) == "night"

    fun saveNight(c: Context, on: Boolean) {
        if (on) saveTheme(c, "night")
        else if (theme(c) == "night") saveTheme(c, "day")
    }

    /** E-Ink режим читалки: білий фон, чорний текст, без анімацій. */
    fun eink(c: Context): Boolean = theme(c) == "eink"

    fun saveEink(c: Context, on: Boolean) {
        if (on) saveTheme(c, "eink")
        else if (theme(c) == "eink") saveTheme(c, "day")
    }

    /** Посторінковий режим читалки (замість прокрутки). */
    fun paged(c: Context): Boolean =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("paged", false)

    fun savePaged(c: Context, on: Boolean) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("paged", on).apply()
    }

    // Ключ номера сторінки: ім'я файлу + розмір, якщо відомий, — як у позицій.
    private fun pageKey(book: ReaderBook): String {
        val size = book.size.takeIf { it > 0 }
            ?: book.file?.takeIf { it.exists() }?.length()?.takeIf { it > 0 }
        return "page_" + book.fileName + (size?.let { "_$it" } ?: "")
    }

    /** Номер поточної сторінки книги (0 — перша). */
    fun page(c: Context, book: ReaderBook): Int =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(pageKey(book), 0)

    fun savePage(c: Context, book: ReaderBook, page: Int) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(pageKey(book), page).apply()
    }
}

/** Один блок тексту (заголовок або абзац, цілий чи шматок [from, to)):
 *  той самий вигляд у режимі прокрутки і на сторінці. */
@Composable
private fun BlockContent(
    block: Block,
    from: Int,
    to: Int,
    text: ReaderText,
    textColor: Color,
    headingColor: Color,
    eink: Boolean,
    notes: Map<String, String>,
    onFootnote: (String, String) -> Unit
) {
    when (block) {
        is Block.Heading -> Text(
            block.text,
            style = text.headingStyle().copy(color = headingColor),
            modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
        )
        is Block.Para -> {
            val paraText = block.text.substring(from, to.coerceAtMost(block.text.length))
            // Відступ знизу — лише коли шматок закінчує абзац: рахунок
            // сторінок (paginate) рахує його тільки в кінці абзацу, інакше
            // сторінка, що обривається посеред абзацу, переповнюється на
            // 12dp і останній рядок ріжеться повзунком.
            val bottomPad = if (to >= block.text.length) 12.dp else 0.dp
            val visibleNotes = block.notes.filter {
                notes.containsKey(it.id) && it.offset in from until to
            }
            if (visibleNotes.isEmpty()) {
                Text(
                    paraText,
                    style = text.paraStyle().copy(color = textColor),
                    modifier = Modifier.padding(bottom = bottomPad)
                )
            } else {
                // Колір маркера читається ТУТ, а не всередині remember:
                // у лямбді remember @Composable-виклики заборонені.
                // В E-Ink — чорний: primary темної теми на білому
                // був би блідим.
                val accentColor = if (eink) Color.Black
                    else MaterialTheme.colorScheme.primary
                val annotated = remember(block, from, to, notes, accentColor) {
                    buildAnnotatedString {
                        append(paraText)
                        val accent = SpanStyle(color = accentColor)
                        for (ref in visibleNotes) {
                            val start = (ref.offset - from).coerceAtLeast(0)
                            val end = (ref.offset + ref.label.length - from)
                                .coerceAtMost(paraText.length)
                            if (start in 0 until end) {
                                addStyle(accent, start, end)
                                addStringAnnotation("footnote", ref.id, start, end)
                            }
                        }
                    }
                }
                ClickableText(
                    text = annotated,
                    style = text.paraStyle().copy(color = textColor),
                    modifier = Modifier.padding(bottom = bottomPad),
                    onClick = { offset ->
                        // Діапазон в 1 символ: запит [offset, offset)
                        // не знайшов би маркер при натисканні на його перший знак.
                        val end = (offset + 1).coerceAtMost(annotated.length)
                        annotated.getStringAnnotations(
                            "footnote", offset, end
                        ).firstOrNull()?.let { ann ->
                            notes[ann.item]?.let { noteText ->
                                // Заголовок листа — маркер, по якому натиснули.
                                val label = visibleNotes.firstOrNull {
                                    it.id == ann.item
                                }?.label ?: ann.item
                                onFootnote(label, noteText)
                            }
                        }
                    }
                )
            }
        }
    }
}

/** Прогрес читання: тонка смужка з підписом (сторінка або відсоток).
 *  Тап по смужці — виїжджає повзунок поверх тексту (висота рядка в
 *  розкладці не міняється, рахунок сторінок не стрибає); після переходу
 *  повзунок ховається назад у смужку. Рядок заввишки 28dp. */
@Composable
private fun ReaderProgress(
    value: Float,
    max: Float,
    label: (Float) -> String,
    eink: Boolean,
    textColor: Color,
    bgColor: Color,
    onSeek: (Float) -> Unit
) {
    var drag by remember { mutableStateOf<Float?>(null) }
    var expanded by remember { mutableStateOf(false) }
    val shown = (drag ?: value).coerceIn(0f, max)
    val accent = if (eink) Color.Black else MaterialTheme.colorScheme.primary
    val track = if (eink) Color(0xFFBDBDBD)
        else MaterialTheme.colorScheme.surfaceVariant
    Box(Modifier.fillMaxWidth().height(28.dp)) {
        Row(
            Modifier.fillMaxSize()
                .clickable { expanded = true }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.weight(1f).height(3.dp).background(track)
            ) {
                val fraction = if (max > 0f) shown / max else 0f
                Box(
                    Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f))
                        .fillMaxHeight().background(accent)
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(label(shown), fontSize = 14.sp, color = textColor)
        }
        if (expanded) {
            Row(
                Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth().height(44.dp)
                    .background(bgColor)
                    .clickable { expanded = false }
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Slider(
                    value = shown,
                    onValueChange = { drag = it },
                    onValueChangeFinished = {
                        drag?.let(onSeek)
                        drag = null
                        expanded = false
                    },
                    valueRange = 0f..max,
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent,
                        inactiveTrackColor = track
                    ),
                    modifier = Modifier.weight(1f).height(32.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(label(shown), fontSize = 14.sp, color = textColor)
            }
        }
    }
}

/** Екран читання: заголовки й абзаци списком, A- / A+ — розмір шрифту. */
@OptIn(ExperimentalMaterial3Api::class, FlowPreview::class, ExperimentalLayoutApi::class)
@Composable
fun ReaderScreen(s: AppStrings, book: ReaderBook, dark: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    var blocks by remember { mutableStateOf<List<Block>?>(null) }
    var notes by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    // Відкрита виноска: маркер (напр., "[1]") → текст примітки.
    var footnote by remember { mutableStateOf<Pair<String, String>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var fontSize by remember { mutableStateOf(ReaderStore.fontSize(context)) }
    var lineSpacing by remember { mutableStateOf(ReaderStore.lineSpacing(context)) }
    var margin by remember { mutableStateOf(ReaderStore.margin(context)) }
    var justify by remember { mutableStateOf(ReaderStore.justify(context)) }
    var serif by remember { mutableStateOf(ReaderStore.serif(context)) }
    val readerText = ReaderText(fontSize, lineSpacing, justify, serif)
    var theme by remember { mutableStateOf(ReaderStore.theme(context)) }
    // Верхня панель ховається дотиком по тексту (і знову показується):
    // анімацій у читалці нема, тому просто умовний topBar.
    var barsVisible by remember { mutableStateOf(true) }

    // На весь екран: схована верхня панель ховає і системні панелі —
    // лишається тільки текст і смужка прогресу. Свайп від краю тимчасово
    // показує системні панелі; вихід із читалки повертає їх.
    val view = LocalView.current
    LaunchedEffect(barsVisible) {
        val window = (context as? Activity)?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        if (barsVisible) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            val window = (context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val savedPos = remember(book) { ReaderStore.position(context, book) }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = savedPos.first,
        initialFirstVisibleItemScrollOffset = savedPos.second
    )
    var showSheet by remember { mutableStateOf(false) }
    var markList by remember { mutableStateOf<List<ReaderStore.Bookmark>>(emptyList()) }
    // Посторінковий режим: сторінки рахуються вимірюванням тексту
    // (TextMeasurer) під поточний шрифт і розмір екрана.
    var paged by remember { mutableStateOf(ReaderStore.paged(context)) }
    var pages by remember { mutableStateOf<List<Page>?>(null) }
    var pendingAnchor by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var restoredBook by remember { mutableStateOf<String?>(null) }
    val measurer = rememberTextMeasurer()
    val pagerState = rememberPagerState(pageCount = { pages?.size ?: 1 })

    // Заголовки книги (індекс блока + заголовок) — для змісту.
    val headings = remember(blocks) {
        blocks?.mapIndexedNotNull { index, block ->
            if (block is Block.Heading) index to block else null
        }.orEmpty()
    }
    // Перший блок поточної сторінки (або видимий блок у прокрутці) —
    // для закладки ★ і переходів зі змісту.
    val currentBlockIndex = if (paged) {
        pages?.getOrNull(pagerState.currentPage)?.pieces?.firstOrNull()?.blockIndex ?: 0
    } else {
        listState.firstVisibleItemIndex
    }
    // Чи є закладка на поточному видимому блоці.
    val currentBookmarked = markList.any { it.index == currentBlockIndex }

    // Кольори читалки за фоном. E-Ink — білий фон і чорний текст
    // (висококонтрастний); папір — #FAF6EE з м'яким текстом #3D382F,
    // сепія — #F4ECD8 з м'яким текстом #715A45;
    // перемикання і гортання — миттєві, без анімацій (у читалці їх і нема:
    // scrollToItem/scroll, жодного animateScrollToItem чи AnimatedVisibility).
    val bgColor = when (theme) {
        "eink" -> Color.White
        "night" -> Color.Black
        "paper" -> Color(0xFFFAF6EE)
        "sepia" -> Color(0xFFF4ECD8)
        else -> MaterialTheme.colorScheme.background
    }
    val textColor = when (theme) {
        "eink" -> Color.Black
        "night" -> Color(0xFFB0B0B0)
        "paper" -> Color(0xFF3D382F)
        "sepia" -> Color(0xFF715A45)
        else -> Color.Unspecified
    }
    val headingColor = when (theme) {
        "eink" -> Color.Black
        "night" -> Color(0xFFD0D0D0)
        "paper" -> Color(0xFF2A2620)
        "sepia" -> Color(0xFF5F4A38)
        else -> Color.Unspecified
    }
    val barColor = when (theme) {
        "eink", "paper", "sepia" -> bgColor
        "night" -> Color.Black
        else -> if (dark) Color(0xFF121212) else Color.White
    }
    // Значки й заголовок верхньої панелі: колір за фоном читалки.
    // Інакше при світлій темі застосунку і нічному фоні читалки значки
    // чорні на чорному (видно лише синю зірку закладки).
    val barContentColor = when (theme) {
        "eink", "night", "paper", "sepia" -> textColor
        else -> MaterialTheme.colorScheme.onSurface
    }
    val sheetColor = when (theme) {
        "eink", "paper", "sepia" -> bgColor
        "night" -> Color.Black
        else -> MaterialTheme.colorScheme.surface
    }

    fun savePosition() {
        if (paged) {
            // Сторінки ще не пораховані/не відновлені: pagerState стоїть
            // на 0, і збереження затерло б збережену сторінку.
            if (restoredBook != book.fileName) return
            ReaderStore.savePage(context, book, pagerState.currentPage)
        } else {
            ReaderStore.savePosition(
                context, book,
                listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset
            )
        }
    }

    // Перемкнути режим читання; позиція переноситься: у сторінки —
    // від поточного видимого блока, у прокрутку — до першого блока сторінки.
    fun setPaged(on: Boolean) {
        if (on == paged) return
        if (on) {
            ReaderStore.savePosition(
                context, book,
                listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset
            )
            pendingAnchor = listState.firstVisibleItemIndex to 0
            paged = true
            ReaderStore.savePaged(context, true)
        } else {
            val first = pages?.getOrNull(pagerState.currentPage)
                ?.pieces?.firstOrNull()?.blockIndex ?: 0
            if (restoredBook == book.fileName) {
                ReaderStore.savePage(context, book, pagerState.currentPage)
            }
            paged = false
            ReaderStore.savePaged(context, false)
            scope.launch { listState.scrollToItem(first, 0) }
        }
        showSheet = false
    }

    // Гучність гортає текст: вниз — на сторінку вперед, вгору — назад.
    fun scrollPage(down: Boolean) {
        if (paged) {
            val total = pages?.size ?: 1
            val target = (pagerState.currentPage + if (down) 1 else -1)
                .coerceIn(0, total - 1)
            scope.launch { pagerState.scrollToPage(target) }
            return
        }
        val page = listState.layoutInfo.viewportSize.height * 0.9f
        scope.launch {
            listState.scroll(MutatePriority.Default) {
                scrollBy(if (down) page else -page)
            }
        }
    }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    LaunchedEffect(pagerState, paged) {
        if (!paged) return@LaunchedEffect
        snapshotFlow { pagerState.currentPage }.collect { page ->
            // Перша подія — 0, ще до відновлення збереженої сторінки:
            // зберігаємо лише після того, як ефект розбивки її відновив.
            if (restoredBook == book.fileName) {
                ReaderStore.savePage(context, book, page)
            }
        }
    }

    // Режим прокрутки: позиція зберігається під час читання, а не лише
    // при виході — onDispose при згортанні не викликається, і вбитий
    // системою застосунок губив прогрес.
    LaunchedEffect(listState, paged) {
        if (paged) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .debounce(500)
            .collect { savePosition() }
    }

    LaunchedEffect(book) {
        val parsed = Reader.load(context, book)
        if (parsed == null || parsed.blocks.isEmpty()) {
            failed = true
        } else {
            blocks = parsed.blocks
            notes = parsed.notes
            markList = ReaderStore.bookmarks(context, book)
            ReaderStore.saveLastRead(context, book)
            if (savedPos.first >= parsed.blocks.size) {
                listState.scrollToItem(0, 0)
            }
        }
    }

    BackHandler { savePosition(); onBack() }
    DisposableEffect(Unit) { onDispose { savePosition() } }

    Scaffold(
        modifier = Modifier
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.VolumeDown -> { scrollPage(down = true); true }
                    Key.VolumeUp -> { scrollPage(down = false); true }
                    else -> false
                }
            },
        containerColor = bgColor,
        topBar = {
            // Однотипні значки з підказками (довгий дотик) замість суміші
            // слів і символів. Кнопки «E-Ink» на панелі більше нема — фон
            // E-Ink вибирається в листі «Зміст» разом з іншими фонами.
            if (barsVisible) {
                TopAppBar(
                    title = {
                        Text(book.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    navigationIcon = {
                        TooltipBox(
                            positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                            tooltip = { PlainTooltip { Text(s.back) } },
                            state = rememberTooltipState()
                        ) {
                            IconButton(onClick = { savePosition(); onBack() }) {
                                Icon(Icons.Filled.ArrowBack, contentDescription = s.back)
                            }
                        }
                    },
                    actions = {
                        TooltipBox(
                            positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                            tooltip = { PlainTooltip { Text(s.tableOfContents) } },
                            state = rememberTooltipState()
                        ) {
                            IconButton(onClick = { showSheet = true }) {
                                Icon(Icons.Filled.List, contentDescription = s.tableOfContents)
                            }
                        }
                        if (blocks != null) {
                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                                tooltip = { PlainTooltip { Text(s.bookmarks) } },
                                state = rememberTooltipState()
                            ) {
                                IconButton(onClick = {
                                    val items = blocks!!
                                    val idx = currentBlockIndex
                                        .coerceIn(0, items.lastIndex)
                                    val text = when (val b = items[idx]) {
                                        is Block.Heading -> b.text
                                        is Block.Para -> b.text
                                    }
                                    ReaderStore.toggleBookmark(context, book, idx, text)
                                    markList = ReaderStore.bookmarks(context, book)
                                }) {
                                    Icon(
                                        Icons.Filled.Star,
                                        contentDescription = s.bookmarks,
                                        tint = if (currentBookmarked) MaterialTheme.colorScheme.primary
                                            else LocalContentColor.current
                                    )
                                }
                            }
                        }
                        TooltipBox(
                            positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                            tooltip = { PlainTooltip { Text(s.readerBgNight) } },
                            state = rememberTooltipState()
                        ) {
                            IconButton(onClick = {
                                theme = if (theme == "night") "day" else "night"
                                ReaderStore.saveTheme(context, theme)
                            }) {
                                Icon(
                                    painter = painterResource(
                                        if (theme == "night") R.drawable.ic_sun
                                        else R.drawable.ic_moon
                                    ),
                                    contentDescription = s.readerBgNight
                                )
                            }
                        }
                        TooltipBox(
                            positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                            tooltip = { PlainTooltip { Text(s.readerFontSmaller) } },
                            state = rememberTooltipState()
                        ) {
                            IconButton(onClick = {
                                fontSize = (fontSize - 2f).coerceAtLeast(12f)
                                ReaderStore.saveFontSize(context, fontSize)
                            }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_text_smaller),
                                    contentDescription = s.readerFontSmaller
                                )
                            }
                        }
                        TooltipBox(
                            positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                            tooltip = { PlainTooltip { Text(s.readerFontLarger) } },
                            state = rememberTooltipState()
                        ) {
                            IconButton(onClick = {
                                fontSize = (fontSize + 2f).coerceAtMost(32f)
                                ReaderStore.saveFontSize(context, fontSize)
                            }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_text_larger),
                                    contentDescription = s.readerFontLarger
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = barColor,
                        titleContentColor = barContentColor,
                        navigationIconContentColor = barContentColor,
                        actionIconContentColor = barContentColor
                    )
                )
            }
        }
    ) { padding ->
        when {
            failed -> Box(
                Modifier.fillMaxSize().padding(padding).padding(24.dp),
                contentAlignment = Alignment.Center
            ) { Text(s.readFailed, color = textColor) }
            blocks == null -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) { CircularProgressIndicator() }
            paged -> {
                val items = blocks!!
                // Рахунок сторінок — поза умовою pages != null: ефект,
                // що рахує сторінки, мусить стартувати і коли pages == null,
                // інакше спінер крутиться вічно (помилка PR #41).
                BoxWithConstraints(
                    Modifier.fillMaxSize().padding(padding).then(
                        if (barsVisible) Modifier
                        else Modifier.windowInsetsPadding(
                            WindowInsets.displayCutout.only(WindowInsetsSides.Top)
                        )
                    )
                ) {
                    val density = LocalDensity.current
                    val textWidthPx = with(density) {
                        (maxWidth - (margin * 2).dp).toPx().toInt()
                    }
                    val textHeightPx = with(density) {
                        // 28dp — рядок смужки прогресу, 28dp — вертикальні
                        // відступи сторінки (12dp зверху, 16dp знизу).
                        (maxHeight - 28.dp - 28.dp).toPx()
                    }
                    LaunchedEffect(
                        blocks, fontSize, lineSpacing, margin, justify, serif,
                        maxWidth, maxHeight, paged, density
                    ) {
                        val list = blocks ?: return@LaunchedEffect
                        val anchor = pendingAnchor?.also { pendingAnchor = null }
                            ?: if (restoredBook != book.fileName) null
                            else pages?.getOrNull(pagerState.currentPage)
                                ?.pieces?.firstOrNull()
                                ?.let { it.blockIndex to it.start }
                        val computed = withContext(Dispatchers.Default) {
                            paginate(
                                list, measurer, readerText,
                                textWidthPx, textHeightPx, density
                            )
                        }
                        pages = computed
                        if (computed.isEmpty()) return@LaunchedEffect
                        val target = when {
                            anchor != null -> pageContaining(
                                computed, anchor.first, anchor.second
                            )
                            restoredBook != book.fileName ->
                                ReaderStore.page(context, book)
                                    .coerceIn(0, computed.size - 1)
                            else -> pagerState.currentPage
                                .coerceIn(0, computed.size - 1)
                        }
                        if (target != pagerState.currentPage) {
                            pagerState.scrollToPage(target)
                        }
                        // Після прокрутки: тепер колектор може зберігати.
                        if (restoredBook != book.fileName) {
                            restoredBook = book.fileName
                            ReaderStore.savePage(context, book, pagerState.currentPage)
                        }
                    }
                    if (pages == null) {
                        Box(
                            Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) { CircularProgressIndicator() }
                    } else {
                        val pageList = pages!!
                        Column(Modifier.fillMaxSize()) {
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.weight(1f)
                            ) { pageIndex ->
                                val page = pageList.getOrNull(pageIndex)
                                if (page == null) {
                                    Box(Modifier.fillMaxSize())
                                } else {
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .pointerInput(pageIndex, pageList.size) {
                                                detectTapGestures { offset ->
                                                    val w = size.width
                                                    val total = pageList.size
                                                    when {
                                                        offset.x < w / 3 -> {
                                                            val target = (pageIndex - 1)
                                                                .coerceAtLeast(0)
                                                            if (target != pageIndex) {
                                                                scope.launch {
                                                                    pagerState.scrollToPage(target)
                                                                }
                                                            }
                                                        }
                                                        offset.x > 2 * w / 3 -> {
                                                            val target = (pageIndex + 1)
                                                                .coerceAtMost(total - 1)
                                                            if (target != pageIndex) {
                                                                scope.launch {
                                                                    pagerState.scrollToPage(target)
                                                                }
                                                            }
                                                        }
                                                        // Дотик по центру — показати/сховати
                                                        // верхню панель (гортання — лише краями).
                                                        else -> barsVisible = !barsVisible
                                                    }
                                                }
                                            }
                                    ) {
                                        Column(
                                            Modifier.fillMaxSize().padding(
                                                start = margin.dp, end = margin.dp,
                                                top = 12.dp, bottom = 16.dp
                                            )
                                        ) {
                                            for (piece in page.pieces) {
                                                val block = items[piece.blockIndex]
                                                BlockContent(
                                                    block, piece.start, piece.end,
                                                    readerText, textColor, headingColor,
                                                    theme == "eink", notes
                                                ) { label, text ->
                                                    footnote = label to text
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (pageList.size > 1) {
                                ReaderProgress(
                                    value = pagerState.currentPage.toFloat(),
                                    max = (pageList.size - 1).toFloat(),
                                    label = { v ->
                                        "${v.roundToInt() + 1} / ${pageList.size}"
                                    },
                                    eink = theme == "eink",
                                    textColor = textColor,
                                    bgColor = bgColor,
                                    onSeek = { v ->
                                        scope.launch {
                                            pagerState.scrollToPage(
                                                v.roundToInt()
                                                    .coerceIn(0, pageList.size - 1)
                                            )
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
            else -> {
                val items = blocks!!
                Column(
                    Modifier.fillMaxSize().padding(padding).then(
                        if (barsVisible) Modifier
                        else Modifier.windowInsetsPadding(
                            WindowInsets.displayCutout.only(WindowInsetsSides.Top)
                        )
                    )
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f)
                            .pointerInput(Unit) {
                                // Дотик по тексту — показати/сховати верхню панель.
                                // Виноски (ClickableText) обробляють дотик самі.
                                detectTapGestures(onTap = { barsVisible = !barsVisible })
                            },
                        contentPadding = PaddingValues(
                            start = margin.dp, end = margin.dp,
                            top = 12.dp, bottom = 16.dp
                        )
                    ) {
                        itemsIndexed(items, key = { index, _ -> index }) { _, block ->
                            val len = when (block) {
                                is Block.Heading -> block.text.length
                                is Block.Para -> block.text.length
                            }
                            BlockContent(
                                block, 0, len,
                                readerText, textColor, headingColor, theme == "eink", notes
                            ) { label, text -> footnote = label to text }
                        }
                    }
                    if (items.size > 1) {
                        ReaderProgress(
                            value = listState.firstVisibleItemIndex.toFloat(),
                            max = (items.size - 1).toFloat(),
                            label = { v ->
                                "${(v / (items.size - 1) * 100).roundToInt()}%"
                            },
                            eink = theme == "eink",
                            textColor = textColor,
                            bgColor = bgColor,
                            onSeek = { v ->
                                scope.launch {
                                    listState.scrollToItem(
                                        v.roundToInt().coerceIn(0, items.size - 1)
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    // Лист змісту і закладок: клік переходить до розділу або закладки.
    if (showSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSheet = false },
            containerColor = sheetColor,
            contentColor = barContentColor
        ) {
            LazyColumn(
                Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
            ) {
                item {
                    Text(
                        s.readerMode,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
                item {
                    Row {
                        Button(
                            onClick = { setPaged(true) },
                            enabled = !paged
                        ) { Text(s.readerPages) }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { setPaged(false) },
                            enabled = paged
                        ) { Text(s.readerScroll) }
                    }
                }
                item {
                    Text(
                        s.readerBg,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
                item {
                    // Фон читалки — у листі «Зміст», а не у верхній панелі:
                    // там уже шість кнопок, сьома не влізе у 360dp.
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for ((value, label) in listOf(
                            "day" to s.readerBgDay,
                            "night" to s.readerBgNight,
                            "eink" to s.readerBgEink,
                            "paper" to s.readerBgPaper,
                            "sepia" to s.readerBgSepia
                        )) {
                            Button(
                                onClick = {
                                    theme = value
                                    ReaderStore.saveTheme(context, value)
                                },
                                enabled = theme != value
                            ) { Text(label) }
                        }
                    }
                }
                item {
                    Text(
                        s.readerSpacing,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
                item {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for ((value, label) in listOf(
                            4f to s.readerSpacingCompact,
                            8f to s.readerSpacingNormal,
                            14f to s.readerSpacingLoose
                        )) {
                            Button(
                                onClick = {
                                    lineSpacing = value
                                    ReaderStore.saveLineSpacing(context, value)
                                },
                                enabled = lineSpacing != value
                            ) { Text(label) }
                        }
                    }
                }
                item {
                    Text(
                        s.readerMargins,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
                item {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for ((value, label) in listOf(
                            12 to s.readerMarginsNarrow,
                            20 to s.readerMarginsNormal,
                            32 to s.readerMarginsWide
                        )) {
                            Button(
                                onClick = {
                                    margin = value
                                    ReaderStore.saveMargin(context, value)
                                },
                                enabled = margin != value
                            ) { Text(label) }
                        }
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(s.readerJustify, Modifier.weight(1f))
                        Switch(
                            checked = justify,
                            onCheckedChange = {
                                justify = it
                                ReaderStore.saveJustify(context, it)
                            }
                        )
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(s.readerSerif, Modifier.weight(1f))
                        Switch(
                            checked = serif,
                            onCheckedChange = {
                                serif = it
                                ReaderStore.saveSerif(context, it)
                            }
                        )
                    }
                }
                item {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                }
                item {
                    Text(
                        s.tableOfContents,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
                items(headings) { (index, heading) ->
                    Text(
                        heading.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showSheet = false
                                scope.launch {
                                    if (paged) {
                                        pagerState.scrollToPage(
                                            pageContaining(
                                                pages ?: emptyList(), index, 0
                                            )
                                        )
                                    } else {
                                        listState.scrollToItem(index)
                                    }
                                }
                            }
                            .padding(
                                start = (heading.level * 12).dp,
                                top = 8.dp, bottom = 8.dp
                            )
                    )
                }
                item {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Text(
                        s.bookmarks,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
                if (markList.isEmpty()) {
                    item {
                        Text(
                            s.noBookmarks,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                } else {
                    items(markList) { mark ->
                        Text(
                            mark.snippet.ifEmpty { "…" },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showSheet = false
                                    scope.launch {
                                        if (paged) {
                                            pagerState.scrollToPage(
                                                pageContaining(
                                                    pages ?: emptyList(), mark.index, 0
                                                )
                                            )
                                        } else {
                                            listState.scrollToItem(mark.index)
                                        }
                                    }
                                }
                                .padding(vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }

    // Лист виноски: текст примітки; закривається свайпом — читач лишається
    // точно там, де натиснув на маркер.
    footnote?.let { (label, text) ->
        ModalBottomSheet(
            onDismissRequest = { footnote = null },
            containerColor = sheetColor,
            contentColor = barContentColor
        ) {
            LazyColumn(
                Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
            ) {
                item {
                    Text(
                        label,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                item {
                    Text(
                        text,
                        fontSize = fontSize.sp,
                        lineHeight = (fontSize + lineSpacing).sp,
                        fontFamily = readerText.fontFamily,
                        color = textColor
                    )
                }
            }
        }
    }
}
