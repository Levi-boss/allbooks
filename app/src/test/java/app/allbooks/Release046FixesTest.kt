package app.allbooks

import app.allbooks.net.NetSettings
import app.allbooks.net.ProxyMode
import app.allbooks.opds.Author
import app.allbooks.opds.Entry
import app.allbooks.opds.Link
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Release046FixesTest {
    private fun result(vararg failed: String) =
        Backup.ImportResult(0, 0, 0, 0, 0, failed.toSet())

    @Test
    fun backupMessage_namesOnlyFailedPartsInEveryLanguage() {
        val translations = listOf(
            Triple(AppLanguages.en, "Backup imported partly. Not saved: ", "My catalogs" to "Subscriptions"),
            Triple(AppLanguages.uk, "Копію імпортовано частково. Не збережено: ", "Мої каталоги" to "Підписки"),
            Triple(AppLanguages.ru, "Копия импортирована частично. Не сохранено: ", "Мои каталоги" to "Подписки")
        )
        for ((strings, prefix, parts) in translations) {
            assertEquals(prefix + parts.first, strings.backupImportMessage(result("catalogs")))
            assertEquals(prefix + parts.second, strings.backupImportMessage(result("subscriptions")))
            assertEquals(
                prefix + parts.first + ", " + parts.second,
                strings.backupImportMessage(result("catalogs", "subscriptions"))
            )
            assertEquals(strings.backupImported, strings.backupImportMessage(result()))
        }
    }

    @Test
    fun downloadTransport_matchesEffectiveCredentialsAndNetworkSettings() {
        val defaults = NetSettings()
        assertTrue(Downloads.useOkHttp("reader", defaults))
        // Credentials removed for a foreign link: regular downloads use DM again.
        assertFalse(Downloads.useOkHttp(null, defaults))
        assertFalse(Downloads.useOkHttp("", defaults))
        assertFalse(Downloads.useOkHttp("  ", defaults))
        assertTrue(Downloads.useOkHttp(null, defaults.copy(useDoh = true)))
        assertTrue(Downloads.useOkHttp(null, defaults.copy(proxyMode = ProxyMode.HTTP)))
        assertTrue(Downloads.useOkHttp(null, defaults.copy(proxyMode = ProxyMode.SOCKS5)))
    }

    // --- T1: text/plain — це txt, а не ".plain" ---

    @Test
    fun plainMimeTypeMapsToTxtExtension() {
        fun link(type: String) =
            Link("http://x/book", "http://opds-spec.org/acquisition", type, "Book")
        fun entry(type: String) =
            Entry("1", "Book", listOf(Author("Author", "")), "", listOf(link(type)))
        val formats = mapOf(
            "text/plain" to "txt",
            "text/plain; charset=utf-8" to "txt",
            "application/txt+zip" to "zip",
            "application/x-cbz" to "cbz",
            "application/vnd.comicbook+zip" to "cbz",
            "application/msword" to "doc",
            "application/rtf" to "rtf",
            "APPLICATION/FB2+XML" to "fb2",
            "application/fb2+zip" to "fb2",
            "application/epub+zip" to "epub",
            "application/octet-stream" to "octet-stream"
        )
        for ((type, expected) in formats) {
            assertEquals("type $type", expected, link(type).format)
        }
        val txtEntry = entry("text/plain")
        val txtLink = txtEntry.links.first()
        assertEquals("Book - Author.txt", Downloads.fileNameFor(txtEntry, txtLink))
        assertTrue(Reader.supports(Downloads.fileNameFor(txtEntry, txtLink)))
        assertEquals(
            Downloads.MAX_DOWNLOAD_BYTES,
            Downloads.maxBytesFor(Downloads.fileNameFor(txtEntry, txtLink))
        )
        val fb2zip = entry("application/fb2+zip")
        assertEquals(
            "Book - Author.fb2.zip",
            Downloads.fileNameFor(fb2zip, fb2zip.links.first())
        )
        // Старі файли .plain, збережені до виправлення, теж відкриваються.
        assertTrue(Reader.supports("Book - Author.plain"))
    }
}
