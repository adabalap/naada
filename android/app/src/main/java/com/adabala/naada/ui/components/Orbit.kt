package com.adabala.naada.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.basicMarquee
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adabala.naada.ui.theme.LocalNaadaStyle
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Tiny instrument-style caption: "NOW PLAYING", "FOR YOU". */
@Composable
fun HudLabel(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.secondary) {
    Text(
        // Was tiny spaced-out monospace capitals; now a plain, readable small heading.
        text, modifier = modifier, color = color,
        fontFamily = com.adabala.naada.ui.theme.Sora, fontSize = 13.sp, letterSpacing = 0.1.sp, fontWeight = FontWeight.SemiBold,
        maxLines = 1,
    )
}

private class Star(val x: Float, val y: Float, val r: Float, val a: Float, val phase: Float, val depth: Float)

/**
 * The space behind every screen: stars that twinkle and drift slowly, with
 * two faint nebula glows in the theme's colours. Redraws ~8 times a second
 * (not every frame) to stay light on the battery; static with Reduce motion.
 */
@Composable
fun Starfield(modifier: Modifier = Modifier) {
    val style = LocalNaadaStyle.current
    if (!style.orbit) return
    val primary = MaterialTheme.colorScheme.primary
    val glow = style.glow
    val starColor = if (style.dark) Color.White else MaterialTheme.colorScheme.primary
    val stars = remember {
        val rnd = Random(7)
        List(150) { Star(rnd.nextFloat(), rnd.nextFloat(), 0.5f + rnd.nextFloat() * 1.3f, 0.15f + rnd.nextFloat() * 0.65f, rnd.nextFloat() * 6.28f, 0.3f + rnd.nextFloat()) }
    }
    var t by remember { mutableLongStateOf(0L) }
    if (!style.reduceMotion) LaunchedEffect(Unit) {
        val start = System.currentTimeMillis()
        // Waits for a real screen frame first, so the stars stop completely when
        // Naada is in the background or the screen is off.
        while (true) {
            androidx.compose.runtime.withFrameNanos { }
            t = System.currentTimeMillis() - start
            delay(125)
        }
    }
    Canvas(modifier.fillMaxSize()) {
        val w = size.width; val h = size.height
        // Nebula glows
        drawCircle(Brush.radialGradient(listOf(primary.copy(alpha = if (style.dark) .16f else .08f), Color.Transparent),
            center = Offset(w * 0.9f, h * 0.08f), radius = w * 0.9f), radius = w * 0.9f, center = Offset(w * 0.9f, h * 0.08f))
        drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = if (style.dark) .10f else .06f), Color.Transparent),
            center = Offset(w * 0.05f, h * 0.75f), radius = w * 0.8f), radius = w * 0.8f, center = Offset(w * 0.05f, h * 0.75f))
        val secs = t / 1000f
        stars.forEach { s ->
            val y = ((s.y + secs * 0.0025f * s.depth) % 1f) * h
            val tw = if (style.reduceMotion) 1f else 0.6f + 0.4f * sin(secs * 1.3f + s.phase)
            drawCircle(starColor.copy(alpha = (s.a * tw).coerceIn(0f, 1f)), radius = s.r * density * 0.8f, center = Offset(s.x * w, y))
        }
    }
}

data class DockItem(val route: String, val label: String, val icon: ImageVector)

/**
 * The floating glass dock: two destinations, the orb, two destinations.
 * The orb is the song that's playing — art turning inside a progress ring.
 * Tap it for the player, swipe it to skip, long-press for the queue.
 */
@Composable
fun OrbDock(
    items: List<DockItem>,
    current: String,
    onSelect: (String) -> Unit,
    art: String?,
    playing: Boolean,
    progress: Float,
    onOrb: () -> Unit,
    onOrbLong: () -> Unit,
    onSkip: (next: Boolean) -> Unit,
) {
    val style = LocalNaadaStyle.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp), contentAlignment = Alignment.BottomCenter) {
        Row(
            Modifier.fillMaxWidth().height(62.dp).clip(RoundedCornerShape(31.dp))
                .background(cs.surfaceContainer.copy(alpha = .92f))
                .border(1.dp, Brush.horizontalGradient(listOf(cs.primary.copy(alpha = .35f), style.glow.copy(alpha = .35f))), RoundedCornerShape(31.dp)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            items.take(2).forEach { DockButton(it, it.route == current) { onSelect(it.route) } }
            Spacer(Modifier.width(72.dp))
            items.drop(2).forEach { DockButton(it, it.route == current) { onSelect(it.route) } }
        }
        // The orb sits above the bar's centre.
        var drag by remember { mutableFloatStateOf(0f) }
        Box(
            Modifier.offset(y = (-14).dp).size(70.dp)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (drag < -60f) { onSkip(true); haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                            else if (drag > 60f) { onSkip(false); haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                            drag = 0f
                        },
                        onDragCancel = { drag = 0f },
                    ) { change, d -> change.consume(); drag += d }
                }
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { onOrb() }, onLongPress = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onOrbLong() })
                },
            contentAlignment = Alignment.Center,
        ) { Orb(art, playing, progress, 70.dp) }
    }
}

@Composable
private fun DockButton(item: DockItem, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(item.icon, item.label, tint = if (selected) cs.primary else cs.onSurfaceVariant, modifier = Modifier.size(24.dp))
        Text(item.label, fontSize = 10.sp, color = if (selected) cs.primary else cs.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
        Box(Modifier.padding(top = 2.dp).size(width = if (selected) 14.dp else 0.dp, height = 2.dp).clip(CircleShape).background(cs.primary))
    }
}

/** Album art in a glowing ring; the ring fills with progress and a satellite marks the spot. */
@Composable
fun Orb(art: String?, playing: Boolean, progress: Float, size: Dp, ringWidth: Dp = 3.dp) {
    val style = LocalNaadaStyle.current
    val cs = MaterialTheme.colorScheme
    val turning = playing && !style.reduceMotion
    // Animate only while playing, so a paused orb costs nothing.
    val angle: Float
    val pulse: Float
    if (turning) {
        val spin = rememberInfiniteTransition(label = "orb")
        angle = spin.animateFloat(0f, 360f, infiniteRepeatable(tween(24_000, easing = LinearEasing), RepeatMode.Restart), label = "spin").value
        pulse = spin.animateFloat(0.55f, 1f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "pulse").value
    } else { angle = 0f; pulse = 1f }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sw = ringWidth.toPx()
            val r = this.size.minDimension / 2 - sw
            // glow halo
            drawCircle(Brush.radialGradient(listOf(cs.primary.copy(alpha = if (turning) .35f * pulse else .18f), Color.Transparent)),
                radius = this.size.minDimension / 2)
            drawCircle(cs.outlineVariant, radius = r, style = Stroke(sw))
            drawArc(
                Brush.sweepGradient(listOf(style.glow, cs.primary, style.glow)), -90f, 360f * progress.coerceIn(0f, 1f), false,
                topLeft = Offset(center.x - r, center.y - r), size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
                style = Stroke(sw, cap = StrokeCap.Round)
            )
            val a = (-90f + 360f * progress) * (PI / 180f).toFloat()
            drawCircle(style.glow, radius = sw * 1.3f, center = Offset(center.x + r * cos(a), center.y + r * sin(a)))
        }
        val inner = size - ringWidth * 2 - 10.dp
        if (art.isNullOrBlank()) {
            Box(Modifier.size(inner).clip(CircleShape).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Album, "Play", tint = cs.onPrimaryContainer, modifier = Modifier.size(inner / 2))
            }
        } else {
            Box(Modifier.size(inner).clip(CircleShape).rotate(if (turning) angle else 0f)) {
                Artwork(art, size = inner, shape = CircleShape)
            }
        }
    }
}

/**
 * Orbit's bottom island: one floating glass surface that holds both the
 * now-playing row and the four sections. While you scroll down it folds into
 * a single slim row (orb + icons); scroll up and it unfolds again.
 *
 *  • tap the orb or the song → full player · long-press → queue
 *  • swipe the song row left / right → next / previous · swipe down → close
 */
@Composable
fun NowIsland(
    items: List<DockItem>,
    current: String,
    onSelect: (String) -> Unit,
    collapsed: Boolean,
    title: String?,
    artist: String,
    art: String?,
    playing: Boolean,
    buffering: Boolean,
    progress: Float,
    onOpen: () -> Unit,
    onQueue: () -> Unit,
    onPlayPause: () -> Unit,
    onSkip: (next: Boolean) -> Unit,
    onDismiss: () -> Unit,
    accent: Color? = null,
    upNext: String? = null,
    sleepText: String? = null,
    onPull: (Float) -> Unit = {},
    onPullEnd: (Float) -> Unit = { if (it > 60f) onOpen() },
) {
    val style = LocalNaadaStyle.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val big = com.adabala.naada.ui.theme.LocalLargeButtons.current
    val shape = RoundedCornerShape(30.dp)
    // The bar takes on the colours of the playing song's cover.
    val tint by androidx.compose.animation.animateColorAsState(accent ?: cs.primary, androidx.compose.animation.core.tween(700), label = "islandTint")
    val bg = if (title != null && accent != null) tint.copy(alpha = .16f).compositeOver(cs.surfaceContainer) else cs.surfaceContainer
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(shape).background(bg.copy(alpha = .96f))
            .border(1.dp, Brush.horizontalGradient(listOf(tint.copy(alpha = .55f), style.glow.copy(alpha = .4f))), shape)
            .animateContentSize()
    ) {
        if (title != null && !collapsed) {
            var dx by remember { mutableFloatStateOf(0f) }
            var dy by remember { mutableFloatStateOf(0f) }
            Row(
                Modifier.fillMaxWidth().height(if (big) 76.dp else 64.dp)
                    .pointerInput(title) {
                        detectDragGestures(
                            onDragEnd = {
                                val vertical = kotlin.math.abs(dy) >= kotlin.math.abs(dx)
                                when {
                                    vertical && dy < -10f -> onPullEnd(-dy)
                                    kotlin.math.abs(dx) > kotlin.math.abs(dy) && dx < -120f -> { onSkip(true); haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                                    kotlin.math.abs(dx) > kotlin.math.abs(dy) && dx > 120f -> { onSkip(false); haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                                    dy > 100f -> { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onDismiss() }
                                }
                                dx = 0f; dy = 0f
                            },
                            onDragCancel = { if (dy < 0f) onPullEnd(0f); dx = 0f; dy = 0f },
                        ) { change, d ->
                            change.consume(); dx += d.x; dy += d.y
                            // Pulling up: the player rises with your finger.
                            if (dy < 0f && kotlin.math.abs(dy) >= kotlin.math.abs(dx)) onPull(-dy)
                        }
                    }
                    .pointerInput(title + "t") { detectTapGestures(onTap = { onOpen() }, onLongPress = { onQueue() }) }
                    .padding(start = 8.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Orb(art, playing, progress, 50.dp, ringWidth = 2.5.dp)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, maxLines = 1, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.basicMarquee())
                    // Near the end of a song, peek at what's coming next.
                    androidx.compose.animation.Crossfade(upNext, label = "upNext") { next ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (sleepText != null && next == null) {
                                Icon(Icons.Rounded.Bedtime, null, tint = style.glow, modifier = Modifier.size(13.dp))
                                Text(" $sleepText · ", style = MaterialTheme.typography.bodySmall, color = style.glow, maxLines = 1)
                            }
                            Text(if (next != null) "Up next · $next" else artist, maxLines = 1, style = MaterialTheme.typography.bodySmall,
                                color = if (next != null) tint else cs.onSurfaceVariant,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }
                val small = if (big) 48.dp else 40.dp
                val tap = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                androidx.compose.material3.IconButton(onClick = { tap(); onSkip(false) }, modifier = Modifier.size(small)) {
                    Icon(Icons.Rounded.SkipPrevious, "Previous", tint = cs.onSurface, modifier = Modifier.size(if (big) 30.dp else 24.dp))
                }
                androidx.compose.material3.IconButton(onClick = { tap(); onPlayPause() }, modifier = Modifier.size(if (big) 56.dp else 48.dp)) {
                    if (buffering && !playing) androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    else Box(Modifier.size(if (big) 52.dp else 40.dp).clip(CircleShape).background(tint), contentAlignment = Alignment.Center) {
                        Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            "Play/pause", tint = if (tint.luminance() > .5f) Color.Black else Color.White,
                            modifier = Modifier.size(if (big) 32.dp else 26.dp))
                    }
                }
                androidx.compose.material3.IconButton(onClick = { tap(); onSkip(true) }, modifier = Modifier.size(small)) {
                    Icon(Icons.Rounded.SkipNext, "Next", tint = cs.onSurface, modifier = Modifier.size(if (big) 30.dp else 24.dp))
                }
                androidx.compose.material3.IconButton(onClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onDismiss() },
                    modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Close, "Stop and close", tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(1.dp).background(cs.outlineVariant))
        }
        Row(
            Modifier.fillMaxWidth().height(if (collapsed) 56.dp else 60.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            if (collapsed && title != null) Box(
                Modifier.pointerInput(Unit) { detectTapGestures(onTap = { onOpen() }, onLongPress = { onQueue() }) }
            ) { Orb(art, playing, progress, 42.dp, ringWidth = 2.dp) }
            items.forEach { item ->
                val sel = item.route == current
                Column(
                    Modifier.clip(RoundedCornerShape(16.dp)).clickable { onSelect(item.route) }.padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(if (sel) cs.primary.copy(alpha = .18f) else Color.Transparent)
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) { Icon(item.icon, item.label, tint = if (sel) cs.primary else cs.onSurfaceVariant, modifier = Modifier.size(22.dp)) }
                    if (!collapsed) Text(item.label, fontSize = 11.sp, maxLines = 1,
                        color = if (sel) cs.primary else cs.onSurfaceVariant, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}
