package com.hopla.tv

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusGroup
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The top bar: Up from the content lands on the current tab, Down goes back, Back goes to the bar and then home.
 * Runs in remote-control (keyboard) input mode, as on a Fire TV: in touch mode the tabs cannot take focus at all.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-hdpi")
class TopBarFocusTest {
    @get:Rule val rule = createComposeRule()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val prefs get() = context.getSharedPreferences("bar", Context.MODE_PRIVATE)
    private val now = System.currentTimeMillis()

    private val channels = List(12) { Channel("Chaîne $it", if (it < 6) "France" else "Sport", "http://127.0.0.1:9/live/$it.ts", "", "c$it") }
    private val movies = List(30) { Movie("$it", "Film $it", if (it % 2 == 0) "Comédie" else "Drame", "", "http://127.0.0.1:9/movie/$it.mkv", now - it, "7.0", 2020) }
    private val catalog = Catalog(channels, movies, emptyList())
    private val went = mutableListOf<Section>()
    private fun nav(current: Section) = Nav(current, listOf(Section.HOME, Section.LIVE, Section.GUIDE, Section.MOVIES, Section.SHOWS), go = { went += it }, settings = {})

    /** MainActivity's frame around every screen (kept in step with it). */
    @OptIn(ExperimentalComposeUiApi::class)
    private fun appFrame(r: androidx.compose.ui.focus.FocusRequester): Modifier =
        Modifier.focusRequester(r).focusGroup()

    /** What has the focus after [keys]: its text (merged, so a tab reads as its label), or "no label". */
    @OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
    private fun focusedAfter(
        keys: List<Key>,
        onStep: (Key, String) -> Unit = { _, _ -> },
        content: @Composable () -> Unit,
    ): String {
        // The focus diary, printed with the test's output: who moved the focus where.
        FocusLog.on = true
        org.robolectric.shadows.ShadowLog.stream = System.out
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val modes = LocalInputModeManager.current
            SideEffect { modes.requestInputMode(InputMode.Keyboard) }
            // The same frame as MainActivity's App around the screens, so the focus behaves as in the real app.
            val app = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
            Box(Modifier.fillMaxSize().background(Hopla.Ground)) {
                Box(Modifier.fillMaxSize().then(appFrame(app))) { content() }
            }
        }
        rule.mainClock.advanceTimeBy(1_500)
        keys.forEach { k ->
            rule.onRoot().performKeyInput { pressKey(k) }
            rule.mainClock.advanceTimeBy(600)
            // Lists are worked out on background threads: give them real time, then a frame.
            Thread.sleep(300)
            rule.mainClock.advanceTimeBy(400)
            val label = focused()
            println("TRACE after $k: $label")
            onStep(k, label)
        }
        rule.mainClock.advanceTimeBy(1_000)
        return focused()
    }

    private fun focused(): String {
        val nodes = rule.onAllNodes(isFocused()).fetchSemanticsNodes()
        return nodes.joinToString(" | ") { n ->
            val c = n.config
            listOfNotNull(
                c.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(),
                c.getOrNull(SemanticsProperties.Text)?.joinToString { it.text },
            ).joinToString(" ").ifBlank { "no label" }
        }.ifBlank { "nothing focused" }
    }

    @Composable private fun home() = WithTopBar(nav(Section.HOME)) {
        HomeScreen(ExoPlayer.Builder(context).build(), catalog, History(prefs), channels.withIndex().associate { it.value to it.index + 1 },
            Epg.EMPTY, now, PreviewSound.OFF, prefs, onChannel = {}, onPlay = {}, onMovie = {}, onShow = {})
    }

    @Composable private fun films() = WithTopBar(nav(Section.MOVIES)) {
        val tiles = movies.map { Tile("m:${it.id}", it.name, it.group, it.poster, it.added, 7.0, it.year) }
        VodHub(tiles, emptyList(), prefs, History(prefs), "gm:", "sortMovies", "Rechercher un film", spotOf = { null }) {}
    }

    @Test fun homeStartsInTheContent() {
        val focused = focusedAfter(emptyList()) { home() }
        println("FOCUS home at start: $focused")
        assertFalse("the bar took the first focus: $focused", focused.contains("Accueil"))
    }

    @Test fun homeUpReachesTheCurrentTab() {
        val focused = focusedAfter(listOf(Key.DirectionUp)) { home() }
        println("FOCUS home after Up: $focused")
        assertTrue("Up did not land on Accueil: $focused", focused.contains("Accueil"))
    }

    @Test fun homeBackReachesTheBar() {
        val focused = focusedAfter(listOf(Key.Back)) { home() }
        println("FOCUS home after Back: $focused")
        assertTrue("Back did not land on Accueil: $focused", focused.contains("Accueil"))
    }

    @Test fun downFromTheBarGoesBack() {
        val focused = focusedAfter(listOf(Key.DirectionUp, Key.DirectionDown)) { home() }
        println("FOCUS home after Up, Down: $focused")
        assertFalse("Down stayed in the bar: $focused", focused.contains("Accueil"))
        assertFalse("Down lost the focus: $focused", focused == "nothing focused")
    }

    @Test fun barMovesAcrossTabsWithoutSwitching() {
        val focused = focusedAfter(listOf(Key.DirectionUp, Key.DirectionRight)) { home() }
        println("FOCUS home after Up, Right: $focused")
        assertTrue("Right did not reach Télé: $focused", focused.contains("Télé"))
        assertTrue("focus alone switched section: $went", went.isEmpty())
    }

    @Test fun filmsUpReachesThePills() {
        val focused = focusedAfter(listOf(Key.DirectionUp)) { films() }
        println("FOCUS films after Up: $focused")
        assertTrue("Up did not land on the selected pill: $focused", focused.contains("À la une"))
    }

    @Test fun filmsUpTwiceReachesFilms() {
        val focused = focusedAfter(listOf(Key.DirectionUp, Key.DirectionUp)) { films() }
        println("FOCUS films after Up, Up: $focused")
        assertTrue("Up did not land on Films: $focused", focused.contains("Films"))
    }

    @Test fun pillsGoAcrossCategories() {
        val focused = focusedAfter(listOf(Key.DirectionUp, Key.DirectionRight)) { films() }
        println("FOCUS films after Up, Right: $focused")
        assertTrue("Right did not reach the next pill: $focused", focused.contains("Comédie"))
    }

    @Test fun teleOpensOnTheCurrentChannelCard() {
        val focused = focusedAfter(emptyList()) {
            WithTopBar(nav(Section.LIVE)) { LiveScreen(ExoPlayer.Builder(context).build(), channels, prefs, History(prefs), Epg.EMPTY, now, channels[3]) }
        }
        println("FOCUS télé at start: $focused")
        assertTrue("Télé did not start on its channel card: $focused", focused.contains("Chaîne 3"))
    }

    @Test fun teleBackReachesTheBar() {
        val focused = focusedAfter(listOf(Key.Back)) {
            WithTopBar(nav(Section.LIVE)) { LiveScreen(ExoPlayer.Builder(context).build(), channels, prefs, History(prefs), Epg.EMPTY, now, channels[3]) }
        }
        println("FOCUS télé after Back: $focused")
        assertTrue("Back did not land on Télé: $focused", focused.contains("Télé"))
    }

    /** Pick a category on the pills, then Down: the posters of that category, not the bar or the pills again. */
    @Test fun filmsCategoryThenDownReachesPosters() {
        val focused = focusedAfter(listOf(Key.DirectionUp, Key.DirectionRight, Key.DirectionDown)) { films() }
        println("FOCUS films after Up, Right, Down: $focused")
        assertTrue("Down from a category did not reach a poster: $focused", focused.contains("Film"))
    }

    @Test fun filmsCategoryThenDownTwiceReachesPosters() {
        val focused = focusedAfter(listOf(Key.DirectionUp, Key.DirectionRight, Key.DirectionDown, Key.DirectionDown)) { films() }
        assertTrue("Down twice from a category did not reach a poster: $focused", focused.contains("Film"))
    }

    /** Same on a 720p TV with the system's large text. */
    @Config(qualifiers = "w853dp-h480dp-land-hdpi")
    @Test fun filmsCategoryThenDownOnASmallScreenWithBigText() {
        val focused = focusedAfter(listOf(Key.DirectionUp, Key.DirectionRight, Key.DirectionDown)) {
            val d = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, 1.3f)) { films() }
        }
        assertTrue("small screen, big text: Down from a category did not reach a poster: $focused", focused.contains("Film"))
    }

    /** In a category, back up from the posters: the sort buttons, then the pill of that category. */
    @Test fun filmsCategoryPostersBackUpToThePill() {
        val keys = listOf(Key.DirectionUp, Key.DirectionRight, Key.DirectionDown, Key.DirectionUp, Key.DirectionUp)
        val trace = mutableListOf<String>()
        val finalFocus = focusedAfter(keys, onStep = { _, label -> trace += label }) { films() }
        // Check the whole route, not just its end. Film titles in this fixture start with "Film ".
        val expected = listOf("À la une", "Comédie", "Film ", "Ajout récent", "Comédie")
        val route = keys.zip(trace).joinToString(" → ") { (key, label) -> "$key: $label" }
        expected.forEachIndexed { index, label ->
            assertTrue(
                "Step ${index + 1} (${keys[index]}): expected $label; route: $route; settled: $finalFocus",
                trace.getOrNull(index)?.contains(label) == true,
            )
        }
        assertTrue("Focus did not stay on Comédie; route: $route; settled: $finalFocus", finalFocus.contains("Comédie"))
    }

    @Test fun filmsCategoryThenOkReachesPosters() {
        val focused = focusedAfter(listOf(Key.DirectionUp, Key.DirectionRight, Key.DirectionCenter)) { films() }
        println("FOCUS films after Up, Right, OK: $focused")
        assertTrue("OK on a category did not reach a poster: $focused", focused.contains("Film"))
    }

    @Test fun teleCategoryThenDownReachesCards() {
        val focused = focusedAfter(listOf(Key.DirectionUp, Key.DirectionRight, Key.DirectionDown)) {
            WithTopBar(nav(Section.LIVE)) { LiveScreen(ExoPlayer.Builder(context).build(), channels, prefs, History(prefs), Epg.EMPTY, now, channels[3]) }
        }
        println("FOCUS télé after Up, Right, Down: $focused")
        assertTrue("Down from a category did not reach a channel card: $focused", focused.contains("Chaîne"))
    }

    @Test fun backTwiceFromFilmsGoesHome() {
        focusedAfter(listOf(Key.Back, Key.Back)) { films() }
        assertEquals(listOf(Section.HOME), went)
    }
}
