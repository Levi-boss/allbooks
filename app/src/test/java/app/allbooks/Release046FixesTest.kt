package app.allbooks

import app.allbooks.net.NetSettings
import app.allbooks.net.ProxyMode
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
}
