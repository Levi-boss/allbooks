package app.allbooks

import android.content.Context
import app.allbooks.opds.Entry
import java.net.URLEncoder

data class Catalog(
    val name: String,
    val note: String,
    val urls: List<String>,
    val user: String = "",
    val pass: String = "",
    val noteEn: String = note,
    val noteRu: String = note
) {
    fun noteFor(lang: String): String = when (lang) {
        "en" -> noteEn
        "ru" -> noteRu
        else -> note
    }
}

// Тільки перевірені 25.11.2026 каталоги. Видалено: Gutenberg — весь сайт дає 503,
// ManyBooks — 403, OAPEN — OPDS-адреса дає 404.
val CATALOGS = listOf(
    Catalog(
        "Flibusta",
        "Російськомовна та українська бібліотека",
        listOf("http://flibusta.is/opds"),
        noteEn = "Russian- and Ukrainian-language library",
        noteRu = "Русскоязычная и украинская библиотека"
    ),
    Catalog(
        "CoolLib",
        "Російськомовна та українська бібліотека",
        listOf("https://coollib.com/opds"),
        noteEn = "Russian- and Ukrainian-language library",
        noteRu = "Русскоязычная и украинская библиотека"
    ),
    Catalog(
        "unglue.it",
        "Книги під вільними ліцензіями",
        listOf("https://unglue.it/api/opds/"),
        noteEn = "Books under free licenses",
        noteRu = "Книги под свободными лицензиями"
    )
)

object CustomStore {
    private const val PREFS = "allbooks"
    private const val KEY = "custom_catalogs"

    fun load(c: Context): List<Catalog> {
        val raw = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "") ?: ""
        return raw.lines().mapNotNull { line ->
            // Формат: назва|адреса|логін|пароль. Старі записи без логіна/пароля теж читаються.
            val parts = line.split('|')
            if (parts.size < 2 || parts[0].isBlank()) null
            else {
                val url = parts[1]
                Catalog(
                    parts[0], url, listOf(url),
                    user = parts.getOrNull(2) ?: "",
                    // Пароль зберігається зашифрованим (SecretBox); старі
                    // незашифровані значення читаються як є.
                    pass = SecretBox.decrypt(parts.getOrNull(3) ?: "")
                )
            }
        }
    }

    /** False — НОВИЙ пароль не зашифрувався, нічого не записано:
     *  відкритим текстом пароль не зберігаємо ніколи. Незмінені паролі
     *  наново не шифруються (SecretBox.seal): збій сховища ключів не
     *  блокує додавання/видалення інших каталогів. */
    fun save(c: Context, list: List<Catalog>): Boolean {
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Збережені значення паролів (як є) за адресою каталогу.
        val stored = (prefs.getString(KEY, "") ?: "").lines().mapNotNull { line ->
            val parts = line.split('|')
            if (parts.size < 2 || parts[0].isBlank()) null
            else parts[1] to (parts.getOrNull(3) ?: "")
        }.toMap()
        val lines = ArrayList<String>(list.size)
        for (it in list) {
            val clean = { s: String -> s.replace("|", " ").replace("\n", " ").trim() }
            val url = clean(it.urls.first())
            val enc = SecretBox.seal(it.pass, stored[url]) ?: return false
            lines += clean(it.name) + "|" + url + "|" + clean(it.user) + "|" + enc
        }
        prefs.edit().putString(KEY, lines.joinToString("\n")).apply()
        return true
    }
}

/** Логін/пароль для каталогів окремо від їх списку: вбудовані каталоги
 *  теж можуть попросити авторизацію (401), а їх редагувати не можна. */
object AuthStore {
    private const val PREFS = "allbooks"
    private const val KEY = "catalog_auth"

    fun load(c: Context): Map<String, Pair<String, String>> {
        val raw = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "") ?: ""
        val map = mutableMapOf<String, Pair<String, String>>()
        raw.lines().forEach { line ->
            val parts = line.split('|')
            if (parts.size >= 3 && parts[0].isNotBlank()) {
                // Пароль зберігається зашифрованим (SecretBox); старі
                // незашифровані значення читаються як є.
                map[parts[0]] = parts[1] to SecretBox.decrypt(parts[2])
            }
        }
        return map
    }

    /** False — НОВИЙ пароль не зашифрувався, нічого не записано:
     *  відкритим текстом пароль не зберігаємо ніколи. Незмінені паролі
     *  наново не шифруються (SecretBox.seal). */
    fun save(c: Context, map: Map<String, Pair<String, String>>): Boolean {
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stored = (prefs.getString(KEY, "") ?: "").lines().mapNotNull { line ->
            val parts = line.split('|')
            if (parts.size >= 3 && parts[0].isNotBlank()) parts[0] to parts[2] else null
        }.toMap()
        val lines = ArrayList<String>(map.size)
        for ((name, up) in map) {
            val clean = { s: String -> s.replace("|", " ").replace("\n", " ").trim() }
            val enc = SecretBox.seal(up.second, stored[clean(name)]) ?: return false
            lines += clean(name) + "|" + clean(up.first) + "|" + enc
        }
        prefs.edit().putString(KEY, lines.joinToString("\n")).apply()
        return true
    }
}

fun searchUrlFor(template: String, term: String): String {
    val enc = URLEncoder.encode(term, "UTF-8")
    return template.replace("{searchTerms}", enc).replace("%7BsearchTerms%7D", enc)
}

/** Одна секція результатів глобального пошуку: каталог і його книги. */
data class GlobalSection(
    val catalog: Catalog,
    val template: String?,
    val entries: List<Entry>,
    val error: String? = null
)
