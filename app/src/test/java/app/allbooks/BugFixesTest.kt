package app.allbooks

import app.allbooks.net.Net
import app.allbooks.net.NetSettings
import app.allbooks.net.ProxyMode
import app.allbooks.opds.Author
import app.allbooks.opds.Entry
import app.allbooks.opds.Link
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.kxml2.io.KXmlParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Тести виправлень зі звіту QA (номери — як у звіті).
 * Чиста логіка без android.*: XML-парсер — kxml2 замість android.util.Xml.
 */
class BugFixesTest {

    @Before
    fun useJvmXmlParser() {
        Reader.parserFactory = { KXmlParser() }
    }

    // --- №1: логін/пароль каталогу — тільки його хосту ---

    @Test
    fun sendsAuthTo_onlyCatalogHost() {
        assertTrue(Net.sendsAuthTo("https://a.example/opds/next", "a.example"))
        assertTrue(Net.sendsAuthTo("https://A.Example/opds", "a.example"))
        assertFalse(Net.sendsAuthTo("https://b.example/opds", "a.example"))
        assertFalse(Net.sendsAuthTo("https://a.example.evil.com/opds", "a.example"))
        assertFalse(Net.sendsAuthTo("https://a.example/opds", null))
        assertFalse(Net.sendsAuthTo("not a url", "a.example"))
    }

    // --- №24: неправильний пароль HTTP-проксі — без нескінченних повторів ---

    @Test
    fun proxyAuthenticator_givesUpAfterFirstAttempt() {
        val auth = Net.proxyAuthenticator("user", "wrong")
        val first = Request.Builder().url("http://x.example/").build()
        val retried = auth.authenticate(null, response407(first))
        assertNotNull(retried)
        assertNotNull(retried!!.header("Proxy-Authorization"))
        // Проксі знову відповів 407 на запит з паролем — пароль хибний.
        assertNull(auth.authenticate(null, response407(retried)))
    }

    private fun response407(req: Request) = Response.Builder()
        .request(req).protocol(Protocol.HTTP_1_1).code(407).message("Proxy Auth").build()

    // --- №5: довгий абзац ділиться на сторінки ---

    @Test
    fun splitParagraph_longParagraphOnEmptyPageIsSplit() {
        val heights = List(100) { 10f }
        val split = splitParagraph(heights, 5f, 95f, 0f, pageHasContent = false)
        // 9 рядків на сторінку: розриви перед 9, 18, … 99.
        assertEquals((1..11).map { it * 9 }, split.breaks)
        // Кожна сторінка не вища за екран.
        val bounds = listOf(0) + split.breaks + heights.size
        for (i in 0 until bounds.size - 1) {
            val h = (bounds[i] until bounds[i + 1]).sumOf { heights[it].toDouble() } +
                if (bounds[i + 1] == heights.size) 5.0 else 0.0
            assertTrue("page $i height $h", h <= 95.0)
        }
        assertEquals(15f, split.endHeight)
    }

    @Test
    fun splitParagraph_startsNewPageWhenCurrentIsFull() {
        val split = splitParagraph(listOf(10f, 10f), 0f, 50f, 45f, pageHasContent = true)
        assertEquals(listOf(0), split.breaks)
        assertEquals(20f, split.endHeight)
    }

    @Test
    fun splitParagraph_lineTallerThanPageDoesNotLoop() {
        val split = splitParagraph(listOf(200f, 10f), 0f, 100f, 0f, pageHasContent = false)
        assertEquals(listOf(1), split.breaks)
    }

    // --- №8: імпорт копії приймає позиції сторінок ---

    @Test
    fun backupImport_acceptsPageAndScrollPositions() {
        assertTrue(Backup.isReaderPositionKey("pos_Книга.fb2_1234"))
        assertTrue(Backup.isReaderPositionKey("page_Книга.fb2_1234"))
        assertFalse(Backup.isReaderPositionKey("bm_Книга.fb2"))
    }

    // --- №12: різні книги з однаковою назвою — різні файли ---

    private val acq = "http://opds-spec.org/acquisition"
    private val fb2 = Link("http://x/1.fb2", acq, "application/fb2+xml", "FB2")

    private fun book(title: String, author: String) =
        Entry(title, title, listOf(Author(author, "")), "", listOf(fb2))

    @Test
    fun fileName_includesAuthor() {
        val a = Downloads.fileNameFor(book("Вибране", "Леся Українка"), fb2)
        val b = Downloads.fileNameFor(book("Вибране", "Іван Франко"), fb2)
        assertEquals("Вибране - Леся Українка.fb2", a)
        assertNotEquals(a, b)
        assertEquals("Вибране.fb2", Downloads.legacyFileNameFor(book("Вибране", "Іван Франко"), fb2))
        assertEquals("A B - C D.fb2", Downloads.fileNameFor(book("A/B", "C:D"), fb2))
    }

    @Test
    fun legacyFile_matchedOnlyBySameAuthor() {
        assertTrue(Reader.authorsMatch("Франко Іван Якович", listOf("Іван Франко")))
        assertFalse(Reader.authorsMatch("Леся Українка", listOf("Іван Франко")))
        assertFalse(Reader.authorsMatch(null, listOf("Іван Франко")))
        assertFalse(Reader.authorsMatch("", listOf("Іван Франко")))
    }

    // --- №13: текст після вкладеного блоку не губиться ---

    @Test
    fun xhtml_textAfterNestedBlockKept() {
        val html = "<html><body><div>До<p>Всередині</p>Після</div><p>Далі</p></body></html>"
        val blocks = Reader.parseXhtml(html.toByteArray())
        assertEquals(
            listOf("До", "Всередині", "Після", "Далі"),
            blocks.map { (it as Block.Para).text }
        )
    }

    // --- №14: FB2/EPUB у UTF-16 ---

    private val fb2Doc = "<?xml version=\"1.0\" encoding=\"UTF-16\"?>" +
        "<FictionBook><body><section><p>Привіт, світе</p></section></body></FictionBook>"

    @Test
    fun xmlCharset_detectsUtf16() {
        val le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + fb2Doc.toByteArray(Charsets.UTF_16LE)
        val be = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + fb2Doc.toByteArray(Charsets.UTF_16BE)
        assertEquals(Charsets.UTF_16LE, Reader.xmlCharset(le))
        assertEquals(Charsets.UTF_16BE, Reader.xmlCharset(be))
        assertEquals(Charsets.UTF_16LE, Reader.xmlCharset(fb2Doc.toByteArray(Charsets.UTF_16LE)))
        val cp1251 = "<?xml version=\"1.0\" encoding=\"windows-1251\"?><a/>".toByteArray()
        assertEquals("windows-1251", Reader.xmlCharset(cp1251).name())
        assertEquals(Charsets.UTF_8, Reader.xmlCharset("<a/>".toByteArray()))
    }

    @Test
    fun fb2_utf16Opens() {
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + fb2Doc.toByteArray(Charsets.UTF_16LE)
        val book = Reader.parseFb2(ByteArrayInputStream(bytes))
        assertEquals(listOf("Привіт, світе"), book.blocks.map { (it as Block.Para).text })
    }

    // --- №15 і №23: EPUB з префіксами opf: і главами без розширення ---

    private fun epub(opf: String, chapters: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
            put("mimetype", "application/epub+zip")
            put(
                "META-INF/container.xml",
                "<?xml version=\"1.0\"?><container xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\">" +
                    "<rootfiles><rootfile full-path=\"OEBPS/content.opf\" " +
                    "media-type=\"application/oebps-package+xml\"/></rootfiles></container>"
            )
            put("OEBPS/content.opf", opf)
            chapters.forEach { (name, text) ->
                put(
                    "OEBPS/$name",
                    "<html xmlns=\"http://www.w3.org/1999/xhtml\"><body><p>$text</p></body></html>"
                )
            }
        }
        return out.toByteArray()
    }

    @Test
    fun epub_prefixedOpfElements() {
        val opf = "<?xml version=\"1.0\"?><opf:package xmlns:opf=\"http://www.idpf.org/2007/opf\">" +
            "<opf:manifest><opf:item id=\"c1\" href=\"c1.xhtml\" media-type=\"application/xhtml+xml\"/>" +
            "</opf:manifest><opf:spine><opf:itemref idref=\"c1\"/></opf:spine></opf:package>"
        val book = Reader.parseEpub(ByteArrayInputStream(epub(opf, mapOf("c1.xhtml" to "Глава перша"))))
        assertEquals(listOf("Глава перша"), book.blocks.map { (it as Block.Para).text })
    }

    @Test
    fun epub_chapterWithoutExtension() {
        val opf = "<?xml version=\"1.0\"?><package xmlns=\"http://www.idpf.org/2007/opf\">" +
            "<manifest><item id=\"c1\" href=\"chapter\" media-type=\"application/xhtml+xml\"/>" +
            "</manifest><spine><itemref idref=\"c1\"/></spine></package>"
        val book = Reader.parseEpub(ByteArrayInputStream(epub(opf, mapOf("chapter" to "Без розширення"))))
        assertEquals(listOf("Без розширення"), book.blocks.map { (it as Block.Para).text })
        assertFalse(Reader.isEpubTextEntry("OEBPS/images/cover.jpg"))
        assertFalse(Reader.isEpubTextEntry("mimetype"))
        assertTrue(Reader.isEpubTextEntry("OEBPS/chapter"))
    }

    // --- SEC-03: SecretBox не пише пароль відкритим текстом при збої шифрування ---

    @Test
    fun secretBoxEncryptFailsClosedWithoutKeystore() {
        // На JVM AndroidKeyStore недоступний: encrypt повертає null,
        // а не пароль відкритим текстом; порожній пароль — як був.
        assertNull(SecretBox.encrypt("hunter2"))
        assertEquals("", SecretBox.encrypt(""))
        // Старі незашифровані значення читаються як є (сумісність).
        assertEquals("hunter2", SecretBox.decrypt("hunter2"))
    }

    // --- Вузький випадок PR #63: зашифрований пароль + зламане сховище ключів ---

    @Test
    fun sealKeepsUndecryptableBlobWhenPasswordUnchanged() {
        // На JVM сховища ключів нема: decrypt("enc:...") дає "" — як при
        // зламаному keystore на пристрої. Незмінений пароль (у пам'яті
        // порожній, бо не розшифрувався) не стирає шифр і не валить save.
        assertEquals("enc:AAAA", SecretBox.seal("", "enc:AAAA"))
    }

    @Test
    fun sealNewPasswordFailsClosedWhenKeystoreBroken() {
        // А от НОВИЙ пароль без робочого сховища ключів записати не можна:
        // seal повертає null, save падає закрито (SEC-03).
        assertNull(SecretBox.seal("newpass", "enc:AAAA"))
    }

    @Test
    fun resolvePassEncryptedKeepsOldWhenPassEmpty() {
        // Порожній вхідний пароль (розшифровка не вдалася) не стирає шифр.
        assertEquals("enc:AAA", Downloads.resolvePassEncrypted("", "enc:AAA"))
        assertEquals("enc:AAA", Downloads.resolvePassEncrypted(null, "enc:AAA"))
        assertEquals("", Downloads.resolvePassEncrypted("", ""))
        // На JVM шифрування недоступне: непорожній пароль теж лишає старий
        // шифр (на пристрої з робочим keystore записався б новий).
        assertEquals("enc:AAA", Downloads.resolvePassEncrypted("newpass", "enc:AAA"))
        assertEquals("", Downloads.resolvePassEncrypted("newpass", ""))
    }

    // --- SEC-06: SocksAuth віддає пароль проксі лише SOCKS-запитам ---

    @Test
    fun socksAuthOnlyAnswersSocksRequests() {
        // На JVM статичний requestPasswordAuthentication викликає
        // getPasswordAuthentication() із заданим протоколом — як це робить
        // JDK при SOCKS-рукостисканні. HTTP-виклик (протокол "http")
        // пароля не отримує, хоча SocksAuth стоїть як default.
        Net.buildClient(
            NetSettings(
                proxyMode = ProxyMode.SOCKS5, proxyHost = "127.0.0.1",
                proxyPort = 1080, proxyUser = "u", proxyPass = "p"
            )
        )
        val socks = java.net.Authenticator.requestPasswordAuthentication(
            "127.0.0.1", null, 1080, "SOCKS5", null, null
        )
        assertNotNull(socks)
        assertEquals("u", socks?.userName)
        assertNull(
            java.net.Authenticator.requestPasswordAuthentication(
                "evil.example", null, 80, "http", null, "Basic"
            )
        )
        // Прибрати за собою: клієнт без логіна проксі скидає SocksAuth.
        Net.buildClient(
            NetSettings(
                proxyMode = ProxyMode.SOCKS5, proxyHost = "127.0.0.1", proxyPort = 1080
            )
        )
    }

    // --- SEC-05: ліміт розміру завантаження ---

    // Потік, що віддає нулі без виділення пам'яті під весь обсяг.
    private fun endlessZeros(total: Long) = object : InputStream() {
        var remaining = total
        override fun read(): Int = if (remaining-- > 0) 0 else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val n = minOf(len.toLong(), remaining).toInt()
            remaining -= n
            return n
        }
    }

    @Test
    fun downloadSizeLimit_abortsOverLimitStream() {
        val out = ByteArrayOutputStream()
        var seen = 0L
        var thrown = false
        try {
            Downloads.copyBounded(endlessZeros(Downloads.MAX_DOWNLOAD_BYTES + 1), out, "too large") { seen = it }
        } catch (e: IOException) {
            thrown = true
            assertEquals("too large", e.message)
        }
        assertTrue(thrown)
        // Обрив стався на ліміті, а не наприкінці потоку.
        assertTrue(seen <= Downloads.MAX_DOWNLOAD_BYTES)
    }

    @Test
    fun downloadSizeLimit_exactLimitPasses() {
        val out = ByteArrayOutputStream()
        val copied = Downloads.copyBounded(endlessZeros(Downloads.MAX_DOWNLOAD_BYTES), out, "too large") {}
        assertEquals(Downloads.MAX_DOWNLOAD_BYTES, copied)
        assertEquals(Downloads.MAX_DOWNLOAD_BYTES, out.size().toLong())
    }

    // --- №21: id з комою в підписках ---

    @Test
    fun subscriptionIds_withCommasRoundTrip() {
        val ids = setOf("tag:site.org,2008:book:1", "a|b", "100%", "plain")
        assertEquals(ids, SubscriptionsStore.decodeIds(SubscriptionsStore.encodeIds(ids)))
        // Старі записи (без кодування) читаються як були.
        assertEquals(setOf("1", "2"), SubscriptionsStore.decodeIds("1,2"))
        assertEquals(emptySet<String>(), SubscriptionsStore.decodeIds(null))
    }

    // --- Підозра №8: попередження про пароль по http — і з проксі ---

    @Test
    fun httpPasswordWarning_httpAlwaysWarns() {
        assertTrue(httpPasswordWarning("http://flibusta.is/opds"))
        assertFalse(httpPasswordWarning("https://flibusta.is/opds"))
        assertFalse(httpPasswordWarning("http://192.168.1.10/opds"))
        assertFalse(httpPasswordWarning("http://localhost:8080/opds"))
        assertFalse(httpPasswordWarning("not a url"))
    }

    // --- №20: назва папки — та сама, куди йдуть завантаження ---

    @Test
    fun folderName_cleanedLikeDownloads() {
        assertEquals("Книги Фантастика", Downloads.cleanFolderName("Книги/Фантастика"))
        assertEquals("BookMriya", Downloads.cleanFolderName("  "))
    }

    // --- SEC-01 (залишок): DownloadManager пересилає Authorization
    // при редиректі чужому хосту — з паролем тільки через OkHttp ---

    @Test
    fun useOkHttp_plainDownloadWithoutAuth_usesDm() {
        assertFalse(Downloads.useOkHttp(null, NetSettings()))
        assertFalse(Downloads.useOkHttp("", NetSettings()))
        assertFalse(Downloads.useOkHttp("   ", NetSettings()))
    }

    @Test
    fun useOkHttp_withCredentials_usesOkHttp() {
        assertTrue(Downloads.useOkHttp("reader", NetSettings()))
    }

    @Test
    fun useOkHttp_proxyOrDoh_usesOkHttp() {
        assertTrue(Downloads.useOkHttp(null, NetSettings(proxyMode = ProxyMode.HTTP)))
        assertTrue(Downloads.useOkHttp(null, NetSettings(proxyMode = ProxyMode.SOCKS5)))
        assertTrue(Downloads.useOkHttp(null, NetSettings(useDoh = true)))
    }
}
