package com.silentzone.ui.components

import android.location.Location
import android.media.AudioManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.silentzone.location.ProximityPolicy
import com.silentzone.ui.theme.Hush
import com.silentzone.ui.theme.HushSpring
import com.silentzone.ui.theme.LocalReduceMotion
import com.silentzone.ui.theme.MotionDuration
import com.silentzone.ui.theme.MotionEasing
import com.silentzone.ui.theme.hushSpring
import com.silentzone.ui.theme.hushTween
import com.silentzone.ui.theme.motionSpring
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

/** How the hero glyph should look. */
enum class GlyphMode { RINGING, VIBRATE, QUIET }

fun glyphModeFor(ringerMode: Int, quiet: Boolean): GlyphMode = when {
    quiet || ringerMode == AudioManager.RINGER_MODE_SILENT -> GlyphMode.QUIET
    ringerMode == AudioManager.RINGER_MODE_VIBRATE -> GlyphMode.VIBRATE
    else -> GlyphMode.RINGING
}

private const val WAVE_PERIOD_MS = 2600
private const val STILL_PHASE = 0.35f // the pose shown when the waves don't move
private val WAVE_RADII = floatArrayOf(0.24f, 0.38f, 0.52f)

/**
 * Hush's signature: a sound source and its waves. Ringing, the waves breathe outward; on
 * vibrate they are broken (dashed); quiet, they fold away into one flat line.
 * The fold, the dashes, the pulse and [color] are read only while drawing, so neither the loop nor
 * an animated colour recomposes it. Between ringing and vibrate the gaps open and close on the
 * fold's clock. The pulse pauses where it is while folded, so nothing jumps; under reduce motion
 * the waves hold still.
 */
@Composable
fun SoundGlyph(mode: GlyphMode, color: ColorProducer, modifier: Modifier = Modifier) {
    val reduceMotion = LocalReduceMotion.current
    val folded = animateFloatAsState(
        targetValue = if (mode == GlyphMode.QUIET) 1f else 0f,
        animationSpec = hushTween(MotionDuration.Hero, MotionEasing.Standard),
        label = "fold"
    )
    val broken = animateFloatAsState(
        targetValue = if (mode == GlyphMode.VIBRATE) 1f else 0f,
        animationSpec = hushTween(MotionDuration.Hero, MotionEasing.Standard),
        label = "dashes"
    )
    val phase = remember { Animatable(STILL_PHASE) }
    val waving = !reduceMotion && mode != GlyphMode.QUIET
    LaunchedEffect(waving, reduceMotion) {
        if (reduceMotion) phase.snapTo(STILL_PHASE)
        if (!waving) return@LaunchedEffect
        while (true) {
            // Finish the current pulse from wherever it paused, then loop.
            val remaining = ((1f - phase.value) * WAVE_PERIOD_MS).roundToInt()
            phase.animateTo(1f, tween(remaining, easing = LinearEasing))
            phase.snapTo(0f)
        }
    }
    Spacer(
        modifier.drawWithCache {
            val h = size.height
            val center = Offset(size.width * 0.22f, h / 2f)
            val strokeWidth = h * 0.07f
            val dash = strokeWidth * 1.2f
            val gap = strokeWidth * 1.1f
            val solidStroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            val brokenStroke = Stroke(
                width = strokeWidth,
                cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, gap))
            )
            val lineStart = center.x + h * 0.2f
            val lineEnd = center.x + h * 0.52f
            onDrawBehind {
                val color = color()
                val fold = folded.value
                val pulse = phase.value
                val b = broken.value
                // Only the morph itself builds a stroke per frame; at rest both are cached.
                val waveStroke = when {
                    b <= 0f -> solidStroke
                    b >= 1f -> brokenStroke
                    else -> Stroke(
                        width = strokeWidth,
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash + gap * (1f - b), gap * b))
                    )
                }
                drawCircle(color, radius = h * 0.1f, center = center)

                val sweep = 100f * (1f - fold)
                if (sweep > 0.5f) {
                    for (i in WAVE_RADII.indices) {
                        // Each wave brightens as the pulse passes through it.
                        val wave = ((pulse - i * 0.2f) % 1f + 1f) % 1f
                        val alpha = 0.28f + 0.72f * (1f - wave)
                        val radius = h * WAVE_RADII[i]
                        drawArc(
                            color = color.copy(alpha = alpha * (1f - fold)),
                            startAngle = -sweep / 2f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = Offset(center.x - radius, center.y - radius),
                            size = Size(radius * 2, radius * 2),
                            style = waveStroke
                        )
                    }
                }
                if (fold > 0f) {
                    // The line grows outward from where the waves begin.
                    drawLine(
                        color = color.copy(alpha = fold),
                        start = Offset(lineStart, center.y),
                        end = Offset(lineStart + (lineEnd - lineStart) * fold, center.y),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    )
}

/** Past this, in multiples of a zone's radius, the "you" dot leaves the glyph. */
private const val YOU_SHOWN_WITHIN = 3f

/** How far out the "you" dot may sit, in ring radii, so it stays inside the glyph. */
private const val YOU_MAX_RATIO = 1.45f

/**
 * Where the "you" dot sits, in ring radii from the zone's centre (x right, y down), or null when it
 * isn't shown: the zone is paused, there is no fix, or the user is too far away.
 */
internal fun youDotOffset(radiusMeters: Float, distanceMeters: Float?, bearingDegrees: Float?, paused: Boolean): Offset? {
    if (paused || distanceMeters == null || bearingDegrees == null) return null
    val effective = ProximityPolicy.effectiveRadius(radiusMeters)
    if (distanceMeters >= effective * YOU_SHOWN_WITHIN) return null
    val ratio = (distanceMeters / effective).coerceAtMost(YOU_MAX_RATIO)
    val angle = Math.toRadians((bearingDegrees - 90f).toDouble())
    return Offset((ratio * cos(angle)).toFloat(), (ratio * sin(angle)).toFloat())
}

/**
 * A zone drawn as what it is: a circle on the ground. Filled when the phone is quiet there,
 * dashed when paused, and — when you are nearby — a dot shows where you stand relative to it.
 * Pausing breaks the ring into dashes and resuming closes it again; the dot glides from fix to fix
 * and fades as it crosses into or out of range. All of it is read only while drawing.
 */
@Composable
fun RadiusGlyph(
    radiusMeters: Float,
    distanceMeters: Float?,
    bearingDegrees: Float?,
    quiet: Boolean,
    paused: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp
) {
    val colors = Hush.colors
    // Paused stays legible (at least 3:1); the dashes say "paused", not a faded colour.
    val idle = MaterialTheme.colorScheme.onSurfaceVariant
    val you = MaterialTheme.colorScheme.onSurface
    val reduceMotion = LocalReduceMotion.current
    val pause = animateFloatAsState(if (paused) 1f else 0f, hushTween(MotionDuration.Medium), label = "paused")
    val fill = animateFloatAsState(if (quiet) 1f else 0f, hushTween(MotionDuration.Medium), label = "quiet")

    val target = youDotOffset(radiusMeters, distanceMeters, bearingDegrees, paused)
    val youAlpha = animateFloatAsState(if (target != null) 1f else 0f, hushTween(MotionDuration.Medium), label = "you")
    val youAt = remember { Animatable(target ?: Offset.Zero, Offset.VectorConverter) }
    LaunchedEffect(target, reduceMotion) {
        if (target == null) return@LaunchedEffect
        // A hidden dot appears where the user is now; a shown one glides there. Moving the point,
        // not the bearing, means no long way round from 359° to 1°.
        if (reduceMotion || youAlpha.value == 0f) {
            youAt.snapTo(target)
        } else {
            youAt.animateTo(target, tween(MotionDuration.Hero, easing = MotionEasing.EmphasizedDecelerate))
        }
    }

    Spacer(
        modifier.size(size).drawWithCache {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val r = this.size.minDimension * 0.34f
            val line = 1.5.dp.toPx()
            val dash = 4.dp.toPx()
            val gap = 3.dp.toPx()
            val solid = Stroke(width = line)
            val dashed = Stroke(width = line, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, gap)))
            val centreDot = 2.dp.toPx()
            val youDot = 3.dp.toPx()
            onDrawBehind {
                val p = pause.value
                val ring = lerp(colors.quiet, idle, p)
                val f = fill.value
                if (f > 0f) drawCircle(colors.quiet.copy(alpha = 0.28f * f), radius = r, center = c)
                // Only the morph builds a stroke per frame; at rest both are cached.
                val stroke = when {
                    p <= 0f -> solid
                    p >= 1f -> dashed
                    else -> Stroke(width = line, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash + gap * (1f - p), gap * p)))
                }
                drawCircle(ring, radius = r, center = c, style = stroke)
                drawCircle(ring, radius = centreDot, center = c)
                val a = youAlpha.value
                if (a > 0f) drawCircle(you.copy(alpha = you.alpha * a), radius = youDot, center = c + youAt.value * r)
            }
        }
    )
}

/**
 * Vertical route line ending at the destination. Arming lights it in brass and drops a dot into
 * the destination ring; arriving fills the ring from its centre.
 */
@Composable
fun RouteGlyph(armed: Boolean, arrived: Boolean, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val brass = Hush.colors.arrival
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val lit = animateFloatAsState(if (armed || arrived) 1f else 0f, hushTween(MotionDuration.Quick), label = "lit")
    val dot = animateFloatAsState(if (armed && !arrived) 1f else 0f, hushSpring(), label = "armed")
    val reached = animateFloatAsState(if (arrived) 1f else 0f, hushSpring(), label = "arrived")
    Spacer(
        modifier.size(size).drawWithCache {
            val x = this.size.width / 2f
            val start = Offset(x, this.size.height * 0.16f)
            val end = Offset(x, this.size.height * 0.7f)
            val routeWidth = 2.dp.toPx()
            val route = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
            val ring = Stroke(2.dp.toPx())
            val ringRadius = 6.dp.toPx()
            val filledRadius = 7.dp.toPx()
            val dotRadius = 2.5.dp.toPx()
            onDrawBehind {
                val tint = lerp(muted, brass, lit.value)
                drawLine(tint.copy(alpha = 0.55f), start, end, strokeWidth = routeWidth, cap = StrokeCap.Round, pathEffect = route)
                drawCircle(tint, radius = dotRadius, center = start)
                val f = reached.value
                if (f < 1f) drawCircle(tint.copy(alpha = tint.alpha * (1f - f)), radius = ringRadius, center = end, style = ring)
                if (f > 0f) drawCircle(tint, radius = filledRadius * f, center = end)
                val d = dot.value
                if (d > 0f) drawCircle(tint, radius = dotRadius * d, center = end)
            }
        }
    )
}

/** Rows that belong together share one container, separated by inset hairlines. */
@Composable
fun GroupedList(
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = MaterialTheme.shapes.medium,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(content = content)
    }
}

@Composable
fun RowDivider(startIndent: Dp = 76.dp) {
    HorizontalDivider(
        modifier = Modifier.padding(start = startIndent),
        thickness = 1.dp,
        color = Hush.colors.hairline
    )
}

@Composable
fun ListRow(
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 72.dp)
            .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        leading()
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), content = content)
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

// --- Primary button ---------------------------------------------------------------------------

private const val PRESSED_SCALE = 0.97f
private val MaxPressShrink = 12.dp

/**
 * The scale of a button [progress] of the way into a press (0 at rest, 1 held down): 0.97, but
 * never more than [maxShrinkPx] narrower in all, so a wide button on a tablet doesn't lurch.
 */
internal fun pressScale(progress: Float, widthPx: Float, maxShrinkPx: Float): Float {
    if (widthPx <= 0f) return 1f
    val shrink = min(widthPx * (1f - PRESSED_SCALE), maxShrinkPx)
    return 1f - progress * shrink / widthPx
}

/**
 * The filled pill for a screen's main action. It sinks slightly under the finger, and its colour
 * eases between enabled and disabled, so Save "lights up" once the form is ready. The label wraps
 * to a second line rather than clipping, so give it a minimum height (heightIn), not a fixed one.
 * [leading] (a spinner, an icon) is drawn before the label in the content colour.
 */
@Composable
fun HushPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = Hush.colors.quiet,
    contentColor: Color = Hush.colors.onQuiet,
    textStyle: TextStyle = MaterialTheme.typography.titleMedium,
    leading: (@Composable () -> Unit)? = null
) {
    val reduceMotion = LocalReduceMotion.current
    val disabledContainer = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val disabledContent = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    // Both are read only while drawing.
    val container = animateColorAsState(
        if (enabled) containerColor else disabledContainer, hushTween(MotionDuration.Medium), label = "container"
    )
    val label = animateColorAsState(
        if (enabled) contentColor else disabledContent, hushTween(MotionDuration.Medium), label = "label"
    )

    val interactions = remember { MutableInteractionSource() }
    val press = remember { Animatable(0f) }
    LaunchedEffect(interactions, reduceMotion) {
        if (reduceMotion) {
            press.snapTo(0f)
            return@LaunchedEffect
        }
        interactions.interactions.collect { interaction ->
            val target = when (interaction) {
                is PressInteraction.Press -> 1f
                is PressInteraction.Release, is PressInteraction.Cancel -> 0f
                else -> return@collect
            }
            launch { press.animateTo(target, motionSpring(reduceMotion = false, kind = HushSpring.Press)) }
        }
    }

    CompositionLocalProvider(LocalContentColor provides if (enabled) contentColor else disabledContent) {
        Row(
            modifier
                .minimumInteractiveComponentSize()
                .graphicsLayer {
                    val scale = pressScale(press.value, size.width, MaxPressShrink.toPx())
                    scaleX = scale
                    scaleY = scale
                }
                .defaultMinSize(minWidth = 64.dp, minHeight = 48.dp)
                .drawBehind { drawRoundRect(container.value, cornerRadius = CornerRadius(size.height / 2f)) }
                .clip(CircleShape)
                .clickable(
                    interactionSource = interactions,
                    indication = ripple(),
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick
                )
                .padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(12.dp))
            }
            BasicText(
                text = text,
                style = textStyle.copy(textAlign = TextAlign.Center),
                overflow = TextOverflow.Ellipsis,
                maxLines = 2,
                color = { label.value }
            )
        }
    }
}

// --- Chips ------------------------------------------------------------------------------------

/**
 * A filter chip. Its fill, outline and label ease between states together, and a long label ends
 * in an ellipsis instead of pushing past its row. Unselected, it keeps an outline of at least 3:1
 * ([com.silentzone.ui.theme.HushColors.edge]) so it reads as a control on the page and on sheets.
 * Use [Role.RadioButton] when only one chip in the row can be chosen.
 */
@Composable
fun HushChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    selectedContainerColor: Color = MaterialTheme.colorScheme.primary,
    selectedContentColor: Color = MaterialTheme.colorScheme.onPrimary,
    selectedBorderColor: Color = selectedContainerColor,
    role: Role = Role.Checkbox
) {
    // 0 unselected, 1 selected; read only while drawing.
    val selection = animateFloatAsState(if (selected) 1f else 0f, hushTween(MotionDuration.Quick), label = "chip")
    val idleContent = MaterialTheme.colorScheme.onSurfaceVariant
    val idleBorder = Hush.colors.edge
    val content = ColorProducer { lerp(idleContent, selectedContentColor, selection.value) }
    Row(
        modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 32.dp)
            .drawWithCache {
                val border = Stroke(width = 1.dp.toPx())
                val half = border.width / 2f
                onDrawBehind {
                    val f = selection.value
                    if (f > 0f) {
                        drawRoundRect(
                            selectedContainerColor.copy(alpha = selectedContainerColor.alpha * f),
                            cornerRadius = CornerRadius(size.height / 2f)
                        )
                    }
                    // Inset by half the stroke so the outline sits inside the pill.
                    drawRoundRect(
                        lerp(idleBorder, selectedBorderColor, f),
                        topLeft = Offset(half, half),
                        size = Size(size.width - border.width, size.height - border.width),
                        cornerRadius = CornerRadius(size.height / 2f - half),
                        style = border
                    )
                }
            }
            .clip(CircleShape)
            .selectable(selected = selected, interactionSource = null, indication = ripple(), role = role, onClick = onClick)
            .padding(start = if (leadingIcon != null) 8.dp else 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingIcon != null) {
            TintedIcon(leadingIcon, content, 18.dp)
            Spacer(Modifier.width(8.dp))
        }
        BasicText(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            color = content
        )
    }
}

/**
 * A decorative icon whose tint is read while drawing, so an animated tint never recomposes. The
 * filter is rebuilt only when the colour moves, not on every frame.
 */
@Composable
private fun TintedIcon(icon: ImageVector, tint: ColorProducer, iconSize: Dp) {
    val painter = rememberVectorPainter(icon)
    Spacer(
        Modifier
            .size(iconSize)
            .drawWithCache {
                var filterColor = Color.Unspecified
                var filter: ColorFilter? = null
                onDrawBehind {
                    val color = tint()
                    if (color != filterColor) {
                        filterColor = color
                        filter = ColorFilter.tint(color)
                    }
                    val area = size
                    with(painter) { draw(area, colorFilter = filter) }
                }
            }
    )
}

// --- Segmented choice -------------------------------------------------------------------------

private val SegmentMinHeight = 48.dp
private val ThumbInset = 4.dp
private val ThumbRadius = 20.dp // concentric with the track's 24 dp corners
private val ThumbShape = RoundedCornerShape(ThumbRadius)
private val TrackShape = RoundedCornerShape(24.dp)
private val LabelInset = 10.dp // from a cell's edge to its label: the thumb inset plus breathing room
private val SegmentIconSize = 16.dp
private val SegmentIconGap = 6.dp

/** How a segmented control lays out its options in the width it has. */
internal enum class SegmentLayout {
    /** One row; each icon beside a one-line label. */
    Inline,

    /** One row; each icon beside a label of up to two lines. */
    InlineWrapped,

    /** One row; each icon above a label of up to two lines. */
    Stacked,

    /** One option per line, for when the labels can't sit side by side (large text, small phone). */
    List
}

/**
 * The first layout, from the most compact, in which every label fits whole: no label runs past two
 * lines or breaks inside a word. [fits] measures one label in one layout. [SegmentLayout.List]
 * always fits.
 */
internal fun segmentLayoutFor(
    labels: List<String>,
    hasIcons: Boolean,
    fits: (label: String, layout: SegmentLayout) -> Boolean
): SegmentLayout {
    val candidates = if (hasIcons) {
        listOf(SegmentLayout.Inline, SegmentLayout.InlineWrapped, SegmentLayout.Stacked)
    } else {
        listOf(SegmentLayout.Inline, SegmentLayout.InlineWrapped) // without icons, stacking changes nothing
    }
    return candidates.firstOrNull { layout -> labels.all { fits(it, layout) } } ?: SegmentLayout.List
}

/**
 * True when a line of [text] ends inside a word, which happens only when one word is wider than
 * the line. [lineEnds] holds each line's end offset; a line that breaks at a space ends after it.
 */
internal fun breaksInsideWord(text: String, lineEnds: List<Int>): Boolean =
    lineEnds.dropLast(1).any { end ->
        end in 1 until text.length && text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit()
    }

/** How much of option [index] the thumb covers at [position] (an index, fractional mid-slide). */
internal fun thumbCover(position: Float, index: Int): Float = (1f - abs(position - index)).coerceIn(0f, 1f)

/** Where the thumb's cell starts, from the left or top; [mirrored] for a right-to-left row. */
internal fun thumbStart(position: Float, cellSize: Float, trackSize: Float, mirrored: Boolean): Float =
    if (mirrored) trackSize - (position + 1f) * cellSize else position * cellSize

/**
 * Single-choice options sharing one track; the chosen one sits on an accent thumb that slides
 * between them. Labels never clip and units never drop: a label wraps to a second line and the
 * control grows, and when even that won't fit, the options stack one per line.
 * Built on BoxWithConstraints, so keep it out of parents that ask for intrinsic sizes.
 */
@Composable
fun <T> SegmentedChoice(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    icon: ((T) -> ImageVector)? = null,
    accent: Color = MaterialTheme.colorScheme.primary,
    onAccent: Color = MaterialTheme.colorScheme.surface
) {
    if (options.isEmpty()) return
    val selectedIndex = options.indexOf(selected)
    // Fractional while sliding, and read only while drawing, so the slide never recomposes.
    val thumb = animateFloatAsState(
        targetValue = selectedIndex.coerceAtLeast(0).toFloat(),
        animationSpec = hushSpring(visibilityThreshold = 0.002f),
        label = "thumb"
    )
    val labels = options.map(label)
    val style = MaterialTheme.typography.labelMedium.copy(textAlign = TextAlign.Center)
    val idle = MaterialTheme.colorScheme.onSurface
    val track = Hush.colors.track
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val hasIcons = icon != null

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val trackWidth = constraints.maxWidth
        val layout = remember(labels, style, trackWidth, measurer, density, hasIcons) {
            if (constraints.hasBoundedWidth) {
                measurer.segmentLayout(labels, style, trackWidth, hasIcons, density)
            } else {
                SegmentLayout.Inline
            }
        }
        val vertical = layout == SegmentLayout.List
        SegmentCells(
            vertical = vertical,
            modifier = Modifier
                .background(track, TrackShape)
                .drawBehind {
                    if (selectedIndex >= 0) drawThumb(thumb.value, options.size, vertical, rtl && !vertical, accent)
                }
                .selectableGroup()
        ) {
            options.forEachIndexed { index, option ->
                Segment(
                    text = labels[index],
                    icon = icon?.invoke(option),
                    selected = index == selectedIndex,
                    layout = layout,
                    style = style,
                    // The label takes the thumb's colour as the thumb passes under it.
                    color = { if (selectedIndex < 0) idle else lerp(idle, onAccent, thumbCover(thumb.value, index)) },
                    onClick = { onSelect(option) }
                )
            }
        }
    }
}

private fun TextMeasurer.segmentLayout(
    labels: List<String>,
    style: TextStyle,
    trackWidth: Int,
    hasIcons: Boolean,
    density: Density
): SegmentLayout {
    // Rounded side by side, as the padding and size modifiers round them, so a label measured to fit
    // is never a pixel short when it is laid out. The narrowest cell gets the floor of the share.
    val textWidth = trackWidth / labels.size - with(density) { LabelInset.roundToPx() * 2 }
    val iconWidth = if (hasIcons) with(density) { SegmentIconSize.roundToPx() + SegmentIconGap.roundToPx() } else 0
    return segmentLayoutFor(labels, hasIcons) { text, layout ->
        when (layout) {
            SegmentLayout.Inline -> measure(text, style, softWrap = false, maxLines = 1).size.width <= textWidth - iconWidth
            SegmentLayout.InlineWrapped -> fitsTwoLines(text, style, textWidth - iconWidth)
            SegmentLayout.Stacked -> fitsTwoLines(text, style, textWidth)
            SegmentLayout.List -> true
        }
    }
}

private fun TextMeasurer.fitsTwoLines(text: String, style: TextStyle, width: Int): Boolean {
    if (width <= 0) return false
    val result = measure(text, style, constraints = Constraints(maxWidth = width))
    return result.lineCount <= 2 && !breaksInsideWord(text, List(result.lineCount) { result.getLineEnd(it) })
}

private fun DrawScope.drawThumb(position: Float, count: Int, vertical: Boolean, mirrored: Boolean, color: Color) {
    val inset = ThumbInset.toPx()
    val trackSize = if (vertical) size.height else size.width
    val cell = trackSize / count
    val start = thumbStart(position, cell, trackSize, mirrored)
    val thumbSize = if (vertical) {
        Size(size.width - 2 * inset, cell - 2 * inset)
    } else {
        Size(cell - 2 * inset, size.height - 2 * inset)
    }
    if (thumbSize.width <= 0f || thumbSize.height <= 0f) return
    drawRoundRect(
        color = color,
        topLeft = if (vertical) Offset(inset, start + inset) else Offset(start + inset, inset),
        size = thumbSize,
        cornerRadius = CornerRadius(min(ThumbRadius.toPx(), thumbSize.minDimension / 2f))
    )
}

/** Equal cells, side by side or stacked, all as tall as the tallest and at least 48 dp. */
@Composable
private fun SegmentCells(vertical: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val count = measurables.size
        val width = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            measurables.maxOf { it.maxIntrinsicWidth(Constraints.Infinity) } * if (vertical) 1 else count
        }
        // Integer edges, so the cells tile the track exactly.
        fun cellWidth(index: Int) = if (vertical) width else width * (index + 1) / count - width * index / count
        val height = measurables.withIndex()
            .maxOf { (index, cell) -> cell.maxIntrinsicHeight(cellWidth(index)) }
            .coerceAtLeast(SegmentMinHeight.roundToPx())
        val placeables = measurables.mapIndexed { index, cell -> cell.measure(Constraints.fixed(cellWidth(index), height)) }
        layout(width, if (vertical) height * count else height) {
            var x = 0
            placeables.forEachIndexed { index, cell ->
                if (vertical) {
                    cell.placeRelative(0, index * height)
                } else {
                    cell.placeRelative(x, 0)
                    x += cell.width
                }
            }
        }
    }
}

@Composable
private fun Segment(
    text: String,
    icon: ImageVector?,
    selected: Boolean,
    layout: SegmentLayout,
    style: TextStyle,
    color: ColorProducer,
    onClick: () -> Unit
) {
    val interactions = remember { MutableInteractionSource() }
    Box(
        Modifier.selectable(
            selected = selected,
            interactionSource = interactions,
            indication = null,
            role = Role.RadioButton,
            onClick = onClick
        ),
        contentAlignment = Alignment.Center
    ) {
        // The whole cell takes the tap (48 dp); the press ripple takes the thumb's shape.
        Box(
            Modifier
                .matchParentSize()
                .padding(ThumbInset)
                .clip(ThumbShape)
                .indication(interactions, ripple())
        )
        val maxLines = when (layout) {
            SegmentLayout.Inline -> 1
            SegmentLayout.List -> Int.MAX_VALUE
            else -> 2
        }
        val inset = Modifier.padding(LabelInset)
        when {
            icon == null -> SegmentText(text, style, maxLines, color, inset)
            layout == SegmentLayout.Stacked -> Column(inset, horizontalAlignment = Alignment.CenterHorizontally) {
                TintedIcon(icon, color, SegmentIconSize)
                Spacer(Modifier.height(4.dp))
                SegmentText(text, style, maxLines, color)
            }
            else -> Row(inset, verticalAlignment = Alignment.CenterVertically) {
                TintedIcon(icon, color, SegmentIconSize)
                Spacer(Modifier.width(SegmentIconGap))
                SegmentText(text, style, maxLines, color)
            }
        }
    }
}

@Composable
private fun SegmentText(text: String, style: TextStyle, maxLines: Int, color: ColorProducer, modifier: Modifier = Modifier) {
    BasicText(text, modifier, style, overflow = TextOverflow.Ellipsis, maxLines = maxLines, color = color)
}

// --- Text and empty states --------------------------------------------------------------------

/** A field label above a control. Sentence case, not a shouty eyebrow. */
@Composable
fun FieldLabel(text: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
        Text(
            text,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke(this)
    }
}

@Composable
fun EmptyMessage(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            action()
        }
    }
}

fun distanceAndBearing(from: Location?, lat: Double, lng: Double): Pair<Float, Float>? {
    from ?: return null
    val out = FloatArray(2)
    Location.distanceBetween(from.latitude, from.longitude, lat, lng, out)
    // Bearing from the zone centre to the user, so the dot sits where the user is.
    return out[0] to ((out[1] + 180f) % 360f)
}

val ContentPadding = PaddingValues(horizontal = 20.dp)

fun Modifier.describe(text: String) = semantics { contentDescription = text }
