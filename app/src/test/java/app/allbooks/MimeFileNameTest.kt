package app.allbooks

import app.allbooks.opds.Author
import app.allbooks.opds.Entry
import app.allbooks.opds.Link
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MimeFileNameTest {
    private val fictionbookCases = listOf(
        "application/x-fictionbook+xml" to "fb2",
        "application/fictionbook+xml" to "fb2",
        " APPLICATION/X-FICTIONBOOK+XML ; charset=UTF-8" to "fb2",
        "application/x-fictionbook+xml; name=book.zip" to "fb2",
        "application/x-fictionbook+zip" to "fb2.zip",
        "application/x-fictionbook+xml+zip" to "fb2.zip",
        " APPLICATION/X-FICTIONBOOK+ZIP ; name=book.fb2" to "fb2.zip",
        "application/fictionbook+zip; charset=utf-8" to "fb2.zip"
    )

    private fun link(type: String) =
        Link("https://example.org/book", "http://opds-spec.org/acquisition", type, "")

    private fun entry(vararg links: Link) =
        Entry("1", "Book", listOf(Author("Author", "")), "", links.toList())

    @Test
    fun knownMimeTypesProduceUsableFileNames() {
        val cases = listOf(
            "text/plain" to "txt",
            "text/plain; charset=utf-8" to "txt",
            " TEXT/PLAIN ; charset=UTF-8 " to "txt",
            "application/txt" to "txt",
            "application/txt+zip" to "zip",
            "application/x-cbz" to "cbz",
            "application/vnd.comicbook+zip" to "cbz",
            "application/msword" to "doc",
            "application/rtf" to "rtf",
            "text/rtf" to "rtf",
            "application/zip" to "zip",
            "application/fb2+xml" to "fb2",
            "APPLICATION/FB2+XML" to "fb2",
            "application/x-fictionbook+fb2" to "fb2",
            "application/fb2+zip" to "fb2.zip",
            " APPLICATION/FB2+ZIP ; charset=UTF-8" to "fb2.zip",
            "application/epub+zip" to "epub",
            "APPLICATION/PDF; version=1.7" to "pdf",
            "application/x-mobipocket-ebook" to "mobi",
            "image/vnd.djvu" to "djvu"
        )
        for ((type, extension) in cases + fictionbookCases) {
            val link = link(type)
            assertEquals(type, "Book - Author.$extension", Downloads.fileNameFor(entry(link), link))
            assertEquals(type, "Book.$extension", Downloads.legacyFileNameFor(entry(link), link))
        }
    }

    @Test
    fun fictionbookDownloadsAreVisibleReadableAndUse64MbLimit() {
        for ((type, extension) in fictionbookCases) {
            val link = link(type)
            assertEquals(type, "fb2", link.format)
            val name = Downloads.fileNameFor(entry(link), link)
            assertEquals(type, "Book - Author.$extension", name)
            for (fileName in listOf(name, name.uppercase())) {
                assertTrue(fileName, MyBooks.isBookFile(fileName))
                assertTrue(fileName, Reader.supports(fileName))
                assertTrue(fileName, Reader.parserFor(fileName) != null)
                assertEquals(fileName, 64L * 1024 * 1024, Downloads.maxBytesFor(fileName))
                val mime = if (extension == "fb2.zip") "application/zip" else "application/x-fictionbook+xml"
                assertEquals(fileName, mime, MyBooks.mimeFor(fileName))
            }
        }
    }

    @Test
    fun fictionbookKeepsFb2BatchDownloadPriority() {
        val epub = link("application/epub+zip")
        val zipped = link("APPLICATION/X-FICTIONBOOK+ZIP; name=book.fb2")
        val plain = link("application/x-fictionbook+xml; name=book.zip")
        assertEquals(zipped, Downloads.preferredLink(entry(epub, zipped)))
        assertEquals(plain, Downloads.preferredLink(entry(epub, zipped, plain)))
        assertEquals(plain, Downloads.preferredLink(entry(link("application/fb2+zip"), plain)))
    }

    @Test
    fun unknownMimeExtensionsContainOnlyAsciiLettersDigitsAndDots() {
        val cases = listOf(
            "application/octet-stream" to "octetstream",
            "application/X-CUSTOM.123" to "xcustom.123",
            "application/книга１２" to "bin",
            "application/aБ1２-c_!" to "a1c",
            "application/!?+" to "bin",
            "" to "bin"
        )
        for ((type, extension) in cases) {
            val link = link(type)
            assertEquals(type, extension, link.format)
            assertEquals(type, "Book - Author.$extension", Downloads.fileNameFor(entry(link), link))
            assertTrue(type, Downloads.extension(link).matches(Regex("[a-z0-9.]+")))
        }
    }

    // #81: application/octet-stream несе формат в адресі: каталоги віддають
    // книги як octet-stream і покладаються на суфікс в URL.
    @Test
    fun octetStreamFallsBackToUrlExtension() {
        fun urlLink(href: String) =
            Link(href, "http://opds-spec.org/acquisition", "application/octet-stream", "")
        val cases = listOf(
            "https://example.org/book.fb2" to "fb2",
            "https://example.org/book.epub" to "epub",
            "https://example.org/book.txt" to "txt",
            "https://example.org/book.FB2?download=1" to "fb2",
            "https://example.org/book.fb2.zip" to "fb2"
        )
        for ((href, format) in cases) {
            val link = urlLink(href)
            assertEquals(href, format, link.format)
            val name = Downloads.fileNameFor(entry(link), link)
            val expectedExt = if (href.endsWith(".fb2.zip")) "fb2.zip" else format
            assertEquals(href, "Book - Author.$expectedExt", name)
            assertTrue(href, MyBooks.isBookFile(name))
            assertTrue(href, Reader.supports(name))
        }
        // Без розширення в адресі — як раніше: не книга і не маскується під неї.
        val bare = urlLink("https://example.org/book")
        assertEquals("octetstream", bare.format)
        assertFalse(MyBooks.isBookFile(Downloads.fileNameFor(entry(bare), bare)))
        // Невідоме розширення в адресі — теж не книга.
        val weird = urlLink("https://example.org/book.xyz")
        assertEquals("xyz", weird.format)
        assertFalse(MyBooks.isBookFile(Downloads.fileNameFor(entry(weird), weird)))
    }

    @Test
    fun mimeParametersCannotChangeFb2Compression() {
        val cases = listOf(
            "application/fb2+xml; name=book.zip" to "fb2",
            "APPLICATION/FB2+XML; profile=ZIP" to "fb2",
            "application/fb2+zip; name=book.fb2" to "fb2.zip",
            "text/plain; name=book.fb2.zip" to "txt",
            "application/epub+zip; name=book.fb2" to "epub"
        )
        for ((type, extension) in cases) {
            val link = link(type)
            assertEquals(type, "Book - Author.$extension", Downloads.fileNameFor(entry(link), link))
        }
    }

    @Test
    fun txtSubscriptionDownloadsUseReaderMimeAnd64MbLimit() {
        for (type in listOf("text/plain", " TEXT/PLAIN ; charset=utf-8")) {
            val txt = link(type)
            val book = entry(link("application/epub+zip"), txt)
            assertEquals(type, txt, SubCheck.linkForFormat(book, "txt"))
            val name = Downloads.fileNameFor(book, txt)
            assertEquals(type, "Book - Author.txt", name)
            assertTrue(type, Reader.supports(name))
            assertEquals(type, "text/plain", MyBooks.mimeFor(name))
            assertEquals(type, 64L * 1024 * 1024, Downloads.maxBytesFor(name))
        }
    }

    @Test
    fun legacyPlainFilesStillOpenAndUseReaderLimit() {
        for (name in listOf("Book.plain", "Book - Author.PLAIN")) {
            assertTrue(name, Reader.supports(name))
            assertEquals(name, Downloads.MAX_DOWNLOAD_BYTES, Downloads.maxBytesFor(name))
        }
    }
}
