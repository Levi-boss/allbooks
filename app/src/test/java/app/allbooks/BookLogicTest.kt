package app.allbooks

import app.allbooks.opds.Author
import app.allbooks.opds.Entry
import app.allbooks.opds.Link
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Мінімальні unit-тести чистої логіки (без android.*):
 * вибір формату для завантаження, ім'я файлу, розмір,
 * фільтри підписок, ім'я папки завантажень, метадані запису.
 * Запуск локально: ./gradlew testDebugUnitTest;
 * у CI — крок Run unit tests у Build APK.
 */
class BookLogicTest {

    private val acq = "http://opds-spec.org/acquisition"

    private fun entryWith(vararg links: Link) = Entry(
        id = "1",
        title = "Test Book",
        authors = listOf(Author("Автор", "")),
        summary = "",
        links = links.toList()
    )

    @Test
    fun preferredLink_prefersFb2OverEpub() {
        val entry = entryWith(
            Link("http://x/1.epub", acq, "application/epub+zip", "EPUB"),
            Link("http://x/1.fb2", acq, "application/fb2+xml", "FB2")
        )
        assertEquals("http://x/1.fb2", Downloads.preferredLink(entry)?.href)
    }

    @Test
    fun preferredLink_prefersFb2ZipOverEpubAndTxt() {
        val entry = entryWith(
            Link("http://x/1.txt", acq, "text/plain", "TXT"),
            Link("http://x/1.epub", acq, "application/epub+zip", "EPUB"),
            Link("http://x/1.fb2.zip", acq, "application/fb2+zip", "FB2.ZIP")
        )
        assertEquals("http://x/1.fb2.zip", Downloads.preferredLink(entry)?.href)
    }

    @Test
    fun preferredLink_returnsNullWithoutAcquisitionLinks() {
        val entry = entryWith(
            Link("http://x/sub", "subsection", "application/atom+xml", "Розділ")
        )
        assertNull(Downloads.preferredLink(entry))
    }

    @Test
    fun expectedFileName_sanitizesTitleAndAddsExtension() {
        val entry = entryWith(
            Link("http://x/1.fb2", acq, "application/fb2+xml", "FB2")
        )
        val link = entry.links[0]
        // Автор у імені (баг №12): різні книги з однаковою назвою — різні файли.
        assertEquals("Test Book - Автор.fb2", Reader.expectedFileName(entry, link))
        assertEquals("A B C D - Автор.fb2", Reader.expectedFileName(entry.copy(title = "A/B:C*D"), link))
        assertEquals("book - Автор.fb2", Reader.expectedFileName(entry.copy(title = ""), link))
        val noAuthor = entry.copy(authors = emptyList())
        assertEquals("Test Book.fb2", Reader.expectedFileName(noAuthor, link))
        assertEquals("book.fb2", Reader.expectedFileName(noAuthor.copy(title = ""), link))
    }

    @Test
    fun expectedFileName_fb2ZipKeepsDoubleExtension() {
        val entry = entryWith(
            Link("http://x/1.fb2.zip", acq, "application/fb2+zip", "FB2.ZIP")
        )
        assertEquals("Test Book - Автор.fb2.zip", Reader.expectedFileName(entry, entry.links[0]))
    }

    @Test
    fun formatSize_kilobytesAndEmpty() {
        assertEquals("", MyBooks.formatSize(0, AppLanguages.uk))
        assertEquals("2 КБ", MyBooks.formatSize(2048, AppLanguages.uk))
        assertEquals("0 КБ", MyBooks.formatSize(512, AppLanguages.uk))
    }

    @Test
    fun matchesKeywords_emptyMeansAll() {
        val entry = entryWith()
        assertTrue(SubCheck.matchesKeywords(entry, ""))
        assertTrue(SubCheck.matchesKeywords(entry, "  "))
        assertTrue(SubCheck.matchesKeywords(entry, " , "))
    }

    @Test
    fun matchesKeywords_titleAuthorAndCase() {
        val entry = entryWith()
        assertTrue(SubCheck.matchesKeywords(entry, "test"))
        assertTrue(SubCheck.matchesKeywords(entry, " TEST "))
        assertTrue(SubCheck.matchesKeywords(entry, "АВТОР"))
        assertTrue(SubCheck.matchesKeywords(entry, "xyz, test"))
        assertFalse(SubCheck.matchesKeywords(entry, "xyz"))
        assertFalse(SubCheck.matchesKeywords(entry, "test bookx"))
    }

    @Test
    fun linkForFormat_prefersRequestedFormat() {
        val entry = entryWith(
            Link("http://x/1.epub", acq, "application/epub+zip", "EPUB"),
            Link("http://x/1.fb2", acq, "application/fb2+xml", "FB2"),
            Link("http://x/1.txt", acq, "text/plain", "TXT")
        )
        assertEquals("http://x/1.fb2", SubCheck.linkForFormat(entry, "fb2")?.href)
        assertEquals("http://x/1.epub", SubCheck.linkForFormat(entry, "epub")?.href)
        assertEquals("http://x/1.txt", SubCheck.linkForFormat(entry, "TXT")?.href)
    }

    @Test
    fun linkForFormat_matchesFictionbookAsFb2() {
        val entry = entryWith(
            Link("http://x/1.epub", acq, "application/epub+zip", "EPUB"),
            Link("http://x/1.fb2", acq, "application/x-fictionbook+xml", "FB2")
        )
        assertEquals("http://x/1.fb2", SubCheck.linkForFormat(entry, "fb2")?.href)
        // Простий FictionBook має пріоритет над запакованим FB2:
        // старий фільтр за сирим типом взагалі не бачив fictionbook
        // і повертав тільки fb2.zip.
        val zipped = entryWith(
            Link("http://x/1.fb2.zip", acq, "application/fb2+zip", "FB2"),
            Link("http://x/1.fb2", acq, "application/x-fictionbook+xml", "FB2")
        )
        assertEquals("http://x/1.fb2", SubCheck.linkForFormat(zipped, "fb2")?.href)
    }

    @Test
    fun linkForFormat_fallsBackToPreferredLink() {
        val entry = entryWith(
            Link("http://x/1.epub", acq, "application/epub+zip", "EPUB"),
            Link("http://x/1.fb2", acq, "application/fb2+xml", "FB2")
        )
        assertEquals("http://x/1.fb2", SubCheck.linkForFormat(entry, "mobi")?.href)
        assertEquals("http://x/1.fb2", SubCheck.linkForFormat(entry, null)?.href)
        assertNull(
            SubCheck.linkForFormat(
                entryWith(Link("http://x/sub", "subsection", "application/atom+xml", "Розділ")),
                "fb2"
            )
        )
    }

    @Test
    fun cleanFolderName_sanitizesAndDefaults() {
        assertEquals("BookMriya", Downloads.cleanFolderName("BookMriya"))
        assertEquals("A B C D", Downloads.cleanFolderName("A/B:C*D"))
        assertEquals("BookMriya", Downloads.cleanFolderName(".."))
        assertEquals("BookMriya", Downloads.cleanFolderName(""))
        assertEquals("My Books", Downloads.cleanFolderName("  My Books  "))
        assertEquals("a b", Downloads.cleanFolderName("a..b"))
    }

    @Test
    fun entryYear_fromUpdated() {
        val entry = entryWith()
        assertEquals("2024", entry.copy(updated = "2024-03-15T10:00:00Z").year)
        assertNull(entry.copy(updated = "").year)
        assertNull(entry.copy(updated = "abcd").year)
        assertNull(entry.copy(updated = "99").year)
    }

    @Test
    fun entrySeries_linkNameNumber() {
        val seq = Link(
            "http://x/sequencebooks/5", "subsection", "application/atom+xml",
            "Все книги серии \"Дозоры\""
        )
        val entry = entryWith(seq)
        assertEquals(seq, entry.seriesLink)
        assertEquals("Дозоры", entry.seriesName)
        assertEquals("3", entry.copy(summary = "Серия: Дозоры #3").seriesNumber)
        assertNull(entryWith().seriesLink)
        assertNull(entryWith().seriesName)
        assertNull(entryWith().seriesNumber)
    }

    @Test
    fun entrySeries_nameWithoutQuotes() {
        val seq = Link(
            "http://x/sequencebooks/5", "subsection", "application/atom+xml",
            "Все книги серии Дозоры"
        )
        assertEquals("Дозоры", entryWith(seq).seriesName)
        val seqEn = Link(
            "http://x/sequencebooks/5", "subsection", "application/atom+xml",
            "All books of the series Dune"
        )
        assertEquals("Dune", entryWith(seqEn).seriesName)
    }

    @Test
    fun entryIsBook_andLinkFormat() {
        assertTrue(entryWith(Link("http://x/1.fb2", acq, "application/fb2+xml", "FB2")).isBook)
        assertFalse(
            entryWith(Link("http://x/sub", "subsection", "application/atom+xml", "Розділ")).isBook
        )
        assertEquals("fb2", Link("http://x/1.fb2", acq, "application/fb2+xml", "FB2").format)
        assertEquals("epub", Link("http://x/1.epub", acq, "application/epub+zip", "EPUB").format)
        assertEquals("txt", Link("http://x/1.txt", acq, "text/plain", "TXT").format)
    }
}
