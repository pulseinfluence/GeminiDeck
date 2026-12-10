package com.yash.geminideck.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yash.geminideck.data.model.LedMode
import com.yash.geminideck.data.model.TrackItem
import com.yash.geminideck.ui.theme.DeckColors
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Custom Compose Canvas turntable with 48-diode matte LED ring, grooved spinning vinyl platter,
 * pivoting metallic tonearm, and rotational scratch physics with CLOCK_TICK haptic detents.
 */
@Composable
fun TurntableCanvas(
    track: TrackItem?,
    isPlaying: Boolean,
    isSpeaking: Boolean,
    isScratching: Boolean,
    ledMode: LedMode,
    onScratchChange: (scratching: Boolean, deltaRad: Float, seekDeltaMs: Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    var platterAngle by remember { mutableFloatStateOf(0f) }
    var frameMillis by remember { mutableLongStateOf(0L) }

    // 120fps platter & diode animation loop (only runs when animated; zero recompositions via state reads inside draw/graphicsLayer)
    LaunchedEffect(isPlaying, isScratching, isSpeaking, ledMode) {
        val needsHighFreq = isPlaying || isScratching || isSpeaking
        if (!needsHighFreq && ledMode == LedMode.OFF) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            if (needsHighFreq) {
                withFrameNanos { ns ->
                    if (lastNs != 0L) {
                        val dt = ((ns - lastNs) / 1_000_000_000f).coerceAtMost(0.08f)
                        if (isPlaying && !isScratching) {
                            platterAngle = (platterAngle + 200f * dt) % 360f
                        }
                    }
                    lastNs = ns
                    frameMillis = ns / 1_000_000L
                }
            } else {
                // Standby LED breathe at ~24fps to conserve battery
                kotlinx.coroutines.delay(42L)
                frameMillis = System.nanoTime() / 1_000_000L
            }
        }
    }

    val tonearmAngle by animateFloatAsState(
        targetValue = if (isPlaying) 3f else -24f,
        animationSpec = spring(stiffness = Spring.StiffnessLow, dampingRatio = 0.85f),
        label = "tonearm"
    )

    val primaryColor = remember(track?.palettePrimary) {
        Color(track?.palettePrimary ?: 0xFF1DB954L)
    }
    val secondaryColor = remember(track?.paletteSecondary) {
        Color(track?.paletteSecondary ?: 0xFF115E59L)
    }
    val accentColor = remember(track?.paletteAccent) {
        Color(track?.paletteAccent ?: 0xFF22D3EEL)
    }

    Box(
        modifier = modifier.size(252.dp),
        contentAlignment = Alignment.Center
    ) {
        // 1. Matte 48-diode LED ring + vinyl grooves (pure Canvas, zero neon glow halos)
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val center = Offset(size.width / 2f, size.height / 2f)
                        var prevAngle = atan2(down.position.y - center.y, down.position.x - center.x)
                        var hapticAccumDeg = 0f

                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onScratchChange(true, 0f, 0L)

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: break
                            if (!change.pressed) break
                            change.consume()

                            val curAngle = atan2(change.position.y - center.y, change.position.x - center.x)
                            var delta = curAngle - prevAngle
                            if (delta > PI.toFloat()) delta -= (2f * PI.toFloat())
                            if (delta < -PI.toFloat()) delta += (2f * PI.toFloat())
                            prevAngle = curAngle

                            val deltaDeg = Math.toDegrees(delta.toDouble()).toFloat()
                            platterAngle = (platterAngle + deltaDeg) % 360f

                            hapticAccumDeg += kotlin.math.abs(deltaDeg)
                            if (hapticAccumDeg >= 12f) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                hapticAccumDeg = 0f
                            }

                            val seekDeltaMs = ((deltaDeg / 360f) * 12_000f).toLong()
                            onScratchChange(true, delta, seekDeltaMs)
                        }
                        onScratchChange(false, 0f, 0L)
                    }
                }
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val diodeCount = 48
            val diodeRingRadius = size.minDimension * 0.485f
            val t = frameMillis * 0.004f

            // 48 Matte Hardware Diode Dots
            for (i in 0 until diodeCount) {
                val theta = (i.toFloat() / diodeCount) * (2f * PI.toFloat()) - (PI.toFloat() / 2f)
                val pos = Offset(
                    x = center.x + diodeRingRadius * cos(theta),
                    y = center.y + diodeRingRadius * sin(theta)
                )

                if (ledMode == LedMode.OFF) {
                    drawCircle(color = Color(0xFF1E222B), radius = 2.2.dp.toPx(), center = pos)
                    continue
                }

                val (dotColor, alpha) = when {
                    isSpeaking -> {
                        val wave = sin(i * 0.42f + t * 3.4f) * 0.5f + 0.5f
                        val col = if (i % 2 == 0) DeckColors.SpotifyEmerald else DeckColors.CyanAccent
                        col to (0.35f + wave * 0.65f)
                    }
                    isPlaying || isScratching -> {
                        val phase = (i.toFloat() / diodeCount) * (4f * PI.toFloat()) - t * 2.2f
                        val pulse = sin(phase) * 0.5f + 0.5f
                        val col = when (ledMode) {
                            LedMode.SPECTRUM -> {
                                val hue = ((i * (360f / diodeCount) + frameMillis * 0.07f) % 360f)
                                Color.hsv(hue, 0.85f, 0.90f)
                            }
                            LedMode.CYAN_VIOLET -> if (pulse > 0.5f) DeckColors.CyanAccent else DeckColors.VioletAccent
                            LedMode.AMBER -> if (pulse > 0.5f) DeckColors.AmberAccent else Color(0xFFEA580C)
                            LedMode.ARTWORK -> when {
                                pulse > 0.65f -> accentColor
                                pulse > 0.30f -> primaryColor
                                else -> secondaryColor
                            }
                            LedMode.OFF -> Color(0xFF1E222B)
                        }
                        col to (0.32f + pulse * 0.68f)
                    }
                    else -> {
                        val idle = sin(i * 0.25f + t * 0.6f) * 0.5f + 0.5f
                        val col = if (ledMode == LedMode.AMBER) DeckColors.AmberAccent else primaryColor
                        col to (0.18f + idle * 0.20f)
                    }
                }
                drawCircle(
                    color = dotColor.copy(alpha = alpha.coerceIn(0f, 1f)),
                    radius = 2.3.dp.toPx(),
                    center = pos
                )
            }

            // Grooved Matte Vinyl Platter
            val platterRadius = size.minDimension * 0.435f
            drawCircle(
                color = Color(0xFF0A0B0E),
                radius = platterRadius,
                center = center
            )
            drawCircle(
                color = Color(0xFF232732),
                radius = platterRadius,
                center = center,
                style = Stroke(width = 3.dp.toPx())
            )

            rotate(degrees = platterAngle, pivot = center) {
                // Concentric matte vinyl grooves
                val grooveCount = 16
                val innerR = platterRadius * 0.42f
                val outerR = platterRadius * 0.93f
                for (g in 0 until grooveCount) {
                    val r = innerR + ((outerR - innerR) * g / grooveCount)
                    val grooveAlpha = if (g % 3 == 0) 0.07f else 0.035f
                    drawCircle(
                        color = Color.White.copy(alpha = grooveAlpha),
                        radius = r,
                        center = center,
                        style = Stroke(width = 1.dp.toPx())
                    )
                }

                // Subtle specular sheen wedge so rotation is unmistakably readable
                drawArc(
                    color = Color.White.copy(alpha = 0.06f),
                    startAngle = 25f,
                    sweepAngle = 32f,
                    useCenter = true,
                    topLeft = Offset(center.x - platterRadius * 0.94f, center.y - platterRadius * 0.94f),
                    size = androidx.compose.ui.geometry.Size(platterRadius * 1.88f, platterRadius * 1.88f)
                )
                drawArc(
                    color = Color.White.copy(alpha = 0.05f),
                    startAngle = 205f,
                    sweepAngle = 32f,
                    useCenter = true,
                    topLeft = Offset(center.x - platterRadius * 0.94f, center.y - platterRadius * 0.94f),
                    size = androidx.compose.ui.geometry.Size(platterRadius * 1.88f, platterRadius * 1.88f)
                )
            }
        }

        // 2. Rotating Center Record Label (Bitmap from App Remote ImagesApi or URL via Coil)
        Box(
            modifier = Modifier
                .size(86.dp)
                .graphicsLayer { rotationZ = platterAngle }
                .clip(CircleShape)
                .background(DeckColors.RecessedWell)
                .border(2.5.dp, Color(0xFF07080A), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            val bmp = track?.artworkBitmap
            when {
                bmp != null -> {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = track.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                !track?.coverUrl.isNullOrBlank() -> {
                    AsyncImage(
                        model = track?.coverUrl,
                        contentDescription = track?.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                else -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(DeckColors.MatteSlatePanel)
                            .padding(8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Album,
                            contentDescription = null,
                            tint = DeckColors.SpotifyEmerald,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
            }

            // Center metallic spindle
            Box(
                modifier = Modifier
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF9CA3AF))
                    .border(2.dp, Color(0xFF08090C), CircleShape)
            )
        }

        // 3. Pivoting Metallic Hardware Tonearm
        Canvas(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 6.dp, end = 4.dp)
                .size(width = 66.dp, height = 160.dp)
        ) {
            val pivot = Offset(size.width * 0.68f, 20.dp.toPx())
            rotate(degrees = tonearmAngle, pivot = pivot) {
                // Pivot housing
                drawCircle(color = Color(0xFF262A35), radius = 14.dp.toPx(), center = pivot)
                drawCircle(color = Color(0xFF6B7280), radius = 6.dp.toPx(), center = pivot)

                // Curved arm tube
                val armPath = Path().apply {
                    moveTo(pivot.x, pivot.y + 8.dp.toPx())
                    cubicTo(
                        pivot.x, pivot.y + 52.dp.toPx(),
                        pivot.x - 20.dp.toPx(), pivot.y + 74.dp.toPx(),
                        pivot.x - 24.dp.toPx(), pivot.y + 116.dp.toPx()
                    )
                }
                drawPath(
                    path = armPath,
                    color = Color(0xFFC5CCD8),
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                )

                // Matte cartridge headshell + emerald stylus indicator
                val headTopLeft = Offset(pivot.x - 32.dp.toPx(), pivot.y + 114.dp.toPx())
                drawRoundRect(
                    color = Color(0xFF16181D),
                    topLeft = headTopLeft,
                    size = androidx.compose.ui.geometry.Size(14.dp.toPx(), 22.dp.toPx()),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx(), 3.dp.toPx())
                )
                drawCircle(
                    color = if (isPlaying) DeckColors.SpotifyEmerald else DeckColors.TextMuted,
                    radius = 2.4.dp.toPx(),
                    center = Offset(headTopLeft.x + 7.dp.toPx(), headTopLeft.y + 16.dp.toPx())
                )
            }
        }
    }
}
