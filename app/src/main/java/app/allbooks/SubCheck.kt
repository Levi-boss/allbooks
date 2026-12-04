package app.allbooks

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.allbooks.net.Net
import app.allbooks.net.NetSettings
import app.allbooks.opds.Entry
import app.allbooks.opds.Link
import app.allbooks.opds.OpdsParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.ByteArrayInputStream

/**
 * Перевірка підписок на нові книги: та сама логіка «НОВЕ», що й на екрані
 * Підписок. Оновлює ті самі збережені списки відомих/нових id, тому
 * мітки «НОВЕ» на екрані Підписок працюють як раніше.
 */
object SubCheck {
    private const val CHANNEL_ID = "bookmriya_subscriptions"
    private const val NOTIFICATION_ID = 1001
    private const val AUTO_MAX_PER_SUB = 5

    /** Книга проходить фільтр, якщо ключових слів нема або хоч одне
     *  (через кому) є підрядком назви чи імені автора (без регістру). */
    fun matchesKeywords(entry: Entry, keywords: String): Boolean {
        val words = keywords.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        val haystack = (listOf(entry.title) + entry.authors.map { it.name })
            .joinToString(" ").lowercase()
        return words.any { haystack.contains(it) }
    }

    /** Посилання на завантаження у бажаному форматі (fb2/epub/txt);
     *  якщо такого нема — найкраще доступне (preferredLink). */
    fun linkForFormat(entry: Entry, preferredFormat: String?): Link? {
        val links = entry.links.filter { it.isAcquisition }
        if (links.isEmpty()) return null
        val fmt = preferredFormat?.trim()?.lowercase().orEmpty()
        if (fmt.isNotEmpty()) {
            // Порівнюємо нормалізований формат, а не сирий MIME-тип:
            // "application/x-fictionbook+xml" не містить "fb2", хоча це FB2.
            // text/plain теж уже нормалізовано до "txt" (Link.format).
            val ranked = links.filter { it.format == fmt }
            if (ranked.isNotEmpty()) return Downloads.preferredLink(entry.copy(links = ranked))
        }
        return Downloads.preferredLink(entry)
    }

    /** Shared trust anchor for feed checks and automatic downloads. */
    internal fun authHost(sub: Subscription): String? =
        sub.authHost.ifBlank { sub.url.toHttpUrlOrNull()?.host }

    /** Одна перевірка підписки: фід → оновлена підписка + свіжі
     *  (щойно виявлені) записи, що відповідають фільтру.
     *  knownIds — усі id фіда (як раніше); newIds і свіжі —
     *  тільки ті, що пройшли фільтр за ключовими словами. */
    fun checkOne(client: OkHttpClient, sub: Subscription): Pair<Subscription, List<Entry>> {
        val r = Net.fetchFirst(
            client, listOf(sub.url),
            sub.user.ifBlank { null }, sub.pass.ifBlank { null },
            // Пароль — тільки на хост каталогу, що його видав;
            // старі підписки без нього — на хост самої підписки.
            authHost = authHost(sub)
        )
        val feed = OpdsParser.parse(ByteArrayInputStream(r.bytes), r.url)
        val allIds = feed.entries.map { it.id }.toSet()
        val matching = feed.entries.filter { matchesKeywords(it, sub.includeKeywords) }
        val matchingIds = matching.map { it.id }.toSet()
        // Нові id накопичуємо: інакше мітка «НОВЕ» зникала вже
        // після наступної перевірки, навіть якщо користувач
        // книгу не бачив. Перша перевірка (відомих ще нема) —
        // лише запам'ятовує базу, без «нових» і без сповіщення.
        val newIds = if (sub.knownIds.isEmpty()) {
            sub.newIds intersect matchingIds
        } else {
            (sub.newIds + (matchingIds - sub.knownIds)) intersect matchingIds
        }
        val fresh = if (sub.knownIds.isEmpty()) {
            emptyList()
        } else {
            matching.filter { it.id !in sub.knownIds }
        }
        // Відомі id накопичуємо: інакше неповна відповідь сервера
        // (200 OK зі скороченим списком) стирає базу, і книги
        // наступного разу знову «нові» — з масовим повторним
        // завантаженням. Ліміт — щоб набір не ріс без меж.
        val knownIds = if (sub.knownIds.size + allIds.size > 5000) allIds
            else sub.knownIds + allIds
        return sub.copy(
            knownIds = knownIds,
            newIds = newIds,
            lastCheck = System.currentTimeMillis()
        ) to fresh
    }

    /** Автозавантаження свіжих книг підписки (якщо ввімкнено):
     *  кожна — у бажаному форматі, тихо (без тостів). Не більше
     *  5 за одну перевірку і тільки не по мобільній мережі:
     *  пропущені лишаються з міткою «НОВЕ» для ручного завантаження. */
    fun autoDownloadFresh(
        context: Context, settings: NetSettings, s: AppStrings,
        sub: Subscription, fresh: List<Entry>
    ) {
        if (!sub.autoDownload || fresh.isEmpty()) return
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (cm.isActiveNetworkMetered) {
            AppLog.d("SubCheck: автозавантаження пропущено (мобільна мережа)")
            return
        }
        for (entry in fresh.take(AUTO_MAX_PER_SUB)) {
            try {
                val link = linkForFormat(entry, sub.preferredFormat) ?: continue
                Downloads.start(
                    context, entry, link, s,
                    sub.user.ifBlank { null }, sub.pass.ifBlank { null },
                    settings.downloadFolder, settings, settings.safFolderUri,
                    quiet = true, authHost = authHost(sub)
                )
            } catch (e: Exception) {
                AppLog.d("SubCheck autodownload failed for ${entry.title}: ${e.message}")
            }
        }
    }

    /** Злити результати перевірки з поточним збереженим списком:
     *  поки йшла мережева перевірка, користувач міг додати/видалити
     *  підписку або очистити мітки — прямий save() старого знімка
     *  ці зміни затре. Видалені підписки не воскресають, додані —
     *  лишаються як є. */
    fun mergeResults(
        current: List<Subscription>,
        before: List<Subscription>,
        updated: List<Subscription>
    ): List<Subscription> {
        val beforeByUrl = before.associateBy { it.url }
        val afterByUrl = updated.associateBy { it.url }
        return current.map { cur ->
            val b = beforeByUrl[cur.url]
            val a = afterByUrl[cur.url]
            if (a == null || b == null) cur
            else cur.copy(
                knownIds = if (cur.knownIds == b.knownIds) a.knownIds
                    else (cur.knownIds + a.knownIds).toList().takeLast(5000).toSet(),
                newIds = cur.newIds + (a.newIds - b.newIds),
                lastCheck = maxOf(cur.lastCheck, a.lastCheck)
            )
        }
    }

    suspend fun run(context: Context) {
        // Перевірка, мітки «НОВЕ» й автозавантаження — завжди (якщо є
        // підписки); вимкнені сповіщення зупиняють лише сповіщення.
        val settings = SettingsStore.load(context)
        val lang = AppLanguages.resolve(LanguageStore.load(context))
        val s = AppLanguages.stringsFor(lang)
        val subs = SubscriptionsStore.load(context)
        if (subs.isEmpty()) return
        val results = withContext(Dispatchers.IO) {
            val client = Net.buildClient(settings)
            subs.map { sub ->
                try {
                    checkOne(client, sub)
                } catch (e: Exception) {
                    AppLog.d("SubCheck failed for ${sub.name}: ${e.message}")
                    sub to emptyList()
                }
            }
        }
        val updated = results.map { it.first }
        // Не записали нові відомі id — наступний запуск знову вважатиме
        // ці книги новими: без сповіщень і автозавантаження, інакше вони
        // повторюються щоразу (B1). Мітки «НОВЕ» з'являться наступного разу.
        if (!SubscriptionsStore.update(context) { current ->
                mergeResults(current, subs, updated)
            }) {
            AppLog.d("SubCheck: subscriptions not saved, skipping notify/autodownload")
            return
        }
        results.forEach { (sub, fresh) ->
            autoDownloadFresh(context, settings, s, sub, fresh)
        }
        // Сповіщати лише про знайдене в цьому запуску: мітки «НОВЕ»
        // накопичуються, інакше те саме сповіщення повторюється щодня.
        val freshSubs = results.filter { it.second.isNotEmpty() }
        if (settings.notifyNewBooks && freshSubs.isNotEmpty()) {
            showNotification(context, s, freshSubs)
        }
    }

    private fun showNotification(
        context: Context, s: AppStrings, fresh: List<Pair<Subscription, List<Entry>>>
    ) {
        // Без дозволу на сповіщення (Android 13+) — мовчки пропускаємо.
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            nm.getNotificationChannel(CHANNEL_ID) == null
        ) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, s.notifyTitle, NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        // Рахуємо лише знайдене в цьому запуску: newIds накопичуються,
        // інакше сповіщення показувало б старі непрочитані «НОВЕ».
        val total = fresh.sumOf { it.second.size }
        val lines = fresh.take(5).joinToString("\n") { (sub, entries) ->
            val kind = if (sub.type == "series") s.series else s.author
            "$kind: ${sub.name} — ${entries.size}"
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("${s.notifyTitle}: $total")
            .setContentText(lines)
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        nm.notify(NOTIFICATION_ID, notification)
    }
}
