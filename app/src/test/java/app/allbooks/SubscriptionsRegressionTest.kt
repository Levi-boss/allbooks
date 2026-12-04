package app.allbooks

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class SubscriptionsRegressionTest {
    private fun sub(url: String = "https://catalog.example/author") =
        Subscription("author", "Author", url)

    @Test fun authHost_usesTrustedHostEvenWhenSubscriptionIsOnMirror() {
        val subscription = sub().copy(authHost = "books.example")
        assertEquals("books.example", SubCheck.authHost(subscription))
    }

    @Test fun authHost_legacyFallsBackToSubscriptionHost() {
        assertEquals("catalog.example", SubCheck.authHost(sub()))
        assertEquals("catalog.example", SubCheck.authHost(sub().copy(authHost = "  ")))
        assertNull(SubCheck.authHost(sub("not a URL")))
    }

    @Test fun merge_keepsLiveCredentialsFiltersAndReadMarkers() {
        val before = sub().copy(knownIds = setOf("old"), newIds = setOf("unread"))
        val checked = before.copy(
            knownIds = setOf("old", "fresh"), newIds = setOf("unread", "fresh"), lastCheck = 20
        )
        val current = before.copy(
            name = "Renamed", user = "new-user", pass = "new-pass",
            authHost = "trusted.example", includeKeywords = "space",
            preferredFormat = "epub", autoDownload = true, newIds = emptySet()
        )
        assertEquals(
            current.copy(knownIds = checked.knownIds, newIds = setOf("fresh"), lastCheck = 20),
            SubCheck.mergeResults(listOf(current), listOf(before), listOf(checked)).single()
        )
    }

    @Test fun merge_doesNotResurrectDeletedOrDropAddedOrFailedSubscriptions() {
        val deleted = sub("https://example/deleted")
        val added = sub("https://example/added")
        val failed = sub("https://example/failed").copy(newIds = setOf("still-unread"))
        assertEquals(
            listOf(added, failed),
            SubCheck.mergeResults(listOf(added, failed), listOf(deleted, failed), listOf(deleted, failed))
        )
    }

    @Test fun merge_preservesAnotherChecksIdsAndMonotonicTimestamp() {
        val before = sub().copy(knownIds = setOf("base"))
        val current = before.copy(
            knownIds = setOf("base", "other"), newIds = setOf("other"), lastCheck = 30
        )
        val checked = before.copy(
            knownIds = setOf("base", "fresh"), newIds = setOf("fresh"), lastCheck = 20
        )
        val result = SubCheck.mergeResults(listOf(current), listOf(before), listOf(checked)).single()
        assertEquals(setOf("base", "other", "fresh"), result.knownIds)
        assertEquals(setOf("other", "fresh"), result.newIds)
        assertEquals(30L, result.lastCheck)
    }

    private val decrypt: (String) -> String = { it.removePrefix("enc:") }
    private val seal: (String, String?) -> String? = { plain, _ ->
        if (plain.isEmpty()) "" else "enc:$plain"
    }

    private inner class Disk(initial: List<Subscription>) {
        @Volatile var raw = SubscriptionsStore.encode(initial, emptyMap(), seal)!!
        fun load() = SubscriptionsStore.decode(raw, decrypt)
        fun update(transform: (List<Subscription>) -> List<Subscription>) =
            SubscriptionsStore.update({ raw }, { raw = it }, decrypt, seal, transform)
    }

    @Test fun merge_retainsKnownIdsResetAndBoundsConcurrentHistory() {
        val before = sub().copy(knownIds = (1..5000).map { "old-$it" }.toSet())
        val checked = before.copy(knownIds = setOf("fresh"))
        assertEquals(
            setOf("fresh"),
            SubCheck.mergeResults(listOf(before), listOf(before), listOf(checked)).single().knownIds
        )
        val current = before.copy(knownIds = before.knownIds + "other")
        val merged = SubCheck.mergeResults(listOf(current), listOf(before), listOf(checked)).single()
        assertEquals(5000, merged.knownIds.size)
        assertTrue(merged.knownIds.containsAll(setOf("other", "fresh")))
    }

    @Test fun update_serializesPasswordAndFilterEditAgainstBackgroundMerge() {
        val before = sub().copy(pass = "old-password", knownIds = setOf("base"))
        val checked = before.copy(
            knownIds = setOf("base", "fresh"), newIds = setOf("fresh"), lastCheck = 50
        )
        val disk = Disk(listOf(before))
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val attempted = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val edit = pool.submit<Boolean> {
                disk.update { current ->
                    entered.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                    current.map {
                        it.copy(pass = "new-password", includeKeywords = "space",
                            preferredFormat = "epub", authHost = "trusted.example", autoDownload = true)
                    }
                }
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val background = pool.submit<Boolean> {
                attempted.countDown()
                disk.update { current ->
                    SubCheck.mergeResults(current, listOf(before), listOf(checked))
                }
            }
            assertTrue(attempted.await(5, TimeUnit.SECONDS))
            try {
                background.get(200, TimeUnit.MILLISECONDS)
                fail("Background update bypassed the active read-modify-write transaction")
            } catch (_: TimeoutException) {
                // It must wait for the edit to publish, not read the old password.
            } finally {
                release.countDown()
            }
            assertTrue(edit.get(5, TimeUnit.SECONDS))
            assertTrue(background.get(5, TimeUnit.SECONDS))
            val result = disk.load().single()
            assertEquals("new-password", result.pass)
            assertTrue(disk.raw.contains("|enc:new-password|"))
            assertEquals("space", result.includeKeywords)
            assertEquals("epub", result.preferredFormat)
            assertEquals("trusted.example", result.authHost)
            assertTrue(result.autoDownload)
            assertEquals(setOf("base", "fresh"), result.knownIds)
            assertEquals(setOf("fresh"), result.newIds)
            assertEquals(50L, result.lastCheck)
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
    }

    @Test fun update_parallelIndependentEditsDoNotLoseFieldsOrSubscriptions() {
        val disk = Disk(listOf(sub().copy(pass = "password")))
        val pool = Executors.newFixedThreadPool(4)
        val start = CountDownLatch(1)
        try {
            val tasks = (1..32).map { index ->
                pool.submit<Boolean> {
                    check(start.await(5, TimeUnit.SECONDS))
                    disk.update { current ->
                        current.map { it.copy(knownIds = it.knownIds + "id-$index") } +
                            sub("https://example/$index")
                    }
                }
            }
            start.countDown()
            tasks.forEach { assertTrue(it.get(10, TimeUnit.SECONDS)) }
            assertEquals(33, disk.load().size)
            assertEquals((1..32).map { "id-$it" }.toSet(), disk.load().first().knownIds)
            assertEquals("password", disk.load().first().pass)
        } finally {
            start.countDown()
            pool.shutdownNow()
        }
    }

    @Test fun update_failedEncryptionLeavesEntireRawStateUntouched() {
        val disk = Disk(listOf(sub().copy(pass = "old-password")))
        val original = disk.raw
        assertFalse(SubscriptionsStore.update(
            read = { disk.raw }, write = { disk.raw = it }, decrypt = decrypt,
            seal = { _, _ -> null }
        ) { current -> current.map { it.copy(pass = "new-password", includeKeywords = "lost?") } })
        assertEquals(original, disk.raw)
    }

    @Test fun update_keystoreFailureRetainsExistingCiphertextAndOtherChanges() {
        val disk = Disk(listOf(sub().copy(pass = "old-password")))
        assertTrue(SubscriptionsStore.update(
            read = { disk.raw }, write = { disk.raw = it },
            decrypt = { "" },
            seal = { plain, stored ->
                SecretBox.seal(plain, stored, { null }, { "" })
            }
        ) { current -> current.map { it.copy(includeKeywords = "saved") } })
        assertTrue(disk.raw.contains("|enc:old-password|"))
        assertEquals("saved", disk.load().single().includeKeywords)
    }
}
