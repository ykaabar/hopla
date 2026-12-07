package com.hopla.tv

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.io.File

/**
 * Pictures of every screen at TV size (960x540 dp), with a made-up household's playlist. Not a check: CI prints
 * them in its log so the screens can be looked at without a Fire TV. Run: ./gradlew testDebugUnitTest --tests '*ScreenshotTest*'
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-hdpi")
class ScreenshotTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val prefs get() = context.getSharedPreferences("shots", Context.MODE_PRIVATE)
    private val now = System.currentTimeMillis()
    private val hour = 3_600_000L

    private val channels = listOf(
        "France 2" to "France", "France 3" to "France", "Arte" to "France", "TV5 Monde" to "France", "M6" to "France",
        "France Info" to "Info", "LCI" to "Info", "Euronews" to "Info",
        "Alsace 20" to "Régions", "Mosaik Cristal" to "Régions", "BFM Alsace" to "Régions",
        "L'Équipe" to "Sport", "Eurosport 1" to "Sport", "beIN Sports 1" to "Sport",
        "Gulli" to "Enfants", "Piwi+" to "Enfants", "Canal J" to "Enfants",
        "Late Night" to "XXX | ADULTES",
    ).mapIndexed { i, (n, g) -> Channel(n, g, "http://127.0.0.1:9/live/$i.ts", "", "ch$i") }

    private val movies = listOf(
        "Le Grand Voyage", "Les Vendanges", "La Route des Crêtes", "Nuit à Colmar", "Le Dernier Hiver", "Brume sur le Rhin",
        "Les Cigognes", "Retour à Riquewihr", "Un été à Kaysersberg", "La Petite Venise", "L'Horloger", "Mont Sainte-Odile",
    ).mapIndexed { i, n ->
        Movie("$i", "FR - $n (${2015 + i % 10})", if (i % 3 == 0) "Comédie" else if (i % 3 == 1) "Drame" else "Policier", "",
            "http://127.0.0.1:9/movie/$i.mkv", now - i * 86_400_000L, "${6 + i % 4}.${i % 10}", 2015 + i % 10)
    }

    private val shows = listOf("Les Winstub", "Strasbourg Police", "Le Vignoble").mapIndexed { i, n ->
        Show("$i", n, "Séries FR", "", "Une série au cœur de l'Alsace.", "7.5", now - i * 86_400_000L, 2022)
    }

    private val catalog = Catalog(channels, movies, shows)
    private val epg = Epg(channels.associate { ch ->
        ch.epgId to listOf(
            Programme(now - hour / 2, now + hour / 2, "Le journal de ${ch.name}", "Les nouvelles du jour."),
            Programme(now + hour / 2, now + 2 * hour, "Soirée spéciale", ""),
        )
    })
    private fun navAt(current: Section = Section.HOME) = Nav(current, Section.entries.toList(), go = {}, settings = {},
        account = Account(now + 5 * 86_400_000L, 2, false))
    private val nav get() = navAt()

    @OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
    private fun shot(name: String, keys: List<Key> = emptyList(), idleFirst: Boolean = false, content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            // Remote-control input mode, as on a TV: in touch mode nothing shows the focus.
            val modes = LocalInputModeManager.current
            SideEffect { modes.requestInputMode(InputMode.Keyboard) }
            Box(Modifier.fillMaxSize().background(Hopla.Ground)) { content() }
        }
        rule.mainClock.advanceTimeBy(1_500)
        // Screens that time themselves (the Télé bandeau) read the Android clock, which the Compose clock does not move.
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        if (idleFirst) {
            // Nobody touches the remote for a while: the Télé bandeau fades.
            ShadowSystemClock.advanceBy(Duration.ofSeconds(6))
            rule.mainClock.advanceTimeBy(1_500)
        }
        keys.forEach { k ->
            rule.onRoot().performKeyInput { pressKey(k) }
            rule.mainClock.advanceTimeBy(600)
        }
        rule.mainClock.advanceTimeBy(1_000)
        // Lists are worked out on background threads: give them a moment of real time, then a frame to show up.
        Thread.sleep(400)
        rule.mainClock.advanceTimeBy(500)
        File("build/shots").mkdirs()
        rule.onRoot().captureRoboImage("build/shots/$name.png")
    }

    private fun player() = ExoPlayer.Builder(context).build()

    @Composable private fun homeScreen() {
        val v = catalog.visible(GroupFilter())
        WithTopBar(nav) {
            HomeScreen(player(), v, History(prefs), v.live.withIndex().associate { it.value to it.index + 1 }, epg, now, PreviewSound.OFF, prefs,
                onChannel = {}, onPlay = {}, onMovie = {}, onShow = {})
        }
    }

    @Test fun home() = shot("01-accueil") { homeScreen() }

    /** Up from the first row: the top bar, on the current tab. */
    @Test fun homeBar() = shot("02-accueil-barre", listOf(Key.DirectionUp)) { homeScreen() }

    /** Télé as it opens: the channel full screen, the bandeau over it (bar, what is on, pills, channel cards). */
    @Test fun live() = shot("03-tele-bandeau") {
        WithTopBar(navAt(Section.LIVE)) {
            LiveScreen(player(), catalog.visible(GroupFilter()).live, prefs, History(prefs), epg, now, null)
        }
    }

    /** Back with the bandeau hidden: the bandeau comes back, the focus on the top bar. */
    @Test fun liveBack() = shot("03b-tele-retour", listOf(Key.Back), idleFirst = true) {
        WithTopBar(navAt(Section.LIVE)) {
            LiveScreen(player(), catalog.visible(GroupFilter()).live, prefs, History(prefs), epg, now, null)
        }
    }

    @Test fun films() = shot("04-films") {
        val tiles = movies.map { Tile("m:${it.id}", it.name, it.group, it.poster, it.added, it.rating.toDouble(), it.year) }
        WithTopBar(navAt(Section.MOVIES)) {
            VodHub(tiles, tiles.take(2).map { it.copy(progress = 0.4f) }, prefs, History(prefs), "gm:", "sortMovies", "Rechercher un film",
                spotOf = { Spot("", "Un voyage à travers l'Alsace, de Strasbourg à Mulhouse.", "Comédie", "1 h 52") }) {}
        }
    }

    /** Up from the posters: the category pills, then "Toutes (N)" at the end of the row. */
    @Test fun filmsPills() = shot("04b-films-pastilles", listOf(Key.DirectionUp, Key.DirectionRight)) {
        val tiles = movies.map { Tile("m:${it.id}", it.name, it.group, it.poster, it.added, it.rating.toDouble(), it.year) }
        WithTopBar(navAt(Section.MOVIES)) {
            VodHub(tiles, emptyList(), prefs, History(prefs), "gm:", "sortMovies", "Rechercher un film",
                spotOf = { Spot("", "Un voyage à travers l'Alsace, de Strasbourg à Mulhouse.", "Comédie", "1 h 52") }) {}
        }
    }

    /** A 720p TV with the system's large text, after picking a category and pressing Down: the posters must be there. */
    @Config(qualifiers = "w853dp-h480dp-land-hdpi")
    @Test fun filmsSmallScreenBigText() = shot("04d-films-petit-ecran", listOf(Key.DirectionUp, Key.DirectionRight, Key.DirectionDown)) {
        val tiles = movies.map { Tile("m:${it.id}", it.name, it.group, it.poster, it.added, it.rating.toDouble(), it.year) }
        val d = androidx.compose.ui.platform.LocalDensity.current
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, 1.3f)) {
            WithTopBar(navAt(Section.MOVIES)) {
                VodHub(tiles, emptyList(), prefs, History(prefs), "gm:", "sortMovies", "Rechercher un film",
                    spotOf = { Spot("", "Un voyage à travers l'Alsace, de Strasbourg à Mulhouse, et retour par les Vosges.", "Comédie", "1 h 52") }) {}
            }
        }
    }

    @Test fun allCategories() = shot("04c-toutes-categories", listOf(Key.DirectionRight)) {
        val groups = listOf("Comédie" to 1204, "Drame" to 3027, "Policier" to 1117, "Action" to 2310, "Animation" to 742, "Aventure" to 915,
            "Documentaire" to 388, "Films de Noël" to 164, "Science-fiction" to 672, "Thriller" to 1498, "VOSTFR" to 2051, "Western" to 203, "Enfants" to 486)
        WithTopBar(navAt(Section.MOVIES)) {
            AllCategories("Catégories de films", "films", "Retour aux films", groups, setOf("Comédie", "Enfants"), null, onOpen = {}, onPin = {}, onBack = {})
        }
    }

    @Test fun myList() = shot("17-ma-liste") {
        val h = History(prefs)
        listOf("m:0", "m:3", "s:1", "c:${channels[8].url}", "c:${channels[0].url}").forEach { h.toggleFavorite(it) }
        WithTopBar(navAt(Section.MY_LIST)) {
            MyListScreen(catalog.visible(GroupFilter()), h, channels.withIndex().associate { it.value to it.index + 1 }, epg, now, {}, {}, {})
        }
    }

    @Test fun search() = shot("18-chercher") {
        WithTopBar(navAt(Section.SEARCH)) {
            SearchPage(catalog.visible(GroupFilter()), channels.withIndex().associate { it.value to it.index + 1 }, {}, {}, {})
        }
    }

    @Test fun reglages() = shot("19-reglages") {
        SettingsPage(Nav(Section.HOME, Section.entries.toList(), go = {}, settings = {}, account = Account(now + 40 * 86_400_000L, 2, false),
            update = "Mettre à jour Hopla (v0.9)" to {}), onConnection = {}, onBack = {})
    }

    @Test fun movie() = shot("05-film") {
        val sequels = listOf(Movie("90", "FR - Le Grand Voyage 2 (2024)", "Drame", "", "http://127.0.0.1:9/movie/90.mkv", now, "7.1", 2024),
            Movie("91", "FR - Le Grand Voyage : Le Retour (2026)", "Drame", "", "http://127.0.0.1:9/movie/91.mkv", now, "6.4", 2026))
        MovieDetail(movies[0], Source("http://127.0.0.1:9/player_api.php?username=a&password=b", context.cacheDir), History(prefs), movies + sequels) { _, _ -> }
    }

    @Test fun categories() = shot("06-categories") { CategoriesScreen(catalog, prefs, GroupFilter()) {} }

    @Test fun pin() = shot("07-code") {
        prefs.setPin("1234")
        CategoriesScreen(catalog, prefs, GroupFilter()) {}
    }

    @Test fun setup() = shot("08-connexion") { SetupScreen("", {}, null, PreviewSound.OFF, {}) {} }

    @Test fun settings() = shot("09-parametres") {
        SetupScreen("http://panel.tv:8080/player_api.php?username=famille&password=secret", {}, null, PreviewSound.DELAYED, {},
            account = Account(now + 40 * 86_400_000L, 2, false)) {}
    }

    @Test fun problem() = shot("10-probleme") {
        Problem("Serveur introuvable\nVérifie l'adresse et le port, par exemple monserveur.com:8080.", {}, {})
    }

    @Test fun loading() = shot("11-chargement") { Loading(0.42f to "Téléchargement des films…") }

    /** A fuller evening for the guide: programmes of uneven length over four hours. */
    private val evening = Epg(channels.withIndex().associate { (i, ch) ->
        val names = listOf("Journal", "Météo", "Le grand match", "Documentaire", "Série inédite", "Magazine", "Film du soir", "Talk-show")
        var t = halfHour(now) - (i % 3) * 10 * 60_000L
        ch.epgId to List(6) { k ->
            val len = listOf(20, 35, 50, 90, 25, 60)[(i + k) % 6] * 60_000L
            Programme(t, t + len, names[(i * 3 + k) % names.size], "Une soirée en direct, avec les invités du jour.").also { t += len }
        }
    })

    @Test fun guide() = shot("12-guide") {
        WithTopBar(navAt(Section.GUIDE)) {
            GuideScreen(player(), catalog.visible(GroupFilter()).live, channels.withIndex().associate { it.value to it.index + 1 }, History(prefs), evening, now,
                PreviewSound.OFF) {}
        }
    }

    @Test fun guideAhead() = shot("13-guide-plus-tard", listOf(Key.DirectionDown, Key.DirectionRight, Key.DirectionRight, Key.DirectionRight)) {
        WithTopBar(navAt(Section.GUIDE)) {
            GuideScreen(player(), catalog.visible(GroupFilter()).live, channels.withIndex().associate { it.value to it.index + 1 }, History(prefs), evening, now,
                PreviewSound.OFF) {}
        }
    }

    /** The bandeau has faded; Down changes channel (the cards above and below name the neighbours). */
    @Test fun liveFull() = shot("14-plein-ecran", listOf(Key.DirectionDown), idleFirst = true) {
        WithTopBar(navAt(Section.LIVE)) {
            LiveScreen(player(), catalog.visible(GroupFilter()).live, prefs, History(prefs), epg, now, channels[2])
        }
    }

    @Test fun screensaver() = shot("15-veille") {
        Screensaver(movies.take(3).map { Showcase(it.title, "", it) }) {}
    }

    @Test fun reminder() = shot("16-rappel") {
        Box(Modifier.fillMaxSize()) {
            ReminderBanner(Reminder("x", "beIN Sports 1", "Le grand match", now + 60_000), "", {}, {}, Modifier.align(Alignment.TopEnd).padding(24.dp))
        }
    }
}
