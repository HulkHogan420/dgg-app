package local.dgg.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// The chat itself: what is above it, the messages, the search, the message box and the emotes.

/**
 * The whole chat, from top to bottom: title, donations, pinned message, poll, messages and the message box.
 * [typing] and [short] mean there is little room, so some of it is left out.
 */
@Composable
fun ChatScreen(home: HomeActivity, showTitle: Boolean, typing: Boolean, short: Boolean) {
    val chat = home.chat
    var picking by remember { mutableStateOf(false) }
    val cursor = remember { Cursor() }
    var chosen by remember { mutableStateOf<MessageRow?>(null) }

    var sleeping by remember { mutableStateOf(false) }
    val hidden = home.settings.videoHidden
    // Shown for a moment, and again for each new stream, when Destiny goes live and when the video is hidden.
    var titleOpen by remember(home.streams.current, home.streams.live.isEmpty(), hidden) { mutableStateOf(true) }
    val stays = home.settings.titleStays
    LaunchedEffect(titleOpen, home.streams.current, home.streams.live.isEmpty(), hidden, stays, sleeping, showTitle) {
        if (!titleOpen || stays || sleeping || !showTitle) return@LaunchedEffect
        delay(8000)
        titleOpen = false
    }
    chat.search?.let { return SearchScreen(home, it) }
    Column(Modifier.fillMaxSize()) {
        if (showTitle) {
            AnimatedVisibility(titleOpen || stays) { NowPlaying(home) { sleeping = true } }
            if (!titleOpen && !stays) TitleHandle { titleOpen = true }
        }
        val poll = chat.poll?.takeIf { !it.closed && !(typing && short) }
        // With the keyboard or a poll on a short screen there is little room, and the message box must always fit.
        val tight = typing || short && poll != null
        Appear(home.updates.untold.takeIf { !tight }) { UpdateBar(home, it) }
        Appear(chat.support.takeIf { it.isNotEmpty() && !tight }) { SupportBar(home) }
        Appear(chat.pinned.takeIf { !tight }) { PinnedBar(home, it, if (short) 100.dp else 220.dp) }
        Appear(poll) { PollCard(home, it, if (typing || short) 110.dp else 230.dp) }
        Appear(chat.focus ?: "people watching the same stream".takeIf { chat.sameStream }) {
            FocusBar(it) { if (chat.focus != null) chat.focus = null else chat.sameStream = false }
        }
        Messages(home, Modifier.weight(1f)) { chosen = it }
        val left = secondsUntil(chat.mutedUntil)
        Composer(
            home, chat.draft, { chat.draft = it }, cursor,
            if (left > 0) "Muted for " + if (left < 3600) "${left / 60}:%02d".format(left % 60) else Chat.span(left) else "Message as ${chat.me?.nick}",
            { picking = true }, chat::send,
        )
    }
    if (sleeping) SleepDialog(home) { sleeping = false }
    if (picking) EmotePicker(home, { chat.draft = cursor.insert(chat.draft, it) }) { picking = false }
    chosen?.let { MessageMenu(home, it) { chosen = null } }
}

/** A thin line where the title was. Tapping it brings the title back. */
@Composable
private fun TitleHandle(open: () -> Unit) = Box(
    Modifier.fillMaxWidth().height(24.dp).background(Look.bar).clickable(onClickLabel = "Show the title and buttons", onClick = open),
    contentAlignment = Alignment.Center,
) { Box(Modifier.size(36.dp, 4.dp).background(Look.quiet.copy(alpha = 0.6f), RoundedCornerShape(2.dp))) }

/**
 * The bar with the stream's title, how many are in chat, and the buttons. Where the buttons leave too little room
 * beside them, such as next to the video, the title and the number get a line of their own above.
 */
@Composable
private fun NowPlaying(home: HomeActivity, sleep: () -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth().background(Look.bar)) {
    val streams = home.streams
    val last = streams.current.isNotEmpty() || streams.live.size > 1
    val buttons = 4 + (if (home.chat.pinnedAway != null) 1 else 0) + (if (last) 1 else 0)
    // "LIVE" and the number beside it need this much, and more if the phone's text is bigger.
    val beside = maxWidth - 18.dp - 48.dp * buttons >= 130.dp * LocalDensity.current.fontScale
    if (beside) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                StreamTitle(home)
                InChat(home)
            }
            TitleButtons(home, sleep)
        }
    } else {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StreamTitle(home, Modifier.weight(1f))
                InChat(home)
            }
            Row(
                Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly,
            ) { TitleButtons(home, sleep) }
        }
    }
}

@Composable
private fun StreamTitle(home: HomeActivity, place: Modifier = Modifier) = Text(
    home.streams.nowPlaying, place,
    fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
)

/** Whether Destiny is live, and how many are in chat. Tapping the number shows who. */
@Composable
private fun InChat(home: HomeActivity) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    val streams = home.streams
    val own = streams.current.isEmpty()
    if (own && streams.live.isNotEmpty()) LiveBadge()
    val people = if (home.chat.people > 0) "%,d in chat".format(home.chat.people) else "Connecting…"
    val state = if (own && streams.loaded && streams.live.isEmpty()) "Offline · " else ""
    Text(
        state + people, Modifier.clickable(enabled = home.chat.connected, onClickLabel = "Show who is in chat", onClick = home.chat::showPeople),
        color = Look.quiet, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

/** For the pinned message, people, those who watch the same, search, the sleep timer and another stream. */
@Composable
private fun TitleButtons(home: HomeActivity, sleep: () -> Unit) {
    val streams = home.streams
    if (home.chat.pinnedAway != null) IconButton(onClick = home.chat::showPin) {
        Icon(painterResource(R.drawable.ic_pin), "Show the pinned message again", Modifier.size(20.dp), tint = Look.quiet)
    }
    IconButton(onClick = home.chat::showPeople, enabled = home.chat.connected) {
        Icon(painterResource(R.drawable.ic_people), "Who is in chat", Modifier.size(20.dp), tint = Look.quiet)
    }
    IconButton(onClick = { home.chat.sameStream = !home.chat.sameStream }) {
        Icon(painterResource(R.drawable.ic_eye), "Highlight people watching the same stream", Modifier.size(20.dp), tint = if (home.chat.sameStream) Look.accent else Look.quiet)
    }
    IconButton(onClick = { home.chat.search = "" }) { Icon(painterResource(R.drawable.ic_search), "Search chat", tint = Look.quiet) }
    // There is nothing to stop while the video is hidden, so its button takes that place.
    if (home.settings.videoHidden) IconButton(onClick = { home.showVideo() }) {
        Icon(painterResource(R.drawable.ic_tv), "Show the video", Modifier.size(20.dp), tint = Look.accent)
    } else IconButton(onClick = sleep) {
        Icon(painterResource(R.drawable.ic_moon), "Sleep timer", Modifier.size(20.dp), tint = if (home.sleepAt > 0) Look.accent else Look.quiet)
    }
    if (streams.current.isNotEmpty()) {
        IconButton(onClick = { home.watch("") }) {
            Icon(painterResource(R.drawable.ic_close), "Back to Destiny's stream", tint = Look.quiet)
        }
    } else if (streams.live.size > 1) {
        IconButton(onClick = home.site::changePlatform) {
            Icon(painterResource(R.drawable.ic_refresh), "Switch platform", tint = Look.quiet)
        }
    }
}

/** Says that there is a newer version, until it is closed or tapped. */
@Composable
private fun UpdateBar(home: HomeActivity, version: String) = Row(
    Modifier.fillMaxWidth().background(Look.bar).clickable { home.updates.close(); home.openLink(Links.DOWNLOAD) }.padding(start = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
        Text("DGG $version is out", color = Look.gold, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text("Tap to open the download page", color = Look.quiet, fontSize = 12.sp)
    }
    IconButton(onClick = home.updates::close) { Icon(painterResource(R.drawable.ic_close), "Close", Modifier.size(18.dp), tint = Look.quiet) }
}

@Composable
private fun PinnedBar(home: HomeActivity, pinned: Pinned, room: Dp) {
    var open by remember(pinned.id, pinned.text) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().background(Look.accentDeep.copy(alpha = 0.55f)).clickable { open = !open }.padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_pin), "Pinned", Modifier.size(16.dp), tint = Look.accent)
        Spacer(Modifier.width(8.dp))
        val (text, pictures) = rich(home, pinned.tokens, pinned.nick)
        Text(
            text,
            // However long it is, all of it can be read, and chat stays visible.
            Modifier.weight(1f).then(if (open) Modifier.heightIn(max = room).verticalScroll(rememberScrollState()) else Modifier).padding(vertical = 8.dp),
            fontSize = 13.sp, inlineContent = pictures, maxLines = if (open) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = home.chat::hidePin) {
            Icon(painterResource(R.drawable.ic_close), "Hide pinned message", Modifier.size(18.dp), tint = Look.quiet)
        }
    }
}

/** Stops the video after a while, for falling asleep to. */
@Composable
fun SleepDialog(home: HomeActivity, close: () -> Unit) {
    val left = secondsUntil(home.sleepAt)
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Sleep timer") },
        text = {
            Column {
                Text(if (home.sleepAt > 0) "Stops in ${left / 60}:%02d".format(left % 60) else "Stop the video after:", color = Look.quiet)
                listOf(15, 30, 60, 90).forEach { minutes ->
                    Text(
                        "$minutes minutes",
                        Modifier.fillMaxWidth().clickable { home.sleepIn(minutes * 60_000L); close() }.padding(vertical = 14.dp), fontSize = 16.sp,
                    )
                }
            }
        },
        confirmButton = { if (home.sleepAt > 0) TextButton({ home.stopSleepTimer(); close() }) { Text("Turn off") } },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}

/** Finding what was said, instead of chat. If [text] is someone's name, their card is offered first. */
@Composable
private fun SearchScreen(home: HomeActivity, text: String) {
    val chat = home.chat
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    // Looks again when something new was said, or someone was ignored.
    val found = remember(text, chat.rows.lastOrNull()?.key, chat.ignored) { chat.find(text) }
    val person = chat.nicks[text.trim().removePrefix("@").lowercase()]
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().background(Look.bar), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ chat.search = null }) { Icon(painterResource(R.drawable.ic_back), "Back to chat", tint = Look.quiet) }
            BasicTextField(
                value = text, onValueChange = { chat.search = it }, singleLine = true,
                modifier = Modifier.weight(1f).padding(vertical = 14.dp).focusRequester(focus),
                textStyle = TextStyle(color = Look.text, fontSize = 16.sp), cursorBrush = SolidColor(Look.accent),
                decorationBox = { inner ->
                    Box {
                        if (text.isEmpty()) Text("Find a word or a person", color = Look.quiet, fontSize = 16.sp)
                        inner()
                    }
                },
            )
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp, 6.dp)) {
            if (person != null) item {
                Text("About $person", Modifier.fillMaxWidth().clickable { chat.openCard(person) }.padding(vertical = 12.dp), color = Look.accent, fontSize = 16.sp)
            }
            items(found.size) { SaidRow(home, found[it], showNick = true) }
            if (found.isEmpty()) item {
                Text(
                    if (text.isBlank()) "Searches what was said since the app connected." else "Nothing found since the app connected.",
                    Modifier.padding(vertical = 12.dp), color = Look.quiet, fontSize = 14.sp,
                )
            }
        }
    }
}

// ---- Messages -----------------------------------------------------------------------------

/**
 * The list of messages. It follows the newest until you scroll with your finger, and again once you are back at the bottom.
 * [choose] is called for a message that is held.
 */
@Composable
private fun Messages(home: HomeActivity, modifier: Modifier, choose: (MessageRow) -> Unit) {
    val rows = home.chat.rows
    // The list is drawn from the bottom up, so 0 is the newest message.
    // Coming back from the search or another tab, reading goes on where it was, however much was said since.
    val list = remember {
        val place = home.chat.place
        val at = if (place == null) -1 else rows.indexOfLast { it.key == place.first }
        if (place == null || at < 0) LazyListState() else LazyListState(rows.size - 1 - at, place.second)
    }
    val scope = rememberCoroutineScope()
    var following by remember { mutableStateOf(list.firstVisibleItemIndex == 0) }
    DisposableEffect(Unit) {
        onDispose {
            val lowest = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex }?.key as? Long
            home.chat.place = if (following || lowest == null) null else lowest to list.firstVisibleItemScrollOffset
        }
    }
    val moving by remember { derivedStateOf { list.isScrollInProgress } }
    // Only a finger stops the following. The list also moves by itself, to show what is new.
    val held by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(held) {
        if (held) {
            following = false
        } else if (!following) {
            // It may glide on for a bit after the finger is gone.
            snapshotFlow { list.isScrollInProgress }.first { !it }
            following = list.firstVisibleItemIndex == 0
        }
        home.chat.readingBack = !following
    }
    LaunchedEffect(rows.lastOrNull()?.key, rows.size, following) {
        if (following) list.scrollToItem(0)
    }

    Box(modifier.fillMaxWidth()) {
        Scaled(home.settings.size) {
            LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(vertical = 6.dp), reverseLayout = true) {
                items(rows.size, key = { rows[rows.size - 1 - it].key }) { i ->
                    // New messages fade in. Moving the others too would be too busy in a fast chat.
                    Box(Modifier.animateItem(fadeInSpec = tween(180), placementSpec = null, fadeOutSpec = null)) {
                        rows.getOrNull(rows.size - 1 - i)?.let { RowView(home, it, choose) }
                    }
                }
            }
        }
        AnimatedVisibility(
            !following && !moving, Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
        ) {
            Text(
                "Jump to newest",
                Modifier.padding(10.dp).clip(RoundedCornerShape(18.dp)).background(Look.accent)
                    .clickable { scope.launch { list.scrollToItem(0); following = true; home.chat.readingBack = false } }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                color = Color(0xFF00213F), fontSize = 14.sp, fontWeight = FontWeight.Medium,
            )
        }
    }
}

/** Draws everything inside it bigger or smaller, pictures too. */
@Composable
fun Scaled(size: Float, content: @Composable () -> Unit) {
    val normal = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(normal.density * size, normal.fontScale), content = content)
}

/** One line of chat, whichever kind it is: a message, an emote with a count, a notice, or something special. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowView(home: HomeActivity, row: Row, choose: (MessageRow) -> Unit) {
    val side = Modifier.fillMaxWidth()
    when (row) {
        is MessageRow -> {
            val folded = row.removed && !row.shown
            val (text, pictures) = rich(home, if (folded) listOf(Words("<message removed>")) else row.tokens, null, row, folded)
            val focus = home.chat.focus
            val dim = if (focus != null) !row.person.nick.equals(focus, true) && !(home.settings.focusMentions && row.text.contains(focus, true))
            else home.chat.sameStream && !row.aboutMe && !home.chat.watchesSame(row.person)
            val tag = home.settings.tags[row.person.nick.lowercase()]
            Replayable { replay -> SwipeToReply({ home.chat.mention(row.person.nick) }) {
                Column(
                    side.background(
                        when {
                            row.spotlight != null && !folded -> Look.gold.copy(alpha = 0.16f)
                            row.aboutMe -> Look.accentDeep.copy(alpha = 0.6f)
                            else -> Color.Transparent
                        },
                    )
                        .alpha(if (dim) 0.35f else 1f)
                        .drawBehind { if (tag != null) drawRect(tag.paint, size = Size(4.dp.toPx(), size.height)) }
                        .combinedClickable(onLongClick = { choose(row) }) { if (row.removed) home.chat.reveal(row) else replay() }
                        .padding(horizontal = 14.dp, vertical = 3.dp),
                ) {
                    row.spotlight?.takeIf { !folded }?.let { Text("Spotlighted by $it", color = Look.gold, fontSize = 12.sp, fontWeight = FontWeight.Medium) }
                    Text(text, fontSize = 15.sp, lineHeight = lineHeight(pictures), inlineContent = pictures)
                }
            } }
        }
        is ComboRow -> Replayable { replay -> Row(
            side.background(if (row.spotlight != null) Look.gold.copy(alpha = 0.16f) else Color.Transparent).clickable(onClick = replay).alpha(
                if (home.chat.focus == null && home.chat.sameStream && row.nicks.none { home.chat.watchesSame(home.chat.personNamed(it)) }) 0.35f else 1f,
            ).padding(horizontal = 14.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            home.assets.emotes[row.emote]?.let { EmoteView(it, 1f, animate = !home.settings.stillEmotes, always = home.settings.alwaysMoving) }
            // The number jumps each time the combo grows.
            val jump = remember { Animatable(1f) }
            LaunchedEffect(row.count) {
                jump.snapTo(1.35f)
                jump.animateTo(1f)
            }
            Text(
                "  ${row.count}×", Modifier.graphicsLayer { scaleX = jump.value; scaleY = jump.value },
                color = Look.accent, fontSize = 18.sp, fontWeight = FontWeight.Bold,
            )
            Text("  combo", color = Look.quiet, fontSize = 13.sp)
            row.spotlight?.let { Text("  Spotlighted by $it", color = Look.gold, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        } }
        is NoticeRow -> Text(
            row.text,
            side.clickable(enabled = row.about != null) { row.about?.let(home.chat::openCard) }.padding(horizontal = 14.dp, vertical = 3.dp),
            color = when (row.kind) {
                NoticeRow.Kind.INFO -> Look.quiet
                NoticeRow.Kind.ERROR -> Look.red
                NoticeRow.Kind.MODERATION -> Look.amber
            },
            fontSize = 13.sp,
        )
        is EventRow -> EventCard(home, row, side)
    }
}

/** Goes up each time the emotes inside should play again. */
private val LocalReplay = compositionLocalOf { 0 }

/** Emotes in [content] start over when it calls what it is given. */
@Composable
fun Replayable(content: @Composable (replay: () -> Unit) -> Unit) {
    var again by remember { mutableIntStateOf(0) }
    CompositionLocalProvider(LocalReplay provides again) { content { again++ } }
}

@Composable
private fun EmoteView(emote: Emote, scale: Float, animate: Boolean, always: Boolean = false) {
    if (emote.url in Images.broken) return Text(emote.name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    val context = LocalContext.current
    val picture = remember(emote.url) { Images.get(context, emote.url, keep = true) }
    EmoteImage(picture, emote, Modifier.size((emote.width * scale).dp, (emote.height * scale).dp), animate, LocalReplay.current, always)
}

/** Something written outside chat, such as a bio, with its emotes and links. Tapping it plays the emotes again. */
@Composable
fun RichText(home: HomeActivity, written: String, place: Modifier = Modifier) {
    val emotes = home.assets.emotes
    val tokens = remember(written, emotes) {
        // Chat has no line breaks, but a bio can.
        written.lines().flatMapIndexed { i, line -> (if (i > 0) listOf(Words("\n")) else emptyList()) + home.chat.tokens(line, null) }
    }
    val (text, pictures) = rich(home, tokens, null)
    Replayable { replay ->
        Text(
            text, place.clickable(enabled = pictures.isNotEmpty(), onClick = replay),
            fontSize = 15.sp, lineHeight = lineHeight(pictures), inlineContent = pictures,
        )
    }
}

/** Text with emotes, badges and links in it. */
@Composable
fun rich(
    home: HomeActivity, tokens: List<Token>, name: String?, message: MessageRow? = null, faded: Boolean = false,
): Pair<AnnotatedString, Map<String, InlineTextContent>> {
    val emotes = home.assets.emotes
    val flairs = home.assets.flairs
    val settings = home.settings
    val showTime = settings.showTime
    val hideBadges = settings.hideBadges
    val fullLinks = settings.fullLinks
    val censor = settings.censor
    val animate = !settings.stillEmotes
    val always = settings.alwaysMoving
    val broken = Images.broken.size
    val features = message?.person?.features ?: name?.let(home.chat::featuresOf).orEmpty()
    return remember(tokens, name, features, message?.key, faded, emotes, flairs, showTime, hideBadges, fullLinks, censor, animate, always, broken) {
        val pictures = HashMap<String, InlineTextContent>()
        fun picture(id: String, width: Float, height: Float, content: @Composable () -> Unit) {
            pictures[id] = InlineTextContent(
                Placeholder(width.sp, height.sp, PlaceholderVerticalAlign.Center),
            ) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() } }
        }
        val text = buildAnnotatedString {
            /** A name in the same colour everywhere. */
            fun appendName(nick: String) {
                val look = flairs.filter { it.name in features }.nameLook()
                withLink(link(if (look?.rainbow == true) Color.Unspecified else look.color, bold = true) { home.chat.openCard(nick) }) {
                    if (look?.rainbow == true) append(rainbow(nick)) else append(nick)
                }
            }
            val person = message?.person
            if (person != null) {
                if (showTime) withStyle(SpanStyle(color = Look.quiet, fontSize = 12.sp)) { append(clock(message.time) + " ") }
                val mine = flairs.filter { it.name in features }
                if (!hideBadges) mine.filter { !it.hidden }.forEach { flair ->
                    val id = "flair ${flair.name}"
                    picture(id, flair.width.toFloat() + 2, flair.height.toFloat()) {
                        val context = LocalContext.current
                        val shown = remember(flair.url) { Images.get(context, flair.url, keep = true) }
                        WebImage(shown, Modifier.size(flair.width.dp, flair.height.dp))
                    }
                    appendInlineContent(id, flair.label)
                    append(' ')
                }
                appendName(person.nick)
                append(if (message.action) " " else "  ")
            } else if (name != null) {
                appendName(name)
                append("  ")
            }
            val body = when {
                faded -> SpanStyle(color = Look.quiet)
                message?.green == true -> SpanStyle(color = Look.green)
                message?.action == true -> SpanStyle(fontStyle = FontStyle.Italic)
                else -> SpanStyle()
            }
            withStyle(body) {
                tokens.forEach { token ->
                    when (token) {
                        is Words -> append(if (censor) token.text.replace(rude) { "*".repeat(it.value.length) } else token.text)
                        is EmoteToken -> {
                            val emote = emotes[token.name]
                            if (emote == null || emote.url in Images.broken) {
                                append(token.name)
                            } else {
                                val id = "emote ${token.name}"
                                picture(id, emote.width + 2f, emote.height.toFloat()) { EmoteView(emote, 1f, animate, always) }
                                appendInlineContent(id, token.name)
                            }
                        }
                        is NameToken -> withLink(link(Color.Unspecified, bold = token.sure) { home.chat.openCard(token.nick) }) { append(token.text) }
                        is LinkToken -> {
                            withLink(link(if (token.warn) Look.red else Look.accent) { home.tapLink(token) }) {
                                append(if (fullLinks || token.text.length <= 90) token.text else token.text.take(40) + "…" + token.text.takeLast(40))
                            }
                            if (token.stream != null) {
                                append(' ')
                                withLink(link(Look.mint, bold = true) { home.play(token.stream) }) { append("\u25B6\uFE0E Play") }
                            }
                        }
                        is StreamToken -> withLink(link(Color(0xFF54D6B0)) { home.play(token.hash) }) { append(token.hash) }
                    }
                }
            }
        }
        text to pictures
    }
}

/** The badge that decides how a name looks: the most important one with a colour. */
fun List<Flair>.nameLook() = firstOrNull { it.color != null || it.rainbow }
val Flair?.color get() = this?.color?.let(::Color) ?: Look.text

/** Every letter in its own colour, from red to violet, as bright as the site has them. */
fun rainbow(name: String) = buildAnnotatedString {
    name.forEachIndexed { i, letter ->
        fun part(shift: Int): Float {
            val at = (i * 6f / name.length + shift) % 6
            return 0.3f + 0.7f * minOf(at, 4 - at).coerceIn(0f, 1f)
        }
        withStyle(SpanStyle(color = Color(part(2), part(0), part(4)))) { append(letter) }
    }
}

/** The same words the site hides when you ask it to. */
private val rude = Regex("(fuck|shit|cunt|whore|bitch|faggot|fag|nigger|nigga|gusano|cracker|rape)", RegexOption.IGNORE_CASE)

private val clockFormat = java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT)
private fun clock(time: Long) = clockFormat.format(java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault()))

/** Lines with emotes grow to fit them. A fixed height would make them overlap. */
fun lineHeight(pictures: Map<String, InlineTextContent>) =
    if (pictures.keys.any { it.startsWith("emote ") }) TextUnit.Unspecified else 21.sp

private fun link(color: Color, bold: Boolean = false, open: () -> Unit) =
    LinkAnnotation.Clickable("link", TextLinkStyles(SpanStyle(color = color, fontWeight = if (bold) FontWeight.SemiBold else null))) { open() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessageMenu(home: HomeActivity, row: MessageRow, close: () -> Unit) {
    ModalBottomSheet(onDismissRequest = close, containerColor = Look.card) {
        Column(Modifier.padding(bottom = 16.dp)) {
            Text(row.person.nick, Modifier.padding(horizontal = 20.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(row.text, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), color = Look.quiet, maxLines = 3, overflow = TextOverflow.Ellipsis)
            @Composable
            fun action(text: String, run: () -> Unit) = Text(
                text, Modifier.fillMaxWidth().clickable { run(); close() }.padding(horizontal = 20.dp, vertical = 14.dp), fontSize = 16.sp,
            )
            action("Mention") { home.chat.mention(row.person.nick) }
            val mine = row.person.nick.equals(home.chat.me?.nick, true)
            if (!mine) action("Whisper") { home.inbox.openWith(row.person.nick) }
            action("About ${row.person.nick}") { home.chat.openCard(row.person.nick) }
            if (!mine) {
                action("Ignore ${row.person.nick}") { home.chat.ignore(row.person.nick, true) }
            }
            action("Copy message") {
                val clipboard = home.getSystemService(android.content.ClipboardManager::class.java)
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Chat message", row.text))
            }
        }
    }
}

// ---- Writing ------------------------------------------------------------------------------

/**
 * The box to write in, for chat and for whispers. Shows a login button to those who aren't logged in.
 * [cursor] is kept outside, so that an emote from the picker lands in the right place.
 */
@Composable
fun Composer(
    home: HomeActivity, draft: String, change: (String) -> Unit, cursor: Cursor, hint: String, pickEmote: () -> Unit, send: () -> Unit,
) {
    val chat = home.chat
    if (chat.me == null) {
        Box(Modifier.fillMaxWidth().background(Look.bar).padding(10.dp).heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
            if (chat.known) {
                Button(onClick = home::openLogin, Modifier.fillMaxWidth()) { Text("Log in to chat") }
            } else {
                Text("Connecting…", color = Look.quiet)
            }
        }
        return
    }

    // Keeps the cursor in place. Text set from elsewhere puts it at the end, and an emote right behind it.
    var field by remember(cursor) { mutableStateOf(TextFieldValue(draft, TextRange(cursor.from.coerceAtMost(draft.length), cursor.to.coerceAtMost(draft.length)))) }
    if (field.text != draft) field = TextFieldValue(draft, TextRange(cursor.after(draft)))
    fun write(new: TextFieldValue) {
        field = new
        cursor.from = new.selection.start
        cursor.to = new.selection.end
        change(new.text)
    }

    Column(Modifier.fillMaxWidth().background(Look.bar)) {
        if (home.settings.suggest && field.selection.collapsed) Suggestions(home, Drafts.word(field.text, field.selection.end)) { name ->
            val (text, at) = Drafts.finish(field.text, field.selection.end, name)
            write(TextFieldValue(text, TextRange(at)))
        }
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(Look.raised).heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    value = field,
                    onValueChange = ::write,
                    modifier = Modifier.weight(1f).padding(start = 16.dp, top = 10.dp, bottom = 10.dp),
                    textStyle = TextStyle(color = Look.text, fontSize = 16.sp),
                    cursorBrush = SolidColor(Look.accent),
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                    decorationBox = { inner ->
                        if (field.text.isEmpty()) Text(hint, color = Look.quiet, fontSize = 16.sp, maxLines = 1)
                        inner()
                    },
                )
                IconButton(onClick = pickEmote, Modifier.size(44.dp)) {
                    Icon(painterResource(R.drawable.ic_smile), "Emotes", tint = Look.quiet)
                }
            }
            IconButton(onClick = send, Modifier.size(44.dp)) {
                Icon(painterResource(R.drawable.ic_send), "Send", tint = if (field.text.isBlank()) Look.quiet else Look.accent)
            }
        }
    }
}

/** Matching emotes and names for the word being typed. */
@Composable
private fun Suggestions(home: HomeActivity, word: String, use: (String) -> Unit) {
    val chat = home.chat
    val start = word.removePrefix("@")
    val found = remember(word, home.assets.emotes) {
        if (start.length < 2) return@remember emptyList<Pair<String, Emote?>>()
        val me = chat.me
        val emotes = if (word.startsWith("@") || me == null) emptyList() else home.assets.emotes.values
            .filter { it.name.startsWith(start, true) && chat.canUse(me, it) }.take(8).map { it.name to it }
        val names = chat.nicks.values.filter { it.startsWith(start, true) }.take(8).map { it to null }
        (emotes + names).filter { it.first != word }
    }
    if (found.isEmpty()) return
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 10.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        found.forEach { (name, emote) ->
            Row(
                Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(Look.raised)
                    .clickable { use(name) }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (emote != null) {
                    EmoteView(emote, 0.8f, animate = false)
                    Spacer(Modifier.width(6.dp))
                }
                Text(name, fontSize = 14.sp)
            }
        }
    }
}

/** All emotes you can use, starred ones first. Tap one to [pick] it, hold it to star it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmotePicker(home: HomeActivity, pick: (String) -> Unit, close: () -> Unit) {
    val chat = home.chat
    var search by remember { mutableStateOf("") }
    val me = chat.me
    val favorites = home.settings.favorites.toSet()
    val buzz = LocalHapticFeedback.current
    val starred = remember(search, home.assets.emotes, me, favorites) {
        favorites.mapNotNull(home.assets.emotes::get).filter { it.name.contains(search, true) && (me == null || chat.canUse(me, it)) }
    }
    val shown = remember(search, home.assets.emotes, me) {
        home.assets.emotes.values.filter { it.name.contains(search, true) && (me == null || chat.canUse(me, it)) }
            .sortedWith(compareBy({ !it.name.startsWith(search, true) }, { it.name.lowercase() }))
    }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Look.card) {
        BasicTextField(
            value = search, onValueChange = { search = it }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(22.dp)).background(Look.raised)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            textStyle = TextStyle(color = Look.text, fontSize = 16.sp), cursorBrush = SolidColor(Look.accent),
            decorationBox = { inner ->
                if (search.isEmpty()) Text("Search ${home.assets.emotes.size} emotes", color = Look.quiet, fontSize = 16.sp)
                inner()
            },
        )
        Text("Hold an emote to star it", Modifier.padding(20.dp, 8.dp, 20.dp, 0.dp), color = Look.quiet, fontSize = 13.sp)
        // The panel grows by the height of the keyboard, or the list shrinks where there is no room for that.
        LazyVerticalGrid(GridCells.Adaptive(76.dp), Modifier.fillMaxWidth().weight(1f, fill = false).imePadding().height(380.dp), contentPadding = PaddingValues(12.dp)) {
            fun heading(text: String) = item(key = "heading $text", span = { GridItemSpan(maxLineSpan) }) {
                Text(text, Modifier.padding(4.dp, 6.dp), color = Look.quiet, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }

            @OptIn(ExperimentalFoundationApi::class)
            fun emotes(list: List<Emote>, where: String) = items(list, key = { "$where ${it.name}" }) { emote ->
                val star = emote.name in favorites
                Column(
                    Modifier.clip(RoundedCornerShape(10.dp)).combinedClickable(
                        onLongClickLabel = if (star) "Take the star off" else "Star it",
                        onLongClick = {
                            buzz.performHapticFeedback(HapticFeedbackType.LongPress)
                            home.settings.setInList(Settings.FAVORITES, emote.name, !star)
                        },
                    ) {
                        pick(emote.name)
                        close()
                    }.padding(vertical = 8.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.height(40.dp), contentAlignment = Alignment.Center) {
                        EmoteView(emote, minOf(1f, 66f / emote.width), animate = false)
                    }
                    Text((if (star) "★ " else "") + emote.name, color = if (star) Look.gold else Look.quiet, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (starred.isNotEmpty()) {
                heading("Your favorites")
                emotes(starred, "star")
                heading("All emotes")
            }
            emotes(shown, "all")
        }
    }
}
