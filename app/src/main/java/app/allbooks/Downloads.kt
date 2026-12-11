package app.allbooks

import android.Manifest
import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import app.allbooks.net.Net
import app.allbooks.net.NetSettings
import app.allbooks.net.ProxyMode
import app.allbooks.opds.Entry
import app.allbooks.opds.Link
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.Collections

data class DownloadItem(
    val id: Long,
    val title: String,
    val fileName: String,
    val status: Int,
    val downloaded: Long,
    val total: Long,
    val canRetry: Boolean = false,
    val safDocUri: String = "",
    // Причина останньої помилки (порожньо — без помилки); показується
    // в списку завантажень під назвою файлу.
    val error: String = ""
) {
    val progress: Float get() = if (total > 0) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f
    val percent: Int get() = (progress * 100).toInt()
    val isSuccessful: Boolean get() = status == DownloadManager.STATUS_SUCCESSFUL
    val isFailed: Boolean get() = status == DownloadManager.STATUS_FAILED
    val isActive: Boolean
        get() = status == DownloadManager.STATUS_PENDING ||
            status == DownloadManager.STATUS_RUNNING ||
            status == DownloadManager.STATUS_PAUSED
    fun statusText(s: AppStrings): String = when (status) {
        DownloadManager.STATUS_PENDING -> s.statusPending
        DownloadManager.STATUS_RUNNING -> s.statusRunning
        DownloadManager.STATUS_PAUSED -> s.statusPaused
        DownloadManager.STATUS_SUCCESSFUL -> s.statusSuccessful
        DownloadManager.STATUS_FAILED -> s.statusFailed
        else -> s.statusUnknown
    }
}

object Downloads {
    /** Максимальний розмір одного завантаження формату вбудованої
     *  читалки (SEC-05): вона все одно відкидає FB2/TXT понад 48 МБ,
     *  а EPUB понад 16 МБ на запис — 64 МБ вистачає і великим EPUB
     *  з картинками, і зупиняє безмежне качання з ворожого фіда. */
    const val MAX_DOWNLOAD_BYTES = 64L * 1024 * 1024

    /** Ліміт для решти форматів (PDF, DJVU, комікси…): вони йдуть
     *  у зовнішню читалку і законно важать сотні МБ. DownloadManager
     *  (пряма мережа) їх качає без ліміту — тож і з проксі/DoH/SAF
     *  не ріжемо їх на 64 МБ (B4), лише зупиняємо безмежний потік. */
    const val MAX_OTHER_DOWNLOAD_BYTES = 1024L * 1024 * 1024

    /** Ліміт розміру для файлу з таким іменем. */
    fun maxBytesFor(fileName: String): Long =
        if (Reader.supports(fileName)) MAX_DOWNLOAD_BYTES else MAX_OTHER_DOWNLOAD_BYTES

    /** Чи качати через OkHttp, а не системний DownloadManager. DM не знає
     *  про проксі та DoH застосунку, а головне — при редиректі (301/302/
     *  303/307) пересилає Authorization чужому хосту: AOSP DownloadThread
     *  бере Location без перевірки хоста і при повторному запиті додає
     *  всі збережені заголовки. OkHttp Authorization на чужому хості
     *  знімає сам, тому з логіном/паролем — тільки через нього. */
    fun useOkHttp(user: String?, settings: NetSettings): Boolean =
        !user.isNullOrBlank() || settings.proxyMode != ProxyMode.NONE || settings.useDoh

    /** Запит із повторами при збої з'єднання: на мобільній мережі
     *  connect інколи висить до таймаута, хоч стрічки щойно вантажилися
     *  (лог Pixel 7: coollib.com connect timeout 15 с чотири рази
     *  поспіль). Повторюємо лише сам connect (execute до заголовків),
     *  тіло не перекачуємо. Викликається з IO-потоку завантаження. */
    private fun executeWithRetry(
        client: OkHttpClient,
        request: Request,
        name: String
    ): Response {
        var lastError: IOException? = null
        for (attempt in 1..3) {
            try {
                return client.newCall(request).execute()
            } catch (e: IOException) {
                lastError = e
                AppLog.d(
                    "Download connect failed (attempt $attempt/3): " +
                        "$name: ${e.message}"
                )
                if (attempt < 3) Thread.sleep(attempt * 2000L)
            }
        }
        throw lastError ?: IOException("connect failed")
    }

    /** Файл більший за ліміт: повтор не допоможе (canRetry = false). */
    class FileTooLargeException(message: String) : IOException(message)

    internal fun tooLargeMessage(s: AppStrings, limit: Long): String =
        "${s.fileTooLarge} (> ${limit / (1024 * 1024)} ${s.mb})"

    /** Копіює потік у вихідний, обриваючись при перевищенні ліміту.
     *  Потоки не закриває — це робить викликач. Кидає
     *  FileTooLargeException з переданим повідомленням, щойно
     *  скопійовано більше ліміту. */
    internal fun copyBounded(
        input: InputStream,
        out: OutputStream,
        tooLargeMsg: String,
        limit: Long = MAX_DOWNLOAD_BYTES,
        onProgress: (Long) -> Unit
    ): Long {
        val buf = ByteArray(8192)
        var downloaded = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            downloaded += n
            if (downloaded > limit) throw FileTooLargeException(tooLargeMsg)
            out.write(buf, 0, n)
            onProgress(downloaded)
        }
        out.flush()
        return downloaded
    }

    private const val PREFS = "allbooks_downloads"
    private const val KEY = "ids"
    // Метадані задачі для повтору: url, назва, ім'я файлу, папка або SAF-адреса,
    // логін, пароль, тип ("dm" або "saf") (\u0001 — роздільник).
    private const val META_PREFIX = "meta_"

    // Стан ручних завантажень (SAF-папка і OkHttp у загальну папку
    // Завантаження): "item_<id>" = назва|ім'я файлу|статус|завантажено|всього|адреса документа.
    private const val SAF_PREFS = "allbooks_saf_downloads"
    private const val SAF_ITEM_PREFIX = "item_"

    private val safScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    // Черга записів у Room: усі upsert/delete йдуть строго по черзі,
    // інакше запізнілий PENDING/RUNNING може перетерти фінальний
    // SUCCESSFUL/FAILED (гонка записів, звіт №4 пункт 5).
    private val dbQueue = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        safScope.launch {
            for (op in dbQueue) {
                try {
                    op()
                } catch (e: Exception) {
                    AppLog.d("Room op failed: ${e.message}")
                }
            }
        }
    }

    private fun enqueueDb(op: suspend () -> Unit) {
        dbQueue.trySend(op)
    }

    // id завантажень OkHttp/SAF, чиї корутини зараз живі. Міграція їх
    // пропускає: поворот екрана (новий onCreate) не повинен валити
    // завантаження, що ще йдуть. Набір лише в пам'яті — після загибелі
    // процесу він порожній, і завислі записи чесно стають FAILED.
    private val activeIds = Collections.synchronizedSet(mutableSetOf<Long>())

    /** Чи є активні (OkHttp/SAF) завантаження: фонова перевірка підписок
     *  чекає їх завершення, перш ніж сказати системі, що завдання done. */
    fun hasActiveDownloads(): Boolean = activeIds.isNotEmpty()

    // Не більше трьох одночасних OkHttp/SAF-завантажень: пакетне
    // завантаження (до 30 книг) інакше б'є в один сервер ~30 з'єднаннями.
    private val downloadSlots = Semaphore(3)

    private fun trackedIds(c: Context): List<Long> {
        val raw = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "") ?: ""
        return raw.lines().mapNotNull { it.trim().toLongOrNull() }
    }

    // --- Room: єдине сховище завантажень.
    // Синхронний знімок рядків Room для місць без потоку («Мої книги»,
    // listDmItems, remove/uriFor/open): оновлюється колектором потоку
    // з моменту запуску застосунку (див. migrateToRoomIfNeeded).
    @Volatile
    private var cachedRows: List<DownloadEntity> = emptyList()

    // Колектор кешу Room стартує один раз за життя процесу:
    // migrateToRoomIfNeeded викликається при кожному onCreate.
    private val cacheStarted = AtomicBoolean(false)

    // DM-id, відстежувані в цьому запуску (в пам'яті; при старті
    // заповнюються з рядків Room колектором кешу). Потрібні, щоб
    // listDmItems бачив DM-задачі одразу, не чекаючи Room.
    private val trackedDmIds = Collections.synchronizedSet(mutableSetOf<Long>())

    private fun entityToItem(e: DownloadEntity): DownloadItem =
        DownloadItem(
            e.id, e.title, e.fileName, e.status, e.downloaded, e.total,
            e.hasMeta, e.safDocUri, e.error
        )

    /** Запис/оновлення рядка в Room. Метадані (url/папка/логін/пароль/тип)
     *  беруться з аргументів або зі старого рядка. Пароль шифрується
     *  SecretBox перед записом. Помилка запису не валить завантаження. */
    /** Що записати в passEncrypted рядка завантаження. Порожній вхідний
     *  пароль не стирає збережений шифр: при зламаному сховищі ключів
     *  пароль розшифровується в «», а encrypt(«») дає «» — старий шифр
     *  губився при кожному старті/повторі завантаження з логіном.
     *  Непорожній пароль шифруємо як раніше; при збої шифрування
     *  лишається старий шифр. */
    internal fun resolvePassEncrypted(pass: String?, oldEncrypted: String): String =
        if (!pass.isNullOrEmpty()) SecretBox.encrypt(pass) ?: oldEncrypted
        else oldEncrypted

    private fun upsertRow(
        c: Context, item: DownloadItem,
        url: String? = null, folder: String? = null,
        user: String? = null, pass: String? = null, kind: String? = null
    ) {
        enqueueDb {
            try {
                val dao = AppDatabase.get(c).downloadDao()
                val old = dao.getById(item.id)
                dao.insertAll(listOf(DownloadEntity(
                    id = item.id, title = item.title, fileName = item.fileName,
                    status = item.status, downloaded = item.downloaded, total = item.total,
                    safDocUri = item.safDocUri, error = item.error,
                    url = url ?: old?.url ?: "",
                    folder = folder ?: old?.folder ?: "",
                    user = user ?: old?.user ?: "",
                    passEncrypted = resolvePassEncrypted(pass, old?.passEncrypted ?: ""),
                    kind = kind ?: old?.kind ?: "saf"
                )))
            } catch (e: Exception) {
                AppLog.d("Room upsert failed: ${e.message}")
            }
        }
    }

    /** Повтор не має сенсу (файл завеликий): стираємо метадані повтору
     *  (адресу і пароль) — рядок лишається в списку з помилкою, але без
     *  кнопки «Повторити» (canRetry = hasMeta = false). */
    private fun markNotRetryable(c: Context, id: Long) {
        enqueueDb {
            try {
                val dao = AppDatabase.get(c).downloadDao()
                val old = dao.getById(id) ?: return@enqueueDb
                dao.insertAll(listOf(old.copy(url = "", user = "", passEncrypted = "")))
            } catch (e: Exception) {
                AppLog.d("Room update failed: ${e.message}")
            }
        }
    }

    private fun deleteRow(c: Context, id: Long) {
        enqueueDb {
            try {
                AppDatabase.get(c).downloadDao().deleteById(id)
            } catch (e: Exception) {
                AppLog.d("Room delete failed: ${e.message}")
            }
        }
    }

    // --- Старі prefs: ТІЛЬКИ читання для міграції при запуску.
    // Записи в prefs більше ніде не робляться; після міграції
    // старі дані лишаються на диску, але ніде не читаються.
    private fun hasMeta(c: Context, id: Long): Boolean =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).contains(META_PREFIX + id)

    private fun readMetaRaw(c: Context, id: Long): List<String>? {
        val raw = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(META_PREFIX + id, null) ?: return null
        return raw.split('\u0001')
    }

    private fun safPrefs(c: Context) =
        c.getSharedPreferences(SAF_PREFS, Context.MODE_PRIVATE)

    private fun readSafItem(c: Context, id: Long): DownloadItem? {
        val raw = safPrefs(c).getString(SAF_ITEM_PREFIX + id, null) ?: return null
        val p = raw.split('\u0001')
        if (p.size < 5) return null
        return DownloadItem(
            id = id,
            title = p[0],
            fileName = p[1],
            status = p[2].toIntOrNull() ?: DownloadManager.STATUS_FAILED,
            downloaded = p[3].toLongOrNull() ?: 0L,
            total = p[4].toLongOrNull() ?: -1L,
            canRetry = hasMeta(c, id),
            safDocUri = p.getOrNull(5) ?: "",
            error = p.getOrNull(6) ?: ""
        )
    }

    private fun listSafItems(c: Context): List<DownloadItem> {
        return safPrefs(c).all.keys
            .mapNotNull { it.removePrefix(SAF_ITEM_PREFIX).toLongOrNull() }
            .mapNotNull { readSafItem(c, it) }
    }

    // --- Сповіщення про прогрес (для SAF-завантажень; у DownloadManager
    // своє сповіщення вже є). Канал — низької важливості, без звуку.
    private const val CHANNEL_ID = "bookmriya_downloads"

    private fun notificationId(id: Long): Int = (id and 0x7fffffff).toInt()

    private fun ensureChannel(c: Context, s: AppStrings) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, s.downloads, NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun showSafNotification(c: Context, s: AppStrings, item: DownloadItem) {
        ensureChannel(c, s)
        val builder = NotificationCompat.Builder(c, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(item.title)
            .setOngoing(item.isActive)
            .setAutoCancel(!item.isActive)
            .setOnlyAlertOnce(true)
        when {
            item.isSuccessful -> {
                builder.setContentText("${s.statusSuccessful}: ${item.fileName}")
                    .setProgress(0, 0, false)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
            }
            item.isFailed -> {
                builder.setContentText("${s.statusFailed}: ${item.fileName}")
                    .setProgress(0, 0, false)
            }
            item.total > 0 -> {
                builder.setContentText("${s.downloading}: ${item.percent}%")
                    .setProgress(100, item.percent, false)
            }
            else -> {
                builder.setContentText(s.downloading)
                    .setProgress(0, 0, true)
            }
        }
        // Android 13+: без дозволу POST_NOTIFICATIONS сповіщення не показати —
        // перевіряємо явно (інакше lint MissingPermission і тихий збій).
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        NotificationManagerCompat.from(c).notify(notificationId(item.id), builder.build())
    }

    private fun cancelSafNotification(c: Context, id: Long) {
        NotificationManagerCompat.from(c).cancel(notificationId(id))
    }

    private val UNSAFE_NAME = Regex("[\\\\/:*?\"<>|\\n\\r]+")

    private fun safeTitle(entry: Entry): String =
        entry.title.replace(UNSAFE_NAME, " ").trim().take(80).ifEmpty { "book" }

    /** Ім'я файлу книги: «Назва - Автор.формат». Автор в імені — щоб різні
     *  книги з однаковою назвою («Вибране») не ділили один файл і кнопку
     *  «Читати». Без автора — як раніше, тільки назва. */
    fun fileNameFor(entry: Entry, link: Link): String {
        val author = entry.authors.firstOrNull()?.name.orEmpty()
            .replace(UNSAFE_NAME, " ").replace(Regex("\\s+"), " ").trim().take(40)
        val base = if (author.isEmpty()) safeTitle(entry) else "${safeTitle(entry)} - $author"
        return "$base.${extension(link)}"
    }

    /** Старе ім'я (до автора в імені) — щоб знаходити вже завантажені книги. */
    fun legacyFileNameFor(entry: Entry, link: Link): String =
        "${safeTitle(entry)}.${extension(link)}"

    fun extension(link: Link): String {
        val t = link.type.substringBefore(';').trim().lowercase()
        // Запакований FB2: або тип каже "zip", або суфікс в адресі (#81:
        // application/octet-stream з .../book.fb2.zip).
        val zippedFb2 = link.format == "fb2" &&
            (t.contains("zip") || link.href.substringBefore('?').substringBefore('#')
                .lowercase().endsWith(".fb2.zip"))
        return if (zippedFb2) "fb2.zip" else link.format
    }

    /** Batch priority: FB2, zipped FB2, EPUB, other book formats, TXT, archives/unknown. */
    fun preferredLink(entry: Entry): Link? {
        val links = entry.links.filter { it.isAcquisition }
        if (links.isEmpty()) return null
        fun rank(l: Link): Int {
            val t = l.type.substringBefore(';').trim().lowercase()
            return when (l.format) {
                "fb2" -> if (t.contains("zip")) 1 else 0
                "epub" -> 2
                "mobi", "azw", "pdf", "djvu", "cbz", "cbr", "doc", "docx", "rtf", "html", "htm" -> 3
                "txt" -> 4
                else -> 5
            }
        }
        return links.minByOrNull { rank(it) }
    }

    /** Почати одне завантаження. Повертає false, якщо не вдалося стати в чергу.
     *  quiet = true — без сповіщень-тостів про кожен файл (для пакетного завантаження). */
    fun start(
        context: Context,
        entry: Entry,
        link: Link,
        s: AppStrings,
        user: String? = null,
        pass: String? = null,
        folder: String = "BookMriya",
        settings: NetSettings = NetSettings(),
        safFolderUri: String = "",
        quiet: Boolean = false,
        authHost: String? = null
    ): Boolean {
        val name = fileNameFor(entry, link)
        // Логін/пароль — тільки на той хост, для якого їх видано:
        // посилання з фіда може вести на чужий хост, а OkHttp знімає
        // Authorization лише при перенаправленні, не на першому запиті.
        val (authUser, authPass) = if (authHost != null &&
            Uri.parse(link.href).host != authHost
        ) {
            AppLog.d("Download start: credentials skipped (link host != $authHost)")
            null to null
        } else {
            user to pass
        }
        val via = when {
            safFolderUri.isNotBlank() -> "saf"
            useOkHttp(authUser, settings) -> "okhttp"
            else -> "dm"
        }
        AppLog.d("Download start: $name (${link.format}) via $via")
        return if (safFolderUri.isNotBlank()) {
            startSaf(context, link.href, entry.title, name, safFolderUri, authUser, authPass, settings, s, quiet)
        } else {
            enqueue(context, link.href, entry.title, name, folder, authUser, authPass, s, settings, quiet)
        }
    }

    /** Повторна спроба невдалого завантаження за збереженими метаданими. */
    fun retry(context: Context, id: Long, s: AppStrings) {
        safScope.launch {
            val entity = try {
                AppDatabase.get(context).downloadDao().getById(id)
            } catch (e: Exception) {
                null
            }
            if (entity == null || entity.url.isBlank()) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, s.openFailed, Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            val user = entity.user.ifEmpty { null }
            val pass = entity.passEncrypted.ifEmpty { null }
                ?.let { SecretBox.decrypt(it) }?.ifEmpty { null }
            val settings = SettingsStore.load(context)
            remove(context, id)
            // Старт — на головному потоці: там Toast «Завантажується».
            // Новий id інший, тож видалення старого рядка не заважає.
            withContext(Dispatchers.Main) {
                if (entity.kind == "saf") {
                    startSaf(context, entity.url, entity.title, entity.fileName, entity.folder, user, pass, settings, s)
                } else if (entity.kind == "okhttp") {
                    startOkHttp(context, entity.url, entity.title, entity.fileName, entity.folder, user, pass, settings, s)
                } else {
                    enqueue(context, entity.url, entity.title, entity.fileName, entity.folder, user, pass, s, settings)
                }
            }
        }
    }

    /** Одноразова міграція старих prefs у Room. Викликається при запуску
     *  застосунку — при КОЖНОМУ onCreate (запуск, поворот, зміна теми/мови),
     *  тому: міграція prefs — лише раз за прапорцем, колектор кешу — один
     *  на процес, а завислі ручні завантаження перевіряються в Room
     *  при кожному запуску. Пароль копіюється зашифрованим (SecretBox),
     *  без розшифровки. Помилка міграції не повинна валити застосунок. */
    fun migrateToRoomIfNeeded(context: Context) {
        val appContext = context.applicationContext
        safScope.launch {
            // 1. Кеш рядків Room: один колектор на процес. DM-задачі
            // беремо з Room, а не зі старих prefs (звіт №4, №1).
            if (cacheStarted.compareAndSet(false, true)) {
                launch {
                    AppDatabase.get(appContext).downloadDao().observeAll()
                        .catch { e -> AppLog.d("Room cache failed: ${e.message}") }
                        .collect { rows ->
                            cachedRows = rows
                            rows.filter { it.kind == "dm" }
                                .forEach { trackedDmIds.add(it.id) }
                        }
                }
            }
            try {
                val db = AppDatabase.get(appContext)
                val dao = db.downloadDao()

                // 2. Старі prefs: лише один раз (звіт №4, №3), інакше
                // видалене користувачем поверталося б при кожному запуску.
                val flags = appContext.getSharedPreferences(
                    "allbooks_migration", Context.MODE_PRIVATE
                )
                if (!flags.getBoolean("downloads_prefs_to_room", false)) {
                    val rows = mutableListOf<DownloadEntity>()
                    // Ручні завантаження: завислі — у FAILED, недокачаний
                    // файл не лишаємо (інакше висить у папці як сміття).
                    for (item in listSafItems(appContext)) {
                        var status = item.status
                        if ((item.status == DownloadManager.STATUS_RUNNING ||
                                item.status == DownloadManager.STATUS_PENDING) &&
                            item.id !in activeIds
                        ) {
                            if (item.safDocUri.isNotBlank()) {
                                try {
                                    val uri = Uri.parse(item.safDocUri)
                                    if (uri.authority == "media") {
                                        appContext.contentResolver.delete(uri, null, null)
                                    } else if (uri.authority != MyBooks.providerAuthority(appContext)) {
                                        DocumentsContract.deleteDocument(appContext.contentResolver, uri)
                                    }
                                } catch (ignored: Exception) {
                                }
                            }
                            cancelSafNotification(appContext, item.id)
                            status = DownloadManager.STATUS_FAILED
                        }
                        val meta = readMetaRaw(appContext, item.id)
                        rows += DownloadEntity(
                            id = item.id,
                            title = item.title,
                            fileName = item.fileName,
                            status = status,
                            downloaded = item.downloaded,
                            total = item.total,
                            safDocUri = item.safDocUri,
                            error = item.error,
                            url = meta?.getOrNull(0) ?: "",
                            folder = meta?.getOrNull(3) ?: "",
                            user = meta?.getOrNull(4) ?: "",
                            passEncrypted = meta?.getOrNull(5) ?: "",
                            kind = meta?.getOrNull(6) ?: "saf"
                        )
                    }
                    // DM-задачі: тільки метадані для повтору; живий статус
                    // і прогрес далі беруться з DownloadManager.
                    for (id in trackedIds(appContext)) {
                        val meta = readMetaRaw(appContext, id) ?: continue
                        rows += DownloadEntity(
                            id = id,
                            title = meta.getOrNull(1) ?: "",
                            fileName = meta.getOrNull(2) ?: "",
                            url = meta.getOrNull(0) ?: "",
                            folder = meta.getOrNull(3) ?: "",
                            user = meta.getOrNull(4) ?: "",
                            passEncrypted = meta.getOrNull(5) ?: "",
                            kind = meta.getOrNull(6) ?: "dm"
                        )
                    }
                    if (rows.isNotEmpty()) dao.insertAll(rows)
                    AppLog.d("Room migration: ${rows.size} rows")
                    flags.edit().putBoolean("downloads_prefs_to_room", true).apply()
                }

                enqueueDb {
                    // 3. Завислі ручні завантаження з Room (звіт №4, №2; звіт №5, №1).
                    // Усередині черги: усі раніше поставлені записи вже виконані.
                    val stale = dao.observeAll().first().filter {
                        it.kind != "dm" &&
                            (it.status == DownloadManager.STATUS_RUNNING ||
                                it.status == DownloadManager.STATUS_PENDING) &&
                            it.id !in activeIds
                    }
                    for (row in stale) {
                        if (row.safDocUri.isNotBlank()) {
                            try {
                                val uri = Uri.parse(row.safDocUri)
                                if (uri.authority == "media") {
                                    appContext.contentResolver.delete(uri, null, null)
                                } else if (uri.authority != MyBooks.providerAuthority(appContext)) {
                                    DocumentsContract.deleteDocument(appContext.contentResolver, uri)
                                }
                            } catch (ignored: Exception) {
                            }
                        }
                        cancelSafNotification(appContext, row.id)
                        dao.insertAll(listOf(row.copy(status = DownloadManager.STATUS_FAILED)))
                    }
                }
            } catch (e: Exception) {
                AppLog.d("Room migration failed: ${e.message}")
            }
        }
    }

    /** Ім'я папки завантажень без шляхів і службових знаків:
     * слеш, зворотний слеш і «..» не пускаються назовні папки Завантаження. */
    fun cleanFolderName(folder: String): String = folder
        .replace(Regex("[\\\\/:*?\"<>|\\n\\r]+"), " ")
        .replace("..", " ")
        .trim()
        .ifEmpty { "BookMriya" }

    private fun enqueue(context: Context, url: String, title: String, name: String, folder: String, user: String?, pass: String?, s: AppStrings, settings: NetSettings = NetSettings(), quiet: Boolean = false): Boolean {
        val cleanFolder = cleanFolderName(folder)
        if (useOkHttp(user, settings)) {
            return startOkHttp(context, url, title, name, cleanFolder, user, pass, settings, s, quiet)
        }
        return try {
            val req = DownloadManager.Request(Uri.parse(url))
                .setTitle(title)
                .setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                )
                .setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS,
                    "$cleanFolder/$name"
                )
                .addRequestHeader("User-Agent", "BookMriya/2.0 (Android)")
            if (!user.isNullOrBlank()) {
                req.addRequestHeader("Authorization", Credentials.basic(user, pass ?: ""))
            }
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val id = dm.enqueue(req)
            trackedDmIds.add(id)
            upsertRow(
                context,
                DownloadItem(id, title, name, DownloadManager.STATUS_PENDING, 0L, -1L, true),
                url = url, folder = cleanFolder, user = user, pass = pass, kind = "dm"
            )
            if (!quiet) Toast.makeText(context, "${s.downloading}: $name", Toast.LENGTH_SHORT).show()
            true
        } catch (e: Exception) {
            AppLog.d("Download failed (dm): $name: ${e.message}")
            if (!quiet) Toast.makeText(context, "${s.errorTitle}: ${e.message}", Toast.LENGTH_LONG).show()
            false
        }
    }

    /**
     * Завантаження у загальну папку Завантаження через OkHttp (клієнт
     * застосунку — з проксі та DoH). Android 10+: пишемо в
     * MediaStore.Downloads; старіше — звичайним файлом у публічну
     * папку Завантаження. Стан зберігається, як у SAF-завантажень,
     * тому запис видно в списку, його можна відкрити, повторити і видалити.
     */
    private fun startOkHttp(
        context: Context,
        url: String,
        title: String,
        name: String,
        folder: String,
        user: String?,
        pass: String?,
        settings: NetSettings,
        s: AppStrings,
        quiet: Boolean = false
    ): Boolean {
        val appContext = context.applicationContext
        var id = System.currentTimeMillis()
        while (id in activeIds || cachedRows.any { it.id == id }) id++
        activeIds.add(id)
        // Черга: PENDING і без сповіщення, поки семафор не пустить
        // корутину — інакше пакет з 30 книг дає 30 сповіщень одразу.
        val item = DownloadItem(
            id = id, title = title, fileName = name,
            status = DownloadManager.STATUS_PENDING,
            downloaded = 0L, total = -1L, canRetry = true
        )
        upsertRow(appContext, item, url = url, folder = folder, user = user, pass = pass, kind = "okhttp")
        if (!quiet) Toast.makeText(context, "${s.downloading}: $name", Toast.LENGTH_SHORT).show()
        safScope.launch {
            try {
                downloadSlots.withPermit {
            // Семафор пустив: тепер справді RUNNING — і сповіщення.
            upsertRow(appContext, item.copy(status = DownloadManager.STATUS_RUNNING))
            showSafNotification(appContext, s, item.copy(status = DownloadManager.STATUS_RUNNING))
            var downloaded = 0L
            var total = -1L
            var docUri: Uri? = null
            var targetFile: File? = null
            var lastSave = 0L
            var errorMsg = ""
            val limit = maxBytesFor(name)
            val tooLarge = tooLargeMessage(s, limit)
            fun saveProgress(status: Int) {
                val cur = item.copy(
                    status = status, downloaded = downloaded, total = total,
                    safDocUri = docUri?.toString() ?: "", error = errorMsg
                )
                upsertRow(appContext, cur)
                showSafNotification(appContext, s, cur)
            }
            try {
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", "BookMriya/2.0 (Android)")
                if (!user.isNullOrBlank()) {
                    reqBuilder.header("Authorization", Credentials.basic(user, pass ?: ""))
                }
                val client = Net.buildClient(settings)
                executeWithRetry(client, reqBuilder.build(), name).use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                    val body = resp.body ?: throw IOException("empty body")
                    total = body.contentLength()
                    if (total > limit) throw FileTooLargeException(tooLarge)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val values = ContentValues().apply {
                            put(MediaStore.Downloads.DISPLAY_NAME, name)
                            put(MediaStore.Downloads.MIME_TYPE, MyBooks.mimeFor(name))
                            put(MediaStore.Downloads.RELATIVE_PATH, "Download/$folder")
                            // Недокачаний файл не видно іншим застосункам,
                            // поки качається.
                            put(MediaStore.Downloads.IS_PENDING, 1)
                        }
                        docUri = appContext.contentResolver.insert(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, values
                        ) ?: throw IOException("MediaStore insert returned null")
                        appContext.contentResolver.openOutputStream(docUri!!)?.use { out ->
                            body.byteStream().use { input ->
                                downloaded = copyBounded(input, out, tooLarge, limit) { d ->
                                    downloaded = d
                                    val now = System.currentTimeMillis()
                                    if (now - lastSave > 500) {
                                        lastSave = now
                                        saveProgress(DownloadManager.STATUS_RUNNING)
                                    }
                                }
                            }
                        } ?: throw IOException("cannot open output stream")
                        // Файл докачано — показати його іншим застосункам.
                        val done = ContentValues().apply {
                            put(MediaStore.Downloads.IS_PENDING, 0)
                        }
                        appContext.contentResolver.update(docUri!!, done, null, null)
                    } else {
                        val dir = File(
                            Environment.getExternalStoragePublicDirectory(
                                Environment.DIRECTORY_DOWNLOADS
                            ), folder
                        )
                        if (!dir.exists()) dir.mkdirs()
                        targetFile = File(dir, name)
                        FileOutputStream(targetFile!!).use { out ->
                            body.byteStream().use { input ->
                                downloaded = copyBounded(input, out, tooLarge, limit) { d ->
                                    downloaded = d
                                    val now = System.currentTimeMillis()
                                    if (now - lastSave > 500) {
                                        lastSave = now
                                        saveProgress(DownloadManager.STATUS_RUNNING)
                                    }
                                }
                            }
                        }
                        docUri = FileProvider.getUriForFile(
                            appContext, MyBooks.providerAuthority(appContext), targetFile!!
                        )
                    }
                }
                saveProgress(DownloadManager.STATUS_SUCCESSFUL)
            } catch (e: Exception) {
                AppLog.d("Download failed (okhttp): $name: ${e.message}")
                errorMsg = e.message ?: e.javaClass.simpleName
                if (docUri != null) {
                    try {
                        appContext.contentResolver.delete(docUri!!, null, null)
                    } catch (ignored: Exception) {
                    }
                }
                targetFile?.delete()
                saveProgress(DownloadManager.STATUS_FAILED)
                if (e is FileTooLargeException) markNotRetryable(appContext, item.id)
            }
                }
            } finally {
                enqueueDb { activeIds.remove(id) }
            }
        }
        return true
    }

    /**
     * Завантаження у папку, вибрану через файловий менеджер (SAF).
     * DownloadManager туди писати не вміє, тому качаємо самі через OkHttp
     * і пишемо через ContentResolver; прогрес видно в списку завантажень.
     */
    private fun startSaf(
        context: Context,
        url: String,
        title: String,
        name: String,
        folderUri: String,
        user: String?,
        pass: String?,
        settings: NetSettings,
        s: AppStrings,
        quiet: Boolean = false
    ): Boolean {
        val appContext = context.applicationContext
        var id = System.currentTimeMillis()
        while (id in activeIds || cachedRows.any { it.id == id }) id++
        activeIds.add(id)
        // Черга: PENDING і без сповіщення, поки семафор не пустить
        // корутину — інакше пакет з 30 книг дає 30 сповіщень одразу.
        val item = DownloadItem(
            id = id, title = title, fileName = name,
            status = DownloadManager.STATUS_PENDING,
            downloaded = 0L, total = -1L, canRetry = true
        )
        upsertRow(appContext, item, url = url, folder = folderUri, user = user, pass = pass, kind = "saf")
        if (!quiet) Toast.makeText(context, "${s.downloading}: $name", Toast.LENGTH_SHORT).show()
        safScope.launch {
            try {
                downloadSlots.withPermit {
            // Семафор пустив: тепер справді RUNNING — і сповіщення.
            upsertRow(appContext, item.copy(status = DownloadManager.STATUS_RUNNING))
            showSafNotification(appContext, s, item.copy(status = DownloadManager.STATUS_RUNNING))
            var downloaded = 0L
            var total = -1L
            var docUri: Uri? = null
            var lastSave = 0L
            var errorMsg = ""
            val limit = maxBytesFor(name)
            val tooLarge = tooLargeMessage(s, limit)
            fun saveProgress(status: Int) {
                val cur = item.copy(
                    status = status, downloaded = downloaded, total = total,
                    safDocUri = docUri?.toString() ?: "", error = errorMsg
                )
                upsertRow(appContext, cur)
                showSafNotification(appContext, s, cur)
            }
            try {
                val treeUri = Uri.parse(folderUri)
                val treeDoc = DocumentsContract.buildDocumentUriUsingTree(
                    treeUri, DocumentsContract.getTreeDocumentId(treeUri)
                )
                docUri = DocumentsContract.createDocument(
                    appContext.contentResolver, treeDoc,
                    MyBooks.mimeFor(name), name
                ) ?: throw IOException("createDocument returned null")
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", "BookMriya/2.0 (Android)")
                if (!user.isNullOrBlank()) {
                    reqBuilder.header("Authorization", Credentials.basic(user, pass ?: ""))
                }
                val client = Net.buildClient(settings)
                executeWithRetry(client, reqBuilder.build(), name).use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                    val body = resp.body ?: throw IOException("empty body")
                    total = body.contentLength()
                    if (total > limit) throw FileTooLargeException(tooLarge)
                    saveProgress(DownloadManager.STATUS_RUNNING)
                    appContext.contentResolver.openOutputStream(docUri)?.use { out ->
                        body.byteStream().use { input ->
                            downloaded = copyBounded(input, out, tooLarge, limit) { d ->
                                downloaded = d
                                val now = System.currentTimeMillis()
                                if (now - lastSave > 500) {
                                    lastSave = now
                                    saveProgress(DownloadManager.STATUS_RUNNING)
                                }
                            }
                        }
                    } ?: throw IOException("cannot open output stream")
                }
                saveProgress(DownloadManager.STATUS_SUCCESSFUL)
            } catch (e: Exception) {
                AppLog.d("Download failed (saf): $name: ${e.message}")
                errorMsg = e.message ?: e.javaClass.simpleName
                if (docUri != null) {
                    try {
                        DocumentsContract.deleteDocument(appContext.contentResolver, docUri)
                    } catch (ignored: Exception) {
                    }
                }
                saveProgress(DownloadManager.STATUS_FAILED)
                if (e is FileTooLargeException) markNotRetryable(appContext, item.id)
            }
                }
            } finally {
                enqueueDb { activeIds.remove(id) }
            }
        }
        return true
    }

    /** DM-задачі з живим статусом із DownloadManager (один запит на всі id).
     *  Викликається з екрана «Завантаження» раз на 2 с для прогресу. */
    fun listDmItems(context: Context, s: AppStrings): List<DownloadItem> {
        val out = mutableListOf<DownloadItem>()
        val ids = trackedDmIds.toList()
        if (ids.isEmpty()) return out
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val query = DownloadManager.Query().setFilterById(*ids.toLongArray())
        val cursor: Cursor = try {
            dm.query(query)
        } catch (e: Exception) {
            return out
        }
        cursor.use {
            val idCol = it.getColumnIndex(DownloadManager.COLUMN_ID)
            val titleCol = it.getColumnIndex(DownloadManager.COLUMN_TITLE)
            val statusCol = it.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val downloadedCol = it.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val totalCol = it.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val uriCol = it.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
            while (it.moveToNext()) {
                val id = if (idCol >= 0) it.getLong(idCol) else continue
                val title = if (titleCol >= 0) it.getString(titleCol) ?: s.book else s.book
                val status = if (statusCol >= 0) it.getInt(statusCol) else DownloadManager.STATUS_FAILED
                val downloaded = if (downloadedCol >= 0) it.getLong(downloadedCol) else 0L
                val total = if (totalCol >= 0) it.getLong(totalCol) else -1L
                val uri = if (uriCol >= 0) it.getString(uriCol) ?: "" else ""
                // COLUMN_LOCAL_URI — це Uri.fromFile: пробіли й кирилиця
                // в %XX-кодуванні. Ім'я беремо з рядка Room (чисте),
                // інакше — декодований сегмент адреси.
                val fileName = cachedRows.find { it.id == id }?.fileName?.ifBlank { null }
                    ?: Uri.parse(uri).lastPathSegment?.ifBlank { null }
                    ?: uri.substringAfterLast('/').ifBlank { title }
                out.add(DownloadItem(id, title, fileName, status, downloaded, total, cachedRows.find { it.id == id }?.hasMeta ?: false))
            }
        }
        return out
    }

    /** Ручні завантаження (SAF/OkHttp) з Room — живий потік для екрана
     *  «Завантаження». DM-задачі тут нема: їхній статус живий
     *  з DownloadManager (див. listDmItems). */
    fun observeSafItems(context: Context): Flow<List<DownloadItem>> =
        AppDatabase.get(context).downloadDao().observeAll()
            .map { rows -> rows.filter { it.kind != "dm" }.map(::entityToItem) }
            .flowOn(Dispatchers.IO)

    /** Повний список для «Моїх книг» та інших місць без потоку:
     *  ручні — зі знімка Room, DM — живий статус. */
    fun list(context: Context, s: AppStrings): List<DownloadItem> {
        val out = mutableListOf<DownloadItem>()
        out.addAll(cachedRows.filter { it.kind != "dm" }.map(::entityToItem))
        out.addAll(listDmItems(context, s))
        // Старіші — внизу, нові — вгорі (за id, він росте)
        return out.sortedByDescending { it.id }
    }

    fun remove(context: Context, id: Long) {
        val row = cachedRows.find { it.id == id }
        if (row != null && row.kind != "dm") {
            if (row.safDocUri.isNotBlank()) {
                try {
                    val uri = Uri.parse(row.safDocUri)
                    when (uri.authority) {
                        // Файл з MediaStore (OkHttp-завантаження, Android 10+).
                        "media" -> context.contentResolver.delete(uri, null, null)
                        // Звичайний файл у папці Завантаження (OkHttp, старіше
                        // Android 10): FileProvider не видаляє, стираємо файл
                        // напряму за метаданими (папка/ім'я).
                        MyBooks.providerAuthority(context) -> {
                            File(
                                Environment.getExternalStoragePublicDirectory(
                                    Environment.DIRECTORY_DOWNLOADS
                                ), "${row.folder}/${row.fileName}"
                            ).delete()
                        }
                        else -> DocumentsContract.deleteDocument(
                            context.contentResolver, uri
                        )
                    }
                } catch (e: Exception) {
                    // ігноруємо — головне прибрати зі списку
                }
            }
            cancelSafNotification(context, id)
            deleteRow(context, id)
            return
        }
        try {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.remove(id)
        } catch (e: Exception) {
            // ігноруємо — головне прибрати зі списку
        }
        trackedDmIds.remove(id)
        deleteRow(context, id)
    }

    /** URI готового файлу завантаження (для «Відкрити» з «Моїх книг»). */
    fun uriFor(context: Context, id: Long): Uri? {
        val safItem = cachedRows.find { it.id == id && it.kind != "dm" }?.let(::entityToItem)
        if (safItem != null) {
            if (safItem.safDocUri.isBlank()) return null
            return Uri.parse(safItem.safDocUri)
        }
        return try {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.getUriForDownloadedFile(id)
        } catch (e: Exception) {
            null
        }
    }

    fun open(context: Context, id: Long, s: AppStrings) {
        val safItem = cachedRows.find { it.id == id && it.kind != "dm" }?.let(::entityToItem)
        if (safItem != null) {
            if (safItem.safDocUri.isBlank()) {
                Toast.makeText(context, s.fileNotReady, Toast.LENGTH_SHORT).show()
                return
            }
            try {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(safItem.safDocUri), "application/octet-stream")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val chooser = Intent.createChooser(intent, s.openBook)
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(chooser)
            } catch (e: Exception) {
                Toast.makeText(context, "${s.openFailed}: ${e.message}", Toast.LENGTH_LONG).show()
            }
            return
        }
        try {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val uri = dm.getUriForDownloadedFile(id)
            if (uri == null) {
                Toast.makeText(context, s.fileNotReady, Toast.LENGTH_SHORT).show()
                return
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/octet-stream")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            // Дати системі вибрати читалку; якщо типу не впізнає — відкрити як файл
            val chooser = Intent.createChooser(intent, s.openBook)
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        } catch (e: Exception) {
            Toast.makeText(context, "${s.openFailed}: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    /** Назва папки з адреси SAF-дерева (напр. "primary:Download/Книги" → "Книги"). */
    fun safDisplayName(treeUri: String): String {
        return try {
            val id = DocumentsContract.getTreeDocumentId(Uri.parse(treeUri))
            id.substringAfterLast(':').substringAfterLast('/').ifBlank { treeUri }
        } catch (e: Exception) {
            treeUri
        }
    }
}
