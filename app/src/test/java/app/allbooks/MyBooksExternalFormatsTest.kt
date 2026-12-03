package app.allbooks

import app.allbooks.opds.Entry
import app.allbooks.opds.Link
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MyBooksExternalFormatsTest {
    private fun link(type: String) =
        Link("https://example.org/book", "http://opds-spec.org/acquisition", type, "")

    @Test
    fun externalBookDownloadsAreListedWithUsableMimeTypes() {
        val cases = listOf(
            Triple("application/x-cbz", "cbz", "application/vnd.comicbook+zip"),
            Triple("application/vnd.comicbook+zip", "cbz", "application/vnd.comicbook+zip"),
            Triple("application/x-cbr", "cbr", "application/vnd.comicbook-rar"),
            Triple("application/vnd.comicbook-rar", "cbr", "application/vnd.comicbook-rar"),
            Triple("application/cbr", "cbr", "application/vnd.comicbook-rar"),
            Triple(" APPLICATION/X-CBR ; name=book.zip", "cbr", "application/vnd.comicbook-rar"),
            Triple("application/zip", "zip", "application/zip"),
            Triple("application/txt+zip", "zip", "application/zip"),
            Triple("application/msword", "doc", "application/msword"),
            Triple(
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            ),
            Triple("application/pdf", "pdf", "application/pdf"),
            Triple("application/rtf", "rtf", "application/rtf"),
            Triple("application/x-mobipocket-ebook", "mobi", "application/x-mobipocket-ebook"),
            Triple("image/vnd.djvu", "djvu", "image/vnd.djvu")
        )
        for ((type, extension, mime) in cases) {
            val link = link(type)
            val entry = Entry("1", "Book", emptyList(), "", listOf(link))
            val name = Downloads.fileNameFor(entry, link)
            assertEquals(type, "Book.$extension", name)
            for (fileName in listOf(name, name.uppercase())) {
                // All three My Books sources filter with isBookFile().
                assertTrue(fileName, MyBooks.isBookFile(fileName))
                // MyBooks.openIntent uses this MIME with ACTION_VIEW.
                assertEquals(fileName, mime, MyBooks.mimeFor(fileName))
                // MyBooksScreen.onOpen must bypass the built-in reader,
                // even if the user has enabled "prefer built-in".
                assertFalse(fileName, Reader.supports(fileName))
                assertNull(fileName, Reader.parserFor(fileName))
                assertEquals(fileName, Downloads.MAX_OTHER_DOWNLOAD_BYTES, Downloads.maxBytesFor(fileName))
            }
        }
    }

    @Test
    fun zippedPdfAndRtfRemainArchivesRatherThanMislabelledDocuments() {
        for (type in listOf("application/rtf+zip", "APPLICATION/PDF+ZIP; name=book.pdf")) {
            val link = link(type)
            val entry = Entry("1", "Book", emptyList(), "", listOf(link))
            val name = Downloads.fileNameFor(entry, link)
            assertEquals(type, "Book.zip", name)
            assertTrue(type, MyBooks.isBookFile(name))
            assertEquals(type, "application/zip", MyBooks.mimeFor(name))
            assertFalse(type, Reader.supports(name))
        }
    }

    @Test
    fun supportedReaderContainersAndLegacyPlainStillUseBuiltInReader() {
        val cases = listOf(
            "application/fb2+xml" to "fb2",
            "application/fb2+zip" to "fb2.zip",
            "application/epub+zip" to "epub",
            "text/plain" to "txt"
        )
        for ((type, extension) in cases) {
            val link = link(type)
            val entry = Entry("1", "Book", emptyList(), "", listOf(link))
            val name = Downloads.fileNameFor(entry, link)
            assertEquals(type, "Book.$extension", name)
            assertTrue(type, MyBooks.isBookFile(name))
            assertTrue(type, Reader.supports(name))
            assertEquals(type, Downloads.MAX_DOWNLOAD_BYTES, Downloads.maxBytesFor(name))
        }
        assertTrue(MyBooks.isBookFile("Old.PLAIN"))
        assertTrue(Reader.supports("Old.PLAIN"))
        assertEquals("text/plain", MyBooks.mimeFor("Old.PLAIN"))
    }

    @Test
    fun unrelatedFilesAreNotAddedToMyBooks() {
        for (name in listOf("cover.jpg", "feed.xml", "payload.bin", "Book.cbz.tmp", "noext")) {
            assertFalse(name, MyBooks.isBookFile(name))
        }
    }
}
