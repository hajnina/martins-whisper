package com.martins.whisper.overlay

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.withFrameNanos
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath
import com.martins.whisper.core.fluid.FluidRing
import com.martins.whisper.dictation.DictationState
import com.martins.whisper.ui.orb.AnimationPolicy
import com.martins.whisper.ui.theme.MartinsWhisperTheme

/** Everything the bubble composition reads. The controller writes it, Compose reads it; no WindowManager here. */
@Stable
class BubbleUi(val ring: FluidRing) {
    var state: DictationState by mutableStateOf(DictationState.Idle)
    var pressed by mutableStateOf(false)
    var dragging by mutableStateOf(false)
    var nearDismiss by mutableStateOf(false)
    var dismissing by mutableStateOf(false)
    var hidden by mutableStateOf(false)
    var sliverOnLeft by mutableStateOf(false)
    /** Bumped to replay the spring-out when the bubble is restored from the sliver. */
    var appear by mutableIntStateOf(0)
    /** Bumped on any event that needs frames; restarts the frame loop if it had stopped. */
    var wake by mutableIntStateOf(0)
    /** Draw invalidation: written once per frame by the loop, read in the draw scope only. */
    var tick by mutableLongStateOf(0L)
    @Volatile var level = 0f
    var spinDegrees = 0f

    fun wakeLoop() { wake++ }
}

@Stable
class TargetUi {
    var visible by mutableStateOf(false)
    var near by mutableStateOf(false)
}

internal fun ColorRole.resolve(s: ColorScheme): Color = when (this) {
    ColorRole.PrimaryContainer -> s.primaryContainer
    ColorRole.OnPrimaryContainer -> s.onPrimaryContainer
    ColorRole.Primary -> s.primary
    ColorRole.OnPrimary -> s.onPrimary
    ColorRole.SecondaryContainer -> s.secondaryContainer
    ColorRole.OnSecondaryContainer -> s.onSecondaryContainer
    ColorRole.TertiaryContainer -> s.tertiaryContainer
    ColorRole.OnTertiaryContainer -> s.onTertiaryContainer
    ColorRole.Tertiary -> s.tertiary
    ColorRole.OnTertiary -> s.onTertiary
    ColorRole.ErrorContainer -> s.errorContainer
    ColorRole.OnErrorContainer -> s.onErrorContainer
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun BubbleShape.polygon(): RoundedPolygon = when (this) {
    BubbleShape.Circle -> MaterialShapes.Circle
    BubbleShape.Cookie -> MaterialShapes.Cookie9Sided
    BubbleShape.Clover -> MaterialShapes.Clover4Leaf
    BubbleShape.Scallop -> MaterialShapes.Cookie12Sided
    BubbleShape.Oval -> MaterialShapes.Oval
    BubbleShape.Burst -> MaterialShapes.Burst
}

/** Window is 72 dp; the body is a 54 dp disc, leaving headroom for ripples and scale pops. */
internal val BODY_RADIUS = 27.dp
internal const val SPIN_DEG_PER_S = 140f

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OverlayBubbleRoot(ui: BubbleUi) {
    MartinsWhisperTheme {
        if (ui.hidden) SliverContent(ui) else BubbleContent(ui)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun <T> spatial(animate: Boolean): AnimationSpec<T> =
    if (animate) MaterialTheme.motionScheme.defaultSpatialSpec() else snap()

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun <T> effects(animate: Boolean): AnimationSpec<T> =
    if (animate) MaterialTheme.motionScheme.fastEffectsSpec() else snap()

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BubbleContent(ui: BubbleUi) {
    val animate = AnimationPolicy.enabled()
    val state = ui.state
    val spec = BubbleSpecs.of(state)
    val scheme = MaterialTheme.colorScheme
    val near = ui.nearDismiss

    val containerRole = if (near) ColorRole.ErrorContainer else spec.container
    val contentRole = if (near) ColorRole.OnErrorContainer else spec.content
    val glyph = if (near) BubbleGlyph.Cross else spec.glyph
    val container by animateColorAsState(containerRole.resolve(scheme), effects<Color>(animate), label = "container")
    val content by animateColorAsState(contentRole.resolve(scheme), effects<Color>(animate), label = "content")

    val scaleTarget = when {
        ui.dismissing -> 0f
        near -> 0.8f
        ui.dragging -> 1.1f
        ui.pressed -> 0.92f
        else -> 1f
    }
    val scale by animateFloatAsState(scaleTarget, spatial<Float>(animate), label = "scale")

    // Shape morph: always Morph(previous shape, new shape), progress sprung 0 -> 1.
    var shapes by remember { mutableStateOf(spec.shape to spec.shape) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(spec.shape) {
        if (shapes.second != spec.shape) {
            shapes = shapes.second to spec.shape
            progress.snapTo(0f)
            if (animate) progress.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 400f)) else progress.snapTo(1f)
        }
    }
    val morph = remember(shapes) { Morph(shapes.first.polygon(), shapes.second.polygon()) }

    // Error shake and success pop: explicit springs, only run on entering the state.
    val shake = remember { Animatable(0f) }
    LaunchedEffect(state is DictationState.Error) {
        if (state is DictationState.Error && animate) {
            shake.snapTo(6f)
            shake.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = 900f))
        }
    }
    val pop = remember { Animatable(1f) }
    LaunchedEffect(state is DictationState.Success) {
        if (state is DictationState.Success && animate) {
            pop.snapTo(1.14f)
            pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 500f))
        }
    }
    val appear = remember { Animatable(1f) }
    LaunchedEffect(ui.appear) {
        if (ui.appear > 0 && animate) {
            appear.snapTo(0.4f)
            appear.animateTo(1f, spring(dampingRatio = 0.65f, stiffness = 450f))
        }
    }

    val loop = remember(ui) {
        FluidFrameLoop(
            ring = ui.ring,
            driving = { AnimationPolicy.enabled() && (BubbleSpecs.of(ui.state).spins || ui.state is DictationState.Recording) },
            recording = { ui.state is DictationState.Recording },
            micLevel = { ui.level },
            onFrame = { dt ->
                if (BubbleSpecs.of(ui.state).spins) ui.spinDegrees = (ui.spinDegrees + SPIN_DEG_PER_S * dt) % 360f
                ui.tick = ui.tick + 1
            },
        )
    }
    LaunchedEffect(ui.wake, state::class) { loop.run { withFrameNanos { it } } }

    val xs = remember { FloatArray(ui.ring.size) }
    val ys = remember { FloatArray(ui.ring.size) }
    val ringPath = remember { Path() }
    val morphPath = remember { Path() }
    val morphMatrix = remember { android.graphics.Matrix() }

    // Glossy water drop: soft shadow + lit-from-top-left gradient + two-tone rim + highlight, so the bubble
    // reads on white, black and photos in every state. Brushes are rebuilt only when the colour changes.
    val density = LocalDensity.current
    val half = with(density) { 36.dp.toPx() }
    val rPx = with(density) { BODY_RADIUS.toPx() }
    val shade = scheme.scrim
    val bodyBrush = remember(container, rPx) {
        Brush.radialGradient(
            0f to lerp(container, Color.White, 0.38f),
            0.6f to container,
            1f to lerp(container, shade, 0.3f),
            center = Offset(half - rPx * 0.35f, half - rPx * 0.45f),
            radius = rPx * 1.55f,
        )
    }
    val shadowBrush = remember(shade, rPx) {
        Brush.radialGradient(
            0.62f to shade.copy(alpha = 0.34f),
            1f to Color.Transparent,
            center = Offset(half, half + rPx * 0.1f),
            radius = rPx * 1.22f,
        )
    }
    val rimOuter = remember(rPx) { Stroke(width = rPx * 0.1f) }
    val rimInner = remember(rPx) { Stroke(width = rPx * 0.05f) }

    Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
        Canvas(
            Modifier
                .size(72.dp)
                .semantics { contentDescription = spec.contentDescription },
        ) {
            ui.tick // draw-scope read: the loop invalidates the draw, never the composition
            val cx = size.width / 2f + shake.value.dp.toPx()
            val cy = size.height / 2f
            val r = BODY_RADIUS.toPx()
            val s = scale * pop.value * appear.value
            scale(s, pivot = Offset(cx, cy)) {
                drawCircle(shadowBrush, r * 1.22f, Offset(cx, cy + r * 0.1f))
                val p = progress.value
                val useRing = spec.fluid && p >= 1f && shapes.second == BubbleShape.Circle
                val body = if (useRing) {
                    ui.ring.fillPath(xs, ys, cx, cy, r)
                    ringPath.rewind()
                    ringPath.moveTo(xs[0], ys[0])
                    for (i in 1 until xs.size) ringPath.lineTo(xs[i], ys[i])
                    ringPath.close()
                    ringPath
                } else {
                    morphPath.rewind()
                    morph.toPath(p.coerceIn(0f, 1f), morphPath.asAndroidPath())
                    val extra = if (p > 1f) 1f + 0.1f * (p - 1f) else 1f
                    morphMatrix.setScale(2f * r * extra, 2f * r * extra)
                    morphMatrix.postTranslate(cx - r * extra, cy - r * extra)
                    morphPath.asAndroidPath().transform(morphMatrix)
                    morphPath
                }
                rotate(if (!useRing && spec.spins && animate) ui.spinDegrees else 0f, pivot = Offset(cx, cy)) {
                    drawPath(body, bodyBrush)
                    drawPath(body, shade.copy(alpha = 0.32f), style = rimOuter)
                    drawPath(body, Color.White.copy(alpha = 0.7f), style = rimInner)
                }
                drawOval(
                    Color.White.copy(alpha = 0.3f),
                    Offset(cx - r * 0.58f, cy - r * 0.74f),
                    Size(r * 0.62f, r * 0.34f),
                )
                drawGlyph(glyph, cx, cy, r * 0.9f, content)
            }
        }
    }
}

/** 4x40 dp near-transparent pill hugging the screen edge; the window around it is the touch area. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SliverContent(ui: BubbleUi) {
    val animate = AnimationPolicy.enabled()
    val color = MaterialTheme.colorScheme.primary
    val alpha by animateFloatAsState(if (ui.pressed) 0.9f else 0.18f, effects<Float>(animate), label = "sliver")
    Canvas(
        Modifier
            .fillMaxSize()
            .semantics { contentDescription = BubbleSpecs.DESCRIPTION_HIDDEN },
    ) {
        val w = 4.dp.toPx()
        val h = 40.dp.toPx()
        val x = if (ui.sliverOnLeft) 0f else size.width - w
        drawRoundRect(
            color = color.copy(alpha = alpha),
            topLeft = Offset(x, (size.height - h) / 2f),
            size = Size(w, h),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2f),
        )
    }
}

/** The X target: springs in when revealed, grows and turns to a ring when the bubble is captured. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DismissTargetContent(ui: TargetUi) {
    MartinsWhisperTheme {
        val animate = AnimationPolicy.enabled()
        val scheme = MaterialTheme.colorScheme
        val target = if (!ui.visible) 0f else if (ui.near) 1.35f else 1f
        val scale by animateFloatAsState(target, spatial<Float>(animate), label = "target")
        val fill by animateFloatAsState(if (ui.near) 0.35f else 1f, effects<Float>(animate), label = "fill")
        Canvas(Modifier.size(120.dp)) {
            val c = Offset(size.width / 2f, size.height / 2f + (1f - scale.coerceAtMost(1f)) * 24.dp.toPx())
            val r = 28.dp.toPx() * scale
            if (scale > 0.01f) {
                drawCircle(scheme.errorContainer.copy(alpha = fill), r, c)
                if (ui.near) drawCircle(scheme.error, r, c, style = Stroke(width = 3.dp.toPx()))
                drawGlyph(BubbleGlyph.Cross, c.x, c.y, r * 0.8f, scheme.onErrorContainer.copy(alpha = fill))
            }
        }
    }
}

private fun DrawScope.drawGlyph(glyph: BubbleGlyph, cx: Float, cy: Float, size: Float, color: Color) {
    val stroke = size * 0.11f
    when (glyph) {
        BubbleGlyph.Mic -> {
            val bodyW = size * 0.30f
            val bodyH = size * 0.52f
            val top = cy - size * 0.40f
            drawRoundRect(
                color, Offset(cx - bodyW / 2f, top), Size(bodyW, bodyH),
                androidx.compose.ui.geometry.CornerRadius(bodyW / 2f),
            )
            val cradle = size * 0.27f
            drawArc(
                color, 0f, 180f, false,
                Offset(cx - cradle, top + bodyH * 0.55f - cradle * 0.2f), Size(cradle * 2f, cradle * 1.6f),
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
            drawLine(color, Offset(cx, top + bodyH + cradle * 0.95f), Offset(cx, top + bodyH + cradle * 1.5f), stroke, StrokeCap.Round)
        }
        BubbleGlyph.Check -> {
            val a = Offset(cx - size * 0.28f, cy + size * 0.02f)
            val b = Offset(cx - size * 0.08f, cy + size * 0.24f)
            val c = Offset(cx + size * 0.30f, cy - size * 0.20f)
            drawLine(color, a, b, stroke * 1.3f, StrokeCap.Round)
            drawLine(color, b, c, stroke * 1.3f, StrokeCap.Round)
        }
        BubbleGlyph.Cross -> {
            val d = size * 0.26f
            drawLine(color, Offset(cx - d, cy - d), Offset(cx + d, cy + d), stroke * 1.3f, StrokeCap.Round)
            drawLine(color, Offset(cx - d, cy + d), Offset(cx + d, cy - d), stroke * 1.3f, StrokeCap.Round)
        }
    }
}
