package com.dailyactive.ui.splash

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dailyactive.ui.theme.DADark
import com.dailyactive.ui.theme.DAFonts
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.Smooth
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.overshoot
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/*
 * Cold-start title card: the Stryde mark (an open activity ring, a mountain ridge and a
 * rising sun) built up in one Canvas. Every frame is a pure function of one clock (ms at 1×), so
 * a frame costs a redraw and never a recomposition.
 *
 *     0 ── 120   anticipation: the system splash's sun draws in a little
 *   120 ── 520   sunrise: the sun swells with overshoot; flash + rays
 *   160 ── 1000  rays and sparks fly out and burn down
 *   200 ── 820   ring: the activity ring sweeps round to 320°, a comet at its head
 *   520 ── 1000  ridge: the mountain line draws on left to right
 *   950 ── 1250  close: the ring thickens with a damped pulse
 *  1050 ── 1450  settle: the mark lifts; "stryde." pops in letter by letter
 *  1350 ── 1650  tagline fades up
 *  1700 ── 2100  hand-off: the mark swells and dissolves into a volt burst, revealing Home
 *
 * Frame 0 equals res/drawable/splash_start (the Android 12+ system splash), so there's no jump
 * from the OS into Compose.
 */

/** Cold start only: survives activity recreation, resets with the process. */
object Intro {
    var played = false
}

private const val END = 2100f
private const val OUT = 1700f

// Mark geometry in the 108-unit viewport of ic_launcher_foreground / splash_start.
private val Center = Offset(54f, 54f)
private const val RING_R = 26f
private const val RING_START = -50f
private const val RING_SWEEP = 320f
private val Sun = Offset(62f, 42f)
private const val SUN_R = 4.5f
private val Ridge = listOf(Offset(38f, 65f), Offset(48f, 50f), Offset(55f, 59f), Offset(61f, 52f), Offset(70f, 65f))
private val VoltLight = Color(0xFFE6FF8A)

/** 0→1 over [start, start + length], eased. */
private fun seg(t: Float, start: Float, length: Float, easing: Easing = LinearEasing) =
    easing.transform(((t - start) / length).coerceIn(0f, 1f))

private class Spark(val angle: Float, val reach: Float, val size: Float, val delay: Float, val life: Float, val color: Color)

private val sparks = Random(27).let { r ->
    val colors = listOf(DADark.sunrise, DADark.volt, DADark.ivory, DADark.ember, VoltLight)
    List(26) { i ->
        Spark(
            angle = (i / 26f) * 2f * PI.toFloat() + r.nextFloat() * 0.3f,
            reach = 14f + r.nextFloat() * 22f,
            size = 0.5f + r.nextFloat() * 0.9f,
            delay = r.nextFloat() * 120f,
            life = 480f + r.nextFloat() * 380f,
            color = colors[i % colors.size],
        )
    }
}

/**
 * Plays the intro over Home (which composes and loads underneath), then calls [onDone].
 * A tap cuts to a quick fade.
 */
@Composable
fun SplashOverlay(onDone: () -> Unit) {
    val speed = LocalSpeed.current
    val reduced = speed <= 0f
    val clock = remember { Animatable(if (reduced) OUT else 0f) }
    val fade = remember { Animatable(0f) }
    var tapped by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        Intro.played = true
        if (!reduced) {
            clock.animateTo(END, tween(max(1, speed.ms(END.toInt())), easing = LinearEasing))
            onDone()
        }
    }
    // Reduced motion: the settled title card, faded out in 300 ms. Tapped: a quick fade.
    LaunchedEffect(tapped) {
        if (reduced || tapped) {
            fade.animateTo(1f, tween(if (reduced) 300 else max(1, speed.ms(240)), easing = MoveEasing))
            onDone()
        }
    }

    val measurer = rememberTextMeasurer()
    Spacer(
        Modifier.fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { tapped = true } }
            .graphicsLayer {
                val reveal = 1f - seg(clock.value, 1820f, END - 1820f, MoveEasing)
                alpha = reveal * (1f - fade.value)
            }
            .drawWithCache {
                val unit = 288.dp.toPx() / 108f
                val ridge = Path().apply {
                    moveTo(Ridge[0].x, Ridge[0].y)
                    Ridge.drop(1).forEach { lineTo(it.x, it.y) }
                }
                val ridgeMeasure = PathMeasure().apply { setPath(ridge, false) }
                val ridgeTrace = Path()
                val ringBrush = Brush.sweepGradient(
                    0f to DADark.volt, 0.5f to VoltLight, 1f to DADark.volt, center = Center,
                )

                val wordStyle = TextStyle(
                    fontFamily = DAFonts.display, fontWeight = FontWeight.ExtraBold,
                    fontSize = 40.sp, letterSpacing = (-1).sp,
                )
                val word = "stryde."
                val whole = measurer.measure(word, wordStyle)
                val letters: List<TextLayoutResult?> = word.mapIndexed { i, c ->
                    if (c == ' ') null
                    else measurer.measure(c.toString(), wordStyle.copy(color = if (c == '.') DADark.volt else DADark.ivory))
                }
                val letterX = word.indices.map { whole.getBoundingBox(it).left - whole.size.width / 2f }
                val tagline = measurer.measure(
                    appString(R.string.splash_tagline),
                    TextStyle(
                        fontFamily = DAFonts.body, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp,
                        letterSpacing = 2.4.sp, color = DADark.text2,
                    ),
                )
                val lift = 46.dp.toPx()
                val wordGap = 22.dp.toPx() + (RING_R + 6f) * unit
                val rise = 18.dp.toPx()

                onDrawBehind {
                    val t = clock.value
                    val screenCenter = Offset(size.width / 2f, size.height / 2f)
                    val lifted = lift * seg(t, 1050f, 420f, MoveEasing)
                    val pivot = Offset(screenCenter.x, screenCenter.y - lifted)
                    val out = seg(t, OUT, 280f, MoveEasing)
                    val content = 1f - out

                    drawRect(DADark.bg)

                    // Glow behind the mark: warm at sunrise, cooling to volt as the ring closes.
                    val flare = seg(t, 120f, 160f) * (1f - seg(t, 280f, 700f, MoveEasing))
                    val breathe = 0.13f + 0.04f * sin(2f * PI.toFloat() * t / 1400f)
                    val glowAlpha = (breathe * seg(t, 0f, 360f) + 0.3f * flare) * content
                    val glowColor = androidx.compose.ui.graphics.lerp(DADark.sunrise, DADark.volt, seg(t, 300f, 700f, Smooth))
                    val glowR = size.minDimension * (0.55f + 0.1f * flare)
                    drawCircle(
                        Brush.radialGradient(listOf(glowColor.copy(alpha = glowAlpha), Color.Transparent), pivot, glowR),
                        glowR, pivot,
                    )

                    val closing = seg(t, 950f, 600f)
                    val pop = 1f + 0.06f * exp(-5f * closing) * sin(2f * PI.toFloat() * 1.5f * closing) * (if (t > 950f) 1f else 0f)
                    val markScale = unit * pop * (1f + 0.12f * out)

                    withTransform({
                        translate(pivot.x, pivot.y)
                        scale(markScale, markScale, Offset.Zero)
                        translate(-Center.x, -Center.y)
                    }) {
                        drawMark(t, content, ringBrush, ridgeMeasure, ridgeTrace)
                    }

                    // Wordmark: sits under the mark's final (lifted) position; letters pop in with
                    // stagger, overshoot and a little tilt.
                    val baseY = screenCenter.y - lift + wordGap * pop - whole.size.height / 2f
                    letters.forEachIndexed { i, layout ->
                        if (layout == null) return@forEachIndexed
                        val start = 1080f + i * 38f
                        val p = seg(t, start, 400f)
                        if (p <= 0f) return@forEachIndexed
                        val s = 0.3f + 0.7f * overshoot(2.2f).transform(p)
                        val a = seg(t, start, 160f) * content
                        val dy = rise * (1f - EnterEasing.transform(p))
                        withTransform({
                            translate(screenCenter.x + letterX[i], baseY + dy)
                            val c = Offset(layout.size.width / 2f, layout.size.height * 0.7f)
                            rotate(-12f * (1f - EnterEasing.transform(p)), c)
                            scale(s * (1f + 0.06f * out), s * (1f + 0.06f * out), c)
                        }) { drawText(layout, alpha = a) }
                    }

                    // Tagline.
                    val tp = seg(t, 1350f, 300f, EnterEasing)
                    if (tp > 0f) {
                        drawText(
                            tagline,
                            topLeft = Offset(
                                screenCenter.x - tagline.size.width / 2f,
                                baseY + whole.size.height + 10.dp.toPx() + (1f - tp) * 10.dp.toPx(),
                            ),
                            alpha = tp * content,
                        )
                    }

                    // Hand-off: a volt light burst from the ring's centre that dissolves into Home.
                    if (t > OUT) {
                        val b = seg(t, OUT, END - OUT)
                        val burstR = max(size.width, size.height) * (0.15f + 1.1f * EnterEasing.transform(b))
                        val burstA = min(1f, b * 6f) * (1f - b) * 0.5f
                        drawCircle(
                            Brush.radialGradient(
                                0f to DADark.ivory.copy(alpha = burstA), 0.35f to DADark.volt.copy(alpha = burstA * 0.6f),
                                1f to Color.Transparent, center = pivot, radius = burstR,
                            ),
                            burstR, pivot,
                        )
                    }
                }
            },
    )
}

/** The mark itself, in viewport units. */
private fun DrawScope.drawMark(t: Float, content: Float, ringBrush: Brush, ridgeMeasure: PathMeasure, ridgeTrace: Path) {
    if (content <= 0f) return

    // Rays from the sun: short strokes that shoot out and fade.
    val rays = seg(t, 160f, 520f, EnterEasing)
    if (rays in 0.001f..0.999f) for (i in 0 until 10) {
        val a = i / 10f * 2f * PI.toFloat() - PI.toFloat() / 2f
        val dir = Offset(cos(a), sin(a))
        val from = Sun + dir * (SUN_R + 1.5f + 6f * rays)
        val to = Sun + dir * (SUN_R + 3.5f + 10f * rays)
        drawLine(DADark.sunrise.copy(alpha = (1f - rays) * content), from, to, strokeWidth = 1.4f * (1f - rays * 0.5f), cap = StrokeCap.Round)
    }

    // Sparks: decelerate outward, fall a little and burn down.
    for (s in sparks) {
        val p = seg(t, 180f + s.delay, s.life)
        if (p <= 0f || p >= 1f) continue
        val dir = Offset(cos(s.angle), sin(s.angle))
        val head = Sun + dir * (s.reach * EnterEasing.transform(p)) + Offset(0f, 5f * p * p)
        val tail = Sun + dir * (s.reach * EnterEasing.transform(p * 0.7f)) + Offset(0f, 2.5f * p * p)
        drawLine(s.color.copy(alpha = (1f - p) * (1f - p) * content), tail, head, strokeWidth = s.size * (1f - p * 0.6f), cap = StrokeCap.Round)
    }

    // The ring: sweeps round with a comet at its head, then thickens on close.
    val sweep = RING_SWEEP * seg(t, 200f, 620f, MoveEasing)
    if (sweep > 0f) {
        val thick = 6f * (1f + 0.25f * sin(PI.toFloat() * seg(t, 950f, 300f)))
        drawArc(
            ringBrush, RING_START, sweep, useCenter = false,
            topLeft = Center - Offset(RING_R, RING_R), size = Size(RING_R * 2, RING_R * 2),
            style = Stroke(width = thick, cap = StrokeCap.Round), alpha = content,
        )
        if (sweep < RING_SWEEP) {
            val a = Math.toRadians((RING_START + sweep).toDouble()).toFloat()
            val head = Center + Offset(cos(a), sin(a)) * RING_R
            drawCircle(Brush.radialGradient(listOf(DADark.ivory.copy(alpha = content), DADark.volt.copy(alpha = 0f)), head, 5f), 5f, head)
        }
    }

    // The ridge draws on left to right.
    val r = seg(t, 520f, 480f, MoveEasing)
    if (r > 0f) {
        ridgeTrace.reset()
        ridgeMeasure.getSegment(0f, ridgeMeasure.length * r, ridgeTrace, true)
        drawPath(ridgeTrace, DADark.ivory, alpha = content, style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (r < 1f) {
            val head = ridgeMeasure.getPosition(ridgeMeasure.length * r)
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = content), DADark.ivory.copy(alpha = 0f)), head, 4f), 4f, head)
        }
    }

    // The sun: anticipation, then it swells with overshoot. Frame 0 = splash_start (r 2.25).
    val anticipate = 0.5f - 0.06f * seg(t, 0f, 120f, Smooth)
    val rise = seg(t, 120f, 400f)
    val sunScale = anticipate + (1f - anticipate) * overshoot(2.4f).transform(rise)
    drawCircle(DADark.sunrise, SUN_R * sunScale, Sun, alpha = content)
    val core = seg(t, 120f, 120f) * (1f - seg(t, 260f, 500f))
    if (core > 0f) drawCircle(
        Brush.radialGradient(listOf(DADark.ivory.copy(alpha = core * content), DADark.sunrise.copy(alpha = 0f)), Sun, 10f), 10f, Sun,
    )
}
