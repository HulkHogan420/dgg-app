package local.dgg.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.mozilla.geckoview.GeckoView

// The frame around everything: colours, the tabs, and where the video and chat go on a phone, on its side and on a tablet.

object Look {
    val background = Color(0xFF0B0D12)
    val bar = Color(0xFF11141C)
    val card = Color(0xFF171B25)
    val raised = Color(0xFF222836)
    val text = Color(0xFFE9EDF5)
    val quiet = Color(0xFF98A2B6)
    val accent = Color(0xFF5CB0FF)
    val accentDeep = Color(0xFF123A66)
    val live = Color(0xFFE5383B)
    val green = Color(0xFF8BC34A)
    val red = Color(0xFFFF8A80)
    val amber = Color(0xFFF0B35C)
    val gold = Color(0xFFFFD54F)
    val mint = Color(0xFF6FE0B0)
    val violet = Color(0xFFB9A7FF)
}

@Composable
fun AppTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Look.accent, onPrimary = Color(0xFF00213F), primaryContainer = Look.accentDeep,
        background = Look.background, onBackground = Look.text, surface = Look.background, onSurface = Look.text,
        surfaceVariant = Look.raised, onSurfaceVariant = Look.quiet, surfaceContainer = Look.bar,
        surfaceContainerLow = Look.card, surfaceContainerHigh = Look.card, surfaceContainerHighest = Look.raised,
    ),
) {
    CompositionLocalProvider(LocalContentColor provides Look.text, LocalTextStyle provides TextStyle.Default, content = content)
}

private class Tab(val name: String, val icon: Int)

private val tabs = listOf(
    Tab("Watch", R.drawable.ic_play), Tab("Streams", R.drawable.ic_tv),
    Tab("Whispers", R.drawable.ic_chat), Tab("You", R.drawable.ic_person),
)

/** The back button closes whatever is on top, then goes to Watch, then leaves the app open in the background. */
private fun goBack(home: HomeActivity) {
    val tab = home.tab
    when {
        home.fullscreen -> home.site.exitFullscreen()
        home.panelHidden && home.resources.configuration.run { screenWidthDp > screenHeightDp } -> home.panelHidden = false
        tab == HomeActivity.WATCH && home.chat.search != null -> home.chat.search = null
        tab == HomeActivity.WHISPERS && home.inbox.open != null -> home.inbox.closeThread()
        tab == HomeActivity.YOU && home.page != Page.MAIN -> home.page = home.page.parent
        tab != HomeActivity.WATCH -> home.tab = HomeActivity.WATCH
        else -> home.moveTaskToBack(true)
    }
}

/** The video always stays in the same spot of the tree, because moving it would interrupt the stream. */
@Composable
fun HomeScreen(home: HomeActivity) {
    val tab = home.tab
    val videoOnly = home.fullscreen || home.floating
    BackHandler { goBack(home) }

    val density = LocalDensity.current
    val top = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val typing = WindowInsets.ime.getBottom(density) > 0

    BoxWithConstraints(Modifier.fillMaxSize().background(if (videoOnly) Color.Black else Look.background)) {
        // Worked out here, not by the box, so it is right again after the screen's scale changes.
        val maxWidth = with(density) { constraints.maxWidth.toDp() }
        val maxHeight = with(density) { constraints.maxHeight.toDp() }
        val onItsSide = maxWidth > maxHeight
        val hidden = home.settings.videoHidden && !videoOnly
        val wide = onItsSide && !hidden
        val alone = videoOnly || wide && home.panelHidden
        val panelWidth = if (!wide) maxWidth else when (home.settings.width) {
            0 -> (maxWidth * 0.3f).coerceIn(240.dp, 340.dp)
            2 -> (maxWidth * 0.44f).coerceIn(320.dp, 560.dp)
            else -> (maxWidth * 0.36f).coerceIn(280.dp, 420.dp)
        }.coerceAtMost(maxWidth / 2)
        val left = wide && home.settings.chatLeft
        val videoWidth = if (wide && !alone) maxWidth - panelWidth else maxWidth
        val shape = videoWidth * 9 / 16
        // On a tablet on its side there is room for the stream list under the video.
        val roomy = wide && !alone && maxHeight >= 480.dp && maxHeight - top - shape >= 200.dp
        // A phone on its side is short, so everything around chat is kept small.
        val short = onItsSide && maxHeight < 480.dp
        SideEffect { home.sideways = short && !home.floating }
        val videoHeight = if (alone || wide && !roomy) maxHeight else shape
        // A hidden video waits above the screen, at its usual size, so it is there at once when it's wanted again.
        val videoTop = if (hidden) -shape else if (alone || wide && !roomy) 0.dp else top
        val chatTop = if (hidden) top else videoTop + videoHeight

        val videoStart = if (left && !alone) panelWidth else 0.dp

        if (wide && !roomy) Box(Modifier.offset(x = videoStart).size(videoWidth, maxHeight).background(Color.Black))
        AndroidView(
            factory = { context ->
                GeckoView(context).apply {
                    coverUntilFirstPaint(android.graphics.Color.BLACK)
                    setSession(home.site.session)
                    home.site.view = this
                }
            },
            modifier = Modifier.offset(videoStart, videoTop).size(videoWidth, videoHeight),
            onRelease = {
                if (home.site.view === it) home.site.view = null
                it.releaseSession()
            },
        )
        if (alone && !home.floating) home.popup?.let { PopUpCard(home, it, Modifier.align(if (left) Alignment.TopStart else Alignment.TopEnd)) }
        if (videoOnly) return@BoxWithConstraints
        // Not while it plays: the player has its own buttons there.
        if (!hidden && !home.site.playing) HideVideo(Modifier.offset(videoStart, videoTop).width(videoWidth), home::hideVideo)

        val watch = { hash: String ->
            home.watch(hash)
            home.tab = HomeActivity.WATCH
        }
        if (roomy) {
            Box(
                Modifier.padding(start = videoStart, top = videoTop + videoHeight).width(videoWidth).fillMaxHeight()
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom)),
            ) { StreamsScreen(home, watch) }
        }

        AnimatedVisibility(
            !wide || !home.panelHidden, Modifier.align(if (left) Alignment.TopStart else Alignment.TopEnd),
            enter = slideInHorizontally { if (left) -it else it }, exit = slideOutHorizontally { if (left) -it else it },
        ) {
            val edge = if (!wide) WindowInsetsSides.Horizontal else if (left) WindowInsetsSides.Start else WindowInsetsSides.End
            val sides = WindowInsets.navigationBars.union(WindowInsets.ime).union(WindowInsets.displayCutout)
            Column(
                (if (wide) Modifier.width(panelWidth).background(Look.background).padding(top = top) else Modifier.padding(top = chatTop))
                    .fillMaxHeight()
                    .windowInsetsPadding(sides.only(if (typing) WindowInsetsSides.Bottom + edge else edge)),
            ) {
                // The stream list is already on screen, so that tab isn't needed.
                val open = if (roomy && tab == HomeActivity.STREAMS) HomeActivity.WATCH else tab
                val places = rememberSaveableStateHolder()
                AnimatedContent(
                    open, Modifier.weight(1f).clipToBounds(), transitionSpec = { slide(targetState > initialState) }, label = "tab",
                ) { shown ->
                    // Remembers how far down each tab was.
                    places.SaveableStateProvider(shown) {
                        when (shown) {
                            HomeActivity.WATCH -> {
                                // It also has the buttons for search and people, and hides itself after a moment.
                                ChatScreen(home, showTitle = !typing, typing, short)
                            }
                            HomeActivity.STREAMS -> StreamsScreen(home, watch)
                            HomeActivity.WHISPERS -> WhispersScreen(home)
                            else -> YouScreen(home)
                        }
                    }
                }
                // Out of the way while the keyboard is up, so chat keeps its space.
                if (!typing) {
                    val choose = { i: Int ->
                        // Tapping the open tab again goes back to its start.
                        if (open == i) {
                            home.page = Page.MAIN
                            home.inbox.closeThread()
                            home.chat.search = null
                        }
                        home.tab = i
                    }
                    val shown = tabs.indices.filter { !roomy || it != HomeActivity.STREAMS }
                    if (wide || short) SmallTabs(home, shown, open, canHide = wide, choose) else Tabs(home, shown, open, choose)
                }
            }
        }
        if (wide && home.panelHidden) ShowChat(left, Modifier.align(if (left) Alignment.CenterStart else Alignment.CenterEnd)) { home.panelHidden = false }
        home.chat.present?.let { PeopleSheet(home, it) }
        home.chat.card?.let { UserCard(home, it) }
        home.preview?.let { PreviewSheet(home, it) }
        if (home.tv.asking) TvDialog(home)
    }
}

/** At the edge of the screen while chat is hidden. */
@Composable
private fun ShowChat(left: Boolean, place: Modifier, show: () -> Unit) {
    val shape = if (left) RoundedCornerShape(topEnd = 14.dp, bottomEnd = 14.dp) else RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp)
    Box(
        place.windowInsetsPadding(WindowInsets.navigationBars.only(if (left) WindowInsetsSides.Start else WindowInsetsSides.End))
            .clip(shape).background(Color(0x99000000)).clickable(onClick = show).padding(horizontal = 8.dp, vertical = 20.dp),
    ) { Icon(painterResource(R.drawable.ic_chat), "Show chat", Modifier.size(22.dp), tint = Color.White) }
}

/** In the corner of a video that isn't playing. */
@Composable
private fun HideVideo(place: Modifier, hide: () -> Unit) = Box(place, contentAlignment = Alignment.TopEnd) {
    IconButton(onClick = hide) {
        Box(Modifier.size(32.dp).background(Color(0x99000000), CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_close), "Hide the video", Modifier.size(20.dp), tint = Color.White)
        }
    }
}

/** Over the video for a moment. Tap to go there. */
@Composable
private fun PopUpCard(home: HomeActivity, popup: PopUp, place: Modifier) = Row(
    place.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout).union(WindowInsets.statusBars))
        .padding(12.dp).widthIn(max = 340.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xF0171B25)).clickable(onClick = home::openPopUp)
        .padding(start = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f, fill = false).padding(vertical = 10.dp)) {
        Text(popup.title, color = Look.gold, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (popup.text.isNotEmpty()) Text(popup.text, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
    IconButton(onClick = home::closePopUp) { Icon(painterResource(R.drawable.ic_close), "Close", Modifier.size(18.dp), tint = Look.quiet) }
}

@Composable
private fun TabIcon(home: HomeActivity, i: Int) {
    val unread = if (i == HomeActivity.WHISPERS) home.inbox.unread else 0
    BadgedBox(badge = { if (unread > 0) Badge(containerColor = Look.live, contentColor = Color.White) { Text(if (unread > 99) "99+" else "$unread") } }) {
        Icon(painterResource(tabs[i].icon), tabs[i].name, Modifier.size(24.dp))
    }
}

@Composable
private fun Tabs(home: HomeActivity, shown: List<Int>, open: Int, choose: (Int) -> Unit) =
    NavigationBar(containerColor = Look.bar, windowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)) {
        shown.forEach { i ->
            NavigationBarItem(
                selected = open == i, onClick = { choose(i) }, icon = { TabIcon(home, i) }, label = { Text(tabs[i].name) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Look.accent, selectedTextColor = Look.accent,
                    indicatorColor = Look.accentDeep, unselectedIconColor = Look.quiet, unselectedTextColor = Look.quiet,
                ),
            )
        }
    }

/**
 * When the screen is on its side: low, with icons only. Beside the video there is also a button that hides the whole panel.
 * It reaches down to the edge behind Android's swipe line, but stays clear of Android's own buttons if the phone has those.
 */
@Composable
private fun SmallTabs(home: HomeActivity, shown: List<Int>, open: Int, canHide: Boolean, choose: (Int) -> Unit) = Row(
    Modifier.fillMaxWidth().background(Look.bar).windowInsetsPadding(WindowInsets.tappableElement.only(WindowInsetsSides.Bottom)),
) {
    shown.forEach { i ->
        Box(Modifier.weight(1f).height(42.dp).clickable { choose(i) }, contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalContentColor provides if (open == i) Look.accent else Look.quiet) { TabIcon(home, i) }
        }
    }
    if (canHide) Box(Modifier.weight(1f).height(42.dp).clickable { home.panelHidden = true }, contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_hide), "Hide this side", Modifier.size(24.dp).scale(if (home.settings.chatLeft) -1f else 1f, 1f), tint = Look.quiet)
    }
}

fun platformName(id: String) = when (id.substringBefore('-')) {
    "youtube" -> "YouTube"
    "linkers" -> "linkers.ooo"
    "angelthump" -> "AngelThump"
    else -> id.substringBefore('-').replaceFirstChar(Char::uppercase)
}

@Composable
fun LiveBadge() = Text(
    "LIVE",
    Modifier.background(Look.live, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
    color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
)
