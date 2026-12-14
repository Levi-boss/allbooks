package app.allbooks

import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.allbooks.net.NetSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface SamlibPage {
    data object Home : SamlibPage
    data class Works(val title: String, val url: String, val table: Boolean) :
        SamlibPage
    data class Author(val url: String, val name: String) : SamlibPage
    data class Web(val url: String, val title: String) : SamlibPage
    data object Search : SamlibPage
}

/**
 * Екран SamLib (експеримент): розділи, списки творів, автор, WebView
 * для пошуку/коментарів/сайту. Читання — наявна читалка через TXT-файл.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SamlibScreen(
    s: AppStrings,
    settings: NetSettings,
    onBack: () -> Unit,
    onRead: (ReaderBook) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var stack by remember { mutableStateOf(listOf<SamlibPage>(SamlibPage.Home)) }
    val page = stack.last()
    var works by remember { mutableStateOf<List<SamlibWork>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<SamlibWork?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var authors by remember {
        mutableStateOf(SamlibAuthors.load(context))
    }
    var checking by remember { mutableStateOf(false) }

    fun saveAuthors(list: List<SamlibAuthor>) {
        authors = list
        SamlibAuthors.save(context, list)
    }
    fun addAuthor(name: String, url: String) {
        if (authors.any { it.url == url }) return
        saveAuthors(authors + SamlibAuthor(name, url))
        // перша перевірка одразу: відомі твори без позначки «нове»
        scope.launch {
            try {
                val list = withContext(Dispatchers.IO) {
                    Samlib.fetchAuthorWorks(settings, url)
                }
                saveAuthors(authors.map {
                    if (it.url == url) it.copy(
                        known = list.map { w -> w.workUrl }.toSet()
                    ) else it
                })
            } catch (e: Exception) {
                // лишиться без відомих; перевірка оновлень добере
            }
        }
    }
    fun removeAuthor(url: String) =
        saveAuthors(authors.filter { it.url != url })
    fun checkUpdates() {
        if (checking || authors.isEmpty()) return
        checking = true
        scope.launch {
            var found = 0
            val updated = authors.map { a ->
                try {
                    val list = withContext(Dispatchers.IO) {
                        Samlib.fetchAuthorWorks(settings, a.url)
                    }
                    val urls = list.map { it.workUrl }.toSet()
                    val fresh = if (a.known.isEmpty()) emptySet()
                        else urls - a.known
                    found += fresh.size
                    a.copy(known = urls, fresh = a.fresh + fresh)
                } catch (e: Exception) {
                    a
                }
            }
            saveAuthors(updated)
            checking = false
            Toast.makeText(
                context,
                if (found > 0) "${s.samlibCheckUpdates}: +$found"
                else s.samlibCheckUpdates + ": 0",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun push(p: SamlibPage) { stack = stack + p }
    fun pop() {
        if (stack.size > 1) stack = stack.dropLast(1) else onBack()
    }
    BackHandler { pop() }

    LaunchedEffect(page) {
        works = emptyList()
        error = null
        val url = when (page) {
            is SamlibPage.Works -> page.url
            is SamlibPage.Author -> page.url
            else -> null
        } ?: return@LaunchedEffect
        loading = true
        try {
            works = withContext(Dispatchers.IO) {
                val html = Samlib.fetchHtml(settings, url)
                when (page) {
                    is SamlibPage.Works ->
                        if (page.table) Samlib.parseTableWorks(html, url)
                        else Samlib.parseDlWorks(html, url)
                    is SamlibPage.Author ->
                        Samlib.fetchAuthorWorks(settings, url)
                            .ifEmpty {
                                Samlib.parseDlWorks(
                                    html, url,
                                    fallbackAuthor =
                                        Samlib.parseAuthorName(html)
                                            .ifBlank { page.name },
                                    fallbackAuthorUrl = url
                                )
                            }
                    else -> emptyList()
                }
            }
        } catch (e: Exception) {
            error = e.message ?: "error"
        } finally {
            loading = false
        }
    }

    val title = when (page) {
        is SamlibPage.Home -> s.samlibTitle
        is SamlibPage.Works -> page.title
        is SamlibPage.Author -> page.name.ifBlank { s.samlibTitle }
        is SamlibPage.Web -> page.title
        is SamlibPage.Search -> s.search
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    TextButton(onClick = { pop() }) { Text(s.back) }
                }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (page) {
                is SamlibPage.Home -> LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Text(
                            s.samlibMyAuthors,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 4.dp)
                        )
                    }
                    if (authors.isEmpty()) {
                        item {
                            Text(
                                s.samlibNoAuthors,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                    }
                    items(authors) { a ->
                        SectionRow(
                            if (a.fresh.isEmpty()) a.name
                            else "${a.name}  (+${a.fresh.size})"
                        ) { push(SamlibPage.Author(a.url, a.name)) }
                    }
                    if (authors.isNotEmpty()) {
                        item {
                            Button(
                                onClick = { checkUpdates() },
                                enabled = !checking,
                                modifier = Modifier.padding(16.dp)
                            ) {
                                Text(
                                    if (checking) "…"
                                    else s.samlibCheckUpdates
                                )
                            }
                        }
                    }
                    item { SectionRow(s.samlibNew) {
                        push(SamlibPage.Works(s.samlibNew, Samlib.NEW_URL, true))
                    } }
                    item { SectionRow(s.samlibTop) {
                        push(SamlibPage.Works(s.samlibTop, Samlib.TOP_URL, true))
                    } }
                    item { SectionRow(s.search) {
                        push(SamlibPage.Search)
                    } }
                    item { SectionRow(s.samlibSite) {
                        push(SamlibPage.Web(Samlib.BASE + "/", s.samlibSite))
                    } }
                    item {
                        Text(
                            s.samlibGenres,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 4.dp)
                        )
                    }
                    items(Samlib.GENRES) { (n, name) ->
                        SectionRow(name) {
                            push(SamlibPage.Works(name, Samlib.genreUrl(n), false))
                        }
                    }
                }
                is SamlibPage.Web -> SamlibWebView(page.url)
                is SamlibPage.Search -> SamlibSearch(
                    s = s,
                    settings = settings,
                    authors = authors,
                    onSelect = { selected = it }
                )
                else -> {
                    if (loading) {
                        CircularProgressIndicator(Modifier.align(Alignment.Center))
                    } else if (error != null) {
                        Column(
                            Modifier.align(Alignment.Center).padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("${s.errorTitle}: $error")
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = {
                                // перезапуск ефекту через той самий екран
                                val cur = stack
                                stack = cur.dropLast(1)
                                stack = cur
                            }) { Text(s.retry) }
                        }
                    } else if (works.isEmpty()) {
                        Text(
                            s.feedEmpty,
                            modifier = Modifier.align(Alignment.Center)
                                .padding(24.dp)
                        )
                    } else {
                        LazyColumn(Modifier.fillMaxSize()) {
                            items(works) { w ->
                                val isFresh = authors.any {
                                    w.workUrl in it.fresh
                                }
                                WorkRow(
                                    if (isFresh)
                                        w.copy(title = "● " + w.title)
                                    else w
                                ) { selected = w }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
            if (downloading) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
        }
    }

    selected?.let { w ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(w.title) },
            text = {
                Column {
                    if (w.author.isNotBlank()) Text(w.author)
                    if (w.info.isNotBlank()) Text(
                        w.info,
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (w.annotation.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            w.annotation,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    selected = null
                    downloading = true
                    scope.launch {
                        try {
                            val file = withContext(Dispatchers.IO) {
                                Samlib.downloadWork(context, settings, w)
                            }
                            onRead(
                                ReaderBook(
                                    displayName = w.title,
                                    fileName = file.name,
                                    file = file,
                                    size = file.length()
                                )
                            )
                        } catch (e: Exception) {
                            Toast.makeText(
                                context,
                                "${s.errorTitle}: ${e.message}",
                                Toast.LENGTH_LONG
                            ).show()
                        } finally {
                            downloading = false
                        }
                    }
                }) { Text(s.read) }
            },
            dismissButton = {
                Column {
                    if (w.authorUrl.isNotBlank() && page !is SamlibPage.Author) {
                        TextButton(onClick = {
                            selected = null
                            push(SamlibPage.Author(w.authorUrl, w.author))
                        }) { Text(s.samlibAuthor) }
                    }
                    if (w.authorUrl.isNotBlank()) {
                        val inLibrary = authors.any { it.url == w.authorUrl }
                        TextButton(onClick = {
                            if (inLibrary) removeAuthor(w.authorUrl)
                            else addAuthor(w.author, w.authorUrl)
                            selected = null
                        }) {
                            Text(
                                if (inLibrary) s.samlibRemoveAuthor
                                else s.samlibAddAuthor
                            )
                        }
                    }
                    TextButton(onClick = {
                        selected = null
                        push(SamlibPage.Web(w.workUrl, w.title))
                    }) { Text(s.samlibOnSite) }
                    TextButton(onClick = {
                        selected = null
                        val comment = w.workUrl
                            .replace("https://samlib.ru/", "https://samlib.ru/comment/")
                            .removeSuffix(".shtml")
                        push(SamlibPage.Web(comment, s.samlibComments))
                    }) { Text(s.samlibComments) }
                }
            }
        )
    }
}

@Composable
private fun SectionRow(title: String, onClick: () -> Unit) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp)
    )
    HorizontalDivider()
}

@Composable
private fun WorkRow(w: SamlibWork, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Text(
            w.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        if (w.author.isNotBlank()) {
            Text(
                w.author,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (w.info.isNotBlank()) {
            Text(w.info, style = MaterialTheme.typography.bodySmall)
        }
        if (w.annotation.isNotBlank()) {
            Text(
                w.annotation,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3
            )
        }
    }
}

/** WebView лише для samlib.ru; зовнішні домени — у системний браузер. */
@Composable
private fun SamlibWebView(url: String) {
    val context = LocalContext.current
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // Сайт без мобільної верстки: великий шрифт і перенос
                // рядків через CSS (як мобільний вигляд браузера)
                settings.useWideViewPort = false
                settings.loadWithOverviewMode = false
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                settings.textZoom = 115
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) {
                        view.evaluateJavascript(
                            "(function(){" +
                            "var m=document.createElement('meta');" +
                            "m.name='viewport';" +
                            "m.content='width=device-width,initial-scale=1';" +
                            "document.head.appendChild(m);" +
                            "var st=document.createElement('style');" +
                            "st.innerHTML='html,body{overflow-x:hidden!important}" +
                            "body{font-size:19px!important;" +
                            "line-height:1.45!important;margin:8px!important;" +
                            "word-wrap:break-word!important}" +
                            "*{max-width:100%!important;box-sizing:border-box;" +
                            "white-space:normal!important}" +
                            "table{width:100%!important;table-layout:fixed!important}" +
                            "td,th{word-wrap:break-word!important}" +
                            "img{height:auto!important}" +
                            "input,select{font-size:19px!important}';" +
                            "document.head.appendChild(st);})()",
                            null
                        )
                    }
                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: android.webkit.WebResourceRequest
                    ): Boolean {
                        val target = request.url.toString()
                        return if (Samlib.isSamlibUrl(target)) {
                            false
                        } else {
                            try {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(target))
                                )
                            } catch (e: Exception) {
                                // нема браузера — лишаємося тут
                            }
                            true
                        }
                    }
                }
                loadUrl(url)
            }
        }
    )
}

/**
 * Нативний пошук SamLib замість WebView: велике поле і список
 * результатів у стилі решти екрана. Запит іде у форму cgi-bin/seek
 * (поле FIND, KOI8-R), результати парсяться в SamlibWork.
 */
@Composable
private fun SamlibSearch(
    s: AppStrings,
    settings: NetSettings,
    authors: List<SamlibAuthor>,
    onSelect: (SamlibWork) -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SamlibWork>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }

    fun runSearch() {
        val q = query.trim()
        if (q.isEmpty() || searching) return
        searching = true
        searchError = null
        scope.launch {
            try {
                results = withContext(Dispatchers.IO) {
                    Samlib.fetchSearchResults(settings, q)
                }
            } catch (e: Exception) {
                searchError = e.message ?: "error"
                results = null
            } finally {
                searching = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(s.search) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { runSearch() },
                enabled = !searching && query.isNotBlank()
            ) { Text(if (searching) "…" else s.search) }
        }
        when {
            searching -> Box(Modifier.fillMaxSize()) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
            searchError != null -> Column(
                Modifier.fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("${s.errorTitle}: $searchError")
                Spacer(Modifier.height(12.dp))
                Button(onClick = { runSearch() }) { Text(s.retry) }
            }
            results != null && results!!.isEmpty() -> Text(
                s.noSearchResults,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            results != null -> LazyColumn(Modifier.fillMaxSize()) {
                items(results!!) { w ->
                    val isFresh = authors.any { w.workUrl in it.fresh }
                    WorkRow(
                        if (isFresh) w.copy(title = "● " + w.title) else w
                    ) { onSelect(w) }
                    HorizontalDivider()
                }
            }
        }
    }
}
