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
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.launch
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

    /** [content] in the app's frame, in remote-control mode, on a clock the test moves by hand. */
    @OptIn(ExperimentalComposeUiApi::class)
    private fun show(content: @Composable () -> Unit) {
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
    }

    /**
     * What has the focus after [keys]: its text (merged, so a tab reads as its label), or "no label". Only for the
     * home screen, where nothing under the focus is worked out in the background; the others use [walk].
     */
    @OptIn(ExperimentalTestApi::class)
    private fun focusedAfter(keys: List<Key>, content: @Composable () -> Unit): String {
        show(content)
        keys.forEach { k ->
            rule.onRoot().performKeyInput { pressKey(k) }
            rule.mainClock.advanceTimeBy(1_000)
        }
        rule.mainClock.advanceTimeBy(1_000)
        return focused()
    }

    /**
     * Presses each key and waits for the focus to reach the text beside it before pressing the next, as someone
     * looking at the screen does. The lists come from background threads, so how long that takes depends on the
     * machine: with a fixed pause, a busy CI server pressed the next key before the posters were there, and the
     * v0.9 release failed on it. [start] has the focus first; [ready] must be on screen too before the first key.
     * [slowBefore]: the background threads are kept busy for a second from that step on (0 is the first key).
     */
    @OptIn(ExperimentalTestApi::class)
    private fun walk(start: String, ready: String, vararg steps: Pair<Key, String>, slowBefore: Int = -1, content: @Composable () -> Unit) {
        val route = mutableListOf<String>()
        show(content)
        await("at start, focus on \"$start\" with \"$ready\" on screen", route) {
            focused().contains(start) && rule.onAllNodes(hasText(ready, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        route += "start: ${focused()}"
        steps.forEachIndexed { i, (key, expected) ->
            if (i == slowBefore) keepBackgroundBusy(1_000)
            rule.onRoot().performKeyInput { pressKey(key) }
            await("step ${i + 1}, focus on \"$expected\"", route) { focused().contains(expected) }
            route += "${i + 1}: ${focused()}"
        }
        // Reached is not enough: nothing may take the focus away afterwards.
        rule.mainClock.advanceTimeBy(1_000)
        val expected = steps.lastOrNull()?.second ?: start
        assertTrue("The focus did not stay on \"$expected\": ${focused()}; route: $route", focused().contains(expected))
    }

    /** Lets the clock and the background threads run until [done], for ten real seconds at most. */
    private fun await(what: String, route: List<String>, done: () -> Boolean) {
        val limit = System.nanoTime() + 10_000_000_000L
        while (!done()) {
            assertTrue("Never got there: $what; focus: ${focused()}; route: $route", System.nanoTime() < limit)
            Thread.sleep(20)
            rule.mainClock.advanceTimeBy(50)
        }
    }

    /** Every thread the screens compute their lists on sleeps for [ms]: a small, busy machine. */
    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
    private fun keepBackgroundBusy(ms: Long) = repeat(maxOf(2, Runtime.getRuntime().availableProcessors())) {
        kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.Default) { Thread.sleep(ms) }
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

    // Poster titles read "Film 0", "Film 1"…; "Film " with its space is never the "Films" tab.
    private fun walkFilms(vararg steps: Pair<Key, String>, slowBefore: Int = -1) =
        walk("Film ", "Comédie", *steps, slowBefore = slowBefore) { films() }

    private fun walkTele(vararg steps: Pair<Key, String>) = walk("Chaîne 3", "Sport", *steps) {
        WithTopBar(nav(Section.LIVE)) { LiveScreen(ExoPlayer.Builder(context).build(), channels, prefs, History(prefs), Epg.EMPTY, now, channels[3]) }
    }

    @Test fun filmsUpReachesThePills() = walkFilms(Key.DirectionUp to "À la une")

    @Test fun filmsUpTwiceReachesFilms() = walkFilms(Key.DirectionUp to "À la une", Key.DirectionUp to "Films")

    @Test fun pillsGoAcrossCategories() = walkFilms(Key.DirectionUp to "À la une", Key.DirectionRight to "Comédie")

    @Test fun teleOpensOnTheCurrentChannelCard() = walkTele()

    @Test fun teleBackReachesTheBar() = walkTele(Key.Back to "Télé")

    /** Pick a category on the pills, then Down: the posters of that category, not the bar or the pills again. */
    @Test fun filmsCategoryThenDownReachesPosters() =
        walkFilms(Key.DirectionUp to "À la une", Key.DirectionRight to "Comédie", Key.DirectionDown to "Film ")

    @Test fun filmsCategoryThenDownTwiceReachesPosters() =
        walkFilms(Key.DirectionUp to "À la une", Key.DirectionRight to "Comédie", Key.DirectionDown to "Film ", Key.DirectionDown to "Film ")

    /** Same on a 720p TV with the system's large text. */
    @Config(qualifiers = "w853dp-h480dp-land-hdpi")
    @Test fun filmsCategoryThenDownOnASmallScreenWithBigText() =
        walk("Film ", "Comédie", Key.DirectionUp to "À la une", Key.DirectionRight to "Comédie", Key.DirectionDown to "Film ") {
            val d = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, 1.3f)) { films() }
        }

    /** In a category, back up from the posters: the sort buttons, then the pill of that category. */
    private val thereAndBack = arrayOf(Key.DirectionUp to "À la une", Key.DirectionRight to "Comédie", Key.DirectionDown to "Film ",
        Key.DirectionUp to "Ajout récent", Key.DirectionUp to "Comédie")

    @Test fun filmsCategoryPostersBackUpToThePill() = walkFilms(*thereAndBack)

    /** The same while the category's posters are slow to come, as on the server that failed the v0.9 release. */
    @Test fun filmsCategoryPostersBackUpToThePillOnASlowMachine() = walkFilms(*thereAndBack, slowBefore = 1)

    @Test fun filmsCategoryThenOkReachesPosters() =
        walkFilms(Key.DirectionUp to "À la une", Key.DirectionRight to "Comédie", Key.DirectionCenter to "Film ")

    @Test fun teleCategoryThenDownReachesCards() =
        walkTele(Key.DirectionUp to "Toutes les chaînes", Key.DirectionRight to "France", Key.DirectionDown to "Chaîne ")

    @Test fun backTwiceFromFilmsGoesHome() {
        walkFilms(Key.Back to "Films", Key.Back to "Films")
        assertEquals(listOf(Section.HOME), went)
    }
}
