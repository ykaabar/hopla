package com.hopla.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Lets a screen under [WithTopBar] hide the bar while it takes the whole TV (all categories, full-screen TV). */
class BarState {
    var hidden by mutableStateOf(false)
    /** Bumped to send the focus to the current tab (once the bar is on screen). */
    var focusTab by mutableStateOf(0)
}

val LocalBar = staticCompositionLocalOf<BarState?> { null }

/** Hides the top bar for as long as the caller is on screen. */
@Composable
fun HideTopBar(hide: Boolean = true) {
    val bar = LocalBar.current ?: return
    DisposableEffect(bar, hide) {
        bar.hidden = hide
        onDispose { bar.hidden = false }
    }
}

@Composable
internal fun ProvideBar(bar: BarState, content: @Composable () -> Unit) = CompositionLocalProvider(LocalBar provides bar, content = content)

/** "1 204": thousands apart with a plain space (the narrow one French formatting uses is missing from the fonts). */
fun count(n: Int): String = n.toString().reversed().chunked(3).joinToString(" ").reversed()

/** Grid of four squares, for "Toutes". */
val GridIcon: ImageVector by lazy {
    ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
        listOf("M5.5 4h3a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1-1.5 1.5h-3A1.5 1.5 0 0 1 4 8.5v-3A1.5 1.5 0 0 1 5.5 4z",
            "M15.5 4h3a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1-1.5 1.5h-3A1.5 1.5 0 0 1 14 8.5v-3A1.5 1.5 0 0 1 15.5 4z",
            "M5.5 14h3a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1-1.5 1.5h-3A1.5 1.5 0 0 1 4 18.5v-3A1.5 1.5 0 0 1 5.5 14z",
            "M15.5 14h3a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1-1.5 1.5h-3a1.5 1.5 0 0 1-1.5-1.5v-3a1.5 1.5 0 0 1 1.5-1.5z").forEach {
            addPath(androidx.compose.ui.graphics.vector.addPathNodes(it), stroke = androidx.compose.ui.graphics.SolidColor(Color.White), strokeLineWidth = 2f,
                strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round, strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round)
        }
    }.build()
}

/**
 * The row of category pills under the top bar: [groups] in the order given (the first one, "À la une" or "Mes
 * favoris", then the ones put first, then the provider's order), and last "Toutes (N)", which opens the grid of
 * every category. The focus arriving on a pill picks it ([onFocusGroup], the screen waits a beat before changing the
 * list); OK goes down into the list ([onEnter]).
 *
 * From outside the row only the selected pill can take the focus ([focus] sits on it), so Up from the list comes
 * back to it and not to whichever pill happens to be above.
 */
@Composable
fun CategoryRow(
    groups: List<String>, selected: String, starred: Set<String>, total: Int,
    onFocusGroup: (String) -> Unit, onEnter: () -> Unit, onAll: () -> Unit, focus: FocusRequester,
    modifier: Modifier = Modifier, label: (String) -> String = ::groupLabel,
) {
    var inside by remember { mutableStateOf(false) }
    val state = rememberLazyListState()
    // The selected pill stays on screen while the focus is elsewhere, so Up from the list always finds it.
    LaunchedEffect(selected, groups, inside) {
        if (inside) return@LaunchedEffect
        val i = groups.indexOf(selected)
        if (i >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == i }) state.scrollToItem(i)
    }
    Pivot(0f, 4.dp) {
        LazyRow(
            modifier.fillMaxWidth().onFocusChanged { if (inside != it.hasFocus) FocusLog.d("pills hasFocus=${it.hasFocus}"); inside = it.hasFocus }
                // Down goes into the list, like OK, wherever the list starts on screen (it used to land on whatever
                // happened to sit under the pill, such as the sort buttons on the right).
                .onPreviewKeyEvent {
                    if (it.key != Key.DirectionDown) return@onPreviewKeyEvent false
                    if (it.type == KeyEventType.KeyDown) { FocusLog.d("pills: Down -> list"); onEnter() }
                    true
                }
                .focusGroup(),
            state = state, horizontalArrangement = Arrangement.spacedBy(7.5.dp), verticalAlignment = Alignment.CenterVertically,
            contentPadding = PaddingValues(vertical = 4.dp, horizontal = 2.dp),
        ) {
            itemsIndexed(groups) { _, g ->
                val here = g == selected
                FocusRow(
                    onClick = onEnter, onFocus = { onFocusGroup(g) }, shape = CircleShape,
                    idle = if (here) Hopla.AccentSoft else Hopla.Chip,
                    modifier = (if (here) Modifier.focusRequester(focus) else Modifier).focusProperties { canFocus = here || inside }.height(33.dp),
                ) { f ->
                    val star = g in starred
                    if (star) Icon(Icons.Star, null, Modifier.padding(start = 14.dp).size(11.dp), tint = if (f) Hopla.OnAccent else Hopla.Accent)
                    Text(label(g), Modifier.padding(start = if (star) 6.dp else 15.dp, end = 15.dp),
                        color = if (f) Hopla.OnAccent else if (here) Hopla.Accent else Hopla.Text,
                        fontFamily = Hopla.Body, fontWeight = if (f || here) FontWeight.Bold else FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
                }
            }
            item {
                FocusRow(
                    onClick = onAll, shape = CircleShape,
                    modifier = Modifier.focusProperties { canFocus = inside }.height(33.dp).border(1.5.dp, Color.White.copy(alpha = 0.28f), CircleShape),
                ) { f ->
                    Icon(GridIcon, null, Modifier.padding(start = 13.dp).size(12.dp), tint = if (f) Hopla.OnAccent else Hopla.Text)
                    Text("Toutes ($total)", Modifier.padding(start = 6.dp, end = 14.dp), color = if (f) Hopla.OnAccent else Hopla.Text,
                        fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                }
            }
        }
    }
}

/**
 * Every category of a section at once, as big tiles: the ones put first on top, then the rest from A to Z. The band
 * at the bottom says what the tile under the remote holds and carries its two actions, Ouvrir and Mettre en premier,
 * so nothing hides behind a long press.
 *
 * [counts]: each category with its number of titles, in the provider's order. [unit]: "films", "séries", "chaînes".
 */
@Composable
fun AllCategories(
    title: String, unit: String, back: String, counts: List<Pair<String, Int>>, pinned: Set<String>, start: String?,
    onOpen: (String) -> Unit, onPin: (String) -> Unit, onBack: (String?) -> Unit,
) {
    HideTopBar()
    val first = pinned.let { p -> counts.filter { it.first in p } }
    val az = remember(counts, pinned) { counts.filter { it.first !in pinned }.sortedBy { searchKey(groupLabel(it.first)) } }
    var current by remember { mutableStateOf(start?.takeIf { s -> counts.any { it.first == s } } ?: (first + az).firstOrNull()?.first) }
    val landing = remember { FocusRequester() }
    LaunchedEffect(Unit) { landing.focusSoon() }
    val landOn = current

    Column(
        Modifier.fillMaxSize().background(Hopla.Ground)
            .onKeyEvent {
                if (it.key != Key.Back) return@onKeyEvent false
                if (it.type == KeyEventType.KeyUp) onBack(current)
                true
            }
            .padding(start = 42.dp, end = 42.dp, top = 27.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            Text(title, color = Hopla.Text, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp)
            Text("${counts.size} catégories, de A à Z", Modifier.padding(top = 6.dp), color = Hopla.TextDim, fontFamily = Hopla.Body, fontSize = 14.sp)
            Spacer(Modifier.weight(1f))
            FocusRow(onClick = { onBack(current) }, shape = CircleShape, idle = Hopla.Chip, modifier = Modifier.height(33.dp)) { f ->
                Icon(Icons.Chevron, null, Modifier.padding(start = 13.dp).size(13.dp).rotate(90f), tint = if (f) Hopla.OnAccent else Hopla.Text)
                Text(back, Modifier.padding(start = 6.dp, end = 15.dp), color = if (f) Hopla.OnAccent else Hopla.Text,
                    fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Pivot(0.3f) {
                LazyVerticalGrid(
                    GridCells.Fixed(4), Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.spacedBy(9.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp, start = 2.dp, end = 2.dp),
                ) {
                    if (first.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) { GridHeading("En premier", Hopla.Accent) }
                        items(first) { (g, n) -> CategoryTile(g, n, true, g == landOn, landing, onFocus = { current = g }, onOpen = { onOpen(g) }, onPin = { onPin(g) }) }
                        item(span = { GridItemSpan(maxLineSpan) }) { GridHeading("De A à Z", Hopla.TextDim) }
                    }
                    items(az) { (g, n) -> CategoryTile(g, n, false, g == landOn, landing, onFocus = { current = g }, onOpen = { onOpen(g) }, onPin = { onPin(g) }) }
                }
            }
        }
        // What the tile under the remote holds, and what can be done with it.
        val c = current
        if (c != null) Row(
            Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(15.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(groupLabel(c), color = Hopla.Text, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            Text("· ${count(counts.firstOrNull { it.first == c }?.second ?: 0)} $unit", color = Hopla.TextDim, fontFamily = Hopla.Body, fontSize = 14.sp, maxLines = 1)
            Spacer(Modifier.weight(1f))
            ActionPill(Icons.Play, "Ouvrir", { onOpen(c) }, primary = true)
            ActionPill(Icons.Star, if (c in pinned) "Retirer du début" else "Mettre en premier", { onPin(c) }, engaged = c in pinned)
        }
    }
}

@Composable
private fun GridHeading(text: String, color: Color) {
    Text(text, Modifier.padding(top = 4.dp), color = color, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
}

@Composable
private fun CategoryTile(
    g: String, n: Int, first: Boolean, land: Boolean, landing: FocusRequester,
    onFocus: () -> Unit, onOpen: () -> Unit, onPin: () -> Unit,
) {
    FocusRow(
        onClick = onOpen, onFocus = onFocus, shape = RoundedCornerShape(12.dp),
        idle = if (first) Hopla.Accent.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.07f),
        // A long OK still puts it first, as a shortcut: the band below has the button.
        modifier = (if (land) Modifier.focusRequester(landing) else Modifier).then(favoriteKeys(onPin)).fillMaxWidth().height(48.dp),
    ) { f ->
        if (first) Icon(Icons.Star, null, Modifier.padding(start = 15.dp).size(12.dp), tint = if (f) Hopla.OnAccent else Hopla.Accent)
        Text(groupLabel(g), Modifier.weight(1f).padding(start = if (first) 7.dp else 15.dp, end = 8.dp), color = if (f) Hopla.OnAccent else Hopla.Text,
            fontFamily = Hopla.Body, fontWeight = if (f || first) FontWeight.Bold else FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(count(n), Modifier.padding(end = 15.dp), color = if (f) Hopla.OnAccentDim else Hopla.TextDim, fontFamily = Hopla.Body, fontSize = 12.sp, maxLines = 1)
    }
}
