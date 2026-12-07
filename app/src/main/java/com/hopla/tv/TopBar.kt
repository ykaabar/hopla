package com.hopla.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Where the household can go from the top bar. */
class Nav(
    val current: Section, val sections: List<Section>, val go: (Section) -> Unit, val settings: () -> Unit, val refresh: () -> Unit = {},
    /** Opens the category manager (hide categories, parental code). */
    val categories: () -> Unit = {},
    /** The Xtream subscription, shown in Réglages (null for a plain M3U). */
    val account: Account? = null,
    /** Label and action of "Mettre à jour Hopla" when a newer version is published, else null. */
    val update: Pair<String, () -> Unit>? = null,
)

/** What last had the focus in the screen under the top bar, so Down from the bar goes back there. */
class FocusMemory { var last: FocusRequester? = null }

val LocalFocusMemory = androidx.compose.runtime.staticCompositionLocalOf<FocusMemory?> { null }

/** Put on anything that can take the focus in a screen: when it has it, [FocusMemory] keeps a way back to it. */
@Composable
fun Modifier.remembered(): Modifier {
    val memory = LocalFocusMemory.current ?: return this
    val me = remember { FocusRequester() }
    androidx.compose.runtime.DisposableEffect(me) { onDispose { if (memory.last === me) memory.last = null } }
    return this.focusRequester(me).onFocusChanged { if (it.isFocused) memory.last = me }
}

/** Room the top bar takes above a screen's content (the bar itself floats over the screen). */
val BarSpace = 70.dp

/**
 * A main screen under the top bar. Up from the content's first row reaches the bar (on the current tab, the only
 * tab that can take the focus from outside), Down from the bar goes back where the household was, and Back from the
 * content goes to the bar.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun WithTopBar(nav: Nav, modifier: Modifier = Modifier, scrim: Boolean = false, content: @Composable () -> Unit) {
    val tab = remember { FocusRequester() }
    val body = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val bar = remember { BarState() }
    val memory = remember { FocusMemory() }
    Box(modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize()
                .onKeyEvent {
                    // Reached only when nothing in the content used Back itself.
                    if (it.key != Key.Back) return@onKeyEvent false
                    if (it.type == KeyEventType.KeyUp) { FocusLog.d("content: Back -> bar"); tab.requestFocus() }
                    true
                }
                // A plain group: a focus restorer here took over every focus request inside the screen (OK on a
                // pill landed on the last poster instead of the pill). Down from the bar uses [FocusMemory] instead.
                .focusRequester(body).focusGroup(),
        ) { androidx.compose.runtime.CompositionLocalProvider(LocalFocusMemory provides memory) { ProvideBar(bar, content) } }
        LaunchedEffect(bar.focusTab) { if (bar.focusTab > 0) tab.focusSoon() }
        // Down from the bar: back on what had the focus in the screen, else into the screen from the top.
        if (!bar.hidden) TopBar(nav, tab, toContent = {
            scope.launch {
                val back = memory.last
                val ok = back != null && runCatching { back.requestFocus() }.getOrDefault(false)
                FocusLog.d("bar: back to the content " + if (ok) "where it was" else "from the top")
                if (!ok) body.focusSoon()
            }
        }, scrim = scrim)
    }
}

/**
 * "hopla." on the left, every section as a tab, the settings and the time on the right. The current tab sits on a
 * soft saffron pill; the one under the remote fills with the accent, like everything else in the app. Focus on a tab
 * changes nothing by itself: OK does.
 */
@Composable
fun TopBar(nav: Nav, tab: FocusRequester, toContent: () -> Unit, modifier: Modifier = Modifier, scrim: Boolean = false) {
    var inside by remember { mutableStateOf(false) }
    val time by produceState(hhmm(System.currentTimeMillis())) {
        while (true) { value = hhmm(System.currentTimeMillis()); delay(10_000) }
    }
    Row(
        modifier.fillMaxWidth().padding(start = 36.dp, end = 36.dp, top = 21.dp)
            .onFocusChanged { if (inside != it.hasFocus) FocusLog.d("bar hasFocus=${it.hasFocus}"); inside = it.hasFocus }
            .onKeyEvent {
                when (it.key) {
                    // Down goes back to the content where it was, never to whatever happens to sit under the tab.
                    Key.DirectionDown -> { if (it.type == KeyEventType.KeyDown) { FocusLog.d("bar: Down -> content"); toContent() }; true }
                    // Back from the bar goes home; on the home screen it is left to the "press twice to quit".
                    Key.Back -> if (nav.current == Section.HOME) false else { if (it.type == KeyEventType.KeyUp) nav.go(Section.HOME); true }
                    else -> false
                }
            }
            .focusGroup(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(21.dp),
    ) {
        Row {
            Text("hopla", color = Hopla.Text, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 22.5.sp)
            Text(".", color = Hopla.Accent, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 22.5.sp)
        }
        Row(
            Modifier.clip(CircleShape).background(if (scrim || nav.current == Section.LIVE) Hopla.Ground.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.07f)).padding(4.5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.5.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            nav.sections.forEach { sec ->
                val here = sec == nav.current
                FocusRow(
                    onClick = { if (here) toContent() else nav.go(sec) }, shape = CircleShape,
                    idle = if (here) Hopla.AccentSoft else Color.Transparent,
                    // From outside the bar only the current tab can take the focus, so Up from anywhere in the content
                    // lands on it. Once the bar has the focus, every tab is one press away.
                    modifier = (if (here) Modifier.focusRequester(tab) else Modifier)
                        .then(if (FocusLog.on && here) Modifier.onFocusChanged { s -> if (s.isFocused) FocusLog.trace("tab ${sec.label} focused") } else Modifier)
                        .focusProperties { canFocus = here || inside }.height(31.dp),
                ) { f ->
                    if (sec == Section.SEARCH) Icon(Icons.Search, null, Modifier.padding(start = 12.dp).size(14.dp),
                        tint = if (f) Hopla.OnAccent else if (here) Hopla.Accent else Hopla.Text)
                    Text(sec.label, Modifier.padding(start = if (sec == Section.SEARCH) 6.dp else 15.dp, end = 15.dp),
                        color = if (f) Hopla.OnAccent else if (here) Hopla.Accent else Hopla.Text,
                        fontFamily = Hopla.Body, fontWeight = if (f || here) FontWeight.Bold else FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        FocusRow(onClick = nav.settings, shape = CircleShape, idle = Color.White.copy(alpha = 0.07f),
            modifier = Modifier.focusProperties { canFocus = inside }.size(36.dp)) { f ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.Settings, "Réglages", Modifier.size(18.dp), tint = if (f) Hopla.OnAccent else Hopla.Text)
                // A new version waits in Réglages: a saffron dot on the gear, never a pop-up.
                if (nav.update != null) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(8.dp).clip(CircleShape).background(if (f) Hopla.OnAccent else Hopla.Accent))
            }
        }
        Text(time, Modifier.width(48.dp), color = Hopla.TextDim, fontFamily = Hopla.Body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
    }
}
