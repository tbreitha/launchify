package de.koweco.launchify

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.DropdownMenu
import androidx.compose.material.DropdownMenuItem
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.pullrefresh.PullRefreshIndicator
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Farben der Feed-Seiten (dunkel wie der Google-Feed im Nachtmodus, sonst hell). */
class FeedColors(val dark: Boolean) {
    val background = if (dark) Color(0xFF111316) else Color(0xFFF1F3F4)
    val card = if (dark) Color(0xFF1E2125) else Color.White
    val text = if (dark) Color(0xFFE8EAED) else Color(0xFF202124)
    val secondary = if (dark) Color(0xFF9AA0A6) else Color(0xFF5F6368)
    val chip = if (dark) Color(0xFF2A2E33) else Color(0xFFE3E6EA)
    val chipSelected = if (dark) Color(0xFF8AB4F8) else Color(0xFF1A73E8)
    val chipSelectedText = if (dark) Color(0xFF202124) else Color.White
}

fun openArticle(context: Context, url: String, dark: Boolean) {
    val params = CustomTabColorSchemeParams.Builder().setToolbarColor(FeedColors(dark).background.toArgb()).build()
    runCatching {
        CustomTabsIntent.Builder()
            .setDefaultColorSchemeParams(params)
            .setColorScheme(if (dark) CustomTabsIntent.COLOR_SCHEME_DARK else CustomTabsIntent.COLOR_SCHEME_LIGHT)
            .setShowTitle(true)
            .build()
            .launchUrl(context, Uri.parse(url))
    }.onFailure {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

private fun ago(time: Long): String {
    val m = (System.currentTimeMillis() - time) / 60000
    return when {
        m < 1 -> "gerade eben"
        m < 60 -> "vor $m Min."
        m < 24 * 60 -> "vor ${m / 60} Std."
        else -> "vor ${m / (24 * 60)} T."
    }
}

private fun host(url: String) = runCatching { Uri.parse(url).host?.removePrefix("www.") }.getOrNull() ?: ""

@OptIn(ExperimentalMaterialApi::class)
@Composable
fun NewsPage(dark: Boolean, visible: Boolean, onSettings: () -> Unit) {
    val c = remember(dark) { FeedColors(dark) }
    val context = LocalContext.current
    val articles by News.articles.collectAsState()
    val loading by News.loading.collectAsState()
    val error by News.error.collectAsState()
    var category by rememberSaveable { mutableStateOf("Alle") }
    var hidden by remember { mutableStateOf(Prefs.string("news_hidden")?.split("|")?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()) }

    LaunchedEffect(visible) { if (visible) News.refresh() }

    val categories = remember(articles) { listOf("Alle") + articles.map { it.category }.distinct() }
    val shown = remember(articles, category, hidden) {
        articles.filter { (category == "Alle" || it.category == category) && it.source !in hidden }
    }
    val listState = rememberLazyListState()
    val pull = rememberPullRefreshState(loading, { News.refresh(force = true) })

    Box(
        Modifier
            .fillMaxSize()
            .background(c.background)
            .pullRefresh(pull),
    ) {
        LazyColumn(
            state = listState,
            // Tablet/Querformat: lesbare Spaltenbreite statt riesiger Bilder
            modifier = Modifier.fillMaxHeight().widthIn(max = 720.dp).fillMaxWidth().align(Alignment.TopCenter),
            contentPadding = PaddingValues(bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "head") {
                Column(Modifier.statusBarsPadding().padding(start = 20.dp, end = 12.dp, top = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(greeting(), color = c.text, fontSize = 26.sp, fontWeight = FontWeight.Medium)
                            Text(
                                SimpleDateFormat("EEEE, d. MMMM", Locale.GERMANY).format(Date()),
                                color = c.secondary, fontSize = 14.sp,
                            )
                        }
                        Icon(
                            Icons.Outlined.Refresh, "Aktualisieren", tint = c.secondary,
                            modifier = Modifier.clip(CircleShape).combinedClickable(onClick = { News.refresh(force = true) }).padding(10.dp),
                        )
                        Icon(
                            Icons.Outlined.Settings, "Quellen", tint = c.secondary,
                            modifier = Modifier.clip(CircleShape).combinedClickable(onClick = onSettings).padding(10.dp),
                        )
                    }
                    error?.let { Text(it, color = c.secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }
                }
            }
            item(key = "chips") {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    categories.forEach { cat ->
                        val sel = cat == category
                        Text(
                            cat,
                            color = if (sel) c.chipSelectedText else c.text,
                            fontSize = 14.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (sel) c.chipSelected else c.chip)
                                .combinedClickable(onClick = { category = cat })
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            if (shown.isEmpty()) {
                item(key = "empty") {
                    Text(
                        if (loading) "Lade Nachrichten …" else if (News.enabledSources().isEmpty()) "Keine Quellen gewählt – oben rechts über ⚙ auswählen." else "Keine Nachrichten. Zum Aktualisieren nach unten ziehen.",
                        color = c.secondary, modifier = Modifier.padding(24.dp),
                    )
                }
            }
            items(shown, key = { it.link }) { a ->
                ArticleCard(a, c,
                    onOpen = { openArticle(context, a.link, dark) },
                    onHideSource = {
                        hidden = hidden + a.source
                        Prefs.putString("news_hidden", hidden.joinToString("|"))
                    },
                    onShare = {
                        runCatching {
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${a.title}\n${a.link}"), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    },
                )
            }
            if (hidden.isNotEmpty()) {
                item(key = "hidden") {
                    Text(
                        "Ausgeblendete Quellen wieder zeigen (${hidden.size})",
                        color = c.chipSelected, fontSize = 14.sp,
                        modifier = Modifier.padding(20.dp).combinedClickable(onClick = { hidden = emptySet(); Prefs.putString("news_hidden", "") }),
                    )
                }
            }
        }
        PullRefreshIndicator(loading, pull, Modifier.align(Alignment.TopCenter).statusBarsPadding())
    }
}

private fun greeting(): String {
    val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    return when (h) {
        in 5..10 -> "Guten Morgen"
        in 11..17 -> "Hallo"
        in 18..22 -> "Guten Abend"
        else -> "Gute Nacht"
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArticleCard(a: Article, c: FeedColors, onOpen: () -> Unit, onHideSource: () -> Unit, onShare: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box(Modifier.padding(horizontal = 12.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(c.card)
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true }),
        ) {
            if (a.image != null) {
                AsyncImage(
                    model = a.image, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(c.chip),
                )
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(
                        model = "https://www.google.com/s2/favicons?sz=64&domain=${host(a.link).takeUnless { it.contains("news.google") } ?: a.source}",
                        contentDescription = null,
                        modifier = Modifier.size(16.dp).clip(RoundedCornerShape(4.dp)),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(a.source, color = c.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text("  ·  ${ago(a.time)}", color = c.secondary, fontSize = 13.sp, maxLines = 1)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    a.title, color = c.text, fontWeight = FontWeight.Medium,
                    fontSize = if (a.image != null) 18.sp else 16.sp, lineHeight = if (a.image != null) 24.sp else 21.sp,
                    maxLines = 4, overflow = TextOverflow.Ellipsis,
                )
                if (a.image == null && a.summary.isNotEmpty() && !a.sourceId.startsWith("gn_")) {
                    Spacer(Modifier.height(4.dp))
                    Text(a.summary, color = c.secondary, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(onClick = { menu = false; onShare() }) { Text("Teilen") }
            DropdownMenuItem(onClick = { menu = false; onHideSource() }) { Text("${a.source} ausblenden") }
        }
    }
}
