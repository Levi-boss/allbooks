package app.allbooks

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.allbooks.net.NetSettings
import app.allbooks.net.ProxyMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    s: AppStrings,
    settings: NetSettings,
    language: String,
    catalogs: List<String>,
    onLanguageChange: (String) -> Unit,
    onSettingsChange: (NetSettings) -> Unit,
    onBack: () -> Unit,
    // Після імпорту копії: перечитати каталоги/підписки/закладки у ViewModel.
    onDataImported: () -> Unit = {}
) {
    var mode by remember { mutableStateOf(settings.proxyMode) }
    var host by remember { mutableStateOf(settings.proxyHost) }
    var port by remember { mutableStateOf(if (settings.proxyPort > 0) settings.proxyPort.toString() else "") }
    var user by remember { mutableStateOf(settings.proxyUser) }
    var pass by remember { mutableStateOf(settings.proxyPass) }
    var useDoh by remember { mutableStateOf(settings.useDoh) }
    var notifyNewBooks by remember { mutableStateOf(settings.notifyNewBooks) }
    var theme by remember { mutableStateOf(settings.theme) }
    var amoled by remember { mutableStateOf(settings.amoled) }
    var colors by remember { mutableStateOf(settings.colors) }
    var startCatalog by remember { mutableStateOf(settings.startCatalog) }
    var folder by remember { mutableStateOf(settings.downloadFolder) }
    var safFolderUri by remember { mutableStateOf(settings.safFolderUri) }
    val context = LocalContext.current
    // Вибір читалки для «Відкрити»: питати щоразу або вбудована.
    var readerChoice by remember {
        mutableStateOf(if (MyBooks.preferBuiltIn(context)) "builtin" else "ask")
    }

    fun selectReader(value: String) {
        readerChoice = value
        MyBooks.setPreferBuiltIn(context, value == "builtin")
    }

    fun buildSettings(): NetSettings = NetSettings(
        proxyMode = mode,
        proxyHost = host.trim(),
        proxyPort = port.trim().toIntOrNull() ?: 0,
        proxyUser = user.trim(),
        proxyPass = pass,
        useDoh = useDoh,
        startCatalog = startCatalog,
        // Назва папки — та сама, у яку реально йдуть завантаження
        // (Downloads.cleanFolderName), інакше «Мої книги» шукають в іншій.
        // SAF-папка: тут лише її назва для показу, не чіпаємо.
        downloadFolder = if (safFolderUri.isNotBlank()) folder.trim().ifEmpty { "BookMriya" }
            else Downloads.cleanFolderName(folder),
        folderChosen = true,
        safFolderUri = safFolderUri,
        theme = theme,
        notifyNewBooks = notifyNewBooks,
        // Сітка/список не має свого стану на цьому екрані — беремо
        // збережене значення, інакше будь-яке збереження скидає сітку.
        feedGrid = settings.feedGrid,
        amoled = amoled,
        colors = colors
    )

    fun save() {
        onSettingsChange(buildSettings())
    }

    // Після імпорту копії: підставити налаштування в поля екрана
    // і зберегти звичайним шляхом (тема і перевірка підписок застосуються).
    fun applyImported(ns: NetSettings) {
        mode = ns.proxyMode
        host = ns.proxyHost
        port = if (ns.proxyPort > 0) ns.proxyPort.toString() else ""
        user = ns.proxyUser
        useDoh = ns.useDoh
        notifyNewBooks = ns.notifyNewBooks
        theme = ns.theme
        amoled = ns.amoled
        colors = ns.colors
        startCatalog = ns.startCatalog
        folder = ns.downloadFolder
        onSettingsChange(ns)
    }

    val scope = rememberCoroutineScope()

    // Резервна копія JSON: системний вибір файлу, без хмарних SDK.
    val exportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(Backup.export(context).toByteArray(Charsets.UTF_8))
                        } != null
                    } catch (e: Exception) {
                        AppLog.d("Backup export failed: ${e.message}")
                        false
                    }
                }
                Toast.makeText(
                    context,
                    if (ok) s.backupExported else s.backupFailed,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val importPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    try {
                        val text = context.contentResolver.openInputStream(uri)?.use {
                            it.readBytes().toString(Charsets.UTF_8)
                        } ?: return@withContext null
                        val ns = Backup.importSettings(context, text)
                        val counts = Backup.importData(context, text)
                        ns to counts
                    } catch (e: Exception) {
                        AppLog.d("Backup import failed: ${e.message}")
                        null
                    }
                }
                if (result == null) {
                    Toast.makeText(context, s.backupInvalid, Toast.LENGTH_LONG).show()
                } else {
                    applyImported(result.first)
                    onDataImported()
                    Toast.makeText(
                        context,
                        s.backupImportMessage(result.second),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    // Тему застосовуємо одразу, як і мову, — без кнопки «Зберегти».
    fun selectTheme(value: String) {
        theme = value
        onSettingsChange(buildSettings().copy(theme = value))
    }

    // Кольори застосовуємо одразу, як і тему, — без кнопки «Зберегти».
    fun selectColors(value: String) {
        colors = value
        onSettingsChange(buildSettings().copy(colors = value))
    }

    // Вибір папки через файловий менеджер (SAF): система дає застосунку
    // постійний доступ саме до вибраної папки, без дозволу на всю пам'ять.
    val folderPicker = rememberLauncherForActivityResult(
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
            safFolderUri = uri.toString()
            folder = Downloads.safDisplayName(uri.toString())
            onSettingsChange(
                buildSettings().copy(
                    safFolderUri = uri.toString(),
                    downloadFolder = Downloads.safDisplayName(uri.toString())
                )
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(s.settings) },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text(s.back) }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // Групи в картках із заголовками; короткі списки — сегментовані
            // кнопки, довгі (мова, стартова сторінка) — розкривні списки.
            SettingsCard(s.settingsGroupInterface) {
                Text(s.language, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                DropdownChoice(
                    options = listOf(
                        AppLanguages.AUTO to s.languageAuto,
                        AppLanguages.EN to "English",
                        AppLanguages.UK to "Українська",
                        AppLanguages.RU to "Русский"
                    ),
                    selected = language,
                    onSelect = onLanguageChange
                )
                Text(
                    s.languageNote,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp)
                )

                Spacer(Modifier.height(16.dp))
                Text(s.themeTitle, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                SegmentedChoice(
                    options = listOf(
                        "system" to s.themeSystem,
                        "light" to s.themeLight,
                        "dark" to s.themeDark
                    ),
                    selected = theme,
                    onSelect = { selectTheme(it) }
                )

                Spacer(Modifier.height(16.dp))
                Text(s.colorsTitle, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                SegmentedChoice(
                    options = listOf(
                        "brand" to s.colorsBrand,
                        "dynamic" to s.colorsDynamic
                    ),
                    selected = colors,
                    onSelect = { selectColors(it) }
                )

                // AMOLED діє лише в темній темі: у світлій (і в системній
                // світлій) рядок ховаємо, щоб не плутав.
                val effectiveDark = theme == "dark" ||
                    (theme == "system" && isSystemInDarkTheme())
                if (effectiveDark) {
                    Spacer(Modifier.height(16.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(s.amoledTitle, style = MaterialTheme.typography.titleMedium)
                            Text(
                                s.amoledDesc,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Switch(
                            checked = amoled,
                            onCheckedChange = {
                                amoled = it
                                onSettingsChange(buildSettings().copy(amoled = it))
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            SettingsCard(s.settingsGroupReading) {
                Text(s.startPage, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                DropdownChoice(
                    options = listOf("" to s.startPageHome) + catalogs.map { it to it },
                    selected = startCatalog,
                    onSelect = { startCatalog = it }
                )

                Spacer(Modifier.height(16.dp))
                Text(s.downloadFolder, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = folder,
                    onValueChange = { folder = it },
                    singleLine = true,
                    label = { Text(s.downloadFolder) },
                    placeholder = { Text("BookMriya") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    s.downloadFolderHint,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp)
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { folderPicker.launch(null) }) {
                        Text(s.chooseFolder)
                    }
                    if (safFolderUri.isNotBlank()) {
                        TextButton(onClick = {
                            safFolderUri = ""
                            folder = "BookMriya"
                            onSettingsChange(buildSettings().copy(safFolderUri = "", downloadFolder = "BookMriya"))
                        }) { Text(s.resetFolder) }
                    }
                }

                Spacer(Modifier.height(16.dp))
                Text(s.externalReaderTitle, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                SegmentedChoice(
                    options = listOf(
                        "ask" to s.askEveryTime,
                        "builtin" to s.builtInReader
                    ),
                    selected = readerChoice,
                    onSelect = { selectReader(it) }
                )

                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(s.notifyNewBooksTitle, style = MaterialTheme.typography.titleMedium)
                        Text(
                            s.notifyNewBooksDesc,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(checked = notifyNewBooks, onCheckedChange = { notifyNewBooks = it })
                }
            }

            Spacer(Modifier.height(16.dp))
            CollapsibleSettingsCard(s.settingsGroupNetwork) {
                Text(s.proxy, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                SegmentedChoice(
                    options = listOf(
                        ProxyMode.NONE to s.proxyOff,
                        ProxyMode.HTTP to "HTTP",
                        ProxyMode.SOCKS5 to "SOCKS5"
                    ),
                    selected = mode,
                    onSelect = { mode = it }
                )

                if (mode != ProxyMode.NONE) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it },
                        singleLine = true,
                        label = { Text(s.proxyHost) },
                        placeholder = { Text(s.proxyHostHint) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it.filter { ch -> ch.isDigit() } },
                        singleLine = true,
                        label = { Text(s.proxyPort) },
                        placeholder = { Text(s.proxyPortHint) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = user,
                        onValueChange = { user = it },
                        singleLine = true,
                        label = { Text(s.proxyLoginOptional) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        singleLine = true,
                        label = { Text(s.proxyPasswordOptional) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        s.proxyNote,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }

                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(s.dohTitle, style = MaterialTheme.typography.titleMedium)
                        Text(
                            s.dohDesc,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(checked = useDoh, onCheckedChange = { useDoh = it })
                }
                if (mode == ProxyMode.SOCKS5) {
                    Text(
                        s.dohSocksNote,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    save()
                    onBack()
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(s.save) }
            Spacer(Modifier.height(8.dp))
            Text(
                s.settingsNote,
                style = MaterialTheme.typography.bodySmall
            )

            Spacer(Modifier.height(16.dp))
            CollapsibleSettingsCard(s.settingsGroupData) {
                Text(s.backupTitle, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(s.backupNote, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { exportPicker.launch("bookmriya-backup.json") },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(s.backupExport) }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { importPicker.launch(arrayOf("application/json")) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(s.backupImport) }

                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, AppLog.text())
                        }
                        context.startActivity(Intent.createChooser(send, s.shareLogs))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(s.shareLogs) }
            }

            Spacer(Modifier.height(16.dp))
            SettingsCard(s.settingsGroupAbout) {
                val version = remember {
                    try {
                        context.packageManager
                            .getPackageInfo(context.packageName, 0).versionName
                    } catch (e: Exception) {
                        ""
                    }
                }
                Text(
                    "BookMriya $version",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(8.dp))
                Text(s.aboutDesc, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                AboutLink(s.aboutGithub, "https://github.com/Levi-boss/allbooks")
                AboutLink(
                    s.aboutReleases,
                    "https://github.com/Levi-boss/allbooks/releases"
                )
                AboutLink(
                    s.aboutPrivacy,
                    "https://github.com/Levi-boss/allbooks/blob/main/PRIVACY.md"
                )
                AboutLink(
                    s.aboutLicense,
                    "https://github.com/Levi-boss/allbooks/blob/main/LICENSE"
                )
            }
        }
    }
}

@Composable
private fun AboutLink(label: String, url: String) {
    val context = LocalContext.current
    TextButton(
        onClick = {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(label, modifier = Modifier.fillMaxWidth())
    }
}

/** Картка-група під спойлером: заголовок розкриває/ховає вміст. */
@Composable
private fun CollapsibleSettingsCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    if (expanded) Icons.Filled.KeyboardArrowUp
                    else Icons.Filled.KeyboardArrowDown,
                    contentDescription = title
                )
            }
            AnimatedVisibility(expanded) {
                Column {
                    Spacer(Modifier.height(16.dp))
                    content()
                }
            }
        }
    }
}

/** Картка-група налаштувань із заголовком. */
@Composable
private fun SettingsCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(16.dp))
            content()
        }
    }
}

/** Короткий список варіантів сегментованими кнопками. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> SegmentedChoice(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (value, label) ->
            SegmentedButton(
                selected = selected == value,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(
                    index = index,
                    count = options.size
                )
            ) { Text(label) }
        }
    }
}

/** Довгий список варіантів розкривним списком. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> DropdownChoice(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val label = options.firstOrNull { it.first == selected }?.second ?: ""
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it }
    ) {
        OutlinedTextField(
            value = label,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
            },
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            for ((value, text) in options) {
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        onSelect(value)
                        expanded = false
                    }
                )
            }
        }
    }
}
