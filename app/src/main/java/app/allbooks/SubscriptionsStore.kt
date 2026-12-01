package app.allbooks

import android.content.Context

data class Subscription(
    val type: String, // "author" або "series"
    val name: String,
    val url: String,
    val knownIds: Set<String> = emptySet(),
    val newIds: Set<String> = emptySet(),
    val lastCheck: Long = 0L,
    val user: String = "",
    val pass: String = "",
    // Фільтри (3.1): ключові слова (через кому, за назвою/автором),
    // бажаний формат (fb2/epub/txt, null — будь-який), автозавантаження.
    val includeKeywords: String = "",
    val preferredFormat: String? = null,
    val autoDownload: Boolean = false,
    /** Хост каталогу, що видав логін/пароль: перевірка підписки
     *  віддає їх тільки йому. Порожньо — старі підписки, тоді хост
     *  береться з адреси підписки. */
    val authHost: String = ""
)

object SubscriptionsStore {
    private const val PREFS = "allbooks_subscriptions"
    private const val KEY = "subs"

    fun load(c: Context): List<Subscription> {
        val raw = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "") ?: ""
        return raw.lines().mapNotNull { line ->
            // Формат: тип|назва|адреса|відомі id через кому|нові id через кому|час перевірки|логін|пароль|ключові слова|формат|автозавантаження (1/0)|хост пароля
            val parts = line.split('|')
            if (parts.size < 3 || parts[2].isBlank()) null
            else Subscription(
                type = parts[0],
                name = parts[1],
                url = parts[2],
                knownIds = decodeIds(parts.getOrNull(3)),
                newIds = decodeIds(parts.getOrNull(4)),
                lastCheck = parts.getOrNull(5)?.toLongOrNull() ?: 0L,
                user = parts.getOrNull(6) ?: "",
                // Пароль зберігається зашифрованим (SecretBox); старі
                // незашифровані значення читаються як є.
                pass = SecretBox.decrypt(parts.getOrNull(7) ?: ""),
                includeKeywords = parts.getOrNull(8) ?: "",
                preferredFormat = parts.getOrNull(9)?.ifBlank { null },
                autoDownload = parts.getOrNull(10) == "1",
                authHost = parts.getOrNull(11) ?: ""
            )
        }
            // Дубль адреси (два швидкі «+») ламає список (LazyColumn key = url).
            .distinctBy { it.url }
    }

    // Id записів через кому, кожен у %-кодуванні коми, «|», «%» і переносу:
    // Atom tag-URI («tag:site.org,2008:book:1») містять кому, і без цього
    // id розпадався на шматки — книга щоразу вважалася новою.
    // Старі записи без % читаються як є.
    internal fun encodeIds(ids: Set<String>): String =
        ids.joinToString(",") {
            it.replace("%", "%25").replace(",", "%2C").replace("|", "%7C")
                .replace("\n", "%0A").replace("\r", "%0D")
        }

    internal fun decodeIds(raw: String?): Set<String> =
        raw.orEmpty().split(',').filter { it.isNotBlank() }.map {
            it.replace("%2C", ",").replace("%7C", "|").replace("%0A", "\n")
                .replace("%0D", "\r").replace("%25", "%")
        }.toSet()

    /** False — пароль не зашифрувався, нічого не записано:
     *  відкритим текстом пароль не зберігаємо ніколи. */
    fun save(c: Context, list: List<Subscription>): Boolean {
        val clean = { s: String -> s.replace("|", " ").replace("\n", " ").trim() }
        val lines = ArrayList<String>(list.size)
        for (it in list) {
            val enc = SecretBox.encrypt(it.pass) ?: return false
            lines += listOf(
                it.type, clean(it.name), clean(it.url),
                encodeIds(it.knownIds),
                encodeIds(it.newIds),
                it.lastCheck.toString(),
                clean(it.user), enc,
                clean(it.includeKeywords), it.preferredFormat ?: "",
                if (it.autoDownload) "1" else "0",
                clean(it.authHost)
            ).joinToString("|")
        }
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, lines.joinToString("\n")).apply()
        return true
    }

    fun isSubscribed(c: Context, url: String): Boolean =
        load(c).any { it.url == url }
}
