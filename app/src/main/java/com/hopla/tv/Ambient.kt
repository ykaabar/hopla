package com.hopla.tv

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** One title the screensaver shows: [item] is the Movie or Show that OK opens. */
data class Showcase(val title: String, val image: String, val item: Any)

private val longDay = java.text.SimpleDateFormat("EEEE d MMMM", java.util.Locale.FRANCE)

/**
 * Screensaver, after a few idle minutes outside a programme: the household's titles drift by slowly, the
 * picture blown up and dimmed behind its own crisp poster, with the time in large. [onShown] hears which title
 * is on screen, so OK can open it. The clock moves a little every minute, so nothing burns into an OLED.
 */
@Composable
fun Screensaver(items: List<Showcase>, onShown: (Showcase?) -> Unit) {
    var k by remember { mutableIntStateOf(0) }
    LaunchedEffect(items) { while (true) { delay(12_000); k++ } }
    val item = items.getOrNull(if (items.isEmpty()) 0 else k % items.size)
    LaunchedEffect(item) { onShown(item) }
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(10_000); value = System.currentTimeMillis() } }
    val drift = ((now / 60_000) % 6).toInt()

    Box(Modifier.fillMaxSize().background(Hopla.Ground)) {
        Crossfade(item, Modifier.fillMaxSize(), animationSpec = tween(1_800), label = "saver") { s ->
            if (s == null) return@Crossfade
            // A slow push-in over the whole time the title is up (Ken Burns).
            val zoom = remember(s) { Animatable(1f) }
            LaunchedEffect(s) { zoom.animateTo(1.12f, tween(14_000, easing = LinearEasing)) }
            val mood = rememberMood(s.image)
            Box(Modifier.fillMaxSize().glow(mood, 0.75f, 0.5f, radius = 0.7f, strength = 0.5f)) {
                Img(s.image, Modifier.fillMaxSize().graphicsLayer { scaleX = zoom.value; scaleY = zoom.value; alpha = 0.32f })
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Hopla.Ground, 0.55f to Hopla.Ground.copy(alpha = 0.4f), 1f to Color.Transparent)))
                Img(s.image, Modifier.align(Alignment.CenterEnd).padding(end = 90.dp).width(210.dp).height(315.dp)
                    .graphicsLayer { scaleX = 0.96f + (zoom.value - 1f) / 3; scaleY = scaleX }
                    .shadow(30.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)), fallback = s.title)
            }
        }
        Row(Modifier.padding(start = 48.dp, top = 34.dp)) {
            Text("hopla", color = Hopla.Text, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
            Text(".", color = Hopla.Accent, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
        }
        Column(Modifier.align(Alignment.BottomStart).offset(x = (drift * 4).dp, y = (-drift * 3).dp).padding(start = 48.dp, bottom = 44.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(hhmm(now), color = Hopla.Text, fontFamily = Hopla.Display, fontWeight = FontWeight.ExtraBold, fontSize = 92.sp, lineHeight = 92.sp)
            Text(synchronized(longDay) { longDay.format(java.util.Date(now)) }.replaceFirstChar { it.uppercase() },
                color = Hopla.TextDim, fontFamily = Hopla.Body, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
            item?.let {
                Spacer(Modifier.height(18.dp))
                Text("À voir", color = Hopla.Accent, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(it.title, Modifier.widthIn(max = 480.dp), color = Hopla.Text, fontFamily = Hopla.Display, fontWeight = FontWeight.Bold, fontSize = 24.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                // OK opens it (any other key just wakes the TV): drawn as the button it is.
                Row(Modifier.padding(top = 8.dp).clip(CircleShape).background(Hopla.Accent).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Play, null, Modifier.size(14.dp), tint = Hopla.OnAccent)
                    Text("Ouvrir", color = Hopla.OnAccent, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }
    }
}

/**
 * "Ça commence" pastille for a reminder that is due. It takes the focus so OK goes there; Back or the timeout
 * puts it away and gives the focus back to what had it.
 */
@Composable
fun ReminderBanner(r: Reminder, logo: String, onGo: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(r) { focus.focusSoon(); delay(25_000); onDismiss() }
    val now = System.currentTimeMillis()
    val label = if (r.start > now) "Dans ${((r.start - now) / 60_000).coerceAtLeast(1)} min sur ${r.channel}" else "Ça commence sur ${r.channel}"
    FocusRow(
        onClick = onGo, shape = RoundedCornerShape(20.dp), idle = Hopla.GlassSolid,
        // Back (on release) puts it away; the press is swallowed so nothing underneath also hears it.
        modifier = modifier.focusRequester(focus).widthIn(max = 520.dp).height(66.dp).onPreviewKeyEvent {
            if (it.key != Key.Back) return@onPreviewKeyEvent false
            if (it.type == KeyEventType.KeyUp) onDismiss()
            true
        },
    ) { f ->
        Box(Modifier.padding(start = 10.dp).width(60.dp).height(44.dp).clip(RoundedCornerShape(10.dp)).background(Hopla.LogoTile), contentAlignment = Alignment.Center) {
            Img(logo, Modifier.padding(4.dp).fillMaxSize(), ContentScale.Fit, fallback = initials(r.channel), fallbackSize = 12.sp)
        }
        Column(Modifier.padding(horizontal = 12.dp).weight(1f, fill = false)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Bell, null, Modifier.size(13.dp), tint = if (f) Hopla.OnAccent else Hopla.Accent)
                Spacer(Modifier.width(6.dp))
                Text(label, color = if (f) Hopla.OnAccentDim else Hopla.TextDim, fontFamily = Hopla.Body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(r.title, color = if (f) Hopla.OnAccent else Hopla.Text, fontFamily = Hopla.Display, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("Y aller", Modifier.padding(end = 16.dp).clip(CircleShape).background(if (f) Hopla.OnAccent.copy(alpha = 0.12f) else Hopla.Chip)
            .padding(horizontal = 10.dp, vertical = 5.dp), color = if (f) Hopla.OnAccent else Hopla.Text, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}
