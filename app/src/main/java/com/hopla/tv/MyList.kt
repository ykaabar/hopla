package com.hopla.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Ma liste: the films, series and channels the household kept, in rows, newest first. Kept with the Ma liste button of
 * a film or series page, or the Favori button of a channel.
 */
@Composable
fun MyListScreen(
    catalog: Catalog, history: History, numbers: Map<Channel, Int>, epg: Epg, now: Long,
    onChannel: (Channel) -> Unit, onMovie: (Movie) -> Unit, onShow: (Show) -> Unit,
) {
    // Looked up off the main thread: the catalogue can hold 161 000 films.
    val mine by produceState<Triple<List<Movie>, List<Show>, List<Channel>>?>(null, catalog) {
        value = withContext(Dispatchers.Default) {
            val keys = history.favorites().reversed()
            val movies = catalog.movies.associateBy { it.id }
            val shows = catalog.shows.associateBy { it.id }
            val channels = catalog.live.associateBy { it.url }
            Triple(
                keys.filter { it.startsWith("m:") }.mapNotNull { movies[it.removePrefix("m:")] },
                keys.filter { it.startsWith("s:") }.mapNotNull { shows[it.removePrefix("s:")] },
                keys.filter { it.startsWith("c:") }.mapNotNull { channels[it.removePrefix("c:")] },
            )
        }
    }
    val first = remember { FocusRequester() }
    val m = mine
    LaunchedEffect(m != null) { if (m != null) first.focusSoon() }
    Box(Modifier.fillMaxSize().padding(start = 36.dp, top = BarSpace)) {
        when {
            m == null -> Text("Chargement…", Modifier.padding(top = 24.dp), color = Hopla.TextDim, fontFamily = Hopla.Body, fontSize = 14.sp)
            m.first.isEmpty() && m.second.isEmpty() && m.third.isEmpty() -> Column(Modifier.padding(top = 40.dp, end = 36.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Ma liste est vide", color = Hopla.Text, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp)
                Text("Sur la page d'un film ou d'une série, le bouton « Ma liste » l'ajoute ici. Pour une chaîne, c'est le bouton « Favori » de la Télé.",
                    Modifier.width(560.dp), color = Hopla.TextDim, fontFamily = Hopla.Body, fontSize = 15.sp, lineHeight = 21.sp)
            }
            else -> Pivot(0f, 30.dp) {
                LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(top = 6.dp, end = 36.dp, bottom = 300.dp)) {
                    if (m.first.isNotEmpty()) item {
                        Shelf("Films", Modifier.focusRequester(first)) {
                            items(m.first) { mv -> PosterCard(mv.title, mv.poster, onClick = { onMovie(mv) }, progress = history.progress(mv.url)) }
                        }
                    }
                    if (m.second.isNotEmpty()) item {
                        Shelf("Séries", if (m.first.isEmpty()) Modifier.focusRequester(first) else Modifier) {
                            items(m.second) { s -> PosterCard(s.title, s.cover, onClick = { onShow(s) }) }
                        }
                    }
                    if (m.third.isNotEmpty()) item {
                        Shelf("Chaînes", if (m.first.isEmpty() && m.second.isEmpty()) Modifier.focusRequester(first) else Modifier) {
                            items(m.third) { ch -> ChannelCard(numbers[ch] ?: 0, ch, onClick = { onChannel(ch) }, now = epg.now(ch, now)?.title.orEmpty()) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Réglages, behind the gear of the top bar: a few big rows, each one thing to do, and the subscription in plain words.
 */
@Composable
fun SettingsPage(nav: Nav, onConnection: () -> Unit, onBack: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.focusSoon() }
    Column(
        Modifier.fillMaxSize().background(Hopla.Ground)
            .onKeyEvent {
                if (it.key != Key.Back) return@onKeyEvent false
                if (it.type == KeyEventType.KeyUp) onBack()
                true
            }
            .padding(start = 60.dp, end = 60.dp, top = 36.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Réglages", Modifier.padding(bottom = 10.dp), color = Hopla.Text, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp)
        SettingsRow(Icons.Settings, "Connexion et abonnement", "Adresse du serveur, identifiants, son des aperçus", Modifier.focusRequester(first), onConnection)
        SettingsRow(Icons.Lock, "Catégories masquées", "Cacher des catégories, code parental", Modifier, nav.categories)
        SettingsRow(Icons.Restart, "Rafraîchir la playlist", "Télécharger à nouveau les chaînes, films et séries", Modifier, nav.refresh)
        nav.update?.let { (label, go) -> SettingsRow(Icons.Plus, label, "Une nouvelle version est prête", Modifier, go, highlight = true) }
        Spacer(Modifier.weight(1f))
        nav.account?.let { a ->
            val t = System.currentTimeMillis()
            val soon = a.endingSoon(t)
            Text(a.label(t), color = if (soon) Hopla.Live else Hopla.TextDim, fontFamily = Hopla.Body,
                fontWeight = if (soon) FontWeight.Bold else FontWeight.Medium, fontSize = 14.sp)
        }
        FocusRow(onClick = onBack, shape = RoundedCornerShape(50), idle = Hopla.Chip, modifier = Modifier.height(36.dp)) { f ->
            Text("Fermer les réglages", Modifier.padding(horizontal = 18.dp), color = if (f) Hopla.OnAccent else Hopla.Text,
                fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
    }
}

@Composable
private fun SettingsRow(icon: ImageVector, title: String, detail: String, modifier: Modifier, onClick: () -> Unit, highlight: Boolean = false) {
    FocusRow(onClick = onClick, shape = RoundedCornerShape(16.dp), idle = if (highlight) Hopla.AccentSoft else Hopla.Chip,
        modifier = modifier.fillMaxWidth().height(62.dp)) { f ->
        Icon(icon, null, Modifier.padding(start = 20.dp, end = 16.dp).size(20.dp), tint = if (f) Hopla.OnAccent else if (highlight) Hopla.Accent else Hopla.Text)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = if (f) Hopla.OnAccent else Hopla.Text, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(detail, color = if (f) Hopla.OnAccentDim else Hopla.TextDim, fontFamily = Hopla.Body, fontSize = 13.sp)
        }
        Row(Modifier.padding(end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Chevron, null, Modifier.size(16.dp).rotate(-90f), tint = if (f) Hopla.OnAccent else Hopla.TextDim)
        }
    }
}
