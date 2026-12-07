package com.hopla.tv

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage

enum class Section(val label: String, val icon: ImageVector) {
    HOME("Accueil", Icons.Home), LIVE("Télé", Icons.Tv), GUIDE("Guide", Icons.Guide), MOVIES("Films", Icons.Film), SHOWS("Séries", Icons.Series),
    MY_LIST("Ma liste", Icons.Star), SEARCH("Chercher", Icons.Search)
}

/** Image cards can't be filled with the accent, so their focus is an accent ring plus the same lift. */
@Composable
fun FocusCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(15.dp),
    onFocus: () -> Unit = {},
    tile: Color = Hopla.Chip,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    // Where the card sits on screen, kept so an opened title can grow out of it (see [CardOrigin]).
    var bounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    val dpScale = androidx.compose.ui.platform.LocalDensity.current.density
    LaunchedEffect(focused) { if (focused) { FocusLog.d("focus card ${FocusLog.at(bounds, dpScale)}"); onFocus() } }
    // The card under the remote floats: it rises on a soft spring, casts a shadow, and a sheen of light crosses it
    // once as it arrives. The others stay flat, so the eye finds it without a thick frame.
    val springy = androidx.compose.animation.core.spring<Float>(dampingRatio = 0.62f, stiffness = 420f)
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, springy, label = "card-lift")
    val lift by animateDpAsState(if (focused) 22.dp else 0.dp, label = "card-shadow")
    val sheen = remember { androidx.compose.animation.core.Animatable(-1f) }
    LaunchedEffect(focused) {
        if (focused) { sheen.snapTo(-0.6f); sheen.animateTo(1.6f, androidx.compose.animation.core.tween(750)) } else sheen.snapTo(-1f)
    }
    val window = androidx.compose.ui.platform.LocalWindowInfo.current
    val cardShape = shape // inside graphicsLayer, "shape" would mean the layer's own
    Box(
        modifier
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .then(if (FocusLog.on) Modifier.onFocusChanged { s -> if (s.isFocused) FocusLog.d("card focused now ${FocusLog.at(bounds, dpScale)}") } else Modifier)
            .graphicsLayer {
                scaleX = scale; scaleY = scale
                shadowElevation = lift.toPx(); this.shape = cardShape; clip = false
                ambientShadowColor = Color.Black; spotShadowColor = Color.Black
            }
            .clip(shape)
            .background(tile)
            .remembered()
            .clickable(interactionSource = source, indication = null) {
                val size = window.containerSize
                if (size.width > 0 && size.height > 0) CardOrigin.set(bounds, size.width.toFloat(), size.height.toFloat())
                onClick()
            },
    ) {
        content(focused)
        if (sheen.value > -1f) Box(Modifier.matchParentSize().drawWithContent {
            val x = sheen.value * size.width
            drawRect(androidx.compose.ui.graphics.Brush.linearGradient(
                0f to Color.Transparent, 0.5f to Color.White.copy(alpha = 0.22f), 1f to Color.Transparent,
                start = androidx.compose.ui.geometry.Offset(x - size.width * 0.35f, 0f),
                end = androidx.compose.ui.geometry.Offset(x + size.width * 0.35f, size.height),
            ))
        })
        // A thin ring, not the old 3 dp frame: the lift and the shadow already say where the focus is.
        if (focused) Box(Modifier.matchParentSize().border(2.dp, Hopla.Accent.copy(alpha = 0.9f), shape))
    }
}

/**
 * The card that was opened last, as a fraction of the screen: the page it opens grows out of that spot and
 * shrinks back into it on Back.
 */
object CardOrigin {
    var origin = androidx.compose.ui.graphics.TransformOrigin.Center; private set
    var scale = 0.3f; private set
    fun set(r: androidx.compose.ui.geometry.Rect, w: Float, h: Float) {
        if (r.isEmpty) return
        origin = androidx.compose.ui.graphics.TransformOrigin((r.center.x / w).coerceIn(0f, 1f), (r.center.y / h).coerceIn(0f, 1f))
        scale = (r.height / h).coerceIn(0.15f, 0.6f)
    }
}

/** Remote image. A missing or broken image shows [fallback] (usually the name) instead of an empty card. */
@Composable
fun Img(url: String, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop, fallback: String = "", fallbackSize: TextUnit = 13.sp) {
    var failed by remember(url) { mutableStateOf(url.isBlank()) }
    if (!failed) AsyncImage(model = url, contentDescription = null, modifier = modifier, contentScale = scale,
        onError = { failed = true })
    // Side padding only: in a small logo box, padding on all sides left no height and cut the letters in half.
    else if (fallback.isNotBlank()) Box(modifier, contentAlignment = Alignment.Center) {
        Text(fallback, Modifier.padding(horizontal = 6.dp), color = Hopla.TextDim, fontFamily = Hopla.Display, fontWeight = FontWeight.Bold,
            fontSize = fallbackSize, lineHeight = fallbackSize * 1.15f, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun Progress(fraction: Float, modifier: Modifier = Modifier, track: Color = Color(0x4DFFFFFF)) {
    Box(modifier.height(4.dp).clip(CircleShape).background(track)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).clip(CircleShape).background(Hopla.Accent))
    }
}

private val clock = java.text.SimpleDateFormat("HH:mm", java.util.Locale.FRANCE)

/** "20:30" in the TV's time zone. */
fun hhmm(t: Long): String = clock.format(java.util.Date(t))

fun Programme.progress(now: Long) = if (stop > start) ((now - start).toFloat() / (stop - start)).coerceIn(0f, 1f) else 0f

/**
 * Initial focus. Items inside lazy lists are composed a moment after the screen, so a single request can
 * arrive too early and be lost; retry for up to a second until the target actually takes focus.
 */
suspend fun FocusRequester.focusSoon(): Boolean {
    repeat(20) { n ->
        if (runCatching { requestFocus(androidx.compose.ui.focus.FocusDirection.Enter) }.getOrDefault(false)) { FocusLog.d("focusSoon ok after ${n + 1} tries"); return true }
        kotlinx.coroutines.delay(50)
    }
    FocusLog.d("focusSoon FAILED")
    return false
}

/**
 * Focus diary of the test builds (versionName "test-…", see the CI): every key and every focus move, read with
 * "adb logcat -s HoplaFocus" to see on a real TV where the focus goes. Silent in releases.
 */
object FocusLog {
    /** On in test builds, and in the focus tests. */
    var on = BuildConfig.VERSION_NAME.startsWith("test-")
    // Warning level: some Fire TVs leave debug lines out of logcat.
    fun d(msg: String) { if (on) android.util.Log.w("HoplaFocus", msg) }
    /** Same, with the call stack: who moved the focus there. */
    fun trace(msg: String) { if (on) android.util.Log.w("HoplaFocus", msg, Throwable("who")) }
    fun at(r: androidx.compose.ui.geometry.Rect, scale: Float) =
        "(${(r.left / scale).toInt()},${(r.top / scale).toInt()} ${(r.width / scale).toInt()}x${(r.height / scale).toInt()} dp)"
}

/** Long press on OK (or the Menu key) calls [onFavorite]; the release must not also click the row. */
@Composable
fun favoriteKeys(onFavorite: () -> Unit): Modifier {
    var longPress by remember { mutableStateOf(false) }
    return Modifier.onPreviewKeyEvent {
        val center = it.key == Key.DirectionCenter || it.key == Key.Enter || it.key == Key.NumPadEnter
        when {
            it.key == Key.Menu -> { if (it.type == KeyEventType.KeyUp) onFavorite(); true }
            center && it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 1 -> { longPress = true; onFavorite(); true }
            center && it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount > 1 -> true
            center && it.type == KeyEventType.KeyUp && longPress -> { longPress = false; true }
            else -> false
        }
    }
}

/** Sound of the muted-by-default previews (live list, home hero); the household picks it in Réglages. */
enum class PreviewSound(val label: String) { OFF("Coupé"), DELAYED("Après 2 s"), ON("Toujours") }

/** Applies [mode] to a preview that just started: "Après 2 s" fades the sound in once the viewer stays on it. */
suspend fun androidx.media3.exoplayer.ExoPlayer.previewVolume(mode: PreviewSound) {
    when (mode) {
        PreviewSound.OFF -> volume = 0f
        PreviewSound.ON -> volume = 1f
        PreviewSound.DELAYED -> {
            volume = 0f
            kotlinx.coroutines.delay(2_000)
            for (i in 1..10) { volume = i / 10f; kotlinx.coroutines.delay(60) }
        }
    }
}

/**
 * TV-style scrolling: the focused item settles at a fixed spot ([fraction] of the free space plus [margin])
 * instead of the list creeping by a different few pixels on every press, which reads as the screen shaking.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class) // stable in behaviour since Compose 1.7; only the annotation lags
@Composable
fun Pivot(fraction: Float = 0f, margin: Dp = 0.dp, content: @Composable () -> Unit) {
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { margin.toPx() }
    val spec = remember(fraction, px) {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                offset - ((containerSize - size) * fraction + px)

            // Short and decisive, like TV menus: fewer frames per key press on the Fire TV's small GPU.
            @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
            override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float> =
                androidx.compose.animation.core.tween(220, easing = androidx.compose.animation.core.FastOutSlowInEasing)
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec, content = content)
}

/** Provider group names like "News;Sports" read better as "News · Sports". */
fun groupLabel(g: String) = g.split(';', '|').map { it.trim().trim('★', '☆', '#', '=', '*', '-', '_').trim() }.filter { it.isNotEmpty() }
    .map { if (it.equals("Uncategorized", true) || it.equals("Uncategorised", true) || it.equals("Other", true) || it.equals("Others", true)) "Autres" else it }
    .joinToString(" · ")

/**
 * Category pills. The selected one carries [focus] so long lists can jump here in one press;
 * Down calls [onDown] so the user lands back where they were, not at the top.
 */
@Composable
fun CategoryPills(
    groups: List<String>, group: String, onGroup: (String) -> Unit, state: LazyListState, focus: FocusRequester,
    modifier: Modifier = Modifier, onDown: () -> Unit,
) {
    LazyRow(
        modifier.padding(vertical = 6.dp).onPreviewKeyEvent {
            if (it.key == Key.DirectionDown && it.type == KeyEventType.KeyDown) { onDown(); true } else false
        },
        state = state, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        items(groups) { g ->
            val selected = g == group
            FocusRow(
                onClick = { onGroup(g) }, onFocus = { onGroup(g) }, shape = CircleShape,
                idle = if (selected) Hopla.AccentSoft else Hopla.Chip,
                modifier = (if (selected) Modifier.focusRequester(focus) else Modifier).height(26.dp),
            ) { focused ->
                Text(
                    groupLabel(g), Modifier.padding(horizontal = 11.dp),
                    color = if (focused) Hopla.OnAccent else if (selected) Hopla.Accent else Hopla.Text,
                    fontFamily = Hopla.Body, fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium, fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = Hopla.Text, fontFamily = Hopla.Display, fontWeight = FontWeight.Bold, fontSize = 16.5.sp)
}

/** Poster card for films and series (2:3). */
@Composable
fun PosterCard(
    title: String, image: String, onClick: () -> Unit, modifier: Modifier = Modifier, progress: Float = 0f, onFocus: () -> Unit = {},
    width: Dp = 120.dp, height: Dp = 180.dp, showTitle: Boolean = true,
) {
    Column(modifier.width(width), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FocusCard(onClick = onClick, onFocus = onFocus, modifier = Modifier.width(width).height(height)) {
            Img(image, Modifier.fillMaxSize(), fallback = title)
            if (progress > 0f) Progress(progress, Modifier.align(Alignment.BottomCenter).padding(8.dp).fillMaxWidth())
        }
        if (showTitle) Text(title, color = Hopla.Text, fontFamily = Hopla.Body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Channel card: logo on glass, channel number badge. */
@Composable
fun ChannelCard(number: Int, channel: Channel, onClick: () -> Unit, modifier: Modifier = Modifier, now: String = "") {
    Column(modifier.width(165.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FocusCard(onClick = onClick, modifier = Modifier.width(165.dp).height(93.dp), tile = Hopla.LogoTile) {
            // Without a logo, big initials: the full name already sits under the card.
            Img(channel.logo, Modifier.align(Alignment.Center).padding(horizontal = 30.dp, vertical = 18.dp).fillMaxSize(), ContentScale.Fit,
                fallback = initials(channel.name), fallbackSize = 24.sp)
            Text("$number", Modifier.padding(6.dp).clip(CircleShape).background(Hopla.Ground.copy(alpha = 0.6f)).padding(horizontal = 7.dp, vertical = 2.dp),
                color = Hopla.Text, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
        Text(channel.name, color = Hopla.Text, fontFamily = Hopla.Body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (now.isNotBlank()) Text(now, color = Hopla.TextDim, fontFamily = Hopla.Body, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Wide card (16:9) used for "Continuer à regarder" and episodes. */
@Composable
fun WideCard(title: String, subtitle: String, image: String, progress: Float, onClick: () -> Unit, modifier: Modifier = Modifier, focus: Modifier = Modifier) {
    Column(modifier.width(195.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        FocusCard(onClick = onClick, modifier = focus.width(195.dp).height(110.dp)) {
            Img(image, Modifier.fillMaxSize())
            if (progress > 0f) Progress(progress, Modifier.align(Alignment.BottomCenter).padding(8.dp).fillMaxWidth())
        }
        Text(title, color = Hopla.Text, fontFamily = Hopla.Body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (subtitle.isNotBlank()) Text(subtitle, color = Hopla.TextDim, fontFamily = Hopla.Body, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Accent pill button (primary) or glass pill (secondary). */

/**
 * The stream is loading: a saffron arc turning around the channel's logo, instead of a black, silent screen.
 * Shown only after a short beat, so a quick start never flashes it.
 */
@Composable
fun BufferingRing(player: androidx.media3.exoplayer.ExoPlayer, modifier: Modifier = Modifier, logo: String = "") {
    var buffering by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(player) {
        val l = object : androidx.media3.common.Player.Listener {
            override fun onPlaybackStateChanged(state: Int) { buffering = state == androidx.media3.common.Player.STATE_BUFFERING }
        }
        buffering = player.playbackState == androidx.media3.common.Player.STATE_BUFFERING
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(buffering) { if (buffering) { kotlinx.coroutines.delay(350); shown = true } else shown = false }
    if (!shown) return
    // Rotated as a layer: the arc is drawn once and only the layer turns, no redraw per frame.
    val turn by androidx.compose.animation.core.rememberInfiniteTransition(label = "buffering").animateFloat(
        0f, 360f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearEasing)),
        label = "turn",
    )
    Box(modifier.size(84.dp).clip(CircleShape).background(Hopla.Ground.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize().padding(6.dp).graphicsLayer { rotationZ = turn }) {
            drawArc(Hopla.Accent, 0f, 100f, false, style = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
        if (logo.isNotBlank()) Img(logo, Modifier.size(42.dp), ContentScale.Fit)
    }
}

/**
 * A soft halo in [color] (usually a channel logo's own colour, see [rememberMood]) behind the content, centred at
 * ([x], [y]) as fractions of the box. Fades between channels; nothing is drawn when there is no colour.
 */
@Composable
fun Modifier.glow(color: Color?, x: Float, y: Float, radius: Float = 0.6f, strength: Float = 0.3f): Modifier {
    val c by androidx.compose.animation.animateColorAsState(color ?: Color.Transparent, androidx.compose.animation.core.tween(700), label = "glow")
    return drawBehind {
        if (c.alpha == 0f) return@drawBehind
        drawRect(androidx.compose.ui.graphics.Brush.radialGradient(
            listOf(c.copy(alpha = c.alpha * strength), c.copy(alpha = c.alpha * strength * 0.35f), Color.Transparent),
            center = androidx.compose.ui.geometry.Offset(size.width * x, size.height * y), radius = size.width * radius,
        ))
    }
}

/** The player surface. Previews use a TextureView (rounded corners); full screen a SurfaceView, which the
 *  hardware decoder draws into directly: fewer dropped frames on a Fire TV, especially on 50 fps sport. */
@Composable
fun PlayerSurface(player: androidx.media3.exoplayer.ExoPlayer, full: Boolean, modifier: Modifier = Modifier, update: (androidx.media3.ui.PlayerView) -> Unit = {}) {
    androidx.compose.runtime.key(full) {
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { ctx ->
                (android.view.LayoutInflater.from(ctx).inflate(if (full) R.layout.player_view_surface else R.layout.player_view, null) as androidx.media3.ui.PlayerView)
                    .also { it.player = player }
            },
            update = update,
            // The view going away lets go of the player; ExoPlayer only clears a surface that is still its own.
            onRelease = { it.player = null },
            modifier = modifier,
        )
    }
}

/** Adds a film ("m:id"), series ("s:id") or channel ("c:url") to Ma liste, or takes it out; says so on screen. */
fun toggleMyList(context: android.content.Context, history: History, key: String, title: String): Boolean {
    val added = history.toggleFavorite(key)
    android.widget.Toast.makeText(context, if (added) "$title ajouté à Ma liste" else "$title retiré de Ma liste", android.widget.Toast.LENGTH_SHORT).show()
    return added
}
