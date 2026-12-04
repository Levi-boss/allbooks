package app.allbooks

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import app.allbooks.net.Net
import app.allbooks.net.NetSettings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun formatTime(millis: Long): String =
    if (millis <= 0) "" else SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(millis))

@Composable
private fun FormatOption(label: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        Button(
            onClick = onClick,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
        ) { Text(label) }
    } else {
        OutlinedButton(
            onClick = onClick,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
        ) { Text(label) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriptionsScreen(
    s: AppStrings,
    settings: NetSettings,
    onBack: () -> Unit,
    onOpen: (String, Set<String>) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var subs by remember { mutableStateOf(SubscriptionsStore.load(context)) }
    var checking by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Subscription?>(null) }

    suspend fun checkAll() {
        if (checking) return
        checking = true
        try {
            val before = SubscriptionsStore.load(context)
            val client = Net.buildClient(settings)
            val results = withContext(Dispatchers.IO) {
                before.map { sub ->
                    try {
                        SubCheck.checkOne(client, sub)
                    } catch (e: Exception) {
                        sub to emptyList()
                    }
                }
            }
            val updated = results.map { it.first }
            // Спершу диск, потім екран (B2): не записалося — екран
            // показує збережене, автозавантаження не запускаємо (B1).
            if (!SubscriptionsStore.update(context) { current ->
                    SubCheck.mergeResults(current, before, updated)
                }) {
                Toast.makeText(context, s.subsSaveFailed, Toast.LENGTH_SHORT).show()
                subs = SubscriptionsStore.load(context)
                return
            }
            subs = SubscriptionsStore.load(context)
            results.forEach { (sub, fresh) ->
                SubCheck.autoDownloadFresh(context, settings, s, sub, fresh)
            }
        } finally {
            checking = false
        }
    }

    // Перевіряємо новинки одразу при відкритті екрана.
    LaunchedEffect(Unit) { checkAll() }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(s.subscriptions) },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text(s.back) }
                },
                actions = {
                    if (checking) {
                        CircularProgressIndicator(modifier = Modifier.padding(12.dp))
                    } else {
                        TextButton(onClick = { scope.launch { checkAll() } }) { Text(s.checkNow) }
                    }
                }
            )
        }
    ) { padding ->
        if (subs.isEmpty()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp)
            ) {
                Text(s.noSubscriptions, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(s.noSubscriptionsHint, style = MaterialTheme.typography.bodyMedium)
            }
            return@Scaffold
        }
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            items(subs, key = { it.url }) { sub ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onOpen(sub.url, sub.newIds) }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                (if (sub.type == "series") s.series else s.author) + ": " + sub.name,
                                style = MaterialTheme.typography.titleMedium
                            )
                            if (sub.lastCheck > 0) {
                                Text(
                                    s.lastCheck + ": " + formatTime(sub.lastCheck),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (sub.newIds.isNotEmpty()) {
                                Text(
                                    s.newBooks + ": " + sub.newIds.size,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            val filterSummary = listOfNotNull(
                                sub.includeKeywords.ifBlank { null },
                                sub.preferredFormat,
                                if (sub.autoDownload) "↓" else null
                            ).joinToString(" · ")
                            if (filterSummary.isNotEmpty()) {
                                Text(
                                    filterSummary,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        TextButton(onClick = { editing = sub }) { Text(s.edit) }
                        TextButton(onClick = {
                            if (SubscriptionsStore.update(context) { current ->
                                    current.filterNot { it.url == sub.url }
                                }) {
                                subs = SubscriptionsStore.load(context)
                            } else {
                                Toast.makeText(context, s.subsSaveFailed, Toast.LENGTH_SHORT).show()
                            }
                        }) { Text(s.unsubscribe) }
                    }
                }
            }
        }
        editing?.let { sub ->
            var keywords by remember(sub.url) { mutableStateOf(sub.includeKeywords) }
            var format by remember(sub.url) { mutableStateOf(sub.preferredFormat) }
            var auto by remember(sub.url) { mutableStateOf(sub.autoDownload) }
            AlertDialog(
                onDismissRequest = { editing = null },
                title = { Text(s.subFilterTitle) },
                text = {
                    Column {
                        OutlinedTextField(
                            value = keywords,
                            onValueChange = { keywords = it },
                            label = { Text(s.subKeywords) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(s.subFormat, style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Row {
                            FormatOption(s.subFormatAny, format == null) { format = null }
                            Spacer(Modifier.width(8.dp))
                            FormatOption("fb2", format == "fb2") { format = "fb2" }
                            Spacer(Modifier.width(8.dp))
                            FormatOption("epub", format == "epub") { format = "epub" }
                            Spacer(Modifier.width(8.dp))
                            FormatOption("txt", format == "txt") { format = "txt" }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { auto = !auto }
                        ) {
                            Checkbox(checked = auto, onCheckedChange = { auto = it })
                            Text(s.subAutoDownload)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (SubscriptionsStore.update(context) { current ->
                                current.map {
                                    if (it.url == sub.url) it.copy(
                                        includeKeywords = keywords.trim(),
                                        preferredFormat = format,
                                        autoDownload = auto
                                    ) else it
                                }
                            }) {
                            subs = SubscriptionsStore.load(context)
                            editing = null
                        } else {
                            // Діалог лишається відкритим: введене не губиться.
                            Toast.makeText(context, s.subsSaveFailed, Toast.LENGTH_SHORT).show()
                        }
                    }) { Text(s.save) }
                },
                dismissButton = {
                    TextButton(onClick = { editing = null }) { Text(s.cancel) }
                }
            )
        }
    }
}
