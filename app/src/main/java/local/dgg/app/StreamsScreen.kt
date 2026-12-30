package local.dgg.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.provider.CalendarContract
import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// The Streams tab.

/** Such as "4h 22m". */
private fun length(millis: Long): String {
    val minutes = millis / 60_000
    return if (minutes < 60) "${minutes}m" else "${minutes / 60}h ${minutes % 60}m"
}

private val whole: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

private fun count(n: Int) = "%,d".format(n)

@Composable
fun StreamsScreen(home: HomeActivity, watch: (String) -> Unit) {
    val streams = home.streams
    var chosen by remember { mutableStateOf<Watchable?>(null) }

    fun LazyGridScope.section(title: String, list: List<Watchable>) {
        if (list.isEmpty()) return
        item(key = title, span = whole) { Heading(title) }
        items(list, key = { "$title ${it.hash}" }) { StreamCard(it, streams.current == it.hash, { chosen = it }) { watch(it.hash) } }
    }

    // One column on a phone, more where there is room.
    LazyVerticalGrid(
        GridCells.Adaptive(300.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "destiny", span = whole) { DestinyCard(streams, {
            val hash = streams.own.hash(home.settings.platformName)
            val platform = hash.removePrefix("#").substringBefore('/')
            chosen = Watchable("", "Destiny", streams.title, null, platform, url = Streams.urlOf(Watchable(hash, "", "", null, platform)))
        }) { watch("") } }
        streams.hosting?.let { section("Destiny is hosting", listOf(it)) }
        item(key = "open", span = whole) { OpenBox(home, watch) }
        section("Chat is watching", streams.watched)
        if (streams.events.isNotEmpty()) item(key = "events", span = whole) { Heading("Coming up") }
        items(streams.events) { EventCard(home, it) }
        section("Past streams", streams.past)
        section("Videos", streams.videos)
    }

    chosen?.let { StreamMenu(home, it, watch) { chosen = null } }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun DestinyCard(streams: Streams, choose: () -> Unit, watch: () -> Unit) {
    val card = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Look.card).combinedClickable(onLongClick = choose, onClick = watch)
    BoxWithConstraints {
        if (maxWidth < 560.dp) Column(card) {
            Preview(streams, Modifier.fillMaxWidth().aspectRatio(2.4f))
            About(streams)
        } else Row(card, verticalAlignment = Alignment.CenterVertically) {
            Preview(streams, Modifier.size(213.dp, 120.dp))
            About(streams)
        }
    }
}

@Composable
private fun Preview(streams: Streams, modifier: Modifier) = Box(modifier.background(Look.raised)) {
    streams.preview?.let { Thumbnail(it, Modifier.fillMaxSize()) }
    if (streams.live.isNotEmpty()) Box(Modifier.padding(10.dp)) { LiveBadge() }
}

@Composable
private fun About(streams: Streams) {
    val live = streams.live.isNotEmpty()
    Column(Modifier.padding(14.dp)) {
        Text("Destiny", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        if (streams.title.isNotEmpty()) Text(streams.title, fontSize = 14.sp)
        val now = System.currentTimeMillis()
        val state = when {
            !streams.loaded && streams.waiting -> "Destiny.gg isn't sending the list right now. Trying again…"
            !streams.loaded -> "Loading…"
            live -> listOfNotNull(
                "Live on " + streams.live.joinToString(" and ", transform = ::platformName),
                if (streams.startedAt in 1 until now) length(now - streams.startedAt) else null,
                if (streams.viewers > 0) "${count(streams.viewers)} watching" else null,
            ).joinToString(" · ")
            streams.endedAt > 0 -> "Offline · ended ${ago(streams.endedAt)}"
            else -> "Offline"
        }
        Text(state, color = Look.quiet, fontSize = 13.sp)
    }
}

/** Opens any stream or video the site can show. */
@Composable
private fun OpenBox(home: HomeActivity, watch: (String) -> Unit) {
    var typed by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    fun open() {
        val hash = Streams.hashOf(typed)
        wrong = hash == null
        if (hash != null) {
            typed = ""
            watch(hash)
        }
    }
    Column {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Look.raised).padding(start = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                typed, { typed = it; wrong = false }, Modifier.weight(1f).padding(vertical = 12.dp), singleLine = true,
                textStyle = TextStyle(color = Look.text, fontSize = 15.sp), cursorBrush = SolidColor(Look.accent),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { open() }),
                decorationBox = { inner ->
                    Box {
                        if (typed.isEmpty()) Text("Paste a link, or type kick/name", color = Look.quiet, fontSize = 15.sp, maxLines = 1)
                        inner()
                    }
                },
            )
            TextButton(::open, enabled = typed.isNotBlank()) { Text("Watch") }
        }
        if (wrong) {
            Text(
                "That can't be shown here. Kick, Twitch, YouTube, linkers.ooo and AngelThump links work, and Rumble embed links.",
                Modifier.padding(16.dp, 6.dp), color = Look.red, fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun Heading(text: String) =
    Text(text, Modifier.padding(top = 10.dp), color = Look.quiet, fontSize = 13.sp, fontWeight = FontWeight.Medium)

/** One stream or video in the list. Tap to [watch], hold to [choose] what else to do with it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StreamCard(item: Watchable, selected: Boolean, choose: () -> Unit, watch: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (selected) Look.accentDeep else Look.card)
            .combinedClickable(onLongClick = choose, onClick = watch).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(112.dp, 63.dp).clip(RoundedCornerShape(8.dp)).background(Look.raised)) {
            item.picture?.let { Thumbnail(it, Modifier.fillMaxSize()) }
            if (item.live) Box(Modifier.padding(4.dp)) { LiveBadge() }
            if (item.length > 0) {
                Text(
                    length(item.length),
                    Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color(0xCC000000), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp),
                    color = Color.White, fontSize = 11.sp,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.name, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (item.title.isNotEmpty()) {
                Text(item.title, color = Look.quiet, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val facts = listOfNotNull(
                platformName(item.platform),
                if (item.viewers > 0) "${count(item.viewers)} watching" else null,
                if (!item.live && item.time > 0) ago(item.time) else null,
            )
            // What matters most here is where the others are.
            if (item.watchers > 0) Text("${count(item.watchers)} from chat", color = Look.gold, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(facts.joinToString(" · "), color = Look.accent, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StreamMenu(home: HomeActivity, item: Watchable, watch: (String) -> Unit, close: () -> Unit) {
    ModalBottomSheet(onDismissRequest = close, containerColor = Look.card) {
        Column(Modifier.padding(bottom = 16.dp)) {
            Text(item.name, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            @Composable
            fun action(text: String, run: () -> Unit) = Text(
                text, Modifier.fillMaxWidth().clickable { run(); close() }.padding(horizontal = 20.dp, vertical = 14.dp), fontSize = 16.sp,
            )
            action("Watch") { watch(item.hash) }
            // The PS5 plays only live ones.
            if (home.streams.run { item !in past && item !in videos } && Tv.target(item.hash) != null) action("Play on PS5") { home.tv.play(item.hash) }
            if (home.chat.me != null && item.hash.isNotEmpty()) {
                action("Put in my chat message") { home.mention(item.hash) }
            }
            val url = Streams.urlOf(item)
            if (url != null) action("Open outside the app") { home.openLink(url) }
            action("Copy link") {
                home.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Stream", url ?: (Links.HOME + item.hash)))
            }
        }
    }
}

@Composable
private fun EventCard(home: HomeActivity, event: Happening) {
    var open by remember(event) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Look.card).clickable { open = !open }.padding(14.dp)) {
        Text(event.name, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        if (event.start > 0) {
            val flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_YEAR
            Text(DateUtils.formatDateTime(home, event.start, flags), color = Look.accent, fontSize = 13.sp)
        }
        if (open) {
            if (event.about.isNotEmpty()) Text(event.about, Modifier.padding(top = 8.dp), fontSize = 14.sp)
            if (event.where.isNotEmpty()) Text(event.where, Modifier.padding(top = 6.dp), color = Look.quiet, fontSize = 13.sp)
            Row {
                if (event.start > 0) TextButton({ addToCalendar(home, event) }) { Text("Add to calendar") }
                event.link?.let { TextButton({ home.openLink(it) }) { Text("More details") } }
            }
        }
    }
}

/** Your calendar app opens with the event filled in, and you decide whether to save it. */
private fun addToCalendar(home: HomeActivity, event: Happening) {
    val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.Events.TITLE, event.name)
        .putExtra(CalendarContract.Events.DESCRIPTION, listOfNotNull(event.about, event.link).joinToString("\n"))
        .putExtra(CalendarContract.Events.EVENT_LOCATION, event.where)
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.start)
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, if (event.end > event.start) event.end else event.start + DateUtils.HOUR_IN_MILLIS)
    try {
        home.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        home.toast("No calendar app found")
    }
}

@Composable
private fun Thumbnail(url: String, modifier: Modifier) {
    val context = LocalContext.current
    val picture = remember(url) { Images.get(context, url, keep = false) }
    LaunchedEffect(url) {
        // Live previews change while the address stays the same.
        while (true) {
            // One that couldn't be loaded is tried again sooner.
            delay(if (picture.drawable == null) 30_000L else 5 * 60 * 1000L + 1000)
            // Waiting for the screen also means nothing is loaded while the app is out of sight.
            withFrameMillis { }
            Images.get(context, url, keep = false)
        }
    }
    WebImage(picture, modifier)
}
