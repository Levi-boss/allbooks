package app.allbooks

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.allbooks.net.Net
import app.allbooks.opds.Author
import app.allbooks.opds.Entry
import app.allbooks.opds.Feed
import app.allbooks.opds.Link
import app.allbooks.opds.OpdsParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream

/** Шукає адресу сторінки з книгами автора: пов'язане посилання, uri автора або пошук. */
private fun authorTarget(a: Author, e: Entry, searchTemplate: String?): String? {
    val nameLc = a.name.lowercase()
    val atomLinks = e.links.filter { it.type.contains("atom") }

    atomLinks.firstOrNull { it.title.lowercase().contains(nameLc) }?.let { return it.href }

    if (e.authors.size == 1) {
        atomLinks.firstOrNull {
            val t = it.title.lowercase()
            t.contains("автор") || t.contains("author")
        }?.let { return it.href }
    }

    val u = a.uri
    if (u.startsWith("http") && (u.contains("opds") || u.contains("author"))) return u

    if (searchTemplate != null) return searchUrlFor(searchTemplate, a.name)
    return null
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLog.d("BookMriya start")
        // Одноразова міграція старих prefs завантажень у Room
        // (завислі — у FAILED) + запуск кеша рядків Room.
        Downloads.migrateToRoomIfNeeded(this)
        ThemeChoice.set(SettingsStore.load(this).theme)
        ThemeChoice.setAmoledMode(SettingsStore.load(this).amoled)
        ThemeChoice.setColorsMode(SettingsStore.load(this).colors)
        // Фонова перевірка підписок (раз на день). Сповіщення про нові
        // книги — окремий перемикач; вимкнені сповіщення перевірку,
        // мітки «НОВЕ» й автозавантаження не зупиняють.
        SubCheckScheduler.schedule(this)
        enableEdgeToEdge()
        setContent {
            val dark = themeIsDark(ThemeChoice.theme)
            AllBooksTheme(
                dark = dark,
                amoled = ThemeChoice.amoled,
                dynamic = ThemeChoice.colors == "dynamic",
                brand = ThemeChoice.colors == "brand"
            ) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    CatalogScreen()
                }
            }
        }
    }
}

/** Вибір теми: "system" (як у телефоні), "light", "dark";
 *  кольори: "dynamic" (Material You зі шпалер), "brand" (фірмовий червоний). */
object ThemeChoice {
    var theme by mutableStateOf("system")
        private set
    var amoled by mutableStateOf(false)
        private set
    var colors by mutableStateOf("dynamic")
        private set

    fun set(t: String) {
        theme = t
    }

    fun setAmoledMode(v: Boolean) {
        amoled = v
    }

    fun setColorsMode(c: String) {
        colors = c
    }
}

@Composable
private fun themeIsDark(theme: String): Boolean = when (theme) {
    "light" -> false
    "dark" -> true
    else -> isSystemInDarkTheme()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen() {
    val context = LocalContext.current
    val vm: CatalogViewModel = viewModel()
    val uiState by vm.uiState.collectAsState()
    val currentCatalog by vm.currentCatalog.collectAsState()
    val custom by vm.customCatalogs.collectAsState()
    val selected by vm.selectedBook.collectAsState()
    val globalSearch by vm.globalSearch.collectAsState()
    val selectedBookTemplate by vm.selectedBookTemplate.collectAsState()
    val newIds by vm.newIds.collectAsState()
    val favs by vm.favourites.collectAsState()
    val showAuth by vm.authRequired.collectAsState()
    var settings by remember { mutableStateOf(SettingsStore.load(context)) }
    var languagePref by remember { mutableStateOf(LanguageStore.load(context)) }
    val lang = AppLanguages.resolve(languagePref)
    val s = AppLanguages.stringsFor(lang)
    var showSettings by remember { mutableStateOf(false) }
    var showDownloads by remember { mutableStateOf(false) }
    var showMyBooks by remember { mutableStateOf(false) }
    var readingBook by remember { mutableStateOf<ReaderBook?>(null) }

    // Остання прочитана книга — для кнопки «Продовжити читання» (FAB
    // внизу праворуч); файл шукаємо тільки при натисканні.
    val lastRead = ReaderStore.lastRead(context)

    val continueScope = rememberCoroutineScope()
    fun onContinueReading() {
        val fileName = lastRead?.first ?: return
        // Список файлів (диск, SAF, DownloadManager) — не на головному
        // потоці: повільний SAF-провайдер інакше дає ANR.
        continueScope.launch {
            val myBook = withContext(Dispatchers.IO) {
                Reader.downloadedMap(context, settings, s)[fileName]
            }
            if (myBook != null) {
                readingBook = ReaderBook.fromMyBook(myBook)
            } else {
                ReaderStore.clearLastRead(context)
                Toast.makeText(context, s.continueMissing, Toast.LENGTH_SHORT).show()
            }
        }
    }
    var showSubscriptions by remember { mutableStateOf(false) }
    var showFavourites by remember { mutableStateOf(false) }
    var showSamlib by remember { mutableStateOf(false) }
    var editingCatalog by remember { mutableStateOf<Catalog?>(null) }
    var showMenu by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    var showAdd by remember { mutableStateOf(false) }
    var folderSetupDismissed by remember { mutableStateOf(false) }
    var folderDraft by remember { mutableStateOf(settings.downloadFolder) }

    // Дозвіл на запис файлів (Android 12 і старіше; на 13+ його вже нема —
    // доступ дає вибір папки через файловий менеджер). Питаємо раз при запуску.
    // Сповіщення питаємо теж при першому відкритті, одразу після діалогу
    // вибору папки (maybeAskNotifications), з поясненням.
    var showNotifExplain by remember { mutableStateOf(false) }
    var pendingNotifAsk by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Відповідь на сповіщення (так чи ні) — питали, більше не питаємо.
        if (pendingNotifAsk) {
            pendingNotifAsk = false
            markNotifAsked(context)
        }
    }

    // Сповіщення: питаємо один раз — при першому відкритті, одразу після
    // діалогу вибору папки, з коротким поясненням. Виклики при першій
    // підписці/завантаженні лишаються як запасні. Відмовився — більше
    // не питаємо.
    fun maybeAskNotifications() {
        if (Build.VERSION.SDK_INT < 33) return
        if (ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        ) return
        if (notifAsked(context)) return
        showNotifExplain = true
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT <= 32 &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    // Сповіщення — відразу при першому відкритті, щойно закриється діалог
    // вибору папки (щоб діалоги не накладалися один на одного). На
    // наступних запусках maybeAskNotifications нічого не робить: дозвіл
    // уже є або вже питали.
    LaunchedEffect(settings.folderChosen, folderSetupDismissed) {
        if (settings.folderChosen || folderSetupDismissed) {
            maybeAskNotifications()
        }
    }

    // Вибір папки через файловий менеджер (SAF) при першому запуску.
    val firstRunFolderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (e: Exception) {
                // дозвіл не зберігся — папка все одно спробує працювати
            }
            val updated = settings.copy(
                downloadFolder = Downloads.safDisplayName(uri.toString()),
                folderChosen = true,
                safFolderUri = uri.toString()
            )
            settings = updated
            if (!SettingsStore.save(context, updated)) {
                Toast.makeText(context, s.savePasswordFailed, Toast.LENGTH_SHORT).show()
            }
            folderSetupDismissed = true
        }
    }

    LaunchedEffect(searchExpanded) {
        if (searchExpanded) searchFocus.requestFocus()
    }

    LaunchedEffect(settings.theme) {
        ThemeChoice.set(settings.theme)
    }

    LaunchedEffect(settings.amoled) {
        ThemeChoice.setAmoledMode(settings.amoled)
    }

    LaunchedEffect(settings.colors) {
        ThemeChoice.setColorsMode(settings.colors)
    }

    // Нова стрічка — ховаємо поле пошуку в ній (як було при зміні current).
    LaunchedEffect(uiState.feed) {
        searchExpanded = false
    }

    BackHandler(enabled = uiState.canGoBack || selected != null) {
        vm.onBack()
    }
    BackHandler(enabled = showSettings) { showSettings = false }
    BackHandler(enabled = showDownloads) { showDownloads = false }
    BackHandler(enabled = showMyBooks) { showMyBooks = false }
    BackHandler(enabled = showSubscriptions) { showSubscriptions = false }
    BackHandler(enabled = showFavourites) { showFavourites = false }
    // Читалка — найвищий шар: її можна відкрити з будь-якого екрана
    // («Читати» у «Моїх книгах»), тому перевіряється першою. Інакше
    // onRead ставив readingBook, але екран лишався старим, і читалка
    // з'являлася тільки після повернення назад.
    if (readingBook != null) {
        ReaderScreen(
            s = s,
            book = readingBook!!,
            dark = themeIsDark(settings.theme),
            onBack = { readingBook = null }
        )
        return
    }
    if (showSubscriptions) {
        SubscriptionsScreen(
            s = s,
            settings = settings,
            onBack = {
                showSubscriptions = false
                // Екран підписок міг їх змінити: інакше ✓/+ на книзі
                // працюють зі старим списком.
                vm.refreshSubscriptions()
            },
            onOpen = { url, ids ->
                showSubscriptions = false
                if (!vm.openSubscription(url, ids)) {
                    Toast.makeText(context, s.savePasswordFailed, Toast.LENGTH_SHORT).show()
                }
            }
        )
        return
    }
    if (showSamlib) {
        SamlibScreen(
            s = s,
            settings = settings,
            onBack = { showSamlib = false },
            onRead = { readingBook = it }
        )
        return
    }
    if (showFavourites) {
        FavouritesScreen(
            s = s,
            favourites = favs,
            onBack = { showFavourites = false },
            onOpen = { fav ->
                showFavourites = false
                vm.openFavourite(fav)
            },
            onRemove = { fav -> vm.removeFavourite(fav) }
        )
        return
    }
    if (showSettings) {
        SettingsScreen(
            s = s,
            settings = settings,
            language = languagePref,
            catalogs = (CATALOGS + custom).map { it.name },
            onLanguageChange = { languagePref = it; LanguageStore.save(context, it) },
            onSettingsChange = {
                settings = it
                if (!SettingsStore.save(context, it)) {
                    Toast.makeText(context, s.savePasswordFailed, Toast.LENGTH_SHORT).show()
                }
            },
            onBack = { showSettings = false },
            onDataImported = { vm.reloadAfterImport() }
        )
        return
    }
    if (showDownloads) {
        DownloadsScreen(s = s, onBack = { showDownloads = false })
        return
    }
    if (showMyBooks) {
        MyBooksScreen(
            s = s,
            settings = settings,
            onBack = { showMyBooks = false },
            onRead = { readingBook = ReaderBook.fromMyBook(it) }
        )
        return
    }
    if (showAdd || editingCatalog != null) {
        CatalogDialog(
            s = s,
            initial = editingCatalog,
            onDismiss = { showAdd = false; editingCatalog = null },
            onSave = { name, url, user, pass ->
                if (vm.saveCustomCatalog(name, url, user, pass, editingCatalog) != null) {
                    showAdd = false
                    editingCatalog = null
                } else {
                    // Null — або закоротка адреса (діалог просто лишається),
                    // або пароль не зберігся (тоді попереджаємо).
                    val u = url.trim()
                    val full = if (u.isNotEmpty() && !u.startsWith("http", ignoreCase = true)) "https://$u" else u
                    if (full.length > 8) {
                        Toast.makeText(context, s.savePasswordFailed, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
    }

    if (showAuth && currentCatalog != null) {
        val (authUser, authPass) = vm.detailCreds()
        AuthDialog(
            s = s,
            catalogName = currentCatalog!!.name,
            isHttp = httpPasswordWarning(
                currentCatalog!!.urls.firstOrNull() ?: ""
            ),
            initialUser = authUser ?: "",
            initialPass = authPass ?: "",
            onDismiss = { vm.dismissAuth() },
            onSave = { user, pass ->
                if (!vm.saveAuth(user, pass)) {
                    Toast.makeText(context, s.savePasswordFailed, Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    // Пояснення перед системним запитом на сповіщення (перше відкриття
    // застосунку). «Не треба» — більше не питаємо.
    if (showNotifExplain) {
        AlertDialog(
            onDismissRequest = { showNotifExplain = false },
            title = { Text(s.notifyAskTitle) },
            text = { Text(s.notifyAskText) },
            confirmButton = {
                TextButton(onClick = {
                    showNotifExplain = false
                    pendingNotifAsk = true
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }) { Text(s.notifyAllow) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showNotifExplain = false
                    markNotifAsked(context)
                }) { Text(s.notifySkip) }
            }
        )
    }

    // Перший запуск: якщо папку завантажень ще не вибирали — запитати одразу.
    if (!settings.folderChosen && !folderSetupDismissed) {
        AlertDialog(
            onDismissRequest = { folderSetupDismissed = true },
            title = { Text(s.firstRunFolderTitle) },
            text = {
                Column {
                    Text(s.firstRunFolderHint, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = folderDraft,
                        onValueChange = { folderDraft = it },
                        singleLine = true,
                        label = { Text(s.downloadFolder) },
                        placeholder = { Text("BookMriya") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { firstRunFolderPicker.launch(null) }) {
                        Text(s.chooseFolder)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val chosen = Downloads.cleanFolderName(folderDraft)
                    val updated = settings.copy(downloadFolder = chosen, folderChosen = true)
                    settings = updated
                    if (!SettingsStore.save(context, updated)) {
                        Toast.makeText(context, s.savePasswordFailed, Toast.LENGTH_SHORT).show()
                    }
                    folderSetupDismissed = true
                }) { Text(s.save) }
            },
            dismissButton = {
                TextButton(onClick = { folderSetupDismissed = true }) { Text(s.later) }
            }
        )
    }

    val sel = selected
    val scope = rememberCoroutineScope()
    val subs by vm.subscriptions.collectAsState()
    val isSubscribed = { url: String -> subs.any { it.url == url } }
    // Підписки, що зараз зберігаються (запит бази ще йде): друге
    // натискання «+» не створює дубль.
    val subscribing = remember { mutableSetOf<String>() }

    // Для сторінки книги: якщо її відкрито з глобального пошуку —
    // шаблон пошуку і логін/пароль її каталогу, інакше — поточної стрічки.
    val detailTemplate = selectedBookTemplate ?: uiState.feed?.searchUrl
    val (detailUser, detailPass) = vm.detailCreds()

    // Додому: список каталогів, як у старої програми.
    fun goHome() {
        vm.goHome()
        query = ""
        searchExpanded = false
    }

    // Підписка: зберігаємо поточний список книг як базу, щоб новими
    // вважалися лише книги, що з'являться після підписки.
    fun toggleSubscription(type: String, name: String, url: String, user: String?, pass: String?) {
        if (url in subscribing) return
        // Свіжий список зі сховища, а не знімок ViewModel: інакше
        // відписка воскрешає підписки, видалені на екрані «Підписки».
        val stored = SubscriptionsStore.load(context)
        if (stored.any { it.url == url }) {
            if (!SubscriptionsStore.update(context) { current ->
                    current.filterNot { it.url == url }
                }) {
                Toast.makeText(context, s.subsSaveFailed, Toast.LENGTH_SHORT).show()
                return
            }
            vm.refreshSubscriptions()
            Toast.makeText(context, s.unsubscribed, Toast.LENGTH_SHORT).show()
            return
        }
        maybeAskNotifications()
        subscribing.add(url)
        scope.launch {
          try {
            val baseline = try {
                withContext(Dispatchers.IO) {
                    val client = Net.buildClient(settings)
                    val r = Net.fetchFirst(
                        client, listOf(url), user, pass,
                        authHost = vm.detailAuthHost()
                    )
                    OpdsParser.parse(ByteArrayInputStream(r.bytes), r.url).entries.map { it.id }.toSet()
                }
            } catch (e: Exception) {
                emptySet()
            }
            if (!SubscriptionsStore.update(context) { current ->
                if (current.any { it.url == url }) current
                else current + Subscription(
                    type = type, name = name, url = url,
                    knownIds = baseline, newIds = emptySet(),
                    lastCheck = System.currentTimeMillis(),
                    user = user ?: "",
                    pass = pass ?: "",
                    authHost = vm.detailAuthHost() ?: ""
                )
            }) {
                Toast.makeText(context, s.savePasswordFailed, Toast.LENGTH_SHORT).show()
                return@launch
            }
            vm.refreshSubscriptions()
            Toast.makeText(context, s.subscribed, Toast.LENGTH_SHORT).show()
          } finally {
            subscribing.remove(url)
          }
        }
    }

    val title = when {
        sel != null -> sel.title
        uiState.isHome -> s.appNameRunes
        else -> uiState.title ?: s.loading
    }

    // Стрічка каталогу — панель, що згортається: великий заголовок
    // зверху (повний, у 2 рядки), при прокрутці — звичайний. На решті
    // екранів — звичайна центрована панель, дубль заголовка в тілі
    // стрічки прибрано.
    val isFeed = sel == null && !uiState.isHome
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val barContainerColor = if (themeIsDark(settings.theme)) Color(0xFF121212) else Color.White

    val navIcon: @Composable () -> Unit = {
        Box {
            IconButton(onClick = { showMenu = true }) {
                Icon(
                    painter = painterResource(R.drawable.ic_gear_old),
                    contentDescription = s.menu
                )
            }
            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false }
            ) {
                DropdownMenuItem(
                    text = { Text(s.downloads) },
                    onClick = { showMenu = false; showDownloads = true }
                )
                DropdownMenuItem(
                    text = { Text(s.myBooks) },
                    onClick = { showMenu = false; showMyBooks = true }
                )
                DropdownMenuItem(
                    text = { Text(s.subscriptions) },
                    onClick = { showMenu = false; showSubscriptions = true }
                )
                DropdownMenuItem(
                    text = { Text(s.favourites) },
                    onClick = { showMenu = false; showFavourites = true }
                )
                DropdownMenuItem(
                    text = { Text(s.settings) },
                    onClick = { showMenu = false; showSettings = true }
                )
                DropdownMenuItem(
                    text = { Text(s.addCatalog) },
                    onClick = { showMenu = false; showAdd = true }
                )
            }
        }
    }

    val barActions: @Composable RowScope.() -> Unit = {
        if (!uiState.isHome || sel != null) {
            IconButton(onClick = { goHome() }) {
                Icon(Icons.Filled.Home, contentDescription = s.home)
            }
        }
        if (sel == null && uiState.feed?.searchUrl != null) {
            IconButton(onClick = { searchExpanded = !searchExpanded }) {
                Icon(Icons.Filled.Search, contentDescription = s.search)
            }
        }
        if (sel == null && uiState.feed != null) {
            IconButton(onClick = {
                val updated = settings.copy(feedGrid = !settings.feedGrid)
                settings = updated
                if (!SettingsStore.save(context, updated)) {
                    Toast.makeText(context, s.savePasswordFailed, Toast.LENGTH_SHORT).show()
                }
            }) {
                Text(
                    if (settings.feedGrid) "☰" else "▦",
                    fontSize = 22.sp
                )
            }
        }
    }

    Scaffold(
        modifier = if (isFeed) Modifier.nestedScroll(scrollBehavior.nestedScrollConnection) else Modifier,
        floatingActionButton = {
            if (sel == null && uiState.isHome && lastRead != null &&
                !globalSearch.searching && globalSearch.sections.isEmpty()
            ) {
                ExtendedFloatingActionButton(
                    onClick = { onContinueReading() },
                    icon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_book_open),
                            contentDescription = null
                        )
                    },
                    text = { Text(s.continueReading) }
                )
            }
        },
        topBar = {
            if (isFeed) {
                LargeTopAppBar(
                    title = {
                        Text(
                            title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    },
                    colors = TopAppBarDefaults.largeTopAppBarColors(
                        containerColor = barContainerColor
                    ),
                    navigationIcon = navIcon,
                    actions = barActions,
                    scrollBehavior = scrollBehavior
                )
            } else {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 22.sp,
                            letterSpacing = 2.sp
                        )
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = barContainerColor
                    ),
                    navigationIcon = navIcon,
                    actions = barActions
                )
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val f = uiState.feed
            when {
                sel != null -> {
                // Завантажені файли цієї книги — у фоні (не блокує головний
                // потік) і живо: після завершення завантаження з'являється
                // «Читати», а формат позначається як завантажений.
                var downloadedBooks by remember(sel) { mutableStateOf<Map<String, MyBook>>(emptyMap()) }
                LaunchedEffect(sel, settings) {
                    var lastState: List<Pair<Long, Int>>? = null
                    while (true) {
                        val state = withContext(Dispatchers.IO) {
                            Downloads.list(context, s).map { it.id to it.status }
                        }
                        if (state != lastState) {
                            lastState = state
                            downloadedBooks = withContext(Dispatchers.IO) {
                                Reader.downloadedFor(context, settings, s, sel)
                            }
                        }
                        delay(2000)
                    }
                }
                val readBook = Reader.findDownloaded(sel, downloadedBooks)
                BookDetail(
                    s = s,
                    e = sel,
                    onAuthor = { a ->
                        val target = authorTarget(a, sel, detailTemplate)
                        if (target != null) {
                            // Каталог книги (з глобального пошуку чи закладок),
                            // а не поточний: інакше пароль не той або ніякий.
                            vm.openUrl(target, vm.selectedBookCatalog.value)
                        } else {
                            Toast.makeText(
                                context,
                                s.authorUnavailable,
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    onSeries = { url ->
                        vm.openUrl(url, vm.selectedBookCatalog.value)
                    },
                    onOpenSite = { url ->
                        try {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                            )
                        } catch (e: Exception) {
                            Toast.makeText(context, e.message ?: "?", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onToggleAuthor = { a ->
                        val target = authorTarget(a, sel, detailTemplate)
                        if (target != null) {
                            toggleSubscription("author", a.name, target, detailUser, detailPass)
                        } else {
                            Toast.makeText(context, s.authorUnavailable, Toast.LENGTH_SHORT).show()
                        }
                    },
                    isAuthorSubscribed = { a ->
                        val target = authorTarget(a, sel, detailTemplate)
                        target != null && isSubscribed(target)
                    },
                    onToggleSeries = {
                        val link = sel.seriesLink
                        if (link != null) {
                            toggleSubscription("series", sel.seriesName ?: sel.title, link.href, detailUser, detailPass)
                        }
                    },
                    isSeriesSubscribed = sel.seriesLink?.let { isSubscribed(it.href) } ?: false,
                    onToggleFavourite = { vm.toggleFavourite(sel) },
                    isFavourite = favs.any { it.entry.id == sel.id },
                    onDownload = { link ->
                        maybeAskNotifications()
                        Downloads.start(context, sel, link, s, detailUser, detailPass, settings.downloadFolder, settings, settings.safFolderUri, authHost = vm.detailAuthHost())
                    },
                    onRead = readBook?.let { rb -> { readingBook = rb } },
                    downloadedBooks = downloadedBooks,
                    onOpenExternal = { book -> MyBooks.open(context, book, s) },
                    onReadBook = { rb -> readingBook = rb }
                )
            }
                uiState.isHome -> Column(Modifier.fillMaxSize()) {
                    OutlinedTextField(
                        value = globalSearch.query,
                        onValueChange = { vm.setGlobalQuery(it) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        singleLine = true,
                        placeholder = { Text(s.searchAll) },
                        trailingIcon = {
                            IconButton(onClick = { vm.submitGlobalSearch() }) {
                                Icon(Icons.Filled.Search, contentDescription = s.search)
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { vm.submitGlobalSearch() })
                    )
                    if (globalSearch.searching) {
                        Box(
                            Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    } else if (globalSearch.sections.isNotEmpty() || globalSearch.done) {
                        LazyColumn(Modifier.fillMaxSize()) {
                            if (globalSearch.sections.all { it.entries.isEmpty() }) {
                                item {
                                    Text(
                                        s.noSearchResults,
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                            }
                            globalSearch.sections.forEach { section ->
                                if (section.entries.isNotEmpty()) {
                                    item {
                                        Text(
                                            section.catalog.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(
                                                16.dp, 12.dp, 16.dp, 4.dp
                                            )
                                        )
                                    }
                                    items(section.entries) { e ->
                                        EntryRow(
                                            s = s,
                                            e = e,
                                            isNew = false,
                                            onBook = {
                                                vm.selectBook(e, section.catalog, section.template)
                                            },
                                            onOpen = { target ->
                                                vm.openUrl(target, section.catalog)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        HomeList(
                            s = s,
                            lang = lang,
                            custom = custom,
                            onOpen = { c -> vm.openCatalog(c) },
                            onDelete = { c ->
                                if (!vm.deleteCustomCatalog(c)) {
                                    Toast.makeText(context, s.savePasswordFailed, Toast.LENGTH_SHORT).show()
                                }
                            },
                            onEdit = { c -> editingCatalog = c },
                            onSamlib = { showSamlib = true }
                        )
                    }
                }
                uiState.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                uiState.error != null -> Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val errText = uiState.error?.let {
                        if (it == "Немає жодної адреси") s.noAddress else it
                    }
                    Text("${s.errorTitle}: $errText")
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { vm.reload() }) { Text(s.retry) }
                    if (uiState.error?.startsWith("HTTP 401") == true && currentCatalog != null) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { vm.requestAuth() }) { Text(s.enterLogin) }
                    }
                }
                f != null -> Column(Modifier.fillMaxSize()) {
                    // Позиція прокрутки тримається за кроком стека:
                    // «Назад» з книги або з розділу повертає туди, де був.
                    // navId — у локальну змінну: uiState в onDispose читався
                    // б уже новим (делегована властивість), і позиція старої
                    // сторінки зберігалася під id наступної.
                    val navId = uiState.navId
                    val (savedIndex, savedOffset) = vm.feedScroll(navId)
                    val listState = remember(navId) {
                        LazyListState(savedIndex, savedOffset)
                    }
                    val gridState = remember(navId) {
                        LazyGridState(savedIndex, savedOffset)
                    }
                    DisposableEffect(navId) {
                        onDispose {
                            if (settings.feedGrid) {
                                vm.saveFeedScroll(
                                    navId,
                                    gridState.firstVisibleItemIndex,
                                    gridState.firstVisibleItemScrollOffset
                                )
                            } else {
                                vm.saveFeedScroll(
                                    navId,
                                    listState.firstVisibleItemIndex,
                                    listState.firstVisibleItemScrollOffset
                                )
                            }
                        }
                    }
                    // Заголовок стрічки — у верхній панелі, що згортається
                    // (дубль тут прибрано, пункт 2 дизайну).
                    if (searchExpanded) {
                        f.searchUrl?.let { template ->
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                    .focusRequester(searchFocus),
                                singleLine = true,
                                placeholder = { Text(s.search) },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = {
                                    val q = query.trim()
                                    if (q.isNotEmpty()) {
                                        vm.openUrl(searchUrlFor(template, q))
                                    }
                                })
                            )
                        }
                    }
                    if (f.entries.isEmpty()) {
                        // Порожня стрічка (напр. жанри Флібусти сервер
                        // віддає порожнім XML): замість білого екрана —
                        // пояснення і повторна спроба.
                        Column(
                            Modifier.fillMaxSize().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(s.feedEmpty)
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { vm.reload() }) { Text(s.retry) }
                        }
                    } else if (settings.feedGrid) {
                        FeedGrid(
                            s = s,
                            feed = f,
                            gridState = gridState,
                            newIds = newIds,
                            onBook = { vm.selectBook(it) },
                            onOpen = { target -> vm.openUrl(target) },
                            onNext = { next -> vm.openNextPage(next) }
                        )
                    } else {
                        LazyColumn(Modifier.fillMaxSize(), state = listState) {
                            items(f.entries) { e ->
                                EntryRow(
                                    s = s,
                                    e = e,
                                    isNew = newIds.contains(e.id),
                                    onBook = { vm.selectBook(e) },
                                    onOpen = { target -> vm.openUrl(target) }
                                )
                            }
                            f.nextUrl?.let { next ->
                                item {
                                    TextButton(
                                        onClick = { vm.openNextPage(next) },
                                        modifier = Modifier.padding(8.dp)
                                    ) { Text(s.nextPage) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// Чи питали вже про сповіщення (один раз — і більше не питаємо).
private const val NOTIF_PREFS = "allbooks_notif"
private const val KEY_NOTIF_ASKED = "asked"

private fun notifAsked(c: Context): Boolean =
    c.getSharedPreferences(NOTIF_PREFS, Context.MODE_PRIVATE)
        .getBoolean(KEY_NOTIF_ASKED, false)

private fun markNotifAsked(c: Context) {
    c.getSharedPreferences(NOTIF_PREFS, Context.MODE_PRIVATE).edit()
        .putBoolean(KEY_NOTIF_ASKED, true).apply()
}

// Пароль піде незашифрованим: адреса http, хост публічний. Проксі
// попередження не скасовує: пароль іде відкритим текстом і до проксі,
// і далі до сайту. Домашні сервери (локальна мережа, .local) і Tor
// (.onion) не чіпаємо; фільтр, що блокує локальні IP, не додаємо.
fun httpPasswordWarning(url: String): Boolean {
    val u = try {
        java.net.URL(url)
    } catch (e: Exception) {
        return false
    }
    if (u.protocol != "http") return false
    val host = u.host.lowercase()
    if (host == "localhost" || host.endsWith(".local") || host.endsWith(".onion")) {
        return false
    }
    if (host.contains(':')) {
        // IPv6: приватні — loopback, link-local, unique-local.
        return !(host == "::1" || host.startsWith("fe80:") ||
            host.startsWith("fc") || host.startsWith("fd"))
    }
    val parts = host.split('.')
    if (parts.size == 4 && parts.all { it.toIntOrNull() != null }) {
        val a = parts[0].toInt()
        val b = parts[1].toInt()
        if (a == 10) return false
        if (a == 172 && b in 16..31) return false
        if (a == 192 && b == 168) return false
        if (a == 127) return false
    }
    return true
}
