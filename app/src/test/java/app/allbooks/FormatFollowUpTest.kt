package app.allbooks

import app.allbooks.opds.Entry
import app.allbooks.opds.Link
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatFollowUpTest {
    private fun link(type: String, rel: String = "http://opds-spec.org/acquisition") =
        Link("https://example.org/$type", rel, type, "")

    private fun entry(links: List<Link>) = Entry("1", "Book", emptyList(), "", links)

    @Test
    fun preferredFormatsHaveStablePriorityRegardlessOfFeedOrder() {
        // Every higher-priority format must beat every lower one in either order.
        val tiers = listOf(
            listOf("application/fb2+xml", "APPLICATION/X-FICTIONBOOK+XML; name=a.zip"),
            listOf("application/fb2+zip", "application/x-fictionbook+zip"),
            listOf("application/epub+zip"),
            listOf("application/pdf", "application/x-mobipocket-ebook", "image/vnd.djvu",
                "application/x-cbz", "application/x-cbr", "application/msword",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/rtf", "text/html"),
            listOf("text/plain", " TEXT/PLAIN ; charset=UTF-8", "application/txt"),
            listOf("application/zip", "application/vnd.rar", "application/octet-stream")
        )
        for (i in tiers.indices) for (j in i + 1 until tiers.size) {
            for (better in tiers[i]) for (worse in tiers[j]) {
                val winner = link(better)
                val loser = link(worse)
                for (links in listOf(listOf(winner, loser), listOf(loser, winner))) {
                    assertEquals("$better before $worse", winner, Downloads.preferredLink(entry(links)))
                }
            }
        }
        val first = link("text/plain")
        val second = link("application/txt")
        assertEquals(first, Downloads.preferredLink(entry(listOf(first, second))))
        assertNull(Downloads.preferredLink(entry(listOf(link("text/plain", "alternate")))))
    }

    @Test
    fun legacyExternalFileNamesAreListedAndOpenedWithoutRenaming() {
        val docx = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        val cases = listOf(
            "x-cbz" to "application/vnd.comicbook+zip",
            "xcbz" to "application/vnd.comicbook+zip",
            "x-cbr" to "application/vnd.comicbook-rar",
            "xcbr" to "application/vnd.comicbook-rar",
            "vnd.openxmlformats-officedocument.wordprocessingml.document" to docx,
            "vnd.openxmlformatsofficedocument.wordprocessingml.document" to docx,
            "x-rar-compressed" to "application/vnd.rar",
            "xrarcompressed" to "application/vnd.rar",
            "vnd.rar" to "application/vnd.rar",
            "rar" to "application/vnd.rar"
        )
        for ((suffix, mime) in cases) {
            for (name in listOf("Book - Author.$suffix", "Book - Author.${suffix.uppercase()}")) {
                assertTrue(name, MyBooks.isBookFile(name))
                assertEquals(name, "Book - Author", MyBooks.displayName(name))
                assertEquals(name, mime, MyBooks.mimeFor(name))
                assertFalse(name, Reader.supports(name))
                assertNull(name, Reader.parserFor(name))
                assertEquals(name, Downloads.MAX_OTHER_DOWNLOAD_BYTES, Downloads.maxBytesFor(name))
                assertFalse(name, MyBooks.isBookFile("$name.tmp"))
            }
        }
        for (name in listOf("Book.document", "Book.rar.exe", "Book.x-cbz.tmp")) {
            assertFalse(name, MyBooks.isBookFile(name))
        }
    }

    @Test
    fun genericRarDownloadsRemainArchivesNotComicBooks() {
        for (type in listOf("application/x-rar-compressed", "application/vnd.rar", " APPLICATION/VND.RAR ; name=a.cbr")) {
            val link = link(type)
            val name = Downloads.fileNameFor(entry(listOf(link)), link)
            assertEquals(type, "rar", link.format)
            assertEquals(type, "Book.rar", name)
            assertTrue(type, MyBooks.isBookFile(name))
            assertEquals(type, "application/vnd.rar", MyBooks.mimeFor(name))
            assertFalse(type, Reader.supports(name))
        }
        for (type in listOf("application/x-cbr", "application/cbr", "application/vnd.comicbook-rar")) {
            assertEquals(type, "cbr", link(type).format)
        }
    }
}
