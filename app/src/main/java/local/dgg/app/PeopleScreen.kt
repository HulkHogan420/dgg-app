package local.dgg.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// The panel that shows who is in chat, by group.

/** The site's groups, in its order. Someone belongs to the first one that fits. */
private val groups = listOf(
    "Admins" to listOf("admin"), "Moderators" to listOf("moderator"), "Broadcasters" to listOf("flair12"), "VIPs" to listOf("vip"),
    "Trusted" to listOf("flair4"), "Contributors" to listOf("flair5", "flair16"), "Tier 5 subscribers" to listOf("flair42"),
    "Tier 4 subscribers" to listOf("flair8"), "Tier 3 subscribers" to listOf("flair3"), "Tier 2 subscribers" to listOf("flair1"),
    "Tier 1 subscribers" to listOf("flair13"),
)
private val bots = listOf("bot", "flair11")
private const val OTHERS = "Everyone else"
private const val BOTS = "Bots"

private fun Present.group() = if (features.any(bots::contains)) BOTS else
    groups.firstOrNull { (_, flairs) -> features.any(flairs::contains) }?.first ?: OTHERS

/** Everyone in chat right now. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeopleSheet(home: HomeActivity, all: List<Present>) {
    val chat = home.chat
    var search by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        // People come and go, so look again now and then.
        while (true) {
            delay(10_000)
            chat.showPeople()
        }
    }
    val wanted = search.trim()
    val shown = remember(all, wanted) {
        val found = all.filter { it.nick.contains(wanted, true) }.sortedBy { it.nick.lowercase() }.groupBy(Present::group)
        (groups.map { it.first } + OTHERS + BOTS).mapNotNull { name -> found[name]?.let { name to it } }
    }
    ModalBottomSheet({ chat.present = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Look.card) {
        Text(
            if (all.isEmpty()) "Loading…" else "%,d in chat".format(all.size), Modifier.padding(horizontal = 20.dp),
            fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
        )
        BasicTextField(
            value = search, onValueChange = { search = it }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(16.dp, 12.dp).clip(RoundedCornerShape(22.dp)).background(Look.raised).padding(16.dp, 12.dp),
            textStyle = TextStyle(color = Look.text, fontSize = 16.sp), cursorBrush = SolidColor(Look.accent),
            decorationBox = { inner ->
                Box {
                    if (search.isEmpty()) Text("Find someone", color = Look.quiet, fontSize = 16.sp)
                    inner()
                }
            },
        )
        LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(0.85f).imePadding(), contentPadding = PaddingValues(bottom = 20.dp)) {
            shown.forEach { (name, people) ->
                item(key = "group $name") {
                    Text(
                        "$name · ${people.size}", Modifier.padding(20.dp, 14.dp, 20.dp, 4.dp),
                        color = Look.quiet, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    )
                }
                items(people, key = { it.nick.lowercase() }) { PersonRow(home, it) }
            }
            if (shown.isEmpty() && all.isNotEmpty()) item { Text("No one by that name.", Modifier.padding(20.dp, 12.dp), color = Look.quiet, fontSize = 14.sp) }
        }
    }
}

@Composable
private fun PersonRow(home: HomeActivity, person: Present) {
    val flairs = remember(home.assets.flairs, person.features) { home.assets.flairs.filter { it.name in person.features } }
    val look = flairs.nameLook()
    Row(
        Modifier.fillMaxWidth().clickable { home.chat.openCard(person.nick) }.padding(horizontal = 20.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!home.settings.hideBadges) flairs.filter { !it.hidden }.forEach { flair ->
            WebImage(remember(flair.url) { Images.get(home, flair.url, keep = true) }, Modifier.size(flair.width.dp, flair.height.dp))
        }
        Text(if (look?.rainbow == true) rainbow(person.nick) else AnnotatedString(person.nick), color = look.color, fontSize = 16.sp, maxLines = 1)
        person.watching?.let {
            Text(
                "watching ${it.substringAfter('/').substringBefore('/')}", Modifier.weight(1f).padding(start = 6.dp),
                color = Look.quiet, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
