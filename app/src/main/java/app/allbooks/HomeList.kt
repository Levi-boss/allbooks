package app.allbooks

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

/** Кандидати на картинку каталогу на його сайті, від кращої якості:
 *  apple-touch-icon (180 px), далі дрібніші фавіконки. Якщо жодної
 *  нема — лишається згенерована монограма. */
private fun iconUrls(c: Catalog): List<String> {
    val first = c.urls.firstOrNull() ?: return emptyList()
    return try {
        val u = java.net.URL(first)
        val base = "${u.protocol}://${u.host}"
        listOf(
            "$base/apple-touch-icon.png",
            "$base/images/favicons/apple-touch-icon.png",
            "$base/apple-touch-icon-precomposed.png",
            "$base/favicon-32x32.png",
            "$base/favicon.ico"
        )
    } catch (e: Exception) {
        emptyList()
    }
}

// Кольори згенерованих монограм: у кожного каталогу свій, за хешем назви.
private val MONOGRAM_COLORS = listOf(
    0xFF5B7C99, 0xFF7A6C9B, 0xFF4E7A5A, 0xFF9B6B4E,
    0xFF8A5A6B, 0xFF4E6E7A, 0xFF6B7A4E, 0xFF7A5A4E
)

/** Картинка каталогу: спершу підтягує логотип із сайту каталогу
 *  (перший кандидат, що завантажився), під ним — монограма з кольором
 *  за назвою, тож картинка є завжди. */
@Composable
fun CatalogIcon(c: Catalog, size: androidx.compose.ui.unit.Dp) {
    val urls = remember(c.name, c.urls) { iconUrls(c) }
    var attempt by remember(c.name, c.urls) { mutableStateOf(0) }
    val bg = androidx.compose.ui.graphics.Color(
        MONOGRAM_COLORS[Math.floorMod(c.name.hashCode(), MONOGRAM_COLORS.size)]
    )
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        Text(
            c.name.take(1).uppercase(),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = androidx.compose.ui.graphics.Color.White
        )
        if (attempt < urls.size) {
            AsyncImage(
                model = urls[attempt],
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onError = { attempt++ }
            )
        }
    }
}

@Composable
fun HomeList(
    s: AppStrings,
    lang: String,
    custom: List<Catalog>,
    onOpen: (Catalog) -> Unit,
    onDelete: (Catalog) -> Unit,
    onEdit: (Catalog) -> Unit,
    onSamlib: () -> Unit = {}
) {
    if (custom.isEmpty()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            item { HomeHeader() }
            items(CATALOGS) { c -> CatalogRow(s, c, lang, onOpen, null, null) }
            item { SamlibRow(s, onSamlib) }
        }
    } else {
        // Додано власний каталог — головна переходить у сітку малих
        // плиток, 4 в ряд: великі картки з описом уже не вміщаються.
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
        ) {
            item(span = { GridItemSpan(4) }) { HomeHeader() }
            gridItems(CATALOGS) { c ->
                CatalogTile(s, c, onOpen, null, null)
            }
            item { SamlibTile(s, onSamlib) }
            item(span = { GridItemSpan(4) }) {
                Text(
                    s.myCatalogs,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            gridItems(custom) { c ->
                CatalogTile(s, c, onOpen, { onDelete(c) }, { onEdit(c) })
            }
        }
    }
}

@Composable
private fun HomeHeader() {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 24.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier.size(96.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "BookMriya",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            letterSpacing = 2.sp
        )
    }
}

/** Мала плитка каталогу в сітці головної: значок і назва.
 *  У власних каталогів — меню ⋮ (редагувати/видалити). */
@Composable
fun CatalogTile(
    s: AppStrings,
    c: Catalog,
    onOpen: (Catalog) -> Unit,
    onDelete: (() -> Unit)?,
    onEdit: (() -> Unit)?
) {
    var menuOpen by remember { mutableStateOf(false) }
    Card(
        onClick = { onOpen(c) },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Box(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CatalogIcon(c, 48.dp)
                Spacer(Modifier.height(6.dp))
                Text(
                    c.name + if (c.user.isNotBlank()) " 🔒" else "",
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
            if (onEdit != null || onDelete != null) {
                Box(Modifier.align(Alignment.TopEnd)) {
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = s.edit,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false }
                    ) {
                        if (onEdit != null) {
                            DropdownMenuItem(
                                text = { Text(s.edit) },
                                onClick = { menuOpen = false; onEdit() }
                            )
                        }
                        if (onDelete != null) {
                            DropdownMenuItem(
                                text = { Text(s.delete) },
                                onClick = { menuOpen = false; onDelete() }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CatalogRow(
    s: AppStrings,
    c: Catalog,
    lang: String,
    onOpen: (Catalog) -> Unit,
    onDelete: (() -> Unit)?,
    onEdit: (() -> Unit)? = null
) {
    Card(
        onClick = { onOpen(c) },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CatalogIcon(c, 56.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        c.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (c.user.isNotBlank()) {
                        Text("🔒", modifier = Modifier.padding(start = 4.dp))
                    }
                }
                Text(
                    c.noteFor(lang),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (onEdit != null || onDelete != null) {
                    Row {
                        if (onEdit != null) {
                            TextButton(onClick = onEdit) { Text(s.edit) }
                        }
                        if (onDelete != null) {
                            TextButton(onClick = onDelete) { Text(s.delete) }
                        }
                    }
                }
            }
            Text(
                "›",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Рядок джерела SamLib у списку головної (експеримент). */
@Composable
private fun SamlibRow(s: AppStrings, onSamlib: () -> Unit) {
    Card(
        onClick = onSamlib,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CatalogIcon(
                Catalog("SamLib", "", listOf("https://samlib.ru/")),
                56.dp
            )
            Spacer(Modifier.width(16.dp))
            Text(
                s.samlibTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Text(
                "›",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Плитка джерела SamLib у сітці головної (експеримент). */
@Composable
private fun SamlibTile(s: AppStrings, onSamlib: () -> Unit) {
    CatalogTile(
        s,
        Catalog(s.samlibTitle, "", listOf("https://samlib.ru/")),
        { onSamlib() },
        null,
        null
    )
}
