package app.allbooks

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.allbooks.net.Net
import app.allbooks.net.NetSettings
import app.allbooks.opds.Entry
import app.allbooks.opds.Feed
import app.allbooks.opds.Link
import app.allbooks.opds.OpdsParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayInputStream

/** Стан стрічки каталогу: завантаження, заголовок, книги, помилка, «назад». */
data class CatalogUiState(
    val loading: Boolean = false,
    val title: String? = null,
    val entries: List<Entry> = emptyList(),
    val error: String? = null,
    val canGoBack: Boolean = false,
    val isHome: Boolean = true,
    val feed: Feed? = null,
    // id поточного кроку стека: за ним екран тримає позицію прокрутки.
    val navId: Int = 0
)

/** Стан глобального пошуку (одне поле по всіх каталогах). */
data class GlobalSearchState(
    val query: String = "",
    val searching: Boolean = false,
    val sections: List<GlobalSection> = emptyList(),
    val done: Boolean = false
)

/** Один крок навігації стрічкою: адреси для спроби + каталог, звідки прийшли. */
/**
 * Крок стека навігації. feed — кеш завантаженої сторінки: «Назад» показує
 * її одразу, без повторного запиту в мережу. id — унікальний номер кроку,
 * за ним екран тримає позицію прокрутки.
 */
private data class NavEntry(
    val urls: List<String>,
    val catalog: Catalog?,
    val id: Int,
    var feed: Feed? = null
)

/**
 * Стан перегляду каталогів: стек навігації, завантаження стрічки,
 * глобальний пошук, вибрана книга, підписки, власні каталоги.
 * Живе довше за екран: поворот телефона стрічку не губить.
 * Налаштування, завантаження і читалка тут не чіпаються.
 */
class CatalogViewModel(app: Application) : AndroidViewModel(app) {
    private val context = app.applicationContext

    private val _uiState = MutableStateFlow(CatalogUiState())
    val uiState: StateFlow<CatalogUiState> = _uiState.asStateFlow()

    private val _currentCatalog = MutableStateFlow<Catalog?>(null)
    val currentCatalog: StateFlow<Catalog?> = _currentCatalog.asStateFlow()

    private val _customCatalogs = MutableStateFlow(CustomStore.load(context))
    val customCatalogs: StateFlow<List<Catalog>> = _customCatalogs.asStateFlow()

    private val _selectedBook = MutableStateFlow<Entry?>(null)
    val selectedBook: StateFlow<Entry?> = _selectedBook.asStateFlow()

    private val _selectedBookCatalog = MutableStateFlow<Catalog?>(null)
    val selectedBookCatalog: StateFlow<Catalog?> = _selectedBookCatalog.asStateFlow()

    private val _selectedBookTemplate = MutableStateFlow<String?>(null)
    val selectedBookTemplate: StateFlow<String?> = _selectedBookTemplate.asStateFlow()

    private val _globalSearch = MutableStateFlow(GlobalSearchState())
    val globalSearch: StateFlow<GlobalSearchState> = _globalSearch.asStateFlow()

    private val _subscriptions = MutableStateFlow<List<Subscription>>(emptyList())
    val subscriptions: StateFlow<List<Subscription>> = _subscriptions.asStateFlow()

    private val _newIds = MutableStateFlow<Set<String>>(emptySet())
    val newIds: StateFlow<Set<String>> = _newIds.asStateFlow()

    private val _favourites = MutableStateFlow<List<Favourite>>(emptyList())
    val favourites: StateFlow<List<Favourite>> = _favourites.asStateFlow()

    private val _authRequired = MutableStateFlow(false)
    val authRequired: StateFlow<Boolean> = _authRequired.asStateFlow()

    private var navStack = listOf<NavEntry>()
    private var loadJob: Job? = null
    private var searchJob: Job? = null
    private var nextNavId = 1
    // Позиція прокрутки стрічки за id кроку стека (індекс + зсув).
    private val feedScroll = mutableMapOf<Int, Pair<Int, Int>>()

    init {
        refreshSubscriptions()
        refreshFavourites()
        // Стартова сторінка: відкрити вибраний каталог одразу при запуску.
        val name = SettingsStore.load(context).startCatalog
        if (name.isNotBlank()) {
            (CATALOGS + _customCatalogs.value).firstOrNull { it.name == name }?.let { openCatalog(it) }
        }
    }

    fun refreshSubscriptions() {
        _subscriptions.value = SubscriptionsStore.load(context)
    }

    fun refreshFavourites() {
        _favourites.value = FavouritesStore.load(context)
    }

    /** Перечитати власні каталоги зі сховища (після імпорту резервної копії):
     *  інакше список на головній і save/delete працюють зі старим знімком. */
    fun reloadCustomCatalogs() {
        _customCatalogs.value = CustomStore.load(context)
    }

    /** Після імпорту копії: каталоги, підписки й закладки — заново зі сховищ. */
    fun reloadAfterImport() {
        reloadCustomCatalogs()
        refreshSubscriptions()
        refreshFavourites()
    }

    /** Додати книгу в закладки або прибрати її звідти. */
    fun toggleFavourite(entry: Entry) {
        val catalog = _selectedBookCatalog.value ?: _currentCatalog.value
        val list = FavouritesStore.load(context).toMutableList()
        val idx = list.indexOfFirst { it.entry.id == entry.id }
        if (idx >= 0) {
            list.removeAt(idx)
        } else {
            list.add(
                0,
                Favourite(
                    entry,
                    catalog?.name ?: "",
                    catalog?.urls?.firstOrNull() ?: ""
                )
            )
        }
        FavouritesStore.save(context, list)
        _favourites.value = list
    }

    /** Прибрати закладку зі списку (кнопка «✕» на екрані закладок). */
    fun removeFavourite(fav: Favourite) {
        val list = FavouritesStore.load(context)
            .filter { it.entry.id != fav.entry.id }
        FavouritesStore.save(context, list)
        _favourites.value = list
    }

    /** Відкрити закладку: знайти її каталог і показати сторінку книги. */
    fun openFavourite(fav: Favourite) {
        val catalog = (CATALOGS + _customCatalogs.value)
            .firstOrNull { it.urls.firstOrNull() == fav.catalogUrl }
            ?: _currentCatalog.value
        selectBook(fav.entry, catalog)
    }

    /** Логін/пароль каталогу: свої поля у власного, інакше збережені окремо в AuthStore. */
    fun credsFor(cat: Catalog): Pair<String?, String?> {
        val auth = AuthStore.load(context)
        // Ключ — назва + адреса: два каталоги з однаковою назвою не повинні
        // ділити один пароль. Старий ключ (тільки назва) читаємо для
        // сумісності з паролями, збереженими раніше.
        val key = authKey(cat)
        val u = cat.user.takeIf { it.isNotBlank() }
            ?: auth[key]?.first ?: auth[cat.name]?.first
        val p = if (cat.user.isNotBlank()) cat.pass
            else auth[key]?.second ?: auth[cat.name]?.second
        return u to p
    }

    private fun authKey(cat: Catalog): String =
        cat.name + " :: " + (cat.urls.firstOrNull().orEmpty())

    /** Збережена позиція прокрутки стрічки для кроку стека. */
    fun feedScroll(id: Int): Pair<Int, Int> = feedScroll[id] ?: (0 to 0)

    fun saveFeedScroll(id: Int, index: Int, offset: Int) {
        feedScroll[id] = index to offset
    }

    /** Логін/пароль для сторінки вибраної книги: її каталог або поточний. */
    fun detailCreds(): Pair<String?, String?> {
        val cat = _selectedBookCatalog.value ?: _currentCatalog.value ?: return null to null
        return credsFor(cat)
    }

    /** Хост каталогу сторінки вибраної книги: логін/пароль можна
     *  віддавати тільки йому — посилання з фіда може вести на чужий хост. */
    fun detailAuthHost(): String? {
        val cat = _selectedBookCatalog.value ?: _currentCatalog.value ?: return null
        return Uri.parse(cat.urls.firstOrNull().orEmpty()).host
    }

    fun openCatalog(c: Catalog) {
        _currentCatalog.value = c
        push(NavEntry(c.urls, c, nextNavId++))
    }

    /** Відкрити адресу в стрічці; catalog — якщо переходимо в інший каталог. */
    fun openUrl(url: String, catalog: Catalog? = null) {
        if (catalog != null) _currentCatalog.value = catalog
        push(NavEntry(listOf(url), catalog ?: _currentCatalog.value, nextNavId++))
    }

    /**
     * Наступна сторінка стрічки («Далі»): додає новий крок у стек,
     * щоб «Назад» повертав на попередню сторінку, а не додому.
     * Сторінка лишається в кеші кроку, тож повернення — без мережі.
     */
    fun openNextPage(url: String) {
        openUrl(url)
    }

    /** Відкрити підписку: нові книги показати, мітки «НОВЕ» скинути.
     *  Логін/пароль — з каталогу підписки (за її authHost), інакше —
     *  збережені в самій підписці: з головної поточного каталогу нема,
     *  і без цього запит ішов без пароля (401 без діалогу логіна). */
    fun openSubscription(url: String, ids: Set<String>): Boolean {
        _newIds.value = ids
        val all = SubscriptionsStore.load(context)
        val sub = all.firstOrNull { it.url == url }
        val cleared = all.map {
            if (it.url == url) it.copy(newIds = emptySet()) else it
        }
        val saved = SubscriptionsStore.save(context, cleared)
        refreshSubscriptions()
        openUrl(url, sub?.let { catalogForSubscription(it) })
        return saved
    }

    /** Каталог для підписки: власний/вбудований з тим самим хостом, що
     *  видав пароль; інакше — тимчасовий каталог з логіном/паролем підписки
     *  (адреса — сама підписка, тож пароль піде тільки на її хост). */
    private fun catalogForSubscription(sub: Subscription): Catalog? {
        val host = sub.authHost.ifBlank { Uri.parse(sub.url).host.orEmpty() }
        if (host.isBlank()) return null
        val known = (_customCatalogs.value + CATALOGS).firstOrNull { cat ->
            Uri.parse(cat.urls.firstOrNull().orEmpty()).host.equals(host, ignoreCase = true)
        }
        if (known != null) return known
        if (sub.user.isBlank()) return null
        if (!Uri.parse(sub.url).host.equals(host, ignoreCase = true)) return null
        return Catalog(sub.name, "", listOf(sub.url), sub.user, sub.pass)
    }

    fun goHome() {
        loadJob?.cancel()
        navStack = emptyList()
        _currentCatalog.value = null
        _selectedBook.value = null
        _selectedBookCatalog.value = null
        _selectedBookTemplate.value = null
        _newIds.value = emptySet()
        clearGlobalSearch()
        _uiState.value = CatalogUiState()
    }

    /** Назад: спочатку закрити книгу, потім — крок стрічки. True — обробили. */
    fun onBack(): Boolean {
        if (_selectedBook.value != null) {
            closeBook()
            return true
        }
        if (navStack.isEmpty()) return false
        navStack = navStack.dropLast(1)
        if (navStack.isEmpty()) {
            _currentCatalog.value = null
            _newIds.value = emptySet()
        } else {
            // Каталог кроку, на який повертаємось (після переходу з
            // підписки чи книги іншого каталогу — пароль саме його).
            navStack.last().catalog?.let { _currentCatalog.value = it }
        }
        loadTop()
        return true
    }

    fun reload() = loadTop(force = true)

    fun selectBook(e: Entry, catalog: Catalog? = null, template: String? = null) {
        _selectedBook.value = e
        _selectedBookCatalog.value = catalog
        _selectedBookTemplate.value = template
    }

    fun closeBook() {
        _selectedBook.value = null
        _selectedBookCatalog.value = null
        _selectedBookTemplate.value = null
    }

    fun setGlobalQuery(q: String) {
        // Порожнє поле — скасувати пошук, що ще йде: інакше запізнілі
        // секції з'являються під порожнім полем.
        if (q.isBlank()) {
            clearGlobalSearch()
            return
        }
        _globalSearch.update { it.copy(query = q) }
    }

    fun clearGlobalSearch() {
        searchJob?.cancel()
        _globalSearch.value = GlobalSearchState()
    }

    // Глобальний пошук: питаємо всі каталоги паралельно. У кожного свій
    // шаблон пошуку (беремо з кореневої стрічки каталогу), тому спочатку
    // вантажимо корінь, потім — пошук за шаблоном. Секції з'являються
    // по мірі надходження, а не всі разом; один каталог не тримає
    // крутилку довше 15 с (два запити, таймаут на обидва разом).
    fun submitGlobalSearch() {
        val q = _globalSearch.value.query.trim()
        if (q.isEmpty()) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _globalSearch.update { it.copy(searching = true, done = false, sections = emptyList()) }
            val settings = SettingsStore.load(context)
            val catalogs = CATALOGS + _customCatalogs.value
            try {
                coroutineScope {
                    catalogs.forEach { cat ->
                        launch(Dispatchers.IO) {
                            val section: GlobalSection? = try {
                                withTimeout(15_000) {
                                    // Блокуючий execute() не реагує на
                                    // скасування корутини: жорсткий ліміт
                                    // всього запиту — callTimeout клієнта.
                                    val client = Net.buildClient(settings).newBuilder()
                                        .callTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
                                        .build()
                                    val (u, p) = credsFor(cat)
                                    val authHost = cat.urls.firstOrNull()
                                        ?.let { Uri.parse(it).host }
                                    val root = Net.fetchFirst(client, cat.urls, u, p, authHost)
                                    val rootFeed = OpdsParser.parse(
                                        ByteArrayInputStream(root.bytes), root.url
                                    )
                                    val template = rootFeed.searchUrl
                                        ?: return@withTimeout null
                                    val sr = Net.fetchFirst(
                                        client, listOf(searchUrlFor(template, q)), u, p, authHost
                                    )
                                    val sfeed = OpdsParser.parse(
                                        ByteArrayInputStream(sr.bytes), sr.url
                                    )
                                    GlobalSection(cat, template, sfeed.entries)
                                }
                            } catch (e: TimeoutCancellationException) {
                                // Таймаут цього каталогу: тільки його секція
                                // стає помилкою, решта каталогів шукається далі.
                                AppLog.d("Global search timeout for ${cat.name}")
                                GlobalSection(cat, null, emptyList(), e.message)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                AppLog.d("Global search failed for ${cat.name}: ${e.message}")
                                GlobalSection(cat, null, emptyList(), e.message)
                            }
                            // Скасованому пошуку запізніла секція не
                            // потрібна: інакше вона лізе в новий стан.
                            if (section != null && isActive) {
                                _globalSearch.update { cur ->
                                    cur.copy(sections = cur.sections + section)
                                }
                            }
                        }
                    }
                }
            } finally {
                // Скасованому пошуку стан не чіпаємо: його вже скинув той,
                // хто скасував (новий пошук, очищення або «Додому»).
                if (isActive) {
                    _globalSearch.update { it.copy(searching = false, done = true) }
                }
            }
        }
    }

    /** Зберегти логін/пароль після 401 і перезавантажити стрічку.
     *  False — пароль не зберігся (сховище ключів недоступне):
     *  діалог лишається відкритим, пароль — у полях. */
    fun saveAuth(user: String, pass: String): Boolean {
        val cat = _currentCatalog.value ?: return false
        // Актуальний список зі сховища, а не знімок у пам'яті.
        val custom = CustomStore.load(context)
        val saved = if (custom.any { it.name == cat.name && it.urls == cat.urls }) {
            val updated = cat.copy(user = user, pass = pass)
            val next = custom.map { if (it.name == cat.name && it.urls == cat.urls) updated else it }
            if (!CustomStore.save(context, next)) return false
            _customCatalogs.value = next
            replaceInStack(cat, updated)
            _currentCatalog.value = updated
            true
        } else {
            // Пароль — під новим ключем (назва + адреса); старий запис
            // за назвою прибираємо, щоб не лишалося дубля.
            val auth = AuthStore.load(context)
                .filterKeys { it != cat.name } + (authKey(cat) to (user to pass))
            if (!AuthStore.save(context, auth)) return false
            true
        }
        AppLog.d("Auth saved for ${cat.name}")
        _authRequired.value = false
        loadTop()
        return saved
    }

    fun dismissAuth() {
        _authRequired.value = false
    }

    /** Показати діалог логіна/пароля знову (кнопка на екрані помилки 401). */
    fun requestAuth() {
        _authRequired.value = true
    }

    /** Додати або відредагувати власний каталог (з діалогу). Null — адреса закоротка. */
    fun saveCustomCatalog(name: String, url: String, user: String, pass: String, old: Catalog?): Catalog? {
        var u = url.trim()
        if (u.isNotEmpty() && !u.startsWith("http", ignoreCase = true)) u = "https://$u"
        val n = name.replace("|", " ").replace("\n", " ").trim().ifEmpty { u }
        if (u.length <= 8) return null
        val cat = Catalog(n, u, listOf(u), user.trim(), pass)
        // Читаємо сховище, а не знімок у пам'яті: після імпорту копії
        // знімок застарілий, і збереження стирало б імпортовані каталоги.
        val custom = CustomStore.load(context)
        val next = if (old != null) {
            var replaced = false
            val mapped = custom.map {
                if (!replaced && sameCatalog(it, old)) { replaced = true; cat } else it
            }
            if (replaced) mapped else mapped + cat
        } else custom + cat
        // Спершу диск, потім пам'ять: при невдачі збереження
        // діалог лишається відкритим, а пароль — у полях.
        if (!CustomStore.save(context, next)) return null
        _customCatalogs.value = next
        if (old != null) {
            replaceInStack(old, cat)
            if (_currentCatalog.value == old) _currentCatalog.value = cat
        }
        return cat
    }

    fun deleteCustomCatalog(c: Catalog): Boolean {
        val next = CustomStore.load(context).filterNot { sameCatalog(it, c) }
        if (!CustomStore.save(context, next)) return false
        _customCatalogs.value = next
        return true
    }

    // Той самий власний каталог: назва + адреса (пароль у сховищі й
    // у знімку може відрізнятися — після імпорту або зміни пароля).
    private fun sameCatalog(a: Catalog, b: Catalog): Boolean =
        a.name == b.name && a.urls == b.urls

    /** Оновити каталог у кроках стека (новий пароль — і для «Назад»). */
    private fun replaceInStack(old: Catalog, new: Catalog) {
        navStack = navStack.map { if (it.catalog == old) it.copy(catalog = new) else it }
    }

    private fun push(entry: NavEntry) {
        _selectedBook.value = null
        _selectedBookCatalog.value = null
        _selectedBookTemplate.value = null
        navStack = navStack + entry
        loadTop()
    }

    private fun loadTop(force: Boolean = false) {
        loadJob?.cancel()
        val top = navStack.lastOrNull()
        if (top == null) {
            _uiState.value = CatalogUiState()
            return
        }
        // «Назад» на вже завантажену сторінку: показати кеш одразу,
        // без повторного запиту в мережу. force — явне оновлення.
        if (!force && top.feed != null) {
            val feed = top.feed!!
            _uiState.value = CatalogUiState(
                loading = false,
                title = feed.title,
                entries = feed.entries,
                error = null,
                canGoBack = true,
                isHome = false,
                feed = feed,
                navId = top.id
            )
            return
        }
        val catalog = _currentCatalog.value
        val (user, pass) = catalog?.let { credsFor(it) } ?: (null to null)
        val authHost = catalog?.urls?.firstOrNull()?.let { Uri.parse(it).host }
        loadJob = viewModelScope.launch {
            _uiState.value = CatalogUiState(
                loading = true, canGoBack = true, isHome = false, navId = top.id
            )
            try {
                val settings = SettingsStore.load(context)
                val feed = withContext(Dispatchers.IO) {
                    val client = Net.buildClient(settings)
                    val r = Net.fetchFirst(client, top.urls, user, pass, authHost)
                    OpdsParser.parse(ByteArrayInputStream(r.bytes), r.url)
                }
                top.feed = feed
                _uiState.value = CatalogUiState(
                    loading = false,
                    title = feed.title,
                    entries = feed.entries,
                    error = null,
                    canGoBack = true,
                    isHome = false,
                    feed = feed,
                    navId = top.id
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.d("Feed error: ${e.message}")
                _uiState.value = CatalogUiState(
                    loading = false,
                    title = null,
                    entries = emptyList(),
                    error = e.message ?: e.javaClass.simpleName,
                    canGoBack = true,
                    isHome = false,
                    feed = null,
                    navId = top.id
                )
                if (e.message?.startsWith("HTTP 401") == true) _authRequired.value = true
            }
        }
    }
}
