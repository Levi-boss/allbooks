package app.allbooks

import app.allbooks.opds.Author
import app.allbooks.opds.Entry
import app.allbooks.opds.Link
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MimeFileNameTest {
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
        for ((type, extension) in cases) {
            val link = link(type)
            assertEquals(type, "Book - Author.$extension", Downloads.fileNameFor(entry(link), link))
            assertEquals(type, "Book.$extension", Downloads.legacyFileNameFor(entry(link), link))
        }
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
