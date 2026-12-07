package com.hopla.tv

import android.content.SharedPreferences
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One film or series as the catalogue screens see it. [key] is "m:<id>" or "s:<id>". */
data class Tile(
    val key: String, val name: String, val group: String, val poster: String,
    val added: Long, val rating: Double, val year: Int, val progress: Float = 0f,
)
// [Tile.name] is the provider's raw name: cleaning it for 161 000 films up front took 82 s on a Fire TV, so the
// title, tags and sort key are worked out only for what is shown, sorted or searched.

/** What the spotlight shows on top of the tile itself; fetched lazily for the focused title. */
data class Spot(val backdrop: String, val plot: String, val genre: String, val duration: String)

enum class Sort(val label: String) { ADDED("Ajout récent"), NAME("Nom"), YEAR("Année"), RATING("Note") }

fun sortTiles(list: List<Tile>, sort: Sort): List<Tile> = when (sort) {
    Sort.ADDED -> list.sortedByDescending { it.added }
    Sort.NAME -> list.map { searchKey(cleanTitle(it.name)) to it }.sortedBy { it.first }.map { it.second }
    // Unknown years and ratings go last, not first.
    Sort.YEAR -> list.sortedWith(compareByDescending<Tile> { it.year }.thenBy { it.name })
    Sort.RATING -> list.sortedWith(compareByDescending<Tile> { it.rating }.thenBy { it.name })
}

/** Only offer the sorts the provider's data can support. */
fun availableSorts(tiles: List<Tile>) = Sort.entries.filter {
    when (it) {
        Sort.YEAR -> tiles.any { t -> t.year > 0 }
        Sort.RATING -> tiles.any { t -> t.rating > 0 }
        else -> true
    }
}

/** "01:52:00" or "112" (minutes) -> "1 h 52". */
fun fmtDuration(raw: String): String {
    val parts = raw.trim().split(':').mapNotNull { it.toIntOrNull() }
    val minutes = when (parts.size) {
        3, 2 -> parts[0] * 60 + parts[1]
        1 -> parts[0]
        else -> return ""
    }
    if (minutes <= 0) return ""
    return if (minutes >= 60) "${minutes / 60} h ${"%02d".format(minutes % 60)}" else "$minutes min"
}

fun ratingLabel(r: Double) = if (r > 0) "%.1f".format(r).replace('.', ',') else ""

private const val FEATURED = "À la une"
private const val MY_LIST = "Ma liste"

/** Everything heavy about the screen, built off the main thread (10 000 titles froze the UI before). */
class Shelves(val list: List<Pair<String, List<Tile>>>)

private val shelfMemo = HashMap<String, Triple<List<Tile>, List<Tile>, Shelves>>()

/**
 * The "À la une" shelves of one section ([kind]), worked out once per list and kept: sorting 161 000 films
 * took seconds on every visit. MainActivity warms it in the background as soon as the tiles exist.
 */
fun shelvesOf(kind: String, tiles: List<Tile>, resume: List<Tile>, since: Long = Long.MAX_VALUE): Shelves {
    val key = "$kind$since"
    synchronized(shelfMemo) { shelfMemo[key]?.takeIf { it.first === tiles && it.second == resume }?.let { return it.third } }
    return buildShelves(tiles, resume, since).also { synchronized(shelfMemo) { shelfMemo.keys.removeAll { it.startsWith(kind) }; shelfMemo[key] = Triple(tiles, resume, it) } }
}

private fun buildShelves(tiles: List<Tile>, resume: List<Tile>, since: Long) = Shelves(buildList {
    if (resume.isNotEmpty()) add("Continuer à regarder" to resume)
    if (since != Long.MAX_VALUE) {
        val fresh = tiles.filter { it.added > since }
        if (fresh.isNotEmpty()) add("Arrivés avec la dernière mise à jour" to sortTiles(fresh, Sort.ADDED).take(40))
    }
    add("Ajoutés récemment" to sortTiles(tiles, Sort.ADDED).take(20))
    val rated = tiles.filter { it.rating > 0 }
    if (rated.isNotEmpty()) add("Les mieux notés" to sortTiles(rated, Sort.RATING).take(20))
    tiles.groupBy { it.group }.filterKeys { it.isNotBlank() }.forEach { (g, list) -> add(groupLabel(g) to sortTiles(list, Sort.ADDED).take(20)) }
})

/*
 * "Arrivés avec la dernière mise à jour" without comparing 161 000 titles with the previous list: only the date of
 * the newest title is kept. When a list comes with a newer one, the provider has added titles, and the new ones are
 * those after the newest of the previous list. One pass over numbers, done off the main thread.
 */

/** Titles added after this date (the provider's "added" value) came with the last update; MAX_VALUE: none known yet. */
fun newSince(prefs: SharedPreferences, kind: String) = prefs.getLong("newSince$kind", Long.MAX_VALUE)

/** Notes the newest title of a fresh list of [kind] ("gm:" films, "gs:" series). */
fun noteBatch(prefs: SharedPreferences, kind: String, tiles: List<Tile>) {
    var newest = 0L
    for (t in tiles) if (t.added > newest) newest = t.added
    if (newest <= 0L) return
    val seen = prefs.getLong("newest$kind", 0L)
    when {
        // First list ever: everything would count as new, which says nothing. The shelf starts with the next update.
        seen == 0L -> prefs.edit().putLong("newest$kind", newest).apply()
        newest > seen -> prefs.edit().putLong("newest$kind", newest).putLong("newSince$kind", seen).apply()
    }
}

/**
 * Films / Séries: a cinematic spotlight for whatever is focused, then either shelves ("À la une") or the
 * full, sortable grid of one category.
 */
@Composable
fun VodHub(
    tiles: List<Tile>, resume: List<Tile>, prefs: SharedPreferences, history: History, pinPrefix: String, sortKey: String, searchHint: String,
    spotOf: suspend (Tile) -> Spot?, onOpen: (Tile) -> Unit,
) {
    // Pinned categories ("gm:<name>" for films, "gs:<name>" for series) come right after "À la une".
    var pinned by remember { mutableStateOf(history.favorites().filter { it.startsWith(pinPrefix) }.map { it.removePrefix(pinPrefix) }.toSet()) }
    // Every category with its number of titles, in the provider's order: one pass over up to 161 000 titles, so in
    // the background.
    val counts by produceState<List<Pair<String, Int>>?>(null, tiles) {
        value = withContext(Dispatchers.Default) {
            val m = LinkedHashMap<String, Int>()
            for (t in tiles) if (t.group.isNotBlank()) m[t.group] = (m[t.group] ?: 0) + 1
            m.entries.map { it.key to it.value }
        }
    }
    val groups = remember(counts, pinned) {
        val all = counts.orEmpty().map { it.first }
        listOf(FEATURED) + all.filter { it in pinned } + all.filterNot { it in pinned }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    // Ma liste: the titles kept with a long OK (or the page's Ma liste button), newest first. Tile keys are "m:id"
    // or "s:id", the same keys History keeps, so this screen's kind is the prefix of any of its tiles.
    val kind = tiles.firstOrNull()?.key?.take(2) ?: "m:"
    var mine by remember { mutableStateOf(history.favorites().filter { it.startsWith(kind) }) }
    val toggle: (Tile) -> Unit = { t ->
        toggleMyList(context, history, t.key, cleanTitle(t.name))
        mine = history.favorites().filter { it.startsWith(kind) }
    }
    fun pin(g: String) {
        if (g == FEATURED || g == MY_LIST) return
        val added = history.toggleFavorite(pinPrefix + g)
        pinned = if (added) pinned + g else pinned - g
        android.widget.Toast.makeText(context, if (added) "${groupLabel(g)} : mise en premier" else "${groupLabel(g)} : retirée du début", android.widget.Toast.LENGTH_SHORT).show()
    }
    var group by rememberSaveable { mutableStateOf(FEATURED) }
    val sorts = remember(tiles) { availableSorts(tiles) }
    var sort by remember { mutableStateOf(Sort.entries.firstOrNull { it.name == prefs.getString(sortKey, null) }?.takeIf { it in sorts } ?: Sort.ADDED) }
    var query by rememberSaveable { mutableStateOf("") }
    val searching = isSearching(query)
    // Search keys for every title, built in the background the first time the household searches.
    val keyed by produceState<List<Pair<Tile, String>>?>(null, tiles, searching) {
        if (searching && value == null) value = withContext(Dispatchers.Default) { tiles.map { it to searchKey(it.name) } }
    }
    // The curated shelves keep their own order: a name sort made "À la une" start with "24 Hours…".
    val shelves by produceState<Shelves?>(null, tiles, resume) { value = withContext(Dispatchers.Default) { shelvesOf(pinPrefix, tiles, resume, newSince(prefs, pinPrefix)) } }
    // One category (or the search results) at a time; categories change as the menu focus moves, so wait a beat.
    // Which list the grid holds ("group|sort|query"), so the focus never goes down into the previous category's posters.
    var builtFor by remember { mutableStateOf("") }
    val grid by produceState<List<Tile>?>(null, tiles, group, sort, query, keyed, mine) {
        value = null
        val wanted = "$group|$sort|$query"
        if (isSearching(query)) { val k = keyed ?: return@produceState; delay(200); value = withContext(Dispatchers.Default) { sortTiles(searchIn(k, query, limit = 500), sort) } }
        else if (group == MY_LIST) value = withContext(Dispatchers.Default) {
            val keys = mine.toSet()
            tiles.filter { it.key in keys }.sortedBy { mine.indexOf(it.key) }
        }
        else if (group != FEATURED) { delay(250); value = withContext(Dispatchers.Default) { sortTiles(tiles.filter { it.group == group }, sort) } }
        builtFor = wanted
    }
    val showShelves = !searching && group == FEATURED
    var focused by remember { mutableStateOf<Tile?>(null) }
    // The poster that was open when the household left for its page; focus goes back to it on return.
    var lastKey by rememberSaveable { mutableStateOf<String?>(null) }
    var restoring by remember { mutableStateOf(lastKey != null) }
    val restore = remember { FocusRequester() }
    val open: (Tile) -> Unit = { t -> lastKey = t.key; onOpen(t) }
    // Changing category, sort or search shows that list's first title, never the one left behind in another list.
    LaunchedEffect(shelves, grid, showShelves) {
        if (restoring) { focused = tiles.firstOrNull { it.key == lastKey } ?: focused; return@LaunchedEffect }
        focused = if (showShelves) shelves?.list?.firstOrNull()?.second?.firstOrNull() else grid?.firstOrNull()
    }
    val spot by produceState<Pair<String, Spot>?>(null, focused) {
        val t = focused ?: return@produceState
        delay(400) // don't fetch details for every poster the focus flies over
        withContext(Dispatchers.IO) { runCatching { spotOf(t) }.getOrNull() }?.let { value = t.key to it }
    }
    val details = spot?.takeIf { it.first == focused?.key }?.second
    // The backdrop only changes once the focus rests (when the details arrive): cross-fading large images on
    // every key press while flying through a row was the main cost of each frame.
    var backdrop by remember { mutableStateOf("") }
    LaunchedEffect(details) { if (details != null) backdrop = details.backdrop.ifBlank { focused?.poster.orEmpty() } }

    val content = remember { FocusRequester() }
    val ready = if (showShelves) shelves != null else grid != null
    // Only the first arrival places the focus: a category changing as the focus moves over the pills must not take
    // the focus back to the posters each time.
    var landed by remember { mutableStateOf(false) }
    LaunchedEffect(ready) {
        if (!ready || landed) return@LaunchedEffect
        if (!(restoring && restore.focusSoon())) content.focusSoon()
        restoring = false
        landed = true
    }
    val toMenu = Modifier
    val pill = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    // OK on a pill (or Ouvrir in all categories) goes down to the posters once that category's list is there.
    var toPosters by remember { mutableStateOf(false) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(toPosters, builtFor, ready) {
        if (!toPosters) return@LaunchedEffect
        FocusLog.d("toPosters wait: builtFor=$builtFor wanted=$group|$sort|$query ready=$ready")
        if (if (showShelves) shelves != null else builtFor == "$group|$sort|$query" && grid != null) {
            // Focus first: clearing the flag first would cancel this very effect before the focus moves.
            // Should that poster not take it, the remote's own way down still applies.
            FocusLog.d("toPosters: group=$group shelves=$showShelves grid=${grid?.size}")
            if (!content.focusSoon()) FocusLog.d("toPosters fallback moveFocus(Down)=" + focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down))
            toPosters = false
        }
    }
    var browsing by remember { mutableStateOf(false) }
    if (browsing) {
        AllCategories(
            if (kind == "s:") "Catégories de séries" else "Catégories de films", if (kind == "s:") "séries" else "films",
            if (kind == "s:") "Retour aux séries" else "Retour aux films", counts.orEmpty(), pinned, group,
            onOpen = { g -> group = g; browsing = false; toPosters = true },
            onPin = ::pin,
            // Back lands on the pill of the category that was under the remote.
            onBack = { g -> if (g != null) group = g; browsing = false; scope.launch { pill.focusSoon() } },
        )
        return
    }

    // Plein cadre: the focused title's artwork fills the TV; its words sit low on the left and the posters run
    // along the bottom. The picture only changes once the focus rests (see backdrop above).
    Box(Modifier.fillMaxSize()) {
        FullBackdrop(backdrop)
        // The top bar (drawn by [WithTopBar]) floats over the artwork: the words and posters start under it.
        Box(Modifier.fillMaxSize().padding(start = 36.dp, end = 18.dp, top = BarSpace, bottom = 18.dp)) {
            Column(Modifier.fillMaxSize()) {
                CategoryRow(groups, group, pinned, counts?.size ?: 0, onFocusGroup = { group = it }, onEnter = { toPosters = true },
                    onAll = { browsing = true }, focus = pill)
                // Inside one category: how many titles, and how to sort them (not on the curated shelves).
                // Under the pills, on the left, so the remote meets them on its way down; Down from them goes to the posters.
                // Up goes back to the pill of this category: left to itself, the remote found nothing above on a Fire TV
                // and fell back onto the posters.
                if (!showShelves) Row(Modifier.fillMaxWidth().padding(top = 8.dp).onPreviewKeyEvent {
                    when (it.key) {
                        Key.DirectionDown -> { if (it.type == KeyEventType.KeyDown) toPosters = true; true }
                        Key.DirectionUp -> { if (it.type == KeyEventType.KeyDown) scope.launch { pill.focusSoon() }; true }
                        else -> false
                    }
                }, verticalAlignment = Alignment.CenterVertically) {
                    if (sorts.size > 1) SortChips(sorts, sort, { sort = it; prefs.edit().putString(sortKey, it.name).apply() })
                    Spacer(Modifier.weight(1f))
                    Text(grid?.let { "${count(it.size)} titres" }.orEmpty(), color = Color.White.copy(alpha = 0.8f), fontFamily = Hopla.Body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                // The spotlight takes the room left and gives way first: on a smaller screen or with bigger text, the
                // posters keep their height (squeezed to nothing, there was nothing left to select).
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds(), contentAlignment = Alignment.BottomStart) { Spotlight(focused, details) }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(232.dp)) {
                    val list = grid
                    when {
                        showShelves && shelves != null -> ShelfList(shelves!!.list, content, lastKey, restore, toMenu, onFocus = { focused = it }, onOpen = open, onLong = toggle)
                        !showShelves && list != null && list.isEmpty() -> Text(when {
                            searching -> "Aucun titre ne correspond."
                            else -> "Cette catégorie est vide."
                        },
                            Modifier.padding(top = 24.dp), color = Hopla.TextDim, fontFamily = Hopla.Body, fontSize = 13.sp)
                        !showShelves && list != null -> Grid(list, content, lastKey, restore, toMenu, alphabet = sort == Sort.NAME && list.size > 40,
                            onFocus = { focused = it }, onOpen = open, onLong = toggle)
                        else -> Text("Chargement…", Modifier.padding(top = 24.dp), color = Hopla.TextDim, fontFamily = Hopla.Body, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun Spotlight(t: Tile?, spot: Spot?) {
    Column(Modifier.width(640.dp), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)) {
        if (t == null) return@Column
        Text(cleanTitle(t.name), color = Color.White, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 32.sp, lineHeight = 35.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (t.rating > 0) {
                Icon(Icons.Star, "Note", Modifier.size(12.dp), tint = Hopla.Accent)
                Spacer(Modifier.width(4.dp))
                Text(ratingLabel(t.rating), color = Hopla.Accent, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Spacer(Modifier.width(10.dp))
            }
            val meta = listOfNotNull(t.year.takeIf { it > 0 }?.toString(), spot?.genre?.ifBlank { null }, spot?.duration?.ifBlank { null }, titleTags(t.name).ifBlank { null })
            Text(meta.joinToString("  ·  "), color = Color.White, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // Reserve two lines so the layout doesn't jump while the plot loads.
        Text(spot?.plot.orEmpty(), Modifier.height(38.dp), color = Color.White.copy(alpha = 0.84f), fontFamily = Hopla.Body, fontSize = 13.5.sp, lineHeight = 19.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private val PosterW = 105.dp
private val PosterH = 158.dp

@Composable
private fun ShelfList(
    shelves: List<Pair<String, List<Tile>>>, first: FocusRequester, restoreKey: String?, restore: FocusRequester, keys: Modifier,
    onFocus: (Tile) -> Unit, onOpen: (Tile) -> Unit, onLong: (Tile) -> Unit,
) {
    // Rows settle at the top of the list as the focus moves down, instead of creeping; the margin keeps the
    // row's title in view above the focused poster.
    Pivot(0f, 30.dp) {
        LazyColumn(keys.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(top = 10.dp, bottom = 300.dp)) {
            shelves.forEachIndexed { row, (title, list) ->
                item(key = "$row:$title") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionTitle(title)
                        Pivot(0f, 8.dp) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(start = 4.dp, end = 400.dp, top = 6.dp, bottom = 6.dp)) {
                                tiles(list, if (row == 0) first else null, restoreKey, restore, onFocus, onOpen, onLong)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.tiles(
    list: List<Tile>, first: FocusRequester?, restoreKey: String?, restore: FocusRequester, onFocus: (Tile) -> Unit, onOpen: (Tile) -> Unit,
    onLong: (Tile) -> Unit,
) {
    // No item keys: providers sometimes list the same title twice, and a repeated key crashes a lazy list.
    items(list.size) { i ->
        val t = list[i]
        PosterCard(cleanTitle(t.name), t.poster, onClick = { onOpen(t) },
            modifier = (if (i == 0 && first != null) Modifier.focusRequester(first) else Modifier)
                .then(if (t.key == restoreKey) Modifier.focusRequester(restore) else Modifier).then(favoriteKeys { onLong(t) }),
            progress = t.progress, onFocus = { onFocus(t) }, width = PosterW, height = PosterH, showTitle = false)
    }
}

@Composable
private fun Grid(
    list: List<Tile>, first: FocusRequester, restoreKey: String?, restore: FocusRequester, keys: Modifier, alphabet: Boolean,
    onFocus: (Tile) -> Unit, onOpen: (Tile) -> Unit, onLong: (Tile) -> Unit,
) {
    val state = rememberLazyGridState()
    // A new category starts at the top; coming back from a poster keeps the place (restored with the state).
    var shown by remember { mutableStateOf<List<Tile>?>(null) }
    LaunchedEffect(list) { if (shown != null) state.scrollToItem(0); shown = list }
    // A-Z: where each letter starts in the (name-sorted) list, and the poster the wheel sends the focus to.
    val starts = remember(list, alphabet) { if (alphabet) letterStarts(list.map { cleanTitle(it.name) }) else emptyList() }
    var letter by remember(list) { mutableStateOf(starts.firstOrNull()?.first ?: '#') }
    var jumpTo by remember { mutableIntStateOf(-1) }
    val jump = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxSize()) {
        Pivot(0f, 12.dp) {
            LazyVerticalGrid(
                // One column fewer while the wheel is there, so the posters keep their size.
                GridCells.Fixed(if (starts.size > 1) 6 else 7), keys.weight(1f).fillMaxHeight(), state = state,
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = 300.dp, start = 4.dp, end = 4.dp),
            ) {
                items(list.size) { i ->
                    val t = list[i]
                    PosterCard(cleanTitle(t.name), t.poster, onClick = { onOpen(t) },
                        modifier = (if (i == 0) Modifier.focusRequester(first) else Modifier)
                            .then(if (t.key == restoreKey) Modifier.focusRequester(restore) else Modifier)
                            .then(if (i == jumpTo) Modifier.focusRequester(jump) else Modifier).then(favoriteKeys { onLong(t) }),
                        progress = t.progress, onFocus = { onFocus(t); if (starts.size > 1) letter = letterOf(cleanTitle(t.name)) },
                        width = PosterW, height = PosterH, showTitle = false)
                }
            }
        }
        if (starts.size > 1) LetterWheel(
            starts.map { it.first }, letter,
            onLetter = { c -> letter = c; starts.firstOrNull { it.first == c }?.let { (_, i) -> scope.launch { state.scrollToItem(i) } } },
            onEnter = { starts.firstOrNull { it.first == letter }?.let { (_, i) -> jumpTo = i; scope.launch { state.scrollToItem(i); jump.focusSoon() } } },
        )
    }
}

/** First character of a title for the A-Z wheel: its letter without accent, "#" for a digit or a sign. */
fun letterOf(title: String): Char = searchKey(title).trim().firstOrNull()?.takeIf { it in 'a'..'z' }?.uppercaseChar() ?: '#'

/** Each letter of a name-sorted list with the index of its first title, in list order. */
fun letterStarts(titles: List<String>): List<Pair<Char, Int>> {
    val seen = LinkedHashMap<Char, Int>()
    titles.forEachIndexed { i, t -> seen.putIfAbsent(letterOf(t), i) }
    return seen.entries.map { it.key to it.value }
}

/**
 * A-Z wheel beside a grid sorted by name: Right from the grid lands on it, Up/Down turn it (the grid follows),
 * OK or Left drops the focus on the first title of that letter. Far quicker than the Fire TV keyboard.
 */
@Composable
private fun LetterWheel(letters: List<Char>, letter: Char, onLetter: (Char) -> Unit, onEnter: () -> Unit) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val i = letters.indexOf(letter).coerceAtLeast(0)
    Column(
        Modifier.padding(start = 10.dp, top = 12.dp).width(46.dp)
            .onKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onKeyEvent it.key == Key.DirectionCenter || it.key == Key.Enter || it.key == Key.NumPadEnter
                when (it.key) {
                    Key.DirectionUp -> { if (i > 0) onLetter(letters[i - 1]); true }
                    Key.DirectionDown -> { if (i < letters.lastIndex) onLetter(letters[i + 1]); true }
                    Key.DirectionLeft, Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { onEnter(); true }
                    Key.DirectionRight -> true
                    else -> false
                }
            }
            .focusable(interactionSource = source)
            .clip(CircleShape).background(if (focused) Hopla.GlassSolid else Color.White.copy(alpha = 0.08f)).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(Icons.Chevron, null, Modifier.size(14.dp).graphicsLayer { rotationZ = 180f }, tint = if (focused && i > 0) Hopla.Text else Color.Transparent)
        for (d in -2..2) {
            val c = letters.getOrNull(i + d)
            val here = d == 0
            Box(Modifier.size(if (here) 36.dp else 24.dp).clip(CircleShape).background(if (here && focused) Hopla.Accent else if (here) Hopla.AccentSoft else Color.Transparent),
                contentAlignment = Alignment.Center) {
                Text(c?.toString() ?: "", color = when { here && focused -> Hopla.OnAccent; here -> Hopla.Accent; else -> Hopla.TextDim.copy(alpha = if (kotlin.math.abs(d) == 1) 0.8f else 0.45f) },
                    fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = if (here) 18.sp else 12.sp)
            }
        }
        Icon(Icons.Chevron, null, Modifier.size(14.dp), tint = if (focused && i < letters.lastIndex) Hopla.Text else Color.Transparent)
        Text("A-Z", color = Hopla.TextDim, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}

/** Filter chips: every option visible at once, one press to pick (the old button cycled through them). */
@Composable
fun SortChips(sorts: List<Sort>, sort: Sort, onSort: (Sort) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Trier", Modifier.padding(end = 4.dp), color = Hopla.TextDim, fontFamily = Hopla.Body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
        sorts.forEach { s ->
            val on = s == sort
            FocusRow(onClick = { onSort(s) }, shape = CircleShape, idle = if (on) Hopla.AccentSoft else Hopla.Chip, modifier = Modifier.height(26.dp)) { f ->
                Text(s.label, Modifier.padding(horizontal = 12.dp), color = if (f) Hopla.OnAccent else if (on) Hopla.Accent else Hopla.Text,
                    fontFamily = Hopla.Body, fontWeight = if (on || f) FontWeight.Bold else FontWeight.Medium, fontSize = 12.sp)
            }
        }
    }
}
