package app.allbooks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.allbooks.opds.Author
import app.allbooks.opds.Entry
import app.allbooks.opds.Link
import coil.compose.AsyncImage

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BookDetail(
    s: AppStrings,
    e: Entry,
    onAuthor: (Author) -> Unit,
    onSeries: (String) -> Unit,
    onOpenSite: (String) -> Unit,
    onToggleAuthor: (Author) -> Unit,
    isAuthorSubscribed: (Author) -> Boolean,
    onToggleSeries: () -> Unit,
    isSeriesSubscribed: Boolean,
    onToggleFavourite: () -> Unit,
    isFavourite: Boolean,
    onDownload: (Link) -> Unit,
    onRead: (() -> Unit)? = null,
    downloadedBooks: Map<String, MyBook> = emptyMap(),
    onOpenExternal: (MyBook) -> Unit = {},
    onReadBook: (ReaderBook) -> Unit = {}
) {
    val cover = e.links.firstOrNull { it.rel == "http://opds-spec.org/image" }?.href
        ?: e.links.firstOrNull {
            it.rel.contains("thumbnail") || it.rel.contains("image")
        }?.href
    val downloads = e.links.filter { it.isAcquisition }.distinctBy { it.format }
    // Рядок «Серия: …» показуємо окремо, активним, тому прибираємо його з опису.
    val summaryText = e.summary.lines()
        .filterNot { it.trim().startsWith("Серия:", ignoreCase = true) }
        .joinToString("\n").trim()
    var showCover by remember { mutableStateOf(false) }
    var downloadDialog by remember { mutableStateOf<Pair<Link, MyBook>?>(null) }
    val siteUrl = e.links.firstOrNull {
        it.rel == "alternate" && it.type.contains("html")
    }?.href

    if (showCover && cover != null) {
        Dialog(onDismissRequest = { showCover = false }) {
            AsyncImage(
                model = cover,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { showCover = false }
            )
        }
    }

    // Друге натискання на вже завантажену плашку: вибір, чим читати.
    val dlg = downloadDialog
    if (dlg != null) {
        val (link, book) = dlg
        AlertDialog(
            onDismissRequest = { downloadDialog = null },
            title = { Text(book.displayName, maxLines = 2) },
            text = {
                Column {
                    if (Reader.supports(book.fileName)) {
                        TextButton(onClick = {
                            downloadDialog = null
                            onReadBook(ReaderBook.fromMyBook(book))
                        }) { Text(s.read) }
                    }
                    TextButton(onClick = {
                        downloadDialog = null
                        onOpenExternal(book)
                    }) { Text(s.openWith) }
                    TextButton(onClick = {
                        downloadDialog = null
                        onDownload(link)
                    }) { Text(s.downloadAgain) }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { downloadDialog = null }) { Text(s.cancel) }
            }
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row {
            if (cover != null) {
                AsyncImage(
                    model = cover,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .width(130.dp)
                        .heightIn(max = 200.dp)
                        .clickable { showCover = true }
                )
                Spacer(Modifier.width(16.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(e.title, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                e.authors.forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { onAuthor(a) }) {
                            Text(a.name, style = MaterialTheme.typography.titleMedium)
                        }
                        TextButton(onClick = { onToggleAuthor(a) }) {
                            Text(if (isAuthorSubscribed(a)) "✓" else "+")
                        }
                    }
                }
                TextButton(onClick = onToggleFavourite) {
                    Text(if (isFavourite) s.removeFavourite else s.addFavourite)
                }
            }
        }

        if (e.categories.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                s.genre + ": " + e.categories.joinToString(", "),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        val metaLine = listOfNotNull(
            e.language.takeIf { it.isNotBlank() }?.let { s.language + ": " + it },
            e.year?.let { s.year + ": " + it }
        ).joinToString("  •  ")
        if (metaLine.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(metaLine, style = MaterialTheme.typography.bodyMedium)
        }
        if (siteUrl != null) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { onOpenSite(siteUrl) }) {
                Text(s.openOnSite, style = MaterialTheme.typography.titleMedium)
            }
        }

        if (downloads.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            FlowRow {
                downloads.forEach { l ->
                    val book = downloadedBooks[Reader.expectedFileName(e, l)]
                    FormatChip(l.format, downloaded = book != null) {
                        if (book != null) downloadDialog = l to book
                        else onDownload(l)
                    }
                }
            }
        }

        if (onRead != null) {
            Spacer(Modifier.height(16.dp))
            Button(onClick = onRead) { Text(s.read) }
        }

        val seriesLink = e.seriesLink
        val seriesName = e.seriesName
        if (seriesLink != null && seriesName != null) {
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { onSeries(seriesLink.href) }) {
                    Text(
                        s.series + ": " + seriesName +
                            (e.seriesNumber?.let { " #$it" } ?: ""),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                TextButton(onClick = onToggleSeries) {
                    Text(if (isSeriesSubscribed) "✓" else "+")
                }
            }
        }

        if (summaryText.isNotBlank()) {
            Spacer(Modifier.height(16.dp))
            Text(s.description, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(summaryText, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
