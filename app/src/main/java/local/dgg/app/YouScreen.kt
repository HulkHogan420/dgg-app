package local.dgg.app

import android.content.Intent
import android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
import android.provider.Settings.EXTRA_APP_PACKAGE
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

// The You tab and its pages: profile, chat settings, highlights, ignored people, notes and alerts.

/** The pages of the You tab. */
enum class Page(val title: String) {
    MAIN("You"), PROFILE("Profile"), CHAT("Chat settings"), WORDS("Highlights"), IGNORED("Ignored people"), NOTES("Notes on people"), ALERTS("Alerts");

    /** Where Back goes. */
    val parent get() = if (this == WORDS || this == IGNORED || this == NOTES) CHAT else MAIN
}

@Composable
fun YouScreen(home: HomeActivity) {
    AnimatedContent(
        home.page, Modifier.fillMaxSize(), label = "page",
        transitionSpec = { slide(generateSequence(initialState) { it.parent.takeIf { up -> up != it } }.none { it == targetState }) },
    ) { page -> OnePage(home, page) }
}

@Composable
private fun OnePage(home: HomeActivity, page: Page) {
    Column(Modifier.fillMaxSize()) {
        if (page != Page.MAIN) {
            Row(Modifier.fillMaxWidth().background(Look.bar), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ home.page = page.parent }) { Icon(painterResource(R.drawable.ic_back), "Back", tint = Look.quiet) }
                Text(page.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        // Not too wide to read on a tablet.
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (page) {
                    Page.MAIN -> Main(home)
                    Page.PROFILE -> Profile(home)
                    Page.CHAT -> ChatSettings(home)
                    Page.WORDS -> Highlights(home)
                    Page.IGNORED -> Ignored(home)
                    Page.NOTES -> Notes(home)
                    Page.ALERTS -> AlertSettings(home)
                }
            }
        }
    }
}

/** The first page: who you are, and the ways to everything else. */
@Composable
private fun Main(home: HomeActivity) {
    val me = home.chat.me
    var showLog by remember { mutableStateOf(false) }
    var float by remember { mutableStateOf(home.floatOnLeave) }
    var listen by remember { mutableStateOf(home.listenOnLeave) }
    var sleeping by remember { mutableStateOf(false) }
    if (sleeping) SleepDialog(home) { sleeping = false }

    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(enabled = me != null) { home.page = Page.PROFILE }.padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Initial(me?.nick, Look.accent)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(me?.nick ?: if (home.chat.known) "Not logged in" else "Connecting…", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            if (me != null) Text(if (me.tier > 0) "Tier ${me.tier} subscriber" else "Logged in", color = Look.quiet, fontSize = 14.sp)
        }
        if (me == null && home.chat.known) TextButton(home::openLogin) { Text("Log in") }
    }
    Group {
        if (me != null) Item("Profile", "Your details, subscription and logging out") { home.page = Page.PROFILE }
        Item("Subscribe") { home.openSheet(Links.ROOT + "subscribe") }
        Item("Donate") { home.openSheet(Links.ROOT + "donate") }
    }
    Group {
        Item("Chat settings", "Text size, what's shown, highlights and ignored people") { home.page = Page.CHAT }
        val alerts = home.app.alerts
        val on = listOfNotNull("live".takeIf { alerts.liveOn }, "whispers".takeIf { alerts.whispersOn }, "mentions".takeIf { alerts.mentionsOn })
        Item("Alerts", if (on.isEmpty()) "Off" else "On for ${on.joinToString()}") { home.page = Page.ALERTS }
        Toggle("Show the video", "Turn off to give chat the whole screen", !home.settings.videoHidden) { if (it) home.showVideo() else home.hideVideo() }
        Text("Open Destiny's stream on", Modifier.padding(16.dp, 10.dp, 16.dp, 0.dp), fontSize = 16.sp)
        Text(
            "If he isn't live there, the other one opens. You can still switch while watching",
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), color = Look.quiet, fontSize = 13.sp,
        )
        Choices(listOf(Settings.LAST_USED to "Last used", Settings.YOUTUBE to "YouTube", Settings.KICK to "Kick"), home.settings.platform) {
            home.settings.platform = it
            home.site.preferPlatform()
            home.site.switchToPreferred()
        }
        Toggle("Float the video when I leave", null, float) {
            float = it
            home.floatOnLeave = it
        }
        Toggle("Keep the sound on", "With the screen off, or when the video isn't floating", listen) {
            listen = it
            home.listenOnLeave = it
        }
        val left = secondsUntil(home.sleepAt)
        Item("Sleep timer", if (home.sleepAt > 0) "Stops the video in ${(left + 59) / 60} min" else "Off") { sleeping = true }
        Item("Play on PS5", if (home.tv.connected) "Connected" else "Send streams to DGG on your PS5") { home.tv.open() }
    }
    Group {
        home.updates.newer?.let { Item("DGG $it is out", "Opens the download page", Look.gold) { home.openLink(Links.DOWNLOAD) } }
        Item("Reload video and chat") { home.site.reload() }
        Item("App log") { showLog = true }
    }
    if (showLog) {
        AlertDialog(
            onDismissRequest = { showLog = false },
            confirmButton = { TextButton({ showLog = false }) { Text("Close") } },
            title = { Text("App log") },
            text = {
                Text(
                    remember { EventLog.text() }, Modifier.verticalScroll(rememberScrollState()),
                    fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                )
            },
        )
    }
}

// ---- Profile ------------------------------------------------------------------------------

/** Your own card as others see it, your subscription, and logging out. Details are changed on the site itself. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Profile(home: HomeActivity) {
    val chat = home.chat
    val me = chat.me
    if (me == null) {
        Text(if (chat.known) "You're not logged in." else "Connecting…", color = Look.quiet)
        if (chat.known) TextButton(home::openLogin) { Text("Log in") }
        return
    }
    var leaving by remember { mutableStateOf(false) }
    val card = remember(me.nick) { Card(me.nick) }
    LaunchedEffect(card) { chat.load(card) }
    fun text(name: String) = (card.details?.opt(name) as? String)?.ifBlank { null }
    val flairs = home.assets.flairs.filter { it.name in me.features }
    val color = flairs.firstNotNullOfOrNull { it.color }?.let(::Color) ?: Look.text

    Row(verticalAlignment = Alignment.CenterVertically) {
        Initial(me.nick, color)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(me.nick, color = color, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            val joined = timeOf(text("createdDate"))
            if (joined > 0) Text("Joined ${date(home, joined)}", color = Look.quiet, fontSize = 14.sp)
            card.problem?.let { Text(it, color = Look.quiet, fontSize = 14.sp) }
        }
    }
    val badges = flairs.filter { !it.hidden }
    if (badges.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
    Group {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("What others see", color = Look.quiet, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            text("bio")?.let { bio ->
                Row {
                    Text("Bio", Modifier.width(80.dp), color = Look.quiet, fontSize = 15.sp)
                    RichText(home, bio)
                }
            } ?: Fact("Bio", null)
            Fact("Gender", text("gender")?.replaceFirstChar(Char::uppercase))
            Fact("Age", text("age")?.let { if (it == "under-18") "Under 18" else it })
        }
        Item("Edit my details", "Opens your account page") { home.openSheet(Links.ROOT + "profile") }
    }
    Group {
        Item("Subscription", if (me.tier == 0) "None" else "Tier ${me.tier}") { home.openSheet(Links.ROOT + "profile/subscriptions") }
        Item("Gifts") { home.openSheet(Links.ROOT + "profile/gifts") }
        Item("Donations") { home.openSheet(Links.ROOT + "profile/donations") }
    }
    Group { Item("Log out", color = Look.red) { leaving = true } }
    if (leaving) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text("Log out?") },
            text = { Text("You'll be logged out in the app on this phone.") },
            confirmButton = {
                TextButton({
                    leaving = false
                    home.page = Page.MAIN
                    home.logOut()
                }) { Text("Log out") }
            },
            dismissButton = { TextButton({ leaving = false }) { Text("Cancel") } },
        )
    }
}

private fun date(home: HomeActivity, time: Long) =
    DateUtils.formatDateTime(home, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR)

@Composable
private fun Fact(name: String, value: String?) = Row {
    Text(name, Modifier.width(80.dp), color = Look.quiet, fontSize = 15.sp)
    Text(value ?: "Not set", color = if (value == null) Look.quiet else Look.text, fontSize = 15.sp)
}

@Composable
private fun Initial(nick: String?, color: Color) =
    Box(Modifier.size(52.dp).background(color.copy(alpha = 0.2f), CircleShape), contentAlignment = Alignment.Center) {
        Text(nick?.take(1)?.uppercase() ?: "?", color = color, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
    }

// ---- Chat settings ------------------------------------------------------------------------

/** Everything about how chat looks. Most is saved to your account; the text at the top says what isn't. */
@Composable
private fun ChatSettings(home: HomeActivity) {
    val s = home.settings
    Text(
        "These are your settings from the website, and changes are saved there too. Chat size, whispers in chat, moving emotes, banned messages, " +
            "the title and the settings for a phone on its side are only for this phone.",
        color = Look.quiet, fontSize = 13.sp,
    )
    Group {
        var size by remember(s.size) { mutableStateOf(s.size) }
        Column(Modifier.padding(16.dp, 12.dp)) {
            Text("Chat size: ${(size * 100).roundToInt()}%", fontSize = 16.sp)
            // 80% to 150%, in steps of 10.
            Slider(size, { size = (it * 10).roundToInt() / 10f }, valueRange = 0.8f..1.5f, steps = 6, onValueChangeFinished = { s.size = size })
            Scaled(size) { Text("This is how big chat will be", fontSize = 15.sp, lineHeight = 21.sp) }
        }
        Toggle("Show the time", null, s.showTime) { s.showTime = it }
        Toggle("Show badges", null, !s.hideBadges) { s.hideBadges = !it }
        Toggle("Animate emotes", "Tap a message to play them again", !s.stillEmotes) { s.stillEmotes = !it }
        if (!s.stillEmotes) Toggle("Keep emotes moving", "Uses more battery", s.alwaysMoving) { s.alwaysMoving = it }
        Toggle("Show whole links", "Long ones are shortened otherwise", s.fullLinks) { s.fullLinks = it }
        Toggle("Preview pictures from any website", "Otherwise only from well-known ones. A website can see that you opened its picture", s.previewAll) { s.previewAll = it }
        Toggle("Show whispers in chat", null, s.whispersInChat) { s.whispersInChat = it }
        Toggle("Start polls folded", null, s.foldPolls) { s.foldPolls = it }
        Toggle("Keep the title showing", "Otherwise it goes away after a few seconds. Tap the thin line above chat to bring it back", s.titleStays) { s.titleStays = it }
        Toggle("Suggest names and emotes", "While you type", s.suggest) { s.suggest = it }
    }
    Group {
        Text("With the phone on its side", Modifier.padding(16.dp, 14.dp, 16.dp, 4.dp), color = Look.quiet, fontSize = 13.sp)
        Toggle("Chat on the left", null, s.chatLeft) { s.chatLeft = it }
        Text("Chat width", Modifier.padding(16.dp, 10.dp, 16.dp, 4.dp), fontSize = 16.sp)
        Choices(listOf(0 to "Narrow", 1 to "Normal", 2 to "Wide"), s.width) { s.width = it }
        Toggle("Pop-ups while chat is hidden", "For your name, new whispers and new polls", s.popups) { s.popups = it }
    }
    Group {
        Text("Messages from people who get banned", Modifier.padding(16.dp, 14.dp, 16.dp, 4.dp), fontSize = 16.sp)
        Choices(listOf(Settings.FOLD to "Fold", Settings.REMOVE to "Remove", Settings.KEEP to "Keep"), s.removed) { s.removed = it }
        Toggle("Hide messages marked NSFW", null, s.hideNsfw) { s.hideNsfw = it }
        Toggle("Hide messages marked NSFL", null, s.hideNsfl) { s.hideNsfl = it }
        Toggle("Star out bad words", null, s.censor) { s.censor = it }
        Toggle("Hide mentions of ignored people", null, s.hideMentionsOfIgnored) { s.hideMentionsOfIgnored = it }
        Item("Ignored people", home.chat.ignored.size.let { if (it == 0) "None" else "$it" }) { home.page = Page.IGNORED }
        Item("Notes on people", s.tags.size.let { if (it == 0) "None" else "$it" }) { home.page = Page.NOTES }
    }
    Group {
        Toggle("Highlight messages with my name", null, s.highlightMe) { s.highlightMe = it }
        Toggle("Keep mentions bright", "When you highlight one person, messages about them stay bright too", s.focusMentions) { s.focusMentions = it }
        Item("Highlighted words and people", (s.words.size + s.people.size).let { if (it == 0) "None" else "$it" }) { home.page = Page.WORDS }
    }
    if (s.waiting.isNotEmpty() && home.chat.me != null) Text("Saving to your account…", color = Look.quiet, fontSize = 14.sp)
}

@Composable
private fun Choices(all: List<Pair<Int, String>>, chosen: Int, choose: (Int) -> Unit) =
    Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        all.forEach { (value, name) ->
            val on = chosen == value
            Text(
                name,
                Modifier.clip(RoundedCornerShape(18.dp)).background(if (on) Look.accentDeep else Look.raised).clickable { choose(value) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                color = if (on) Look.accent else Look.quiet, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            )
        }
    }

@Composable
private fun Highlights(home: HomeActivity) {
    val s = home.settings
    Text("Messages with these words stand out, and count as mentions for alerts.", color = Look.quiet, fontSize = 14.sp)
    NameList("Add a word", s.words, { s.setInList(Settings.WORDS, it, true) }) { s.setInList(Settings.WORDS, it, false) }
    Text("Everything these people say stands out too.", Modifier.padding(top = 10.dp), color = Look.quiet, fontSize = 14.sp)
    NameList("Add a person", s.people, { s.setInList(Settings.PEOPLE, it.lowercase(), true) }) { s.setInList(Settings.PEOPLE, it, false) }
}

@Composable
private fun Ignored(home: HomeActivity) {
    val chat = home.chat
    Text("You won't see messages or whispers from these people, here or on the website.", color = Look.quiet, fontSize = 14.sp)
    NameList("Add a person", chat.ignored, { chat.ignore(it, true) }) { chat.ignore(it, false) }
}

@Composable
private fun Notes(home: HomeActivity) {
    Text(
        "Only you see these. They are the same as your tags on the website. To add one, tap someone's name in chat.",
        color = Look.quiet, fontSize = 14.sp,
    )
    val tags = home.settings.tags
    if (tags.isNotEmpty()) Group {
        tags.forEach { (nick, tag) ->
            Row(
                Modifier.fillMaxWidth().clickable { home.chat.openCard(nick) }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(12.dp).background(tag.paint, CircleShape))
                Column(Modifier.padding(start = 14.dp)) {
                    Text(nick, fontSize = 16.sp)
                    if (tag.note.isNotEmpty()) Text(tag.note, color = Look.quiet, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun NameList(hint: String, names: List<String>, add: (String) -> Unit, remove: (String) -> Unit) = Group {
    var typed by remember { mutableStateOf("") }
    fun done() {
        val name = typed.trim()
        if (name.isNotEmpty() && names.none { it.equals(name, true) }) add(name)
        typed = ""
    }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            typed, { typed = it }, Modifier.weight(1f).padding(vertical = 16.dp), singleLine = true,
            textStyle = TextStyle(color = Look.text, fontSize = 16.sp), cursorBrush = SolidColor(Look.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { done() }),
            decorationBox = { inner ->
                Box {
                    if (typed.isEmpty()) Text(hint, color = Look.quiet, fontSize = 16.sp)
                    inner()
                }
            },
        )
        TextButton(::done, enabled = typed.isNotBlank()) { Text("Add") }
    }
    names.forEach { name ->
        Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), fontSize = 16.sp)
            IconButton({ remove(name) }) { Icon(painterResource(R.drawable.ic_close), "Remove $name", Modifier.size(18.dp), tint = Look.quiet) }
        }
    }
}

// ---- Alerts -------------------------------------------------------------------------------

/** Which alerts you want, and a warning if Android holds them back. */
@Composable
private fun AlertSettings(home: HomeActivity) {
    val alerts = home.app.alerts
    var live by remember { mutableStateOf(alerts.liveOn) }
    var whispers by remember { mutableStateOf(alerts.whispersOn) }
    var mentions by remember { mutableStateOf(alerts.mentionsOn) }
    fun androidSettings() = home.startActivity(Intent(ACTION_APP_NOTIFICATION_SETTINGS).putExtra(EXTRA_APP_PACKAGE, home.packageName))

    if (!home.alertsAllowed && (live || whispers || mentions)) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Look.red.copy(alpha = 0.15f)).clickable { androidSettings() }.padding(16.dp),
        ) {
            Text("Android is blocking alerts from this app", color = Look.red, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text("Tap here, then allow notifications.", fontSize = 14.sp)
        }
    }
    Group {
        Toggle("Destiny goes live", "Works even when the app is closed, but can be up to 30 minutes late then", live) {
            live = it
            alerts.liveOn = it
            home.alertsChanged()
        }
        Toggle("Whispers", "You can reply from the alert", whispers) {
            whispers = it
            alerts.whispersOn = it
            home.alertsChanged()
        }
        Toggle("Mentions", "Your name, and your highlighted words and people", mentions) {
            mentions = it
            alerts.mentionsOn = it
            home.alertsChanged()
        }
    }
    Text(
        "Whispers and mentions only arrive while the app is running in the background. It stays connected, which uses " +
            "more battery. Swiping the app away stops them.",
        color = Look.quiet, fontSize = 13.sp,
    )
    Group {
        Item("Send a test alert") {
            alerts.askAndroid(home)
            if (alerts.allowed) alerts.showTest()
        }
        Item("Sounds and vibration", "Opens Android's settings for this app") { androidSettings() }
    }
}

// ---- Pieces -------------------------------------------------------------------------------

@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Look.card), content = content)

@Composable
private fun Item(title: String, detail: String? = null, color: Color = Look.text, onClick: () -> Unit) =
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text(title, color = color, fontSize = 16.sp)
        if (detail != null) Text(detail, color = Look.quiet, fontSize = 13.sp)
    }

@Composable
private fun Toggle(title: String, detail: String?, on: Boolean, change: (Boolean) -> Unit) =
    Row(
        Modifier.fillMaxWidth().clickable { change(!on) }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 16.sp)
            if (detail != null) Text(detail, color = Look.quiet, fontSize = 13.sp)
        }
        Switch(on, change)
    }
