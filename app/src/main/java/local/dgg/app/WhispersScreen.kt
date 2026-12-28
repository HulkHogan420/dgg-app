package local.dgg.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The Whispers tab: conversations, mentions, and one conversation.

/** The tab itself: a login button, the lists, or the conversation that is open. */
@Composable
fun WhispersScreen(home: HomeActivity) {
    val inbox = home.inbox
    if (home.chat.me == null) {
        Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
            Text(if (home.chat.known) "Log in to see your whispers" else "Connecting…", color = Look.quiet)
            if (home.chat.known) Button(home::openLogin, Modifier.padding(top = 12.dp)) { Text("Log in") }
        }
        return
    }
    AnimatedContent(
        inbox.open.takeIf { !inbox.showMentions }, Modifier.fillMaxSize(),
        transitionSpec = { slide(targetState != null) }, label = "conversation",
    ) { talk -> if (talk != null) TalkScreen(home, talk) else Lists(home) }
}

@Composable
private fun Lists(home: HomeActivity) {
    val inbox = home.inbox
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 14.dp, top = 10.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Whispers", !inbox.showMentions) { inbox.showMentions = false }
            Chip("Mentions", inbox.showMentions) { inbox.showMentions = true }
        }
        if (inbox.showMentions) Mentions(home) else Conversations(home)
    }
}

@Composable
private fun Chip(text: String, on: Boolean, tap: () -> Unit) = Text(
    text,
    Modifier.clip(RoundedCornerShape(18.dp)).background(if (on) Look.accentDeep else Look.raised).clickable(onClick = tap)
        .padding(horizontal = 16.dp, vertical = 8.dp),
    color = if (on) Look.accent else Look.quiet, fontSize = 14.sp, fontWeight = FontWeight.Medium,
)

@Composable
private fun Note(text: String, retry: (() -> Unit)? = null) = Column(
    Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
) {
    Text(text, color = Look.quiet, fontSize = 14.sp)
    if (retry != null) TextButton(retry) { Text("Try again") }
}

/** Everyone you whispered with, and a search. The search also offers to whisper to a name that isn't there yet. */
@Composable
private fun Conversations(home: HomeActivity) {
    val inbox = home.inbox
    val shown = inbox.conversations.filter { !home.chat.isIgnored(it.nick) }
    LaunchedEffect(Unit) { inbox.shown() }
    BasicTextField(
        value = inbox.search, onValueChange = inbox::searchFor, singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp).clip(RoundedCornerShape(22.dp))
            .background(Look.raised).padding(horizontal = 16.dp, vertical = 12.dp),
        textStyle = TextStyle(color = Look.text, fontSize = 16.sp), cursorBrush = SolidColor(Look.accent),
        decorationBox = { inner ->
            Box {
                if (inbox.search.isEmpty()) Text("Search, or type a name to whisper", color = Look.quiet, fontSize = 16.sp, maxLines = 1)
                inner()
            }
        },
    )
    LazyColumn(Modifier.fillMaxSize()) {
        val name = inbox.search.trim()
        if (Regex("""\w{3,20}""").matches(name) && shown.none { it.nick.equals(name, true) }) {
            item { Text("Whisper to $name", Modifier.fillMaxWidth().clickable { inbox.openWith(name) }.padding(18.dp, 14.dp), color = Look.accent, fontSize = 16.sp) }
        }
        items(shown, key = { it.nick.lowercase() }) { ConversationRow(it) { inbox.openWith(it.nick) } }
        item {
            when {
                inbox.failed -> Note("Couldn't load your whispers.") { inbox.load() }
                inbox.loading -> Note("Loading…")
                shown.isEmpty() && !inbox.more -> Note(if (name.isEmpty()) "No whispers yet." else "No conversations found.")
                inbox.more -> TextButton({ inbox.load(older = true) }, Modifier.fillMaxWidth()) { Text("Load more") }
            }
        }
    }
}

@Composable
private fun ConversationRow(item: Conversation, open: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = open).padding(horizontal = 14.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(44.dp).background(Look.accentDeep, CircleShape), contentAlignment = Alignment.Center) {
        Text(item.nick.take(1).uppercase(), color = Look.accent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
    Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f)) {
        Row {
            Text(
                item.nick, Modifier.weight(1f), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (item.unread > 0) FontWeight.Bold else FontWeight.Medium,
            )
            Text(ago(item.time), color = Look.quiet, fontSize = 12.sp)
        }
        Text(
            (if (item.fromMe) "You: " else "") + item.last, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp,
            color = if (item.unread > 0) Look.text else Look.quiet,
        )
    }
    if (item.unread > 0) {
        Text(
            "${item.unread}", Modifier.padding(start = 10.dp).background(Look.live, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
            fontSize = 12.sp, fontWeight = FontWeight.Bold,
        )
    }
}

/** Where your name came up. Tap one to answer in chat. */
@Composable
private fun Mentions(home: HomeActivity) {
    val inbox = home.inbox
    LaunchedEffect(Unit) { inbox.loadMentions() }
    val mentions = inbox.mentions?.filter { !home.chat.hides(it.nick, it.text) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp, 6.dp)) {
        inbox.mentionsError?.let { error -> item { Note(error, inbox::loadMentions) } }
        if (mentions == null) item { Note("Loading…") }
        if (mentions?.isEmpty() == true && inbox.mentionsError == null) item { Note("No one has mentioned you lately.") }
        if (!mentions.isNullOrEmpty()) item { Text("Tap one to reply", color = Look.quiet, fontSize = 12.sp) }
        items(mentions.orEmpty()) { said ->
            Box(Modifier.clickable { home.mention(said.nick) }) { SaidRow(home, said, showNick = true) }
        }
    }
}

// ---- One conversation ---------------------------------------------------------------------

/** One conversation, with the newest at the bottom. What you wrote stays in the box if it couldn't be sent. */
@Composable
private fun TalkScreen(home: HomeActivity, talk: Talk) {
    val inbox = home.inbox
    var picking by remember { mutableStateOf(false) }
    val cursor = remember(talk) { Cursor() }
    val list = rememberLazyListState()
    LaunchedEffect(talk) { inbox.seen() }
    LaunchedEffect(talk.messages.lastOrNull()?.key) { list.scrollToItem(0) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().background(Look.bar), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = inbox::closeThread) { Icon(painterResource(R.drawable.ic_back), "Back", tint = Look.quiet) }
            Text(
                talk.nick, Modifier.weight(1f).clickable { home.chat.openCard(talk.nick) }.padding(vertical = 12.dp),
                fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
            )
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, PaddingValues(12.dp, 8.dp), reverseLayout = true, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Bottom)) {
            talk.error?.let { error ->
                item { Text(error, Modifier.fillMaxWidth().padding(4.dp), color = Look.red, fontSize = 13.sp) }
            }
            items(talk.messages.size, key = { talk.messages[talk.messages.size - 1 - it].key }) { i ->
                talk.messages.getOrNull(talk.messages.size - 1 - i)?.let { Bubble(home, it) }
            }
            item {
                when {
                    talk.loading -> Note("Loading…")
                    talk.more -> TextButton({ inbox.loadThread(talk, older = true) }, Modifier.fillMaxWidth()) { Text("Load older") }
                    talk.messages.isEmpty() && talk.error == null -> Note("Say hello to ${talk.nick}.")
                }
            }
        }
        Composer(home, talk.draft, { talk.draft = it }, cursor, "Whisper to ${talk.nick}", { picking = true }) {
            val text = talk.draft.trim()
            if (text.isNotEmpty()) {
                talk.error = home.chat.whisper(talk.nick, text)
                if (talk.error == null) talk.draft = ""
            }
        }
    }
    if (picking) EmotePicker(home, { talk.draft = cursor.insert(talk.draft, it) }) { picking = false }
}

/** One whisper. */
@Composable
private fun Bubble(home: HomeActivity, whisper: Whisper) = Column(
    Modifier.fillMaxWidth(), horizontalAlignment = if (whisper.fromMe) Alignment.End else Alignment.Start,
) {
    val (text, pictures) = rich(home, whisper.tokens, null)
    Replayable { replay ->
        Text(
            text,
            Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(16.dp)).background(if (whisper.fromMe) Look.accentDeep else Look.raised)
                .clickable(enabled = pictures.isNotEmpty(), onClick = replay).padding(horizontal = 14.dp, vertical = 9.dp),
            fontSize = 15.sp, lineHeight = lineHeight(pictures), inlineContent = pictures,
        )
    }
    Text(
        if (whisper.failed) "Not sent" else ago(whisper.time), Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        color = if (whisper.failed) Look.red else Look.quiet, fontSize = 11.sp,
    )
}
