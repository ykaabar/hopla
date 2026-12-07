package com.hopla.tv

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * "Plein cadre": one thing owns the screen. The picture fills the TV under soft black scrims, the words sit
 * low on the left, and the actions are round buttons stacked on the right.
 */

/** Full-screen artwork with the scrims that keep white text readable on any image. */
@Composable
fun FullBackdrop(url: String) {
    // The app's night blue, not pure black: going from the lists to a film no longer flashes darker.
    val g = Hopla.Ground
    // The picture's own colour spills out under the text, very softly: a Christmas film warms the screen, a
    // thriller cools it. Fades from one title to the next.
    val mood by animateColorAsState(rememberMood(url) ?: Color.Transparent, tween(900), label = "mood")
    Box(Modifier.fillMaxSize().background(g)) {
        Crossfade(url, Modifier.fillMaxSize(), animationSpec = tween(450), label = "backdrop") { Img(it, Modifier.fillMaxSize()) }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to g.copy(alpha = 0.9f), 0.5f to g.copy(alpha = 0.45f), 0.78f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to g.copy(alpha = 0.94f))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to g.copy(alpha = 0.55f), 0.18f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0.8f to Color.Transparent, 1f to g.copy(alpha = 0.6f))))
        Box(Modifier.fillMaxSize().drawBehind {
            if (mood.alpha == 0f) return@drawBehind
            drawRect(Brush.radialGradient(
                listOf(mood.copy(alpha = mood.alpha * 0.34f), mood.copy(alpha = mood.alpha * 0.12f), Color.Transparent),
                center = Offset(size.width * 0.18f, size.height * 0.98f), radius = size.width * 0.8f,
            ))
        })
    }
}

/**
 * The colour of a picture, made pleasant on a dark screen: an average that favours vivid pixels, then a calm
 * saturation and brightness. Null while loading, for a missing picture, or one with no colour to speak of.
 */
@Composable
fun rememberMood(url: String): Color? {
    val context = LocalContext.current
    val mood by produceState<Color?>(null, url) {
        value = null
        if (url.isBlank()) return@produceState
        value = withContext(Dispatchers.IO) { runCatching { moodOf(context, url) }.getOrNull() }
    }
    return mood
}

private val moodMemo = object : LinkedHashMap<String, Int>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?) = size > 200
}

private suspend fun moodOf(context: Context, url: String): Color? {
    synchronized(moodMemo) { moodMemo[url] }?.let { return if (it == 0) null else Color(it) }
    // A 24-pixel copy is plenty for a colour and costs nothing next to the full picture.
    val request = ImageRequest.Builder(context).data(url).size(24, 24).allowHardware(false).build()
    val bitmap = (context.imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap() ?: return null
    var r = 0.0; var gr = 0.0; var b = 0.0; var weight = 0.0
    val hsv = FloatArray(3)
    for (x in 0 until bitmap.width) for (y in 0 until bitmap.height) {
        val c = bitmap.getPixel(x, y)
        android.graphics.Color.colorToHSV(c, hsv)
        val w = 0.05 + hsv[1] * hsv[2] // vivid, lit pixels count most
        r += android.graphics.Color.red(c) * w; gr += android.graphics.Color.green(c) * w; b += android.graphics.Color.blue(c) * w; weight += w
    }
    if (weight == 0.0) return null
    android.graphics.Color.colorToHSV(android.graphics.Color.rgb((r / weight).toInt(), (gr / weight).toInt(), (b / weight).toInt()), hsv)
    val argb = if (hsv[1] < 0.12f) 0 else {
        hsv[1] = (hsv[1] * 1.25f).coerceIn(0.35f, 0.75f)
        hsv[2] = 0.7f
        android.graphics.Color.HSVToColor(hsv)
    }
    synchronized(moodMemo) { moodMemo[url] = argb }
    return if (argb == 0) null else Color(argb)
}

/** One round action of the right rail. [engaged] fills it in the accent (in my list, favourite). */
@Composable
fun RailButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, engaged: Boolean = false) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Column(
        modifier.onKeyEvent {
            val ok = it.key == Key.DirectionCenter || it.key == Key.Enter || it.key == Key.NumPadEnter
            if (ok && it.type == KeyEventType.KeyUp) { onClick(); true } else ok
        }.remembered().focusable(interactionSource = source).width(104.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        val fill = when { focused -> Color.White; engaged -> Hopla.Accent; else -> Color.Black.copy(alpha = 0.5f) }
        Box(
            Modifier.size(52.dp).clip(CircleShape).background(fill)
                .then(if (focused) Modifier.border(3.dp, Hopla.Accent, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(22.dp), tint = if (focused || engaged) Color(0xFF15120A) else Color.White)
        }
        Text(label, color = if (focused) Color.White else Color.White.copy(alpha = 0.82f), fontFamily = Hopla.Body,
            fontWeight = FontWeight.Bold, fontSize = 12.sp, textAlign = TextAlign.Center, lineHeight = 15.sp, maxLines = 2)
    }
}

/**
 * Action under a title: [primary] is the accent pill (Regarder), the others are glass. Focused, any of them turns
 * white, so the one the remote is on is never in doubt. [engaged] fills a secondary one (already in my list).
 */
@Composable
fun ActionPill(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, engaged: Boolean = false) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val fill = when { focused -> Color.White; primary -> Hopla.Accent; engaged -> Hopla.AccentSoft; else -> Color.White.copy(alpha = 0.14f) }
    val ink = when { focused || primary -> Color(0xFF15120A); engaged -> Hopla.Accent; else -> Color.White }
    Row(
        modifier.onKeyEvent {
            val ok = it.key == Key.DirectionCenter || it.key == Key.Enter || it.key == Key.NumPadEnter
            if (ok && it.type == KeyEventType.KeyUp) { onClick(); true } else ok
        }.remembered().focusable(interactionSource = source).height(44.dp).clip(CircleShape).background(fill)
            .padding(start = 16.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, Modifier.size(17.dp), tint = ink)
        Text(label, color = ink, fontFamily = Hopla.Body, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
    }
}

/** Opens a trailer (usually YouTube) in whatever app the TV has for it. */
fun openLink(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "Aucune application de la TV ne sait ouvrir cette bande-annonce.", Toast.LENGTH_LONG).show()
    }
}
