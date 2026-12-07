package com.hopla.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val ALL = "Toutes les chaînes"
private const val FAVS = "Mes favoris"
private const val HALF_HOUR = 30 * 60_000L
/** Width of one minute on the time line: 2 h 50 fit beside the channel column. */
private val PER_MINUTE = 4.dp
private val CHANNEL_COL = 150.dp

/** Start of the half hour [t] falls in. */
fun halfHour(t: Long): Long = t - Math.floorMod(t, HALF_HOUR)

/** The programme of [list] airing at [t], else the next one, else the last one (null for an empty row). */
fun pickAt(list: List<Programme>, t: Long): Programme? =
    list.firstOrNull { it.start <= t && t < it.stop } ?: list.firstOrNull { it.start >= t } ?: list.lastOrNull()

/**
 * Guide ("Ligne du temps"): channels down, time across, a fixed saffron line for "now". The grid is one focus
 * target that moves its own selection (a focusable per programme would be thousands of nodes on a small Fire TV):
 * Up/Down change channel at the same time of day, Left/Right go from programme to programme.
 * OK on what is airing watches it; OK on what is to come sets a reminder.
 */
@Composable
fun GuideScreen(
    player: ExoPlayer, channels: List<Channel>, numbers: Map<Channel, Int>, history: History, epg: Epg, now: Long,
    previewSound: PreviewSound, onWatch: (Channel) -> Unit,
) {
    val favs = remember { history.favorites().filter { it.startsWith("c:") }.map { it.removePrefix("c:") }.toSet() }
    // Only channels the guide knows anything about: a row of blanks tells nothing.
    val withGuide by produceState<List<Channel>?>(null, channels, epg) {
        value = withContext(Dispatchers.Default) { channels.filter { epg.has(it) } }
    }
    // Categories put first ("gl:<name>", shared with Télé) come right after "Mes favoris".
    var pinned by remember { mutableStateOf(history.favorites().filter { it.startsWith("gl:") }.map { it.removePrefix("gl:") }.toSet()) }
    val counts by produceState<List<Pair<String, Int>>?>(null, withGuide) {
        val list = withGuide ?: return@produceState
        value = withContext(Dispatchers.Default) {
            val m = LinkedHashMap<String, Int>()
            for (ch in list) if (ch.group.isNotBlank()) m[ch.group] = (m[ch.group] ?: 0) + 1
            m.entries.map { it.key to it.value }
        }
    }
    // "Mes favoris" first; a household without favourites yet starts on every channel instead of an empty list.
    val hasFavs = remember(withGuide) { withGuide.orEmpty().any { it.url in favs } }
    val groups = remember(counts, pinned, hasFavs) {
        val all = counts.orEmpty().map { it.first }
        listOf(if (hasFavs) FAVS else ALL) + all.filter { it in pinned } + all.filterNot { it in pinned }
    }
    var group by remember { mutableStateOf(if (favs.isNotEmpty()) FAVS else ALL) }
    LaunchedEffect(groups) { if (counts != null && group !in groups) group = groups.first() }
    val context = androidx.compose.ui.platform.LocalContext.current
    fun pin(g: String) {
        if (g == FAVS || g == ALL) return
        val added = history.toggleFavorite("gl:$g")
        pinned = if (added) pinned + g else pinned - g
        android.widget.Toast.makeText(context, if (added) "${groupLabel(g)} : mise en premier" else "${groupLabel(g)} : retirée du début", android.widget.Toast.LENGTH_SHORT).show()
    }
    var query by remember { mutableStateOf("") }
    val searching = isSearching(query)
    val rows by produceState<List<Channel>?>(null, withGuide, group, query) {
        val list = withGuide ?: return@produceState
        // The focus passing over the pills changes the list: wait a beat.
        if (isSearching(query)) delay(200) else if (value != null) delay(250)
        value = withContext(Dispatchers.Default) {
            when {
                isSearching(query) -> searchIn(list.map { it to searchKey(it.name) }, query, limit = 300)
                group == ALL -> list
                group == FAVS -> list.filter { it.url in favs }
                else -> list.filter { it.group == group }
            }
        }
    }
    val shown = rows.orEmpty()

    // Selection: a row, and a time of day that stays put while moving up and down.
    var row by remember(rows) { mutableIntStateOf(0) }
    var at by remember { mutableLongStateOf(now) }
    val base = halfHour(now)
    var scrolledTo by remember { mutableLongStateOf(base) }
    val windowStart = maxOf(scrolledTo, base) // the clock moved on: the past half hour scrolls away
    var spanMinutes by remember { mutableIntStateOf(170) }
    val channel = shown.getOrNull(row)
    val programmes = remember(channel, epg, base) { channel?.let { ch -> epg.all(ch).filter { it.stop > base } }.orEmpty() }
    val selected = pickAt(programmes, maxOf(at, now))
    var reminded by remember { mutableStateOf(history.reminders().map { it.url to it.start }.toSet()) }
    var notice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(notice) { if (notice != null) { delay(2_500); notice = null } }

    val grid = remember { FocusRequester() }
    val pill = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var gridFocused by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    LaunchedEffect(rows != null) { if (rows != null) grid.focusSoon() }
    // The selected row settles third from the top, like the other lists of the app.
    LaunchedEffect(row, rows) { if (shown.isNotEmpty()) list.animateScrollToItem((row - 2).coerceAtLeast(0)) }
    // The preview follows the selected channel once the remote rests on it.
    LaunchedEffect(channel) {
        val ch = channel ?: return@LaunchedEffect
        delay(700)
        if (player.currentMediaItem?.localConfiguration?.uri?.toString() != ch.url || player.playbackState == Player.STATE_IDLE) {
            player.setMediaItem(MediaItem.fromUri(ch.url))
            player.prepare()
        }
        player.play()
        player.previewVolume(previewSound)
    }

    fun show(p: Programme) {
        at = maxOf(p.start, now)
        val end = windowStart + (spanMinutes - 30) * 60_000L
        if (p.start < windowStart) scrolledTo = maxOf(base, halfHour(p.start))
        else if (p.start > end) scrolledTo = halfHour(p.start) - HALF_HOUR
    }

    fun activate() {
        val ch = channel ?: return
        val p = selected
        if (p == null || p.start <= now) { onWatch(ch); return }
        val on = history.toggleReminder(Reminder(ch.url, ch.name, p.title, p.start))
        reminded = if (on) reminded + (ch.url to p.start) else reminded - (ch.url to p.start)
        notice = if (on) "Rappel posé : ${p.title} à ${hhmm(p.start)}" else "Rappel retiré"
    }

    val animatedStart by animateFloatAsState(((windowStart - base) / 60_000L).toFloat(), tween(220), label = "guide-scroll")

    var browsing by remember { mutableStateOf(false) }
    if (browsing) {
        AllCategories("Catégories de chaînes", "chaînes", "Retour au guide", counts.orEmpty(), pinned, group,
            onOpen = { g -> group = g; browsing = false; scope.launch { grid.focusSoon() } },
            onPin = ::pin,
            onBack = { g -> if (g != null) group = g; browsing = false; scope.launch { pill.focusSoon() } })
        return
    }

    Box(Modifier.fillMaxSize()) {
        // The top bar (drawn by [WithTopBar]) floats above: the guide starts under it.
        Box(Modifier.fillMaxSize().padding(start = 36.dp, end = 36.dp, top = BarSpace, bottom = 18.dp)) {
            Column(Modifier.fillMaxSize()) {
                CategoryRow(groups, group, pinned, counts?.size ?: 0, onFocusGroup = { group = it }, onEnter = { scope.launch { grid.focusSoon() } },
                    onAll = { browsing = true }, focus = pill)
                Spacer(Modifier.height(8.dp))
                Details(channel, numbers[channel] ?: 0, selected, now, channel != null && selected != null && (channel.url to selected.start) in reminded, player)
                Spacer(Modifier.height(10.dp))
                when {
                    epg.size == 0 -> Message("Le guide des programmes n'est pas encore là. Il arrive en arrière-plan après le chargement de la playlist.")
                    rows == null -> Message("Chargement…")
                    shown.isEmpty() -> Message(if (searching) "Aucune chaîne ne correspond." else "Aucun programme connu pour ces chaînes.")
                    else -> Box(Modifier.fillMaxSize()) {
                        val density = LocalDensity.current
                        Column(Modifier.fillMaxSize()) {
                            TimeHeader(base, animatedStart)
                            LazyColumn(
                                Modifier.fillMaxSize()
                                    .focusRequester(grid)
                                    .onFocusChanged { gridFocused = it.isFocused }
                                    .onKeyEvent {
                                        if (it.type != KeyEventType.KeyDown) {
                                            // OK acts on release; Back is left to the top bar.
                                            val ok = it.key == Key.DirectionCenter || it.key == Key.Enter || it.key == Key.NumPadEnter
                                            if (ok) { activate(); return@onKeyEvent true }
                                            return@onKeyEvent false
                                        }
                                        when (it.key) {
                                            Key.DirectionDown -> { if (row < shown.lastIndex) row++; true }
                                            // Up from the first channel goes to the pill of this category.
                                            Key.DirectionUp -> { if (row > 0) row-- else scope.launch { pill.focusSoon() }; true }
                                            Key.DirectionRight -> { val p = selected; programmes.firstOrNull { n -> p != null && n.start >= p.stop }?.let(::show); true }
                                            Key.DirectionLeft -> {
                                                val p = selected
                                                val before = programmes.lastOrNull { b -> p != null && b.stop <= p.start }
                                                if (before != null) show(before)
                                                true
                                            }
                                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> true
                                            else -> false
                                        }
                                    }
                                    .remembered()
                                    .focusable()
                                    .onSizeChanged { spanMinutes = with(density) { ((it.width - CHANNEL_COL.roundToPx()) / PER_MINUTE.toPx()).toInt() }.coerceAtLeast(60) },
                                state = list, verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                itemsIndexed(shown) { i, ch ->
                                    GuideRow(ch, numbers[ch] ?: 0, epg, base, animatedStart, now, if (i == row && gridFocused) selected else null,
                                        i == row, reminded)
                                }
                            }
                        }
                        NowLine(base, animatedStart, now)
                    }
                }
            }
        }
        notice?.let {
            Text(it, Modifier.align(Alignment.TopCenter).padding(top = 24.dp).clip(CircleShape).background(Hopla.Accent)
                .padding(horizontal = 18.dp, vertical = 9.dp), color = Hopla.OnAccent, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
    }
}

@Composable
private fun Message(text: String) {
    Text(text, Modifier.padding(top = 30.dp, start = 4.dp), color = Hopla.TextDim, fontFamily = Hopla.Body, fontSize = 14.sp)
}

/** What is selected, in words, beside the live picture of its channel. */
@Composable
private fun Details(ch: Channel?, number: Int, p: Programme?, now: Long, reminded: Boolean, player: ExoPlayer) {
    Row(Modifier.fillMaxWidth().height(140.dp)) {
        Column(Modifier.weight(1f).padding(end = 18.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (ch == null) return@Column
            Text("Canal $number · ${ch.name}", color = Hopla.TextDim, fontFamily = Hopla.Body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(p?.title ?: ch.name, color = Hopla.Text, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, lineHeight = 29.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (p != null) {
                val airing = p.start <= now
                val minutes = ((if (airing) p.stop - now else p.start - now) / 60_000L).coerceAtLeast(0)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${hhmm(p.start)} – ${hhmm(p.stop)}  ·  " + (if (airing) "en cours, reste ${duration(minutes)}" else "dans ${duration(minutes)}"),
                        color = if (airing) Hopla.Accent else Hopla.Text, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    if (reminded) {
                        Spacer(Modifier.width(10.dp))
                        Icon(Icons.Bell, "Rappel posé", Modifier.size(14.dp), tint = Hopla.Accent)
                    }
                }
                if (p.desc.isNotBlank()) Text(p.desc, color = Hopla.Text.copy(alpha = 0.8f), fontFamily = Hopla.Body, fontSize = 13.sp, lineHeight = 17.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                // What OK does on the selected programme, drawn as the button it is (the grid holds the focus).
                Row(Modifier.padding(top = 2.dp).clip(CircleShape).background(if (airing) Hopla.Accent else Hopla.AccentSoft).padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (airing) Icons.Play else Icons.Bell, null, Modifier.size(13.dp), tint = if (airing) Hopla.OnAccent else Hopla.Accent)
                    Spacer(Modifier.width(7.dp))
                    Text(if (airing) "Regarder" else if (reminded) "Retirer le rappel" else "Me prévenir quand ça commence",
                        color = if (airing) Hopla.OnAccent else Hopla.Accent, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
        Box(Modifier.width(249.dp).height(140.dp).clip(RoundedCornerShape(18.dp)).background(Color.Black)) {
            PlayerSurface(player, full = false, Modifier.fillMaxSize())
            BufferingRing(player, Modifier.align(Alignment.Center), ch?.logo.orEmpty())
        }
    }
}

/** "1 h 05", "40 min". */
fun duration(minutes: Long): String = if (minutes >= 60) "${minutes / 60} h %02d".format(minutes % 60) else "$minutes min"

/** Half-hour marks over the time line. */
@Composable
private fun TimeHeader(base: Long, startMinutes: Float) {
    Row(Modifier.fillMaxWidth().height(22.dp)) {
        Spacer(Modifier.width(CHANNEL_COL))
        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
            for (k in 0..14) {
                val minutes = k * 30
                Text(hhmm(base + minutes * 60_000L), Modifier.offset(x = PER_MINUTE * (minutes - startMinutes)).padding(start = 4.dp),
                    color = Hopla.TextDim, fontFamily = Hopla.Display, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
    }
}

/** The saffron "now" line across the whole grid. */
@Composable
private fun NowLine(base: Long, startMinutes: Float, now: Long) {
    val x = PER_MINUTE * ((now - base) / 60_000f - startMinutes)
    if (x.value < 0) return
    Row(Modifier.fillMaxHeight()) {
        Spacer(Modifier.width(CHANNEL_COL + x - 3.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(Hopla.Accent))
            Box(Modifier.width(2.dp).fillMaxHeight().background(Hopla.Accent.copy(alpha = 0.85f)))
        }
    }
}

@Composable
private fun GuideRow(
    ch: Channel, number: Int, epg: Epg, base: Long, startMinutes: Float, now: Long, selected: Programme?, current: Boolean,
    reminded: Set<Pair<String, Long>>,
) {
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.width(CHANNEL_COL).fillMaxHeight().padding(end = 6.dp).clip(RoundedCornerShape(11.dp))
            .background(if (current) Hopla.AccentSoft else Color.Transparent).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("$number", Modifier.width(30.dp), color = if (current) Hopla.Accent else Hopla.TextDim, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Box(Modifier.width(40.dp).height(28.dp).clip(RoundedCornerShape(7.dp)).background(Hopla.LogoTile), contentAlignment = Alignment.Center) {
                Img(ch.logo, Modifier.padding(3.dp).fillMaxSize(), ContentScale.Fit, fallback = initials(ch.name), fallbackSize = 12.sp)
            }
            Spacer(Modifier.width(6.dp))
            Text(ch.name, color = if (current) Hopla.Text else Hopla.TextDim, fontFamily = Hopla.Body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                maxLines = 2, lineHeight = 14.sp, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
            val left = startMinutes
            epg.all(ch).forEach { p ->
                val from = (p.start - base) / 60_000f
                val to = (p.stop - base) / 60_000f
                if (to <= left || from >= left + 240) return@forEach
                val isSel = p == selected
                val airing = p.start <= now && now < p.stop
                // A programme begun before the visible window keeps its title readable at the window's left edge.
                val hidden = (left - from).coerceAtLeast(0f)
                Row(
                    Modifier.offset(x = PER_MINUTE * (from - left)).width((PER_MINUTE * (to - from) - 3.dp).coerceAtLeast(1.dp)).fillMaxHeight()
                        .clip(RoundedCornerShape(9.dp))
                        .background(when { isSel -> Hopla.Accent; airing -> Color(0x2EFFFFFF); else -> Color(0x14FFFFFF) })
                        .padding(start = PER_MINUTE * hidden + 8.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if ((ch.url to p.start) in reminded) {
                        Icon(Icons.Bell, "Rappel", Modifier.size(12.dp), tint = if (isSel) Hopla.OnAccent else Hopla.Accent)
                        Spacer(Modifier.width(4.dp))
                    }
                    Column {
                        Text(p.title, color = if (isSel) Hopla.OnAccent else Hopla.Text, fontFamily = Hopla.Body,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(hhmm(p.start), color = if (isSel) Hopla.OnAccentDim else Hopla.TextDim, fontFamily = Hopla.Body, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}
