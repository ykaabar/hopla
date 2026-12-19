package com.hopla.tv

import android.content.SharedPreferences
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import android.widget.Toast
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


class MainActivity : ComponentActivity() {
    // One player for the whole app: preview, full screen and zapping only swap the media item.
    private lateinit var player: ExoPlayer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val http = DefaultHttpDataSource.Factory().setUserAgent(USER_AGENT).setAllowCrossProtocolRedirects(true)
        player = ExoPlayer.Builder(this).setMediaSourceFactory(DefaultMediaSourceFactory(http)).build()
        val prefs = getSharedPreferences("hopla", MODE_PRIVATE)
        applyLanguagePrefs(player, prefs)
        // Compose paints the whole background itself; the window's own fill would be one more full-screen layer per frame.
        window.setBackgroundDrawable(null)
        FocusLog.d("Hopla ${BuildConfig.VERSION_NAME} started")
        setContent { App(player, prefs) }
    }

    override fun onStop() {
        super.onStop()
        player.pause()
    }

    override fun onStart() {
        super.onStart()
        if (player.mediaItemCount > 0) player.play()
    }

    override fun onDestroy() {
        player.release()
        super.onDestroy()
    }
}

@Composable
fun App(player: ExoPlayer, prefs: SharedPreferences) {
    val context = LocalContext.current
    val history = remember { History(prefs) }
    var link by remember { mutableStateOf(prefs.readLink()) }
    var source by remember { mutableStateOf<Source?>(null) }
    var catalog by remember { mutableStateOf<Catalog?>(null) }
    // With a saved link the first frame is the loading screen, never the playlist form (reading the cache of a
    // big list takes seconds on a small Fire TV, and the form used to show during that time).
    var loading by remember { mutableStateOf(link.isNotBlank()) }
    var progress by remember { mutableStateOf<Pair<Float, String>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var settings by remember { mutableStateOf(false) }
    // Hidden categories (adult ones by default) and the manager that changes them, behind the parental code.
    var filter by remember { mutableStateOf(GroupFilter.load(prefs)) }
    var managing by remember { mutableStateOf(false) }
    // Réglages, the page behind the gear of the top bar.
    var reglages by remember { mutableStateOf(false) }
    // The connection form only shows when there is no saved playlist or the household asks for it. With a saved
    // one, a load that fails (server down, panel busy) shows the problem and "Réessayer", never an empty form.
    var form by remember { mutableStateOf(link.isBlank()) }
    var account by remember { mutableStateOf<Account?>(null) }
    var lastBack by remember { mutableStateOf(0L) }
    var section by remember { mutableStateOf(Section.HOME) }
    var liveStart by remember { mutableStateOf<Channel?>(null) }
    var movie by remember { mutableStateOf<Movie?>(null) }
    var show by remember { mutableStateOf<Show?>(null) }
    var playing by remember { mutableStateOf<Triple<List<Playable>, Int, Boolean>?>(null) }
    var epg by remember { mutableStateOf(Epg.EMPTY) }
    var previewSound by remember { mutableStateOf(PreviewSound.entries.firstOrNull { it.name == prefs.getString("previewSound", null) } ?: PreviewSound.OFF) } // kept here so a film opened from the results comes back to them
    // One clock for the whole app: programme titles and progress bars move on by themselves.
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(30_000); value = System.currentTimeMillis() } }
    val scope = rememberCoroutineScope()
    var loadJob by remember { mutableStateOf<Job?>(null) }

    /**
     * Cached catalogue first (instant), then a fresh download in the background replaces it if it changed.
     * [refresh] is the side menu's "Rafraîchir la playlist": no cache step, and the result is announced.
     */
    fun load(userAction: Boolean, refresh: Boolean = false) {
        // One load at a time: a startup refresh still running when a new link is typed would otherwise finish
        // last and save the new, unchecked link with the old catalogue.
        loadJob?.cancel()
        val l = link
        val src = Source(l, context.filesDir)
        source = src
        error = null
        if (catalog == null) loading = true
        if (!userAction) history.bindTo(l, src.xtream) // same saved link: only sets the credential mask
        // Kept as soon as it is typed: a big list takes a while to load, and an app stopped before the end
        // (Home pressed, low memory on a small Fire TV) used to ask for the link again at the next start.
        if (userAction) prefs.saveLink(l)
        // ATLAS-style: the copy on the TV for the day, a full reload (with progress) once a day or on request.
        // No background refresh any more: with 240 000 titles, two catalogues at once filled the memory.
        loadJob = scope.launch {
            try {
                if (!userAction && !refresh && src.hasCache && src.cacheAge < 24 * 3_600_000L) {
                    val t0 = System.currentTimeMillis()
                    val cached = withContext(Dispatchers.IO) { src.catalog(fresh = false) }
                    android.util.Log.i("Hopla", "cached catalogue: ${cached.live.size} live, ${cached.movies.size} films, ${cached.shows.size} series in ${System.currentTimeMillis() - t0} ms")
                    catalog = cached
                    loading = false
                    return@launch
                }
                catalog = null // the old copy goes before the new one is read, never both in memory
                loading = true
                progress = 0f to "Connexion au serveur…"
                val fresh = withContext(Dispatchers.IO) { src.catalog(fresh = true) { p, m -> progress = p to m } }
                if (fresh.live.isEmpty()) error("Cette playlist ne contient aucune chaîne.")
                prefs.saveLink(l)
                history.bindTo(l, src.xtream)
                src.dropOtherCaches() // only now that this link has proven to work
                catalog = fresh
                settings = false
                if (refresh) Toast.makeText(context, "Playlist à jour : ${fresh.live.size} chaînes, ${fresh.movies.size} films, ${fresh.shows.size} séries", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                if (e is CancellationException) throw e // replaced by a newer load: not an error to show
                // A failed daily reload keeps the household watching on the copy it has.
                val cached = if (userAction || !src.hasCache) null else runCatching { withContext(Dispatchers.IO) { src.catalog(fresh = false) } }.getOrNull()
                if (cached != null) {
                    catalog = cached
                    Toast.makeText(context, "Mise à jour impossible : ${e.message ?: e.javaClass.simpleName}. La liste actuelle est gardée.", Toast.LENGTH_LONG).show()
                } else error = friendlyError(e)
            }
            loading = false
        }
    }
    LaunchedEffect(Unit) { if (link.isNotBlank()) load(userAction = false) }
    // A newer Hopla on GitHub shows up as one more row in the side menu, announced once; it never steals focus.
    var update by remember { mutableStateOf<Update?>(null) }
    LaunchedEffect(Unit) {
        update = withContext(Dispatchers.IO) { runCatching { checkUpdate(context) }.getOrNull() }
        update?.let { Toast.makeText(context, "Nouvelle version de Hopla (${it.name}) : Réglages › Mettre à jour", Toast.LENGTH_LONG).show() }
    }

    val full = catalog
    // Every screen below gets the catalogue without its hidden categories.
    val cat = remember(full, filter) { full?.visible(filter) }
    val src = source
    // The subscription end date comes with each load (the panel's account.json, read off the main thread).
    LaunchedEffect(full, src) {
        val s = src ?: return@LaunchedEffect
        if (full == null) return@LaunchedEffect
        account = withContext(Dispatchers.IO) { s.account() }
        account?.takeIf { it.endingSoon(System.currentTimeMillis()) }?.let {
            Toast.makeText(context, it.label(System.currentTimeMillis()) + ". Pense à renouveler.", Toast.LENGTH_LONG).show()
        }
    }
    if (cat == null || src == null || settings) {
        // From the settings, Back returns to the channels instead of quitting the app; from the form reached by
        // "Modifier la connexion", back to the problem screen.
        BackHandler(enabled = (settings && cat != null) || (form && cat == null && link.isNotBlank() && error != null && !loading)) {
            if (settings && cat != null) settings = false else form = false
        }
        Box(Modifier.fillMaxSize().background(Hopla.Ground)) {
            when {
                loading -> Loading(progress)
                error != null && !form && !settings -> Problem(error!!, retry = { load(userAction = false) }, edit = { form = true })
                else -> SetupScreen(link, { link = it }, error, previewSound, { previewSound = it; prefs.edit().putString("previewSound", it.name).apply() },
                    account = account.takeIf { settings }) { form = true; catalog = null; load(userAction = true) }
            }
        }
        return
    }
    if (managing && full != null) {
        CategoriesScreen(full, prefs, filter) { filter = it; managing = false }
        return
    }

    val numbers = remember(cat) { HashMap<Channel, Int>().apply { cat.live.forEachIndexed { i, ch -> putIfAbsent(ch, i + 1) } } }
    val sections = remember(cat) {
        listOfNotNull(Section.HOME, Section.LIVE, Section.GUIDE.takeIf { cat.guide.isNotBlank() },
            Section.MOVIES.takeIf { cat.movies.isNotEmpty() }, Section.SHOWS.takeIf { cat.shows.isNotEmpty() }, Section.MY_LIST, Section.SEARCH)
    }
    // The guide is big and slow to fetch: it arrives in the background and the screens fill in when it does.
    LaunchedEffect(cat.guide) {
        val wanted = cat.live.map { it.epgId }.filter { it.isNotEmpty() }.toSet()
        epg = withContext(Dispatchers.IO) { runCatching { src.guide(cat.guide, wanted, System.currentTimeMillis()) }.onFailure { android.util.Log.w("Hopla", "guide", it) }.getOrDefault(Epg.EMPTY) }
    }
    val nav = Nav(section, sections, go = { liveStart = null; section = it }, settings = { player.stop(); reglages = true },
        refresh = { reglages = false; load(userAction = false, refresh = true) },
        categories = { player.stop(); managing = true },
        account = account,
        update = update?.let { u ->
            "Mettre à jour Hopla (${u.name})" to {
                Toast.makeText(context, "Téléchargement de la mise à jour…", Toast.LENGTH_SHORT).show()
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { installUpdate(context, u) } }
                        .onFailure { Toast.makeText(context, "Mise à jour impossible : ${it.message ?: it.javaClass.simpleName}", Toast.LENGTH_LONG).show() }
                }
            }
        })
    // Films and series pages show no video, so the live preview must not keep streaming behind them.
    LaunchedEffect(section, movie, show) {
        if (section == Section.MOVIES || section == Section.SHOWS || section == Section.MY_LIST || section == Section.SEARCH || movie != null || show != null) player.stop()
    }
    if (reglages) {
        BackHandler { reglages = false }
        SettingsPage(nav, onConnection = { settings = true }, onBack = { reglages = false })
        return
    }
    // Back on the home screen quits only when pressed twice: one press too many used to close Hopla by surprise.
    BackHandler(enabled = playing == null && movie == null && show == null && section == Section.HOME) {
        val t = android.os.SystemClock.uptimeMillis()
        if (t - lastBack < 2_500) (context as? android.app.Activity)?.finish()
        else {
            lastBack = t
            Toast.makeText(context, "Appuie encore sur Retour pour quitter Hopla", Toast.LENGTH_SHORT).show()
        }
    }
    BackHandler(enabled = playing == null && (movie != null || show != null || section != Section.HOME)) {
        when {
            movie != null -> movie = null
            show != null -> show = null
            else -> { liveStart = null; section = Section.HOME }
        }
    }

    val saved = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    // Films and series tiles are built once per catalogue, in the background: rebuilding 10 000 of them (names
    // normalised for sorting, reading progress) on every visit made switching sections slow. Only the reading
    // progress is refreshed, when the player closes.
    val moviesById = remember(cat) { cat.movies.associateBy { it.id } }
    val showsById = remember(cat) { cat.shows.associateBy { it.id } }
    val movieBase by produceState<List<Pair<Tile, String>>?>(null, cat) {
        val t0 = System.currentTimeMillis()
        value = withContext(Dispatchers.Default) { cat.movies.map { Tile("m:${it.id}", it.name, it.group, it.poster, it.added, it.rating.toDoubleOrNull() ?: 0.0, it.year) to it.url } }
        android.util.Log.i("Hopla", "film tiles: ${cat.movies.size} in ${System.currentTimeMillis() - t0} ms")
    }
    val movieTiles by produceState<List<Tile>?>(null, movieBase, playing == null) {
        val base = movieBase ?: return@produceState
        if (playing != null) return@produceState
        value = withContext(Dispatchers.Default) {
            val started = history.progressAll() // only the titles actually started, not 161 000 lookups
            base.map { (t, url) -> (started[url] ?: 0f).let { p -> if (p == t.progress) t else t.copy(progress = p) } }
        }
    }
    // Shelves ready before the household gets to Films or Séries.
    LaunchedEffect(movieTiles) {
        movieTiles?.let { t -> withContext(Dispatchers.Default) { noteBatch(prefs, "gm:", t); shelvesOf("gm:", t, t.filter { it.progress > 0f }, newSince(prefs, "gm:")) } }
    }
    val showTiles by produceState<List<Tile>?>(null, cat) {
        value = withContext(Dispatchers.Default) { cat.shows.map { Tile("s:${it.id}", it.name, it.group, it.cover, it.added, it.rating.toDoubleOrNull() ?: 0.0, it.year) } }
    }
    LaunchedEffect(showTiles) {
        showTiles?.let { t ->
            val ids = history.resume().map { it.showId }.toSet()
            withContext(Dispatchers.Default) { noteBatch(prefs, "gs:", t); shelvesOf("gs:", t, t.filter { it.key.removePrefix("s:") in ids }, newSince(prefs, "gs:")) }
        }
    }
    // Live is full screen (a programme is being watched): no screensaver over it.
    var watching by remember { mutableStateOf(false) }
    // A reminder whose programme starts within the next minute and a half (or started a moment ago).
    var due by remember { mutableStateOf<Reminder?>(null) }
    LaunchedEffect(now) { if (due == null) due = history.reminders().firstOrNull { it.start - now in -300_000L..90_000L } }
    val contentFocus = remember { FocusRequester() }

    // Screensaver after 5 idle minutes, never over a film, an episode or full-screen TV. Key presses are noted in a
    // plain holder, not in state: a state write on every press would recompose the whole app each time.
    val lastInput = remember { longArrayOf(android.os.SystemClock.uptimeMillis()) }
    val swallowUp = remember { booleanArrayOf(false) }
    val resumeAfter = remember { booleanArrayOf(false) }
    var idle by remember { mutableStateOf(false) }
    var onSaver by remember { mutableStateOf<Showcase?>(null) }
    val busy = playing != null || (section == Section.LIVE && watching)
    LaunchedEffect(busy) {
        while (true) {
            delay(15_000)
            if (!busy && !idle && android.os.SystemClock.uptimeMillis() - lastInput[0] > 5 * 60_000L) idle = true
        }
    }
    // The preview behind the screensaver pauses (nobody is looking), and picks up again on return.
    LaunchedEffect(idle) {
        if (idle) { resumeAfter[0] = player.isPlaying; player.pause() } else if (resumeAfter[0]) { resumeAfter[0] = false; player.play() }
    }
    // What the screensaver shows: "Ma liste" first, then the newest films and series (sorted off the main thread).
    val showcase by produceState(emptyList<Showcase>(), cat) {
        value = withContext(Dispatchers.Default) {
            val mine = history.favorites().mapNotNull { k ->
                when {
                    k.startsWith("m:") -> moviesById[k.removePrefix("m:")]?.let { Showcase(it.title, it.poster, it) }
                    k.startsWith("s:") -> showsById[k.removePrefix("s:")]?.let { Showcase(it.title, it.cover, it) }
                    else -> null
                }
            }
            val fresh = cat.movies.sortedByDescending { it.added }.take(12).map { Showcase(it.title, it.poster, it) } +
                cat.shows.sortedByDescending { it.added }.take(8).map { Showcase(it.title, it.cover, it) }
            (mine + fresh).filter { it.image.isNotBlank() }.distinctBy { it.image }.take(30).shuffled()
        }
    }

    Box(Modifier.fillMaxSize().background(Hopla.Ground).onPreviewKeyEvent {
        // The release of the key that woke the screensaver must not also click what is under it.
        if (swallowUp[0]) { if (it.type == KeyEventType.KeyUp) swallowUp[0] = false; return@onPreviewKeyEvent true }
        lastInput[0] = android.os.SystemClock.uptimeMillis()
        if (it.type == KeyEventType.KeyDown) FocusLog.d("key ${it.key} repeat=${it.nativeKeyEvent.repeatCount} section=$section")
        if (!idle) return@onPreviewKeyEvent false
        if (it.type == KeyEventType.KeyDown) {
            val ok = it.key == Key.DirectionCenter || it.key == Key.Enter || it.key == Key.NumPadEnter
            if (ok) when (val item = onSaver?.item) { is Movie -> movie = item; is Show -> show = item }
            idle = false
            swallowUp[0] = true
        }
        true
    }) {
    @OptIn(ExperimentalComposeUiApi::class)
    // A plain focus group, not a focus restorer: nested in the top bar's own restorer, it sent the focus meant for a
    // poster back to the current tab (seen on a Fire TV 4K Plus: nothing below the category pills could be reached).
    Box(Modifier.fillMaxSize().focusRequester(contentFocus).focusGroup()) {
        val p = playing
        when {
            p != null -> VodPlayer(player, prefs, history, p.first, p.second, p.third) { playing = null }
            // A film or series page grows out of the poster that opened it, and shrinks back into it on Back
            // (CardOrigin remembers where that poster was). Everything else changes at once, as before.
            else -> AnimatedContent(
                movie ?: show,
                transitionSpec = {
                    val o = CardOrigin.origin
                    val k = CardOrigin.scale
                    val ease = CubicBezierEasing(0.2f, 0f, 0f, 1f)
                    when {
                        initialState == null && targetState != null ->
                            (scaleIn(tween(460, easing = ease), initialScale = k, transformOrigin = o) + fadeIn(tween(220))) togetherWith fadeOut(tween(300))
                        initialState != null && targetState == null ->
                            (fadeIn(tween(320, delayMillis = 60)) togetherWith (scaleOut(tween(380, easing = ease), targetScale = k, transformOrigin = o) + fadeOut(tween(300, delayMillis = 80))))
                                .apply { targetContentZIndex = -1f } // the page shrinks above the list it returns to
                        else -> EnterTransition.None togetherWith ExitTransition.None
                    }
                },
                contentKey = { when (it) { is Movie -> "m:" + it.id; is Show -> "s:" + it.id; else -> "" } },
                label = "page",
            ) { page ->
                when (page) {
                    is Movie -> MovieDetail(page, src, history, cat.movies, onOpen = { movie = it }) { item, fromStart -> playing = Triple(listOf(item), 0, fromStart) }
                    is Show -> ShowDetail(page, src, history) { queue, i -> playing = Triple(queue, i, false) }
                    else -> Box(Modifier.fillMaxSize().background(Hopla.Ground)) {
                        WithTopBar(nav) {
                            when (section) {
                                Section.LIVE -> key(liveStart) {
                                    LiveScreen(player, cat.live, prefs, history, epg, now, liveStart,
                                        // Replay from the start of the programme, as long as it has lasted so far (plus a margin).
                                        replayUrl = { ch, prog ->
                                            val minutes = ((System.currentTimeMillis() - prog.start) / 60_000L).toInt() + 10
                                            src.xtream?.timeshift(ch, prog.start, minutes.coerceAtLeast(10), account?.zone.orEmpty())
                                        },
                                        onFull = { watching = it })
                                }
                                Section.HOME -> HomeScreen(
                                    player, cat, history, numbers, epg, now, previewSound, prefs,
                                    onChannel = { liveStart = it; section = Section.LIVE },
                                    // An episode picked up from home comes with the rest of its series, so its end
                                    // proposes the next episode (it used to play alone and end on "passer le générique").
                                    onPlay = { p ->
                                        val sh = showsById[p.showId]
                                        if (p.showId.isBlank() || sh == null) playing = Triple(listOf(p), 0, false)
                                        else scope.launch {
                                            val info = withContext(Dispatchers.IO) { runCatching { src.showInfo(sh.id) }.getOrNull() }
                                            val queue = info?.let { episodeQueue(sh, it.episodes) }.orEmpty()
                                            val at = queue.indexOfFirst { it.url == p.url }
                                            playing = if (at >= 0) Triple(queue, at, false) else Triple(listOf(p), 0, false)
                                        }
                                    },
                                    onMovie = { movie = it }, onShow = { show = it },
                                )
                                Section.GUIDE -> GuideScreen(player, cat.live, numbers, history, epg, now, previewSound) { ch -> liveStart = ch; section = Section.LIVE }
                                Section.MOVIES -> movieTiles.let { list ->
                                    if (list == null) Loading() else saved.SaveableStateProvider("movies") {
                                        VodHub(list, remember(list) { list.filter { it.progress > 0f } }, prefs, history, "gm:", "sortMovies", "Rechercher un film", spotOf = { t ->
                                            val info = src.movieInfo(t.key.removePrefix("m:"))
                                            Spot(info.backdrop, info.plot, info.genre, fmtDuration(info.duration))
                                        }) { t -> movie = moviesById[t.key.removePrefix("m:")] }
                                    }
                                }
                                Section.SHOWS -> showTiles.let { list ->
                                    val resumeIds = remember(cat, playing == null) { history.resume().map { it.showId }.toSet() }
                                    if (list == null) Loading() else saved.SaveableStateProvider("shows") {
                                        VodHub(list, remember(list, resumeIds) { list.filter { it.key.removePrefix("s:") in resumeIds } }, prefs, history, "gs:", "sortShows", "Rechercher une série", spotOf = { t ->
                                            showsById[t.key.removePrefix("s:")]?.let { Spot(it.backdrop, it.plot, it.genre, "") }
                                        }) { t -> show = showsById[t.key.removePrefix("s:")] }
                                    }
                                }
                                Section.MY_LIST -> MyListScreen(cat, history, numbers, epg, now,
                                    onChannel = { liveStart = it; section = Section.LIVE }, onMovie = { movie = it }, onShow = { show = it })
                                Section.SEARCH -> saved.SaveableStateProvider("search") {
                                    SearchPage(cat, numbers, onChannel = { liveStart = it; section = Section.LIVE }, onMovie = { movie = it }, onShow = { show = it })
                                }
                                else -> {}
                            }
                        }
                    }
                }
            }
        }
    }
        due?.let { r ->
            val ch = cat.live.firstOrNull { it.url == r.url }
            ReminderBanner(
                r, ch?.logo.orEmpty(),
                onGo = {
                    history.dropReminder(r); due = null
                    ch?.let { playing = null; movie = null; show = null; liveStart = it; section = Section.LIVE }
                },
                onDismiss = { history.dropReminder(r); due = null; scope.launch { contentFocus.focusSoon() } },
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = 24.dp),
            )
        }
        if (idle) Screensaver(showcase) { onSaver = it }
    }
}

@Composable
private fun Wordmark(size: Int) {
    Row {
        Text("hopla", color = Hopla.Text, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = size.sp)
        Text(".", color = Hopla.Accent, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = size.sp)
    }
}

/**
 * Loading screen. With [progress] (a first download, or a new playlist) the "hopla." wordmark fills with the
 * accent colour as the lists arrive, with the percentage and what is being done; without it, the plain wordmark.
 */
@Composable
internal fun Loading(progress: Pair<Float, String>? = null) {
    val p by androidx.compose.animation.core.animateFloatAsState(progress?.first ?: 0f, androidx.compose.animation.core.tween(600), label = "loading")
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            Row {
                Text("hopla", color = Hopla.Chip, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 64.sp)
                Text(".", color = Hopla.Chip, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 64.sp)
            }
            // The same wordmark in colour, revealed from the left as far as the download has gone.
            Row(Modifier.drawWithContent { clipRect(right = size.width * (if (progress == null) 1f else p)) { this@drawWithContent.drawContent() } }) {
                Text("hopla", color = Hopla.Text, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 64.sp)
                Text(".", color = Hopla.Accent, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 64.sp)
            }
        }
        if (progress != null) Text("${(p * 100).toInt()} %", color = Hopla.Accent, fontFamily = Hopla.Display, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Text(progress?.second ?: "Chargement…", color = Hopla.TextDim, fontFamily = Hopla.Body, fontSize = 14.sp)
    }
}

/**
 * A saved playlist that would not load: what happened and what to do, with "Réessayer" first. The connection
 * form is one press away but never the default, because the account is usually fine (server busy, Wi-Fi down).
 */
@Composable
internal fun Problem(error: String, retry: () -> Unit, edit: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.focusSoon() }
    Column(Modifier.fillMaxSize().padding(horizontal = 80.dp), verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
        Wordmark(34)
        Text(error.substringBefore('\n'), Modifier.padding(top = 10.dp).width(560.dp), color = Hopla.Text, fontFamily = Hopla.Display,
            fontWeight = FontWeight.ExtraBold, fontSize = 30.sp, lineHeight = 34.sp)
        error.substringAfter('\n', "").takeIf { it.isNotBlank() }?.let {
            Text(it, Modifier.width(560.dp), color = Hopla.TextDim, fontFamily = Hopla.Body, fontSize = 15.sp, lineHeight = 21.sp)
        }
        Text("Tes favoris et ton historique sont gardés.", color = Hopla.TextDim, fontFamily = Hopla.Body, fontSize = 13.sp)
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FocusRow(onClick = retry, shape = CircleShape, idle = Hopla.AccentSoft, modifier = Modifier.height(48.dp).focusRequester(first)) { f ->
                Icon(Icons.Restart, null, Modifier.padding(start = 20.dp, end = 10.dp).size(17.dp), tint = if (f) Hopla.OnAccent else Hopla.Accent)
                Text("Réessayer", Modifier.padding(end = 22.dp), color = if (f) Hopla.OnAccent else Hopla.Text, fontFamily = Hopla.Body, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
            }
            FocusRow(onClick = edit, shape = CircleShape, idle = Hopla.Chip, modifier = Modifier.height(48.dp)) { f ->
                Text("Modifier la connexion", Modifier.padding(horizontal = 22.dp), color = if (f) Hopla.OnAccent else Hopla.Text, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
    }
}

/** What went wrong, in the household's words: "title\nwhat to do" (see the setup screen). */
fun friendlyError(e: Exception): String = when {
    e.message?.contains("identifiants refusés") == true ->
        "$REFUSED\nLe serveur répond, mais ne reconnaît pas ce compte. Vérifie les majuscules du mot de passe."
    e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.SocketTimeoutException || e is java.net.MalformedURLException ->
        "Serveur introuvable\nVérifie l'adresse et le port, par exemple monserveur.com:8080."
    else -> "Impossible de charger la playlist\n${e.message ?: e.javaClass.simpleName}"
}
