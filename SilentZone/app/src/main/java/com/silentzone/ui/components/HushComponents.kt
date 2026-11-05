package com.silentzone.ui.components

import android.location.Location
import android.media.AudioManager
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.silentzone.location.ProximityPolicy
import com.silentzone.ui.theme.Hush
import com.silentzone.ui.theme.LocalReduceMotion
import kotlin.math.cos
import kotlin.math.sin

/** How the hero glyph should look. */
enum class GlyphMode { RINGING, VIBRATE, QUIET }

fun glyphModeFor(ringerMode: Int, quiet: Boolean): GlyphMode = when {
    quiet || ringerMode == AudioManager.RINGER_MODE_SILENT -> GlyphMode.QUIET
    ringerMode == AudioManager.RINGER_MODE_VIBRATE -> GlyphMode.VIBRATE
    else -> GlyphMode.RINGING
}

/**
 * Hush's signature: a sound source and its waves. Ringing, the waves breathe outward; on
 * vibrate they are broken (dashed); quiet, they fold away into one flat line.
 */
@Composable
fun SoundGlyph(mode: GlyphMode, color: Color, modifier: Modifier = Modifier) {
    val reduceMotion = LocalReduceMotion.current
    val folded by animateFloatAsState(
        targetValue = if (mode == GlyphMode.QUIET) 1f else 0f,
        animationSpec = tween(if (reduceMotion) 0 else 700),
        label = "fold"
    )
    val phase = if (reduceMotion || mode == GlyphMode.QUIET) {
        0.35f
    } else {
        rememberInfiniteTransition(label = "waves").animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart),
            label = "phase"
        ).value
    }
    Canvas(modifier) {
        val h = size.height
        val center = Offset(size.width * 0.22f, h / 2f)
        val stroke = h * 0.07f
        drawCircle(color, radius = h * 0.1f, center = center)

        val sweep = 100f * (1f - folded)
        if (sweep > 0.5f) {
            val dash = if (mode == GlyphMode.VIBRATE) PathEffect.dashPathEffect(floatArrayOf(stroke * 1.2f, stroke * 1.1f)) else null
            listOf(0.24f, 0.38f, 0.52f).forEachIndexed { i, r ->
                // Each wave brightens as the pulse passes through it.
                val wave = ((phase - i * 0.2f) % 1f + 1f) % 1f
                val alpha = 0.28f + 0.72f * (1f - wave)
                val radius = h * r
                drawArc(
                    color = color.copy(alpha = alpha * (1f - folded)),
                    startAngle = -sweep / 2f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(center.x - radius, center.y - radius),
                    size = Size(radius * 2, radius * 2),
                    style = Stroke(width = stroke, cap = StrokeCap.Round, pathEffect = dash)
                )
            }
        }
        if (folded > 0f) {
            val end = center.x + h * 0.52f * folded
            drawLine(
                color = color.copy(alpha = folded),
                start = Offset(center.x + h * 0.2f, center.y),
                end = Offset(end, center.y),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
        }
    }
}

/**
 * A zone drawn as what it is: a circle on the ground. Filled when the phone is quiet there,
 * dashed when paused, and — when you are nearby — a dot shows where you stand relative to it.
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
    val ring = when {
        paused -> MaterialTheme.colorScheme.outline
        else -> colors.quiet
    }
    val you = MaterialTheme.colorScheme.onSurface
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.34f
        if (quiet) drawCircle(colors.quiet.copy(alpha = 0.28f), radius = r, center = c)
        drawCircle(
            color = ring,
            radius = r,
            center = c,
            style = Stroke(
                width = 1.5.dp.toPx(),
                pathEffect = if (paused) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null
            )
        )
        drawCircle(ring, radius = 2.dp.toPx(), center = c)
        if (!paused && distanceMeters != null && bearingDegrees != null) {
            val effective = ProximityPolicy.effectiveRadius(radiusMeters)
            val ratio = (distanceMeters / effective).coerceAtMost(1.45f)
            if (distanceMeters < effective * 3f) {
                val angle = Math.toRadians((bearingDegrees - 90f).toDouble())
                val p = Offset(c.x + (r * ratio * cos(angle)).toFloat(), c.y + (r * ratio * sin(angle)).toFloat())
                drawCircle(you, radius = 3.dp.toPx(), center = p)
            }
        }
    }
}

/** Vertical route line ending at the destination. */
@Composable
fun RouteGlyph(armed: Boolean, arrived: Boolean, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val brass = Hush.colors.arrival
    val muted = MaterialTheme.colorScheme.outline
    val tint = if (armed || arrived) brass else muted
    Canvas(modifier.size(size)) {
        val x = this.size.width / 2f
        val top = this.size.height * 0.16f
        val bottom = this.size.height * 0.7f
        drawLine(
            tint.copy(alpha = 0.55f), Offset(x, top), Offset(x, bottom),
            strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
        )
        drawCircle(tint, radius = 2.5.dp.toPx(), center = Offset(x, top))
        if (arrived) {
            drawCircle(tint, radius = 7.dp.toPx(), center = Offset(x, bottom))
        } else {
            drawCircle(tint, radius = 6.dp.toPx(), center = Offset(x, bottom), style = Stroke(2.dp.toPx()))
            if (armed) drawCircle(tint, radius = 2.5.dp.toPx(), center = Offset(x, bottom))
        }
    }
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

/** Single-choice row of options sharing one track; the chosen one is lifted. */
@Composable
fun <T> SegmentedChoice(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    icon: ((T) -> ImageVector)? = null,
    accent: Color = MaterialTheme.colorScheme.primary
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(Hush.colors.raised)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(if (isSelected) accent else Color.Transparent)
                    .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(option) }
                    .padding(vertical = 10.dp, horizontal = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val content = if (isSelected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurfaceVariant
                if (icon != null) {
                    Icon(icon(option), contentDescription = null, tint = content, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(label(option), style = MaterialTheme.typography.labelMedium, color = content, maxLines = 1)
            }
        }
    }
}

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
