package app.allbooks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Тести виправлень B1–B6 з перевірки релізу 0.4.3.
 * На JVM AndroidKeyStore недоступний, тож справжній SecretBox тут
 * поводиться як на пристрої зі зламаним сховищем ключів:
 * encrypt("…") == null, а незашифровані значення читаються як є.
 */
class Release044FixesTest {

    // --- B1–B3: незмінений пароль наново не шифрується ---

    private val failingEncrypt: (String) -> String? = { if (it.isEmpty()) "" else null }
    private val workingEncrypt: (String) -> String? = { if (it.isEmpty()) "" else "enc:" + it.reversed() }
    private val fakeDecrypt: (String) -> String =
        { if (it.startsWith("enc:")) it.removePrefix("enc:").reversed() else it }

    @Test
    fun seal_unchangedEncryptedPasswordKeptWithoutKeystore() {
        assertEquals("enc:2retnuh", SecretBox.seal("hunter2", "enc:2retnuh", failingEncrypt, fakeDecrypt))
    }

    @Test
    fun seal_unchangedLegacyPasswordKeptWhenEncryptionFails() {
        // Відкритий пароль з 0.4.2 лишається як був — нового відкритого
        // тексту не з'являється, і решта запису зберігається.
        assertEquals("hunter2", SecretBox.seal("hunter2", "hunter2", failingEncrypt, fakeDecrypt))
    }

    @Test
    fun seal_unchangedLegacyPasswordMigratedWhenKeystoreWorks() {
        assertEquals("enc:2retnuh", SecretBox.seal("hunter2", "hunter2", workingEncrypt, fakeDecrypt))
    }

    @Test
    fun seal_newOrChangedPasswordFailsClosed() {
        assertNull(SecretBox.seal("new-pass", "hunter2", failingEncrypt, fakeDecrypt))
        assertNull(SecretBox.seal("new-pass", null, failingEncrypt, fakeDecrypt))
        assertEquals("", SecretBox.seal("", "hunter2", failingEncrypt, fakeDecrypt))
    }

    @Test
    fun seal_realSecretBoxWithoutKeystore() {
        // Справжній SecretBox на JVM = зламане сховище ключів.
        assertEquals("hunter2", SecretBox.seal("hunter2", "hunter2"))
        assertNull(SecretBox.seal("other", "hunter2"))
        assertEquals("", SecretBox.seal("", null))
    }

    private fun sub(url: String, pass: String = "", lastCheck: Long = 0L) =
        Subscription(type = "author", name = "N $url", url = url, pass = pass, lastCheck = lastCheck)

    @Test
    fun subscriptionsSave_lastCheckSavedDespiteLegacyPassword() {
        // B1: підписка з паролем 0.4.2 (відкритим текстом) і зламане
        // сховище ключів — нові knownIds/lastCheck мусять записатися,
        // інакше фонова перевірка повторює сповіщення й автозавантаження.
        // Рядки, як їх записала 0.4.2: пароль відкритим текстом.
        val disk = "author|A|https://a.example/s|||0|user|hunter2|||0|a.example\n" +
            "author|B|https://b.example/s|||0||||||0|"
        val stored = SubscriptionsStore.storedPasswords(disk)
        assertEquals("hunter2", stored["https://a.example/s"])
        val checked = listOf(
            sub("https://a.example/s", pass = "hunter2", lastCheck = 42L).copy(knownIds = setOf("x")),
            sub("https://b.example/s", lastCheck = 42L)
        )
        val out = SubscriptionsStore.encode(checked, stored, SecretBox::seal)
        assertNotNull(out)
        val line = out!!.lines().first().split('|')
        assertEquals("x", line[3])
        assertEquals("42", line[5])
        assertEquals("hunter2", line[7])
    }

    @Test
    fun subscriptionsSave_deleteOtherSubscriptionWorksWithoutKeystore() {
        // B2: видалення підписки без пароля не падає через пароль сусідньої.
        val stored = mapOf("https://a.example/s" to "hunter2", "https://b.example/s" to "")
        val out = SubscriptionsStore.encode(
            listOf(sub("https://a.example/s", pass = "hunter2")), stored, SecretBox::seal
        )
        assertNotNull(out)
        assertEquals(1, out!!.lines().size)
    }

    @Test
    fun subscriptionsSave_newPasswordStillNotWrittenInPlaintext() {
        val out = SubscriptionsStore.encode(
            listOf(sub("https://a.example/s", pass = "fresh")), emptyMap(), SecretBox::seal
        )
        assertNull(out)
    }

    // --- B4: ліміт за форматом і без повтору для завеликих ---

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
    fun downloadLimit_readerFormatsKeep64Mb() {
        for (name in listOf("a.fb2", "a.fb2.zip", "A.EPUB", "a.txt")) {
            assertEquals(name, Downloads.MAX_DOWNLOAD_BYTES, Downloads.maxBytesFor(name))
        }
    }

    @Test
    fun downloadLimit_externalFormatsAllowLargeFiles() {
        for (name in listOf("scan.pdf", "scan.djvu", "comic.cbz", "book.mobi")) {
            assertEquals(name, Downloads.MAX_OTHER_DOWNLOAD_BYTES, Downloads.maxBytesFor(name))
        }
        assertTrue(Downloads.MAX_OTHER_DOWNLOAD_BYTES > 512L * 1024 * 1024)
    }

    @Test
    fun downloadLimit_100MbPdfPassesOnOwnDownloader() {
        val size = 100L * 1024 * 1024
        val copied = Downloads.copyBounded(
            endlessZeros(size), ByteArrayOutputStream(), "too large",
            Downloads.maxBytesFor("scan.pdf")
        ) {}
        assertEquals(size, copied)
    }

    @Test
    fun downloadLimit_overLimitIsFileTooLargeException() {
        var thrown: Exception? = null
        try {
            Downloads.copyBounded(
                endlessZeros(Downloads.MAX_DOWNLOAD_BYTES + 1), ByteArrayOutputStream(),
                "too large", Downloads.maxBytesFor("a.epub")
            ) {}
        } catch (e: Exception) {
            thrown = e
        }
        assertTrue(thrown is Downloads.FileTooLargeException)
    }

    // --- B5: частковий збій імпорту не зупиняє решту ---

    private class FakeStores(val subsSaveOk: Boolean, val catalogsSaveOk: Boolean = true) : Backup.Stores {
        var catalogs = listOf<Catalog>()
        var subs = listOf<Subscription>()
        var favs = listOf<Favourite>()
        var readerImported = false
        override fun loadCatalogs() = catalogs
        override fun saveCatalogs(list: List<Catalog>): Boolean {
            if (catalogsSaveOk) catalogs = list
            return catalogsSaveOk
        }
        var beforeSubscriptionsUpdate: () -> Unit = {}
        override fun updateSubscriptions(transform: (List<Subscription>) -> List<Subscription>): Boolean {
            beforeSubscriptionsUpdate()
            val list = transform(subs)
            if (subsSaveOk) subs = list
            return subsSaveOk
        }
        override fun loadFavourites() = favs
        override fun saveFavourites(list: List<Favourite>) { favs = list }
        override fun importReader(
            positions: Map<String, String>,
            bookmarks: Map<String, List<ReaderStore.Bookmark>>,
            lastRead: Pair<String, String>?
        ) { readerImported = true }
    }

    private val backupJson = """
        {"version": 1,
         "catalogs": [{"name": "My", "url": "https://c.example/opds", "user": ""}],
         "subscriptions": [{"type": "author", "name": "A", "url": "https://c.example/a"}],
         "favourites": [{"id": "book-1", "title": "Book", "authors": [], "links": []}],
         "reader": {"positions": {"pos_x": "1:0"}}}
    """.trimIndent()

    @Test
    fun backupImport_subscriptionsFailStillImportsFavourites() {
        val stores = FakeStores(subsSaveOk = false)
        val r = Backup.importData(backupJson, stores)
        assertEquals(1, r.catalogs)
        assertEquals(0, r.subscriptions)
        assertEquals(1, r.favourites)
        assertEquals(setOf("subscriptions"), r.failed)
        assertTrue(r.partial)
        assertEquals(listOf("book-1"), stores.favs.map { it.entry.id })
        assertTrue(stores.readerImported)
    }

    @Test
    fun backupImport_messageReflectsActualStoreFailures() {
        for ((catalogsOk, subsOk) in listOf(false to true, true to false, false to false)) {
            val r = Backup.importData(backupJson, FakeStores(subsOk, catalogsOk))
            val expected = listOfNotNull(
                if (!catalogsOk) "Мої каталоги" else null,
                if (!subsOk) "Підписки" else null
            ).joinToString(", ")
            assertEquals(
                "Копію імпортовано частково. Не збережено: $expected",
                AppLanguages.uk.backupImportMessage(r)
            )
            assertEquals(1, r.favourites)
        }
    }

    @Test
    fun backupImport_usesLatestSubscriptionsWithoutReplacingCredentials() {
        val stores = FakeStores(subsSaveOk = true)
        val live = sub("https://c.example/a", pass = "live-password")
            .copy(includeKeywords = "live-filter", authHost = "trusted.example")
        stores.subs = listOf(sub("https://example/deleted"))
        stores.beforeSubscriptionsUpdate = { stores.subs = listOf(live) }
        val result = Backup.importData(backupJson, stores)
        assertEquals(0, result.subscriptions)
        assertEquals(listOf(live), stores.subs)
    }

    @Test
    fun backupImport_fullSuccessIsNotPartial() {
        val stores = FakeStores(subsSaveOk = true)
        val r = Backup.importData(backupJson, stores)
        assertEquals(1, r.subscriptions)
        assertFalse(r.partial)
        // Повторний імпорт нічого не дублює.
        val again = Backup.importData(backupJson, stores)
        assertEquals(0, again.catalogs + again.subscriptions + again.favourites)
    }
}
