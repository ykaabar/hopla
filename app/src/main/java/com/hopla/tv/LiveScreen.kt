package com.hopla.tv

import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val ALL = "Toutes les chaînes"
private const val FAVS = "Mes favoris"

/**
 * Télé: the channel plays full screen as soon as the tab opens (the last one watched, else the first). Over it, the
 * bandeau: the top bar, what is on, the category pills and a row of channel cards, every action a visible button.
 * The bandeau fades after 5 s without a key; then Up/Down change channel, OK or Left/Right bring it back, and Back
 * brings it back on the top bar (a second Back goes home).
 */
@Composable
fun LiveScreen(
    player: ExoPlayer, channels: List<Channel>, prefs: SharedPreferences, history: History,
    epg: Epg, now: Long, startAt: Channel?,
    /** Replay address of a programme on a channel with an archive (Xtream only), else null. */
    replayUrl: (Channel, Programme) -> String? = { _, _ -> null },
    /** Told when full screen starts and ends (the screensaver never covers a programme being watched). */
    onFull: (Boolean) -> Unit = {},
) {
    var favs by remember { mutableStateOf(history.favorites().filter { it.startsWith("c:") }.map { it.removePrefix("c:") }.toSet()) }
    var homeUrl by remember { mutableStateOf(history.homeChannel) }
    // Categories put first: "gl:" (shared with the guide), and "g:" from the earlier Télé screen.
    var pinned by remember { mutableStateOf(history.favorites().filter { it.startsWith("gl:") || it.startsWith("g:") }.map { it.substringAfter(':') }.toSet()) }
    val counts by produceState<List<Pair<String, Int>>?>(null, channels) {
        value = withContext(Dispatchers.Default) {
            val m = LinkedHashMap<String, Int>()
            for (ch in channels) if (ch.group.isNotBlank()) m[ch.group] = (m[ch.group] ?: 0) + 1
            m.entries.map { it.key to it.value }
        }
    }
    val hasFavs = favs.isNotEmpty()
    // "Mes favoris" first, then every channel (to zap through all of them), then the categories.
    val groups = remember(counts, pinned, hasFavs) {
        val all = counts.orEmpty().map { it.first }
        (if (hasFavs) listOf(FAVS, ALL) else listOf(ALL)) + all.filter { it in pinned } + all.filterNot { it in pinned }
    }
    var group by remember { mutableStateOf(if (startAt != null) ALL else history.lastGroup?.takeIf { it != "Toutes" && it != "Ma liste" } ?: if (hasFavs) FAVS else ALL) }
    LaunchedEffect(groups) { if (counts != null && group !in groups) group = ALL }
    // The channels of the category, worked out in the background (tens of thousands on some playlists); the focus
    // passing over the pills changes it, so after a beat.
    val shown by produceState(emptyList<Channel>(), channels, group, favs) {
        if (value.isNotEmpty()) delay(250)
        value = withContext(Dispatchers.Default) {
            when (group) {
                ALL -> channels
                FAVS -> channels.filter { it.url in favs }
                else -> channels.filter { it.group == group }
            }
        }
    }
    // Channel numbers follow the playlist order, like a TV remote.
    val numbers = remember(channels) { HashMap<Channel, Int>().apply { channels.forEachIndexed { i, ch -> putIfAbsent(ch, i + 1) } } }
    var current by remember { mutableStateOf<Channel?>(null) }
    val index = remember(shown, current) { shown.indexOfFirst { it.url == current?.url } }
    // The channel watched just before this one, one button away in the bandeau.
    var previous by remember { mutableStateOf<Channel?>(null) }
    // Digits typed on the remote ("12"), zapped to a beat after the last one.
    var digits by remember { mutableStateOf("") }
    // The programme being replayed from its start, null when the channel is live.
    var replay by remember { mutableStateOf<Programme?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var sheet by remember { mutableStateOf(false) }
    var browsing by remember { mutableStateOf(false) }
    var bandeau by remember { mutableStateOf(true) }
    // The name and the channels above and below, for a few seconds after a zap with the bandeau hidden.
    var zapped by remember { mutableIntStateOf(0) }
    var peek by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf(false) }
    // When the last key was pressed: a plain holder, a state write per key would recompose the screen each time.
    val lastKey = remember { longArrayOf(android.os.SystemClock.uptimeMillis()) }
    // Bumped to put the focus on the current channel's card.
    var toCard by remember { mutableIntStateOf(1) }

    val bar = LocalBar.current
    val cards = rememberLazyListState()
    val cardFocus = remember { FocusRequester() }
    val pill = remember { FocusRequester() }
    val fullFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    fun play(ch: Channel) {
        if (ch == current) return
        current?.let { previous = it }
        current = ch
        replay = null
        history.addChannel(ch.url)
        history.lastGroup = group
        problem = null
        // Coming from the home screen the stream is often already running: don't restart it.
        if (player.currentMediaItem?.localConfiguration?.uri?.toString() == ch.url && player.playbackState != Player.STATE_IDLE) return
        player.setMediaItem(MediaItem.fromUri(ch.url))
        player.prepare()
        player.play()
    }

    /** Straight to [ch]; outside the current category, the list becomes every channel so Up/Down carry on from it. */
    fun jumpTo(ch: Channel) {
        if (shown.none { it.url == ch.url }) group = ALL
        play(ch)
        zapped++
    }

    fun zap(step: Int) {
        if (shown.isEmpty()) return
        val i = if (index < 0) 0 else (index + step + shown.size) % shown.size
        play(shown[i])
        zapped++
    }

    fun open(toBar: Boolean) {
        lastKey[0] = android.os.SystemClock.uptimeMillis()
        bandeau = true
        if (toBar && bar != null) bar.focusTab++ else toCard++
    }

    fun toggleFavorite(ch: Channel) {
        val added = history.toggleFavorite("c:" + ch.url)
        favs = if (added) favs + ch.url else favs - ch.url
        notice = if (added) "${ch.name} ajoutée aux favoris" else "${ch.name} retirée des favoris"
    }

    fun pin(g: String) {
        if (g == ALL || g == FAVS) return
        val on = g in pinned
        if (on) { if (history.favorites().contains("g:$g")) history.toggleFavorite("g:$g"); if (history.favorites().contains("gl:$g")) history.toggleFavorite("gl:$g") }
        else history.toggleFavorite("gl:$g")
        pinned = if (on) pinned - g else pinned + g
        notice = if (on) "${groupLabel(g)} : retirée du début" else "${groupLabel(g)} : mise en premier"
    }

    fun restart(ch: Channel) {
        val prog = epg.now(ch, now) ?: return
        val url = replayUrl(ch, prog) ?: run { notice = "Replay indisponible pour cette chaîne"; return }
        replay = prog
        problem = null
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        player.play()
    }

    fun backToLive(ch: Channel) {
        replay = null
        problem = null
        player.setMediaItem(MediaItem.fromUri(ch.url))
        player.prepare()
        player.play()
    }

    // The last channel watched, else the first real one (not a "### FRANCE ###" separator).
    LaunchedEffect(Unit) {
        val last = startAt ?: history.lastChannel?.let { u -> channels.firstOrNull { it.url == u } }
        (last ?: channels.firstOrNull { !isSeparator(it.name) } ?: channels.firstOrNull())?.let(::play)
    }
    // Full screen always has sound.
    LaunchedEffect(current) { player.volume = 1f }
    // A stream that never starts shows a clear message instead of a black, frozen screen.
    LaunchedEffect(current) {
        delay(10_000)
        if (current != null && !player.isPlaying && problem == null) problem = "Pas de signal pour le moment"
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (isPlaying) problem = null }
            override fun onPlayerError(error: PlaybackException) { problem = if (replay != null) "Replay indisponible" else "Chaîne indisponible" }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }
    LaunchedEffect(Unit) { onFull(true) }
    DisposableEffect(Unit) { onDispose { onFull(false) } }
    LaunchedEffect(notice) { if (notice != null) { delay(2_500); notice = null } }
    LaunchedEffect(zapped) {
        if (zapped == 0) return@LaunchedEffect
        peek = true
        delay(4_000)
        peek = false
    }
    LaunchedEffect(digits) {
        if (digits.isEmpty()) return@LaunchedEffect
        delay(1_500)
        val n = digits.toInt()
        digits = ""
        // Number n is the n-th channel of the playlist (see numbers).
        channels.getOrNull(n - 1)?.let(::jumpTo) ?: run { notice = "Pas de chaîne n° $n" }
    }
    // The bandeau fades 5 s after the last key, unless the household is in the languages or the categories.
    LaunchedEffect(bandeau, sheet, browsing) {
        if (!bandeau || sheet || browsing) return@LaunchedEffect
        while (true) {
            delay(500)
            if (android.os.SystemClock.uptimeMillis() - lastKey[0] > 5_000) { bandeau = false; break }
        }
    }
    // Hidden: the focus goes to the picture (Up/Down zap). The one line of help, the first three times only.
    LaunchedEffect(bandeau) {
        if (bandeau) return@LaunchedEffect
        fullFocus.focusSoon()
        val n = prefs.getInt("zapHint", 0)
        if (n < 3) {
            prefs.edit().putInt("zapHint", n + 1).apply()
            hint = true
            delay(5_000)
            hint = false
        }
    }
    // Also once the first list arrives (it is worked out in the background), so the very first focus is not lost.
    LaunchedEffect(toCard, shown.isNotEmpty()) {
        if (toCard == 0 || !bandeau || shown.isEmpty()) return@LaunchedEffect
        runCatching { cards.scrollToItem(index.coerceAtLeast(0)) }
        cardFocus.focusSoon()
    }

    // Wherever the focus is: note the key (the bandeau stays while it is used), digits and the channel keys zap.
    val keys = Modifier.onPreviewKeyEvent {
        lastKey[0] = android.os.SystemClock.uptimeMillis()
        if (browsing) return@onPreviewKeyEvent false
        if (sheet && it.key == Key.Back) { if (it.type == KeyEventType.KeyUp) { sheet = false; toCard++ }; return@onPreviewKeyEvent true }
        if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        digitOf(it.key)?.let { d -> if (digits.length < 4) digits += d; return@onPreviewKeyEvent true }
        when (it.key) {
            Key.ChannelUp -> { zap(-1); true }
            Key.ChannelDown -> { zap(1); true }
            else -> false
        }
    }

    // The channel's own colour glows softly from the bottom of the picture under the bandeau.
    val mood = rememberMood(current?.logo.orEmpty())
    HideTopBar(!bandeau || browsing)
    Box(Modifier.fillMaxSize().then(keys).background(Color.Black)) {
        // Full screen keeps the TV awake (no screensaver mid-match).
        PlayerSurface(player, full = true, Modifier.fillMaxSize()) { it.keepScreenOn = true }
        if (problem == null) BufferingRing(player, Modifier.align(Alignment.Center), current?.logo.orEmpty())
        problem?.let {
            Text(it, Modifier.align(Alignment.Center).clip(CircleShape).background(Hopla.Glass).padding(horizontal = 18.dp, vertical = 9.dp),
                color = Hopla.Text, fontFamily = Hopla.Body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        }

        // Bandeau hidden: the picture itself takes the keys.
        Box(
            Modifier.fillMaxSize()
                .onKeyEvent {
                    val ok = it.key == Key.DirectionCenter || it.key == Key.Enter || it.key == Key.NumPadEnter
                    if (it.type == KeyEventType.KeyUp) {
                        when {
                            ok -> open(toBar = false)
                            it.key == Key.Back -> open(toBar = true)
                            else -> return@onKeyEvent false
                        }
                        return@onKeyEvent true
                    }
                    if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (it.key) {
                        Key.DirectionUp -> { zap(-1); true }
                        Key.DirectionDown -> { zap(1); true }
                        Key.DirectionLeft, Key.DirectionRight -> { open(toBar = false); true }
                        Key.Menu -> { current?.let(::toggleFavorite); true }
                        else -> ok || it.key == Key.Back
                    }
                }
                .focusRequester(fullFocus).focusProperties { canFocus = !bandeau && !browsing }.focusable(),
        ) {
            AnimatedVisibility(peek && !bandeau, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
                current?.let { ch ->
                    val n = shown.size
                    val prev = if (n > 1 && index >= 0) shown[(index - 1 + n) % n] else null
                    val next = if (n > 1 && index >= 0) shown[(index + 1) % n] else null
                    LiveFrame(numbers[ch] ?: 0, ch, prev?.let { (numbers[it] ?: 0) to it }, next?.let { (numbers[it] ?: 0) to it }, epg, now,
                        groupLabel(group), index + 1, n, replay, null)
                }
            }
            if (hint && !bandeau) Text("Haut et Bas changent de chaîne", Modifier.align(Alignment.TopCenter).padding(top = 150.dp).clip(CircleShape)
                .background(Hopla.Ground.copy(alpha = 0.75f)).padding(horizontal = 18.dp, vertical = 9.dp),
                color = Hopla.Text, fontFamily = Hopla.Body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }

        if (bandeau) current?.let { ch ->
            val prog = epg.now(ch, now)
            val after = epg.next(ch, now)
            val fav = ch.url in favs
            // Dark at the top (under the bar) and at the bottom (under the words), the picture clear in between.
            Box(Modifier.fillMaxWidth().height(130.dp).background(Brush.verticalGradient(listOf(Hopla.Ground.copy(alpha = 0.9f), Color.Transparent))))
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(320.dp)
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.42f to Hopla.Ground.copy(alpha = 0.92f), 1f to Hopla.Ground))
                .glow(mood, 0.15f, 1f, radius = 0.5f, strength = 0.4f))
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 36.dp, end = 36.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(45.dp).clip(RoundedCornerShape(12.dp)).background(Hopla.Ground.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
                        Text("${numbers[ch] ?: ""}", color = Hopla.Text, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = if ((numbers[ch] ?: 0) > 999) 15.sp else 22.sp)
                    }
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f)) {
                        Text(ch.name, color = Hopla.Text, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 25.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val line = when {
                            replay != null -> "Replay depuis ${hhmm(replay!!.start)} · ${replay!!.title}"
                            prog != null -> "${prog.title} · jusqu'à ${hhmm(prog.stop)}" + (after?.let { " · ensuite ${it.title}" } ?: "")
                            else -> groupLabel(ch.group)
                        }
                        Text(line, color = Hopla.Text.copy(alpha = 0.85f), fontFamily = Hopla.Body, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionPill(Icons.Star, "Favori", { toggleFavorite(ch) }, engaged = fav)
                        // Replay: only where the panel keeps an archive and the guide says when the programme began.
                        if (ch.archive > 0 && prog != null) {
                            if (replay == null) ActionPill(Icons.Restart, "Depuis le début", { restart(ch) })
                            else ActionPill(Icons.Tv, "Retour au direct", { backToLive(ch) }, engaged = true)
                        }
                        ActionPill(Icons.Lang, "Langues", { sheet = true })
                        // The home screen's big picture: this channel, whatever was watched last.
                        val atHome = homeUrl == ch.url
                        ActionPill(Icons.Home, "À l'accueil", {
                            history.homeChannel = if (atHome) null else ch.url
                            homeUrl = history.homeChannel
                            notice = if (atHome) "L'accueil montre de nouveau la dernière chaîne regardée" else "${ch.name} sera sur l'accueil"
                        }, engaged = atHome)
                        previous?.takeIf { it != ch }?.let { p -> ActionPill(Icons.Restart, p.name.take(14), { jumpTo(p) }) }
                    }
                }
                CategoryRow(groups, group, pinned + FAVS, counts?.size ?: 0, onFocusGroup = { group = it }, onEnter = { toCard++ },
                    onAll = { browsing = true }, focus = pill)
                // Up from the cards goes to the pill of this category, never left to chance.
                LazyRow(Modifier.onPreviewKeyEvent {
                    if (it.key != Key.DirectionUp) return@onPreviewKeyEvent false
                    if (it.type == KeyEventType.KeyDown) scope.launch { pill.focusSoon() }
                    true
                }, state = cards, horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp)) {
                    items(shown.size) { i ->
                        val c = shown[i]
                        val playing = c.url == ch.url
                        FocusCard(
                            onClick = { play(c) }, shape = RoundedCornerShape(13.dp), tile = if (playing) Color.White else Color.White.copy(alpha = 0.1f),
                            modifier = (if (i == index.coerceAtLeast(0)) Modifier.focusRequester(cardFocus) else Modifier)
                                .then(favoriteKeys { toggleFavorite(c) }).width(if (playing) 228.dp else 208.dp).height(76.dp),
                        ) { _ ->
                            Row(Modifier.fillMaxSize().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            // The logo first: recognised before the name is read.
                            Box(Modifier.width(52.dp).height(38.dp).clip(RoundedCornerShape(9.dp)).background(Hopla.LogoTile), contentAlignment = Alignment.Center) {
                                Img(c.logo, Modifier.padding(4.dp).fillMaxSize(), ContentScale.Fit, fallback = initials(c.name), fallbackSize = 12.sp)
                            }
                            Column(Modifier.padding(horizontal = 10.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (c.url in favs) Icon(Icons.Star, "Favori", Modifier.padding(end = 4.dp).size(11.dp), tint = if (playing) Color(0xFF8A6A12) else Hopla.Accent)
                                    Text("${numbers[c] ?: ""}" + if (playing) " · en cours" else "", color = if (playing) Color(0xFF6B5A2A) else Hopla.TextDim,
                                        fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                                }
                                Text(c.name, color = if (playing) Hopla.Ground else Hopla.Text, fontFamily = Hopla.Body, fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(epg.now(c, now)?.title ?: groupLabel(c.group), color = if (playing) Color(0xFF3B3F4A) else Hopla.TextDim, fontFamily = Hopla.Body,
                                    fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            }
                        }
                    }
                }
            }
        }

        if (sheet) LanguageSheet(player, prefs, Modifier.align(Alignment.CenterEnd))

        if (digits.isNotEmpty()) {
            val n = digits.toIntOrNull()
            Column(Modifier.align(Alignment.TopEnd).padding(top = 80.dp, end = 40.dp).clip(RoundedCornerShape(18.dp)).background(Hopla.Ground.copy(alpha = 0.8f))
                .padding(horizontal = 22.dp, vertical = 12.dp), horizontalAlignment = Alignment.End) {
                Text(digits.padEnd(3, '_').toList().joinToString(" "), color = Hopla.Accent, fontFamily = Hopla.Display,
                    fontWeight = FontWeight.ExtraBold, fontSize = 40.sp)
                Text(n?.let { channels.getOrNull(it - 1)?.name } ?: "Aucune chaîne", Modifier.widthIn(max = 260.dp), color = Hopla.Text, fontFamily = Hopla.Body,
                    fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        notice?.let {
            Text(it, Modifier.align(Alignment.TopCenter).padding(top = 80.dp).clip(CircleShape).background(Hopla.Accent)
                .padding(horizontal = 18.dp, vertical = 9.dp), color = Hopla.OnAccent, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }

        if (browsing) AllCategories("Catégories de chaînes", "chaînes", "Retour à la télé", counts.orEmpty(), pinned, group,
            onOpen = { g -> group = g; browsing = false; open(toBar = false) },
            onPin = ::pin,
            onBack = { g -> if (g != null) group = g; browsing = false; lastKey[0] = android.os.SystemClock.uptimeMillis(); scope.launch { pill.focusSoon() } })
    }
}

/** "ALB: ART SPORT 1" -> "AS": a readable stand-in when the provider sends no logo. */
fun initials(name: String): String {
    val words = name.substringAfter(':').split(' ', '-', '|', '.').map { w -> w.filter { it.isLetterOrDigit() } }.filter { it.isNotEmpty() }
    return words.take(2).joinToString("") { it.take(1) }.uppercase().ifEmpty { name.take(2).uppercase() }
}

/**
 * Plein cadre caption over the live picture: where you are in the list, what is on, and the channels one press
 * above and below.
 */
@Composable
private fun LiveFrame(
    number: Int, channel: Channel, prev: Pair<Int, Channel>?, next: Pair<Int, Channel>?, epg: Epg, now: Long,
    where: String, position: Int, total: Int, replay: Programme? = null, previous: String? = null,
) {
    val prog = epg.now(channel, now)
    val mood = rememberMood(channel.logo)
    val after = epg.next(channel, now)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.6f), 0.2f to Color.Transparent, 0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f)))
            .glow(mood, 0.12f, 1f, radius = 0.5f, strength = 0.45f))
        Row(Modifier.padding(start = 40.dp, top = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("hopla", color = Color.White, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
            Text(".", color = Hopla.Accent, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
            Spacer(Modifier.width(12.dp))
            Text("$where · $position sur $total", Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.16f)).padding(horizontal = 12.dp, vertical = 5.dp),
                color = Color.White, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(hhmm(now), Modifier.align(Alignment.TopEnd).padding(end = 40.dp, top = 20.dp), color = Color.White, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
        prev?.let { (n, ch) -> Peek(n, ch, epg, now, up = true, Modifier.align(Alignment.TopCenter).padding(top = 64.dp)) }
        next?.let { (n, ch) -> Peek(n, ch, epg, now, up = false, Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp)) }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 40.dp, bottom = 62.dp).width(640.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(Hopla.Accent), contentAlignment = Alignment.Center) {
                    Text("$number", color = Hopla.OnAccent, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = if (number > 999) 16.sp else 20.sp)
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(channel.name, color = Color.White, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 34.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(if (replay != null) Hopla.Accent else Hopla.Live))
                        Spacer(Modifier.width(6.dp))
                        Text(if (replay != null) "REPLAY · DEPUIS ${hhmm(replay.start)}" else "EN DIRECT", color = Color.White, fontFamily = Hopla.Body,
                            fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, letterSpacing = 0.4.sp)
                    }
                }
            }
            if (prog != null) {
                Text(prog.title, Modifier.padding(top = 6.dp), color = Color.White, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${hhmm(prog.start)} – ${hhmm(prog.stop)}" + (after?.let { "  ·  Ensuite : ${it.title}" } ?: ""), color = Color.White.copy(alpha = 0.75f),
                    fontFamily = Hopla.Body, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Progress(prog.progress(now), Modifier.padding(top = 4.dp).width(420.dp))
            } else if (channel.group.isNotBlank()) {
                Text(groupLabel(channel.group), Modifier.padding(top = 4.dp), color = Color.White.copy(alpha = 0.75f), fontFamily = Hopla.Body, fontSize = 14.sp)
            }
        }
    }
}

/** The channel one press above or below, named before you get there. */
@Composable
private fun Peek(number: Int, channel: Channel, epg: Epg, now: Long, up: Boolean, modifier: Modifier) {
    // A small card rather than a line: the logo is recognised before the name is read, and the bar says
    // whether the programme over there has just started or is nearly over.
    val prog = epg.now(channel, now)
    Row(modifier.clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(start = 8.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Chevron, null, Modifier.size(16.dp).graphicsLayer { rotationZ = if (up) 180f else 0f }, tint = Color.White.copy(alpha = 0.8f))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.width(46.dp).height(30.dp).clip(RoundedCornerShape(7.dp)).background(Hopla.LogoTile), contentAlignment = Alignment.Center) {
            Img(channel.logo, Modifier.padding(3.dp).fillMaxSize(), ContentScale.Fit, fallback = initials(channel.name), fallbackSize = 12.sp)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.width(IntrinsicSize.Max).widthIn(max = 480.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$number", color = Hopla.Accent, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                Spacer(Modifier.width(8.dp))
                Text(channel.name, color = Color.White, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (prog != null) {
                Text(prog.title, color = Color.White.copy(alpha = 0.8f), fontFamily = Hopla.Body, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Progress(prog.progress(now), Modifier.padding(top = 3.dp).width(120.dp), track = Color(0x33FFFFFF))
            }
        }
    }
}

/** The digit a remote key stands for (top row or number pad), else null. */
fun digitOf(k: Key): Char? = when (k) {
    Key.Zero, Key.NumPad0 -> '0'
    Key.One, Key.NumPad1 -> '1'
    Key.Two, Key.NumPad2 -> '2'
    Key.Three, Key.NumPad3 -> '3'
    Key.Four, Key.NumPad4 -> '4'
    Key.Five, Key.NumPad5 -> '5'
    Key.Six, Key.NumPad6 -> '6'
    Key.Seven, Key.NumPad7 -> '7'
    Key.Eight, Key.NumPad8 -> '8'
    Key.Nine, Key.NumPad9 -> '9'
    else -> null
}
