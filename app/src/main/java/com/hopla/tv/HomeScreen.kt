package com.hopla.tv

import android.view.LayoutInflater
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.runtime.Composable
import androidx.compose.foundation.border
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/**
 * Home: the last channel keeps playing (muted) in the hero, with Regarder and Favori as buttons; then at most four
 * rows: what to carry on watching, the household's channels, what came with the last update, and Ma liste. The rest
 * lives in Films and Séries. Rows only appear when they have something in them.
 */
@Composable
fun HomeScreen(
    player: ExoPlayer, catalog: Catalog, history: History, numbers: Map<Channel, Int>, epg: Epg, now: Long,
    previewSound: PreviewSound, prefs: android.content.SharedPreferences,
    onChannel: (Channel) -> Unit, onPlay: (Playable) -> Unit, onMovie: (Movie) -> Unit, onShow: (Show) -> Unit,
) {
    val byUrl = remember(catalog) { catalog.live.associateBy { it.url } }
    val recent = remember(catalog) { history.recentChannels().mapNotNull { byUrl[it] } }
    // The channel chosen with "À l'accueil" in Télé, else the last one watched, else the first.
    val hero = remember(catalog) { history.homeChannel?.let { byUrl[it] } }
        ?: recent.firstOrNull { !isSeparator(it.name) } ?: catalog.live.firstOrNull { !isSeparator(it.name) } ?: catalog.live.first()
    var favorites by remember(catalog) { mutableStateOf(history.favorites()) }
    // "Mes chaînes": the favourites first, then the ones watched lately; a new household sees the first channels.
    val channels = remember(catalog, favorites) {
        val favs = favorites.filter { it.startsWith("c:") }.mapNotNull { byUrl[it.removePrefix("c:")] }
        (favs + recent).distinct().ifEmpty { catalog.live.filter { !isSeparator(it.name) }.take(12) }
    }
    val heroFav = "c:${hero.url}" in favorites
    val heroProg = epg.now(hero, now)
    // "Continuer à regarder" keeps its own copy of each title: one from a hidden category must not show up here.
    val resume = remember(catalog) { history.resume().filter { it.url !in catalog.hidden && "s:${it.showId}" !in catalog.hidden } }
    // Looking titles up and sorting 161 000 films in the middle of drawing dropped frames: done off the main thread.
    // Ma liste mixes films and series, newest first.
    val myList by produceState(emptyList<Any>(), catalog, favorites) {
        value = withContext(Dispatchers.Default) {
            val movies = catalog.movies.associateBy { it.id }
            val shows = catalog.shows.associateBy { it.id }
            favorites.reversed().mapNotNull { k -> if (k.startsWith("m:")) movies[k.removePrefix("m:")] else if (k.startsWith("s:")) shows[k.removePrefix("s:")] else null }
        }
    }
    // What came with the last update of the playlist (see noteBatch), else simply the newest titles.
    val fresh by produceState<Pair<String, List<Any>>>("" to emptyList(), catalog) {
        value = withContext(Dispatchers.Default) {
            val sinceM = newSince(prefs, "gm:")
            val sinceS = newSince(prefs, "gs:")
            val known = sinceM != Long.MAX_VALUE || sinceS != Long.MAX_VALUE
            val movies = catalog.movies.filter { !known || it.added > sinceM }.sortedByDescending { it.added }.take(15)
            val shows = catalog.shows.filter { !known || it.added > sinceS }.sortedByDescending { it.added }.take(10)
            val both: List<Any> = (movies.map { it.added to it } + shows.map { it.added to it }).sortedByDescending { it.first }.map { it.second }
            (if (known && both.isNotEmpty()) "Arrivés avec la dernière mise à jour" else "Ajoutés récemment") to both
        }
    }
    val first = remember { FocusRequester() }
    val context = androidx.compose.ui.platform.LocalContext.current

    LaunchedEffect(hero, previewSound) {
        player.volume = 0f
        if (player.currentMediaItem?.localConfiguration?.uri?.toString() != hero.url || player.playbackState == Player.STATE_IDLE) {
            player.setMediaItem(MediaItem.fromUri(hero.url))
            player.prepare()
        }
        player.play()
        player.previewVolume(previewSound)
    }
    LaunchedEffect(Unit) { first.focusSoon() }

    // The top bar (drawn by [WithTopBar]) floats above: the rows start under it.
    Box(Modifier.fillMaxSize().padding(start = 36.dp, top = BarSpace)) { Pivot(0f, 30.dp) { LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(top = 6.dp, end = 36.dp, bottom = 300.dp)) {
            item {
                // The whole hero is one focus target, so the list never scrolls a button to the top and pushes the
                // live picture out of view. Its two buttons are drawn; Left/Right move between them, OK presses.
                var heroFocused by remember { mutableStateOf(false) }
                var button by remember { mutableIntStateOf(0) }
                Box(Modifier.fillMaxWidth().height(236.dp).glow(rememberMood(hero.logo), 0.7f, 0.5f, radius = 0.7f, strength = 0.35f).focusRequester(first)
                    .onFocusChanged { heroFocused = it.isFocused }
                    .onKeyEvent {
                        val ok = it.key == Key.DirectionCenter || it.key == Key.Enter || it.key == Key.NumPadEnter
                        when {
                            ok && it.type == KeyEventType.KeyUp -> {
                                if (button == 0) onChannel(hero)
                                else { toggleMyList(context, history, "c:${hero.url}", hero.name); favorites = history.favorites() }
                                true
                            }
                            ok -> true
                            it.type != KeyEventType.KeyDown -> false
                            it.key == Key.DirectionRight && button == 0 -> { button = 1; true }
                            it.key == Key.DirectionLeft && button == 1 -> { button = 0; true }
                            else -> false
                        }
                    }
                    .remembered()
                    .focusable()) {
                    Box(Modifier.align(Alignment.TopEnd).width(420.dp).height(236.dp).clip(RoundedCornerShape(21.dp))) {
                        PlayerSurface(player, full = false, Modifier.fillMaxSize())
                        BufferingRing(player, Modifier.align(Alignment.Center), hero.logo)
                        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Hopla.Ground, 0.4f to Hopla.Ground.copy(alpha = 0.35f), 0.7f to Color.Transparent)))
                    }
                    Column(Modifier.align(Alignment.CenterStart).width(400.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(Hopla.Live))
                            Text("En direct sur la ${numbers[hero] ?: ""}", color = Hopla.TextDim, fontFamily = Hopla.Body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                        Text(hero.name, color = Hopla.Text, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 38.sp, lineHeight = 40.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (heroProg != null) {
                            Text("${heroProg.title}, jusqu'à ${hhmm(heroProg.stop)}", color = Hopla.Text, fontFamily = Hopla.Body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Progress(heroProg.progress(now), Modifier.width(200.dp))
                        } else if (hero.group.isNotBlank()) Text(groupLabel(hero.group), color = Hopla.TextDim, fontFamily = Hopla.Body, fontSize = 14.sp)
                        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            HeroButton(Icons.Play, "Regarder", heroFocused && button == 0, primary = true, engaged = false)
                            HeroButton(Icons.Star, "Favori", heroFocused && button == 1, primary = false, engaged = heroFav)
                        }
                    }
                }
            }
            if (resume.isNotEmpty()) item {
                Shelf("Continuer à regarder") {
                    items(resume) { p -> WideCard(p.title, p.subtitle, p.image, history.progress(p.url), onClick = { onPlay(p) }) }
                }
            }
            item {
                Shelf("Mes chaînes") {
                    items(channels) { ch -> ChannelCard(numbers[ch] ?: 0, ch, onClick = { onChannel(ch) }, now = epg.now(ch, now)?.title.orEmpty()) }
                }
            }
            if (fresh.second.isNotEmpty()) item {
                Shelf(fresh.first) { items(fresh.second) { t -> Title(t, history, onMovie, onShow) } }
            }
            if (myList.isNotEmpty()) item {
                Shelf("Ma liste") { items(myList) { t -> Title(t, history, onMovie, onShow) } }
            }
        } } }
}

/** A film or series poster in a home row. */
@Composable
private fun Title(t: Any, history: History, onMovie: (Movie) -> Unit, onShow: (Show) -> Unit) {
    when (t) {
        is Movie -> PosterCard(t.title, t.poster, onClick = { onMovie(t) }, progress = history.progress(t.url))
        is Show -> PosterCard(t.title, t.cover, onClick = { onShow(t) })
    }
}

/** One of the hero's buttons, drawn by the hero (which holds the focus): white when the remote is on it. */
@Composable
private fun HeroButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, primary: Boolean, engaged: Boolean) {
    val fill = when { on -> Color.White; primary -> Hopla.Accent; engaged -> Hopla.AccentSoft; else -> Color.White.copy(alpha = 0.14f) }
    val ink = when { on || primary -> Color(0xFF15120A); engaged -> Hopla.Accent; else -> Color.White }
    Row(
        Modifier.height(40.dp).then(if (on) Modifier.border(3.dp, Hopla.Accent, CircleShape) else Modifier).clip(CircleShape).background(fill)
            .padding(start = 16.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, Modifier.size(15.dp), tint = ink)
        Text(label, color = ink, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

@Composable
fun Shelf(title: String, modifier: Modifier = Modifier, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(title)
        Pivot(0f, 8.dp) { LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(start = 4.dp, end = 400.dp, top = 6.dp, bottom = 6.dp), content = content) }
    }
}
