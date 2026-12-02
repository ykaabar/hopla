package com.hopla.tv

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/**
 * The side menu must keep the focus once it opens. Runs in remote-control (keyboard) input mode, as on a Fire TV:
 * in the default touch mode the menu's rows cannot take focus at all, which hides the real behaviour.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-hdpi")
class MenuFocusTest {
    @get:Rule val rule = createComposeRule()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val prefs get() = context.getSharedPreferences("menu", Context.MODE_PRIVATE)
    private val now = System.currentTimeMillis()

    private val channels = List(12) { Channel("Chaîne $it", if (it < 6) "France" else "Sport", "http://127.0.0.1:9/live/$it.ts", "", "c$it") }
    private val movies = List(30) { Movie("$it", "Film $it", if (it % 2 == 0) "Comédie" else "Drame", "", "http://127.0.0.1:9/movie/$it.mkv", now - it, "7.0", 2020) }
    private val catalog = Catalog(channels, movies, emptyList())
    private val nav = Nav(Section.HOME, listOf(Section.HOME, Section.LIVE, Section.MOVIES), go = {}, settings = {})

    @OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
    private fun focusedAfter(keys: List<Key>, content: @Composable () -> Unit): String {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val modes = LocalInputModeManager.current
            SideEffect { modes.requestInputMode(InputMode.Keyboard) }
            Box(Modifier.fillMaxSize().background(Hopla.Ground)) { content() }
        }
        rule.mainClock.advanceTimeBy(1_500)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        keys.forEach { k ->
            rule.onRoot().performKeyInput { pressKey(k) }
            rule.mainClock.advanceTimeBy(600)
        }
        rule.mainClock.advanceTimeBy(2_000) // well past the menu's 150 ms fold check
        val nodes = rule.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
        return nodes.joinToString(" | ") { n ->
            val c = n.config
            listOfNotNull(
                c.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(),
                c.getOrNull(SemanticsProperties.Text)?.joinToString { it.text },
            ).joinToString(" ").ifBlank { "node ${n.id} (no label)" } + " @" + n.boundsInRoot
        }.ifBlank { "nothing focused" }
    }

    @Test fun homeLeftOpensMenuWithFocusInside() {
        val focused = focusedAfter(listOf(Key.DirectionLeft)) {
            HomeScreen(ExoPlayer.Builder(context).build(), catalog, History(prefs), channels.withIndex().associate { it.value to it.index + 1 },
                Epg.EMPTY, now, PreviewSound.OFF, nav, onChannel = {}, onPlay = {}, onMovie = {}, onShow = {})
        }
        println("FOCUS home after Left: $focused")
        assertTrue("focus left the menu: $focused", focused.contains("fromLTRB(4"))
    }

    @Test fun filmsLeftOpensMenuWithFocusInside() {
        val tiles = movies.map { Tile("m:${it.id}", it.name, it.group, it.poster, it.added, 7.0, it.year) }
        val focused = focusedAfter(listOf(Key.DirectionLeft)) {
            VodHub(tiles, emptyList(), prefs, History(prefs), "gm:", "sortMovies", "Rechercher un film", spotOf = { null },
                nav = Nav(Section.MOVIES, listOf(Section.HOME, Section.LIVE, Section.MOVIES), go = {}, settings = {})) {}
        }
        println("FOCUS films after Left: $focused")
        assertTrue("focus left the menu: $focused", focused.contains("fromLTRB(4"))
    }
}
