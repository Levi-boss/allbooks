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
    private val lock = Any()

    fun load(c: Context): List<Subscription> = synchronized(lock) {
        decode(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "") ?: "")
    }

    internal fun decode(raw: String, decrypt: (String) -> String = SecretBox::decrypt): List<Subscription> {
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
                pass = decrypt(parts.getOrNull(7) ?: ""),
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

    /** False — НОВИЙ пароль не зашифрувався, нічого не записано:
     *  відкритим текстом пароль не зберігаємо ніколи. Незмінені паролі
     *  наново не шифруються (SecretBox.seal), тож збій сховища ключів
     *  не блокує збереження дат перевірки, видалення і фільтрів (B1, B2).
     *  Replaces intentionally; read-modify-write callers must use update instead. */
    fun save(c: Context, list: List<Subscription>): Boolean = update(c) { list }

    /** Transform the latest state while holding the same lock through password
     * sealing and the synchronous in-memory SharedPreferences publication.
     * Callbacks must be short: never perform network requests here. */
    fun update(c: Context, transform: (List<Subscription>) -> List<Subscription>): Boolean {
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return update(
            read = { prefs.getString(KEY, "") ?: "" },
            write = { prefs.edit().putString(KEY, it).apply() },
            transform = transform
        )
    }

    // Internal persistence seam: production and race tests exercise the same lock,
    // codec and fail-closed write, without Android stubs or a real keystore.
    internal fun update(
        read: () -> String,
        write: (String) -> Unit,
        decrypt: (String) -> String = SecretBox::decrypt,
        seal: (String, String?) -> String? = SecretBox::seal,
        transform: (List<Subscription>) -> List<Subscription>
    ): Boolean = synchronized(lock) {
        val raw = read()
        val next = transform(decode(raw, decrypt))
        val encoded = encode(next, storedPasswords(raw), seal) ?: return@synchronized false
        write(encoded)
        true
    }

    /** Збережене на диску значення пароля (як є, без розшифрування) за адресою. */
    internal fun storedPasswords(raw: String): Map<String, String> =
        raw.lines().mapNotNull { line ->
            val parts = line.split('|')
            if (parts.size < 3 || parts[2].isBlank()) null
            else parts[2] to (parts.getOrNull(7) ?: "")
        }.toMap()

    /** Текст для prefs; null — новий пароль не зашифрувався. */
    internal fun encode(
        list: List<Subscription>,
        stored: Map<String, String>,
        seal: (String, String?) -> String?
    ): String? {
        val clean = { s: String -> s.replace("|", " ").replace("\n", " ").trim() }
        val lines = ArrayList<String>(list.size)
        for (it in list) {
            val enc = seal(it.pass, stored[clean(it.url)]) ?: return null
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
        return lines.joinToString("\n")
    }

    fun isSubscribed(c: Context, url: String): Boolean =
        load(c).any { it.url == url }
}
