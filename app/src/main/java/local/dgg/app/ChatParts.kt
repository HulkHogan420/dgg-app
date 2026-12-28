package local.dgg.app

import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Pieces that chat is put together from: swiping to reply, donations, polls, and the card about someone.

/** Such as "5 min. ago". */
fun ago(time: Long): String = if (time <= 0) "" else if (System.currentTimeMillis() - time < 60_000) "Just now" else
    DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()

/** Counts down on screen. 0 once [time] has passed. */
@Composable
fun secondsUntil(time: Long): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(time) {
        do {
            now = System.currentTimeMillis()
            delay(1000)
        } while (now < time)
        now = System.currentTimeMillis()
    }
    return ((time - now + 999) / 1000).coerceAtLeast(0)
}

/** Drag a message to the right to mention whoever wrote it. */
@Composable
fun SwipeToReply(reply: () -> Unit, content: @Composable () -> Unit) {
    val shift = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val buzz = LocalHapticFeedback.current
    val current by rememberUpdatedState(reply)
    Box(
        Modifier.pointerInput(Unit) {
            val enough = 64.dp.toPx()
            fun back() = scope.launch { shift.animateTo(0f) }
            detectHorizontalDragGestures(
                onDragEnd = { if (shift.value >= enough) current(); back() },
                onDragCancel = { back() },
            ) { change, amount ->
                val before = shift.value
                val after = (before + amount).coerceIn(0f, enough * 1.25f)
                if (after != before) change.consume()
                if (before < enough && after >= enough) buzz.performHapticFeedback(HapticFeedbackType.LongPress)
                scope.launch { shift.snapTo(after) }
            }
        },
    ) {
        if (shift.value > 8f) Text("Reply", Modifier.align(Alignment.CenterStart).padding(start = 12.dp), color = Look.accent, fontSize = 13.sp)
        Box(Modifier.offset { IntOffset(shift.value.roundToInt(), 0) }) { content() }
    }
}

// ---- Donations and subs -------------------------------------------------------------------

private fun EventRow.color(home: HomeActivity): Color = when (kind) {
    EventRow.Kind.WHISPER -> Look.violet
    EventRow.Kind.BROADCAST -> Look.gold
    EventRow.Kind.NEWS -> Look.accent
    // The site's own colour for that tier.
    EventRow.Kind.SUB -> home.assets.tierColor(tier)?.let(::Color) ?: Look.accent
    EventRow.Kind.DONATION -> when {
        cents >= 10_000 -> Color(0xFFFF6B6B)
        cents >= 5_000 -> Color(0xFFFF9F43)
        cents >= 2_500 -> Look.gold
        cents >= 1_000 -> Look.violet
        cents >= 500 -> Look.accent
        else -> Look.mint
    }
}

@Composable
fun EventCard(home: HomeActivity, row: EventRow, modifier: Modifier) {
    val color = row.color(home)
    val tap = {
        val nick = row.nick
        if (nick != null) if (row.kind == EventRow.Kind.WHISPER) home.inbox.openWith(nick) else home.chat.openCard(nick)
    }
    Row(
        modifier.padding(horizontal = 10.dp, vertical = 4.dp).clip(RoundedCornerShape(10.dp)).background(color.copy(alpha = 0.13f))
            .clickable(enabled = row.nick != null, onClick = tap).height(IntrinsicSize.Min),
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(color))
        Column(Modifier.weight(1f).padding(12.dp, 10.dp)) {
            Text(row.title, color = color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (row.tokens.isNotEmpty()) {
                val (text, pictures) = rich(home, row.tokens, null)
                Text(text, Modifier.padding(top = 2.dp), fontSize = 15.sp, lineHeight = lineHeight(pictures), inlineContent = pictures)
            }
            if (row.givenTo.isNotEmpty()) Text("To ${row.givenTo.joinToString()}", Modifier.padding(top = 2.dp), fontSize = 15.sp)
            if (row.kind == EventRow.Kind.WHISPER) Text("Tap to reply", color = Look.quiet, fontSize = 12.sp)
        }
    }
}

/** Recent donations and subs, for as long as the site keeps them up. */
@Composable
fun SupportBar(home: HomeActivity) {
    val support = home.chat.support
    if (support.isEmpty()) return
    var open by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5000)
            home.chat.forgetOldSupport()
        }
    }
    Column(Modifier.fillMaxWidth().background(Look.bar)) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            support.forEach { row ->
                val color = row.color(home)
                Row(
                    Modifier.clip(RoundedCornerShape(16.dp)).background(color.copy(alpha = if (open == row.key) 0.4f else 0.18f))
                        .clickable { open = if (open == row.key) null else row.key }.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(row.nick.orEmpty(), fontSize = 13.sp)
                    Text("  ${row.short}", color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        support.firstOrNull { it.key == open }?.let { EventCard(home, it, Modifier.fillMaxWidth()) }
    }
}

// ---- Polls --------------------------------------------------------------------------------

/** The poll above chat. Tap the question to fold it, or an answer to vote. [room] is how tall the answers may get. */
@Composable
fun PollCard(home: HomeActivity, poll: Poll, room: Dp) {
    val left = secondsUntil(poll.endsAt)
    var open by remember(poll) { mutableStateOf(!home.settings.foldPolls) }
    Column(
        Modifier.fillMaxWidth().padding(10.dp).clip(RoundedCornerShape(14.dp)).background(Look.card)
            .padding(start = 14.dp, bottom = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable { open = !open }.padding(top = 10.dp)) {
                Text(poll.question, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                val kind = (if (poll.hidden) "Votes hidden until the end · " else "") + if (poll.weighted) "Subs count more · " else ""
                val time = if (poll.ended) "Ended" else if (left > 0) "${left / 60}:%02d left".format(left % 60) else "Ending…"
                Text("$kind${poll.total} ${if (poll.total == 1) "vote" else "votes"} · $time", color = Look.quiet, fontSize = 13.sp)
            }
            IconButton(onClick = { home.chat.closePoll(poll) }) {
                Icon(painterResource(R.drawable.ic_close), "Close poll", Modifier.size(18.dp), tint = Look.quiet)
            }
        }
        // Long polls scroll, so chat stays visible.
        AnimatedVisibility(open) {
            Column(
                Modifier.padding(top = 8.dp, end = 14.dp).heightIn(max = room).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                poll.options.forEachIndexed { i, option ->
                    val mine = poll.myVote == i + 1
                    val won = poll.ended && poll.winner == i
                    val share by animateFloatAsState(if (poll.hidden) 0f else poll.percent(i) / 100f, label = "votes")
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(Look.raised)
                            .clickable(enabled = !poll.ended && poll.canVote) { home.chat.vote(i + 1) },
                    ) {
                        Box(Modifier.matchParentSize()) {
                            Box(
                                Modifier.fillMaxHeight().fillMaxWidth(share.coerceIn(0f, 1f))
                                    .background(if (won) Look.mint.copy(alpha = 0.35f) else Look.accent.copy(alpha = if (mine) 0.45f else 0.22f)),
                            )
                        }
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${i + 1}", color = Look.quiet, fontSize = 14.sp)
                            Text(
                                option, Modifier.weight(1f).padding(horizontal = 10.dp), fontSize = 15.sp,
                                fontWeight = if (won || mine) FontWeight.SemiBold else FontWeight.Normal,
                            )
                            if (mine) Text("Your vote  ", color = Look.accent, fontSize = 12.sp)
                            if (!poll.hidden) Text("${poll.percent(i).roundToInt()}%", fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FocusBar(who: String, stop: () -> Unit) = Row(
    Modifier.fillMaxWidth().background(Look.raised).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text("Highlighting $who", Modifier.weight(1f), fontSize = 13.sp)
    TextButton(onClick = stop) { Text("Stop") }
}

// ---- User card ----------------------------------------------------------------------------

/**
 * The panel about someone, from the bottom: who they are, your note, what they watch, what you can do, and what they said.
 * It opens at once with what chat knows, and the rest comes when the site has answered.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun UserCard(home: HomeActivity, card: Card) {
    val chat = home.chat
    val person = chat.personNamed(card.nick)
    val details = card.details
    fun text(name: String) = (details?.opt(name) as? String)?.ifBlank { null }
    val features = details?.optJSONArray("features")?.let { a -> List(a.length()) { a.optString(it) } } ?: person?.features.orEmpty()
    val flairs = home.assets.flairs.filter { it.name in features }
    val look = flairs.nameLook()
    val color = look.color
    val isMe = card.nick.equals(chat.me?.nick, true)

    var writing by remember { mutableStateOf(false) }
    val tag = home.settings.tags[card.nick.lowercase()]
    if (writing) NoteDialog(home, card.nick) { writing = false }

    ModalBottomSheet(chat::closeCard, sheetState = rememberModalBottomSheetState(), containerColor = Look.card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).background(color.copy(alpha = 0.2f), CircleShape), contentAlignment = Alignment.Center) {
                    Text(card.nick.take(1).uppercase(), color = color, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    val name = if (look?.rainbow == true) rainbow(card.nick) else AnnotatedString(card.nick)
                    Text(name, color = color, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    val joined = timeOf(text("createdDate"))
                    val under = when {
                        card.problem != null -> card.problem
                        details == null -> "Loading…"
                        joined > 0 -> "Joined " + DateUtils.formatDateTime(home, joined, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR)
                        else -> null
                    }
                    if (under != null) Text(under, color = Look.quiet, fontSize = 13.sp)
                }
            }
            val about = listOfNotNull(
                text("gender")?.replaceFirstChar(Char::uppercase), text("age")?.let { if (it == "under-18") "Under 18" else it },
            ).joinToString(" · ")
            if (about.isNotEmpty()) Text(about, Modifier.padding(top = 10.dp), color = Look.quiet, fontSize = 14.sp)
            if (tag != null) {
                Row(
                    Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Look.raised)
                        .clickable { writing = true }.padding(12.dp, 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(12.dp).background(tag.paint, CircleShape))
                    Text("  " + tag.note.ifEmpty { "Tagged, without a note" }, fontSize = 15.sp)
                }
            }
            text("bio")?.let { Text(it, Modifier.padding(top = 10.dp), fontSize = 15.sp) }
            details?.optJSONObject("watching")?.let { watching ->
                val platform = watching.optString("platform")
                val id = watching.optString("id")
                val name = watching.optString("displayName").takeIf { it.isNotEmpty() && it != "null" } ?: id
                Text(
                    "Watching $name on ${platformName(platform)}",
                    Modifier.clickable { home.watch("#$platform/$id"); home.tab = HomeActivity.WATCH; chat.closeCard() }.padding(vertical = 10.dp),
                    color = Look.accent, fontSize = 15.sp,
                )
            }
            Badges(flairs.filter { !it.hidden })

            FlowRow(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                @Composable
                fun action(name: String, close: Boolean = true, run: () -> Unit) = Text(
                    name,
                    Modifier.clip(RoundedCornerShape(18.dp)).background(Look.accentDeep).clickable { if (close) chat.closeCard(); run() }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    color = Look.accent, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                )
                if (!isMe && chat.me != null) action("Whisper") { home.inbox.openWith(card.nick) }
                action("Mention") { home.mention(card.nick) }
                val focused = card.nick.equals(chat.focus, true)
                action(if (focused) "Stop highlighting" else "Highlight") { chat.focus = if (focused) null else card.nick }
                if (!isMe) {
                    val ignored = chat.isIgnored(card.nick)
                    action(if (ignored) "Stop ignoring" else "Ignore") { chat.ignore(card.nick, !ignored) }
                }
                if (!isMe && tag == null) action("Add a note", close = false) { writing = true }
                action("Profile") { home.openSheet(Links.ROOT + "u/" + Uri.encode(card.nick)) }
            }

            Messages(home, card)
        }
    }
}

/** What they said lately, and older messages if you ask. */
@Composable
private fun Messages(home: HomeActivity, card: Card) {
    val chat = home.chat
    val recent = chat.messagesFrom(card.nick).map { Mention(card.nick, it.text, it.time, it.tokens) }
    val shown = recent + card.older.orEmpty().filter { old -> recent.none { it.text == old.text } }
    Text("Messages", Modifier.padding(top = 18.dp, bottom = 4.dp), color = Look.quiet, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    if (shown.isEmpty()) Text("Nothing since you connected.", color = Look.quiet, fontSize = 14.sp)
    shown.take(40).forEach { SaidRow(home, it, showNick = false) }
    val status = card.olderStatus
    if (status != null) Text(status, Modifier.padding(top = 6.dp), color = Look.quiet, fontSize = 13.sp)
    if (card.older == null && status != "Loading…" && chat.me != null) TextButton({ chat.loadOlder(card) }) { Text("Show older messages") }
}

/** Their badges, each with its name. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Badges(badges: List<Flair>) {
    if (badges.isEmpty()) return
    FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        badges.forEach { flair ->
            val context = LocalContext.current
            Row(
                Modifier.clip(RoundedCornerShape(14.dp)).background(Look.raised).padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WebImage(remember(flair.url) { Images.get(context, flair.url, keep = true) }, Modifier.size(flair.width.dp, flair.height.dp))
                Text("  ${flair.label}", fontSize = 13.sp)
            }
        }
    }
}

val Tag.paint get() = Color(Tag.colors[color] ?: 0xFF6B7280)

/** Your own colour and note for someone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NoteDialog(home: HomeActivity, nick: String, close: () -> Unit) {
    val old = remember { home.settings.tags[nick.lowercase()] }
    var color by remember { mutableStateOf(old?.color ?: "green") }
    var note by remember { mutableStateOf(old?.note.orEmpty()) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Note on $nick") },
        text = {
            Column {
                OutlinedTextField(note, { note = it.take(100) }, placeholder = { Text("Only you see this") }, maxLines = 3)
                FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tag.colors.forEach { (name, value) ->
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(if (name == color) Look.text else Color.Transparent)
                                .clickable(onClickLabel = name) { color = name }.padding(4.dp).background(Color(value), CircleShape),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton({
                home.settings.setTag(nick, Tag(color, note.replace('\n', ' ').trim()))
                close()
            }) { Text("Save") }
        },
        dismissButton = {
            TextButton({
                if (old != null) home.settings.setTag(nick, null)
                close()
            }) { Text(if (old != null) "Remove" else "Cancel") }
        },
    )
}

/** Something a person said, with how long ago. */
@Composable
fun SaidRow(home: HomeActivity, said: Mention, showNick: Boolean) = Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
    val (text, pictures) = rich(home, said.tokens, if (showNick) said.nick else null)
    Text(text, fontSize = 15.sp, lineHeight = lineHeight(pictures), inlineContent = pictures, overflow = TextOverflow.Ellipsis)
    Text(ago(said.time), color = Look.quiet, fontSize = 12.sp)
}
